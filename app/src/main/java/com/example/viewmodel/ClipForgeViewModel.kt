package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.ai.HighlightAiService
import com.example.lastAppCheckError
import com.example.snapshotAppCheckStatus
import com.example.data.local.CaptionStyle
import com.example.data.local.ClipAspectRatio
import com.example.data.local.ClipForgeDatabase
import com.example.data.local.ClipForgeRepository
import com.example.data.local.ExportQuality
import com.example.data.local.GeneratedClipEntity
import com.example.data.local.ScreenFitMode
import com.example.data.local.VideoProjectEntity
import com.example.data.local.VideoSourceType
import com.example.data.media.ClipExporter
import com.example.data.media.LocalVideoInfo
import com.example.data.media.SampledKeyframe
import com.example.data.media.SocialLinkUtils
import com.example.data.media.SocialVideoMetadata
import com.example.data.media.VideoMetadataHelper
import com.example.data.media.YouTubeUtils
import com.example.notifications.ClipNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "ClipForgeViewModel"
private const val PREFS_NAME = "clipforge_prefs"
private const val KEY_DEFAULT_COUNT = "default_clip_count"
private const val KEY_DEFAULT_LENGTH = "default_clip_length"
private const val KEY_DEFAULT_CAPTION_STYLE = "default_caption_style"
private const val KEY_DEFAULT_ASPECT_RATIO = "default_aspect_ratio"
private const val KEY_DEFAULT_FIT_MODE = "default_fit_mode"
private const val KEY_DEFAULT_EXPORT_QUALITY = "default_export_quality"

enum class LibraryFilter(val label: String) {
    ALL("All"),
    LOCAL("Device"),
    YOUTUBE("YouTube"),
    TIKTOK("TikTok"),
    FACEBOOK("Facebook"),
    TOP_SCORE("Top Score"),
    SAVED("Saved")
}

sealed interface ProcessingState {
    data object Idle : ProcessingState
    data class Running(
        val stepIndex: Int, // 0 = inspecting/sampling, 1 = AI analyzing, 2 = crafting captions, 3 = saving
        val statusLabel: String,
        val detailLabel: String,
        val sourceTitle: String,
        val requestedClipCount: Int
    ) : ProcessingState

    data class Completed(
        val projectId: Long,
        val generatedCount: Int,
        val projectTitle: String
    ) : ProcessingState

    data class Error(
        val message: String,
        val showFastRetryOption: Boolean = false,
        val diagnosticDetails: String = ""
    ) : ProcessingState
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progress: Float, val qualityLabel: String) : ExportState
    data class Done(
        val displayPath: String,
        val outputUri: String,
        val appliedQualityLabel: String,
        val note: String? = null,
        val isVideo: Boolean = true
    ) : ExportState
    data class Error(val message: String) : ExportState
}

data class StudioUiState(
    val sourceType: VideoSourceType = VideoSourceType.LOCAL,
    val localVideo: LocalVideoInfo? = null,
    val isInspectingLocalVideo: Boolean = false,
    val youtubeUrlInput: String = "",
    val youtubeMetadata: SocialVideoMetadata? = null,
    val isFetchingYouTube: Boolean = false,
    val youtubeError: String? = null,
    val youtubeManualTitle: String = "",
    val youtubeEstimatedMinutes: Int = 10,
    val contextNotes: String = "",
    val clipCount: Int = 3,
    val targetDurationSeconds: Int = 60,
    val captionStyle: CaptionStyle = CaptionStyle.PUNCHY_VIRAL,
    val aspectRatio: ClipAspectRatio = ClipAspectRatio.VERTICAL_9_16,
    val fitMode: ScreenFitMode = ScreenFitMode.FILL_CROP,
    val exportQuality: ExportQuality = ExportQuality.QUALITY_4K,
    val validationError: String? = null
)

data class CreatorPresetsState(
    val defaultClipCount: Int = 3,
    val defaultDurationSeconds: Int = 60,
    val defaultCaptionStyle: CaptionStyle = CaptionStyle.PUNCHY_VIRAL,
    val defaultAspectRatio: ClipAspectRatio = ClipAspectRatio.VERTICAL_9_16,
    val defaultFitMode: ScreenFitMode = ScreenFitMode.FILL_CROP,
    val defaultExportQuality: ExportQuality = ExportQuality.QUALITY_4K
)

class ClipForgeViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = ClipForgeRepository(
        ClipForgeDatabase.getInstance(application).clipForgeDao()
    )
    private val aiService = HighlightAiService()

    private var activeGenerationJob: Job? = null
    private var activeExportJob: Job? = null

    private val initialPresets = loadPresets()
    private val _presets = MutableStateFlow(initialPresets)
    val presets: StateFlow<CreatorPresetsState> = _presets.asStateFlow()

    private val _studioState = MutableStateFlow(
        StudioUiState(
            clipCount = initialPresets.defaultClipCount,
            targetDurationSeconds = initialPresets.defaultDurationSeconds,
            captionStyle = initialPresets.defaultCaptionStyle,
            aspectRatio = initialPresets.defaultAspectRatio,
            fitMode = initialPresets.defaultFitMode,
            exportQuality = initialPresets.defaultExportQuality
        )
    )
    val studioState: StateFlow<StudioUiState> = _studioState.asStateFlow()

    private val _processingState = MutableStateFlow<ProcessingState>(ProcessingState.Idle)
    val processingState: StateFlow<ProcessingState> = _processingState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _selectedProjectFilterId = MutableStateFlow<Long?>(null)
    val selectedProjectFilterId: StateFlow<Long?> = _selectedProjectFilterId.asStateFlow()

    val allProjects: StateFlow<List<VideoProjectEntity>> = repository.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allClips: StateFlow<List<GeneratedClipEntity>> = repository.allClips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredClips: StateFlow<List<GeneratedClipEntity>> = combine(
        repository.allClips,
        _searchQuery,
        _libraryFilter,
        _selectedProjectFilterId
    ) { clips, query, filter, projectId ->
        val q = query.trim().lowercase()
        clips.filter { clip ->
            val matchesProject = projectId == null || clip.projectId == projectId
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.LOCAL -> clip.sourceType == VideoSourceType.LOCAL.name
                LibraryFilter.YOUTUBE -> clip.sourceType == VideoSourceType.YOUTUBE.name
                LibraryFilter.TIKTOK -> clip.sourceType == VideoSourceType.TIKTOK.name
                LibraryFilter.FACEBOOK -> clip.sourceType == VideoSourceType.FACEBOOK.name
                LibraryFilter.TOP_SCORE -> clip.highlightScore >= 85
                LibraryFilter.SAVED -> clip.isFavorite
            }
            val matchesQuery = q.isEmpty() ||
                clip.title.lowercase().contains(q) ||
                clip.captionText.lowercase().contains(q) ||
                clip.captionHook.lowercase().contains(q) ||
                clip.projectTitle.lowercase().contains(q)
            matchesProject && matchesFilter && matchesQuery
        }.let { filtered ->
            if (filter == LibraryFilter.TOP_SCORE) {
                filtered.sortedByDescending { it.highlightScore }
            } else {
                filtered
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

    private val _isRegeneratingCaption = MutableStateFlow(false)
    val isRegeneratingCaption: StateFlow<Boolean> = _isRegeneratingCaption.asStateFlow()

    private val _editorMessage = MutableStateFlow<String?>(null)
    val editorMessage: StateFlow<String?> = _editorMessage.asStateFlow()

    fun observeClip(clipId: Long) = repository.observeClip(clipId)

    // Studio Actions
    fun setSourceType(type: VideoSourceType) {
        _studioState.update {
            val keepMeta = it.youtubeMetadata?.sourceType == type
            it.copy(
                sourceType = type,
                youtubeMetadata = if (keepMeta) it.youtubeMetadata else null,
                validationError = null,
                youtubeError = null
            )
        }
    }

    fun onLocalVideoPicked(uri: Uri) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            _studioState.update { it.copy(isInspectingLocalVideo = true, validationError = null) }
            try {
                val info = VideoMetadataHelper.inspectVideo(context, uri)
                if (info.durationSeconds <= 1) {
                    _studioState.update {
                        it.copy(
                            localVideo = null,
                            isInspectingLocalVideo = false,
                            validationError = "Could not read this video's duration. Try picking it from Files/Gallery or re-exporting it as MP4."
                        )
                    }
                } else {
                    _studioState.update {
                        it.copy(
                            localVideo = info,
                            sourceType = VideoSourceType.LOCAL,
                            isInspectingLocalVideo = false
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error inspecting picked video", e)
                _studioState.update {
                    it.copy(
                        isInspectingLocalVideo = false,
                        validationError = "Could not read video metadata. Try another file."
                    )
                }
            }
        }
    }

    fun clearLocalVideo() {
        _studioState.update { it.copy(localVideo = null) }
    }

    fun onYouTubeUrlChanged(url: String) {
        val detected = SocialLinkUtils.detectLinkPlatform(url)
        val activePlatform = detected ?: _studioState.value.sourceType.takeIf { it.isLinkSource } ?: VideoSourceType.YOUTUBE
        val extractedId = SocialLinkUtils.extractVideoId(activePlatform, url)
        _studioState.update {
            val shouldKeepMeta = it.youtubeMetadata != null &&
                it.youtubeMetadata.sourceType == activePlatform &&
                it.youtubeMetadata.canonicalUrl == url.trim()
            it.copy(
                sourceType = if (detected != null) detected else it.sourceType,
                youtubeUrlInput = url,
                youtubeError = null,
                validationError = null,
                youtubeMetadata = if (shouldKeepMeta || (extractedId != null && it.youtubeMetadata?.videoId == extractedId && it.youtubeMetadata.sourceType == activePlatform)) {
                    it.youtubeMetadata
                } else {
                    null
                }
            )
        }
    }

    fun onYouTubeManualTitleChanged(title: String) {
        _studioState.update { it.copy(youtubeManualTitle = title, validationError = null) }
    }

    fun onYouTubeDurationChanged(minutes: Int) {
        _studioState.update { it.copy(youtubeEstimatedMinutes = minutes.coerceIn(1, 240)) }
    }

    fun fetchYouTubeInfo() {
        val state = _studioState.value
        val url = state.youtubeUrlInput.trim()
        val platform = SocialLinkUtils.detectLinkPlatform(url)
            ?: state.sourceType.takeIf { it.isLinkSource }
            ?: VideoSourceType.YOUTUBE

        if (!SocialLinkUtils.isValidUrlFor(platform, url)) {
            val msg = when (platform) {
                VideoSourceType.YOUTUBE -> "Enter a valid YouTube link (watch, youtu.be, shorts, or live)."
                VideoSourceType.TIKTOK -> "Enter a valid TikTok video link (tiktok.com or vm.tiktok.com)."
                VideoSourceType.FACEBOOK -> "Enter a valid Facebook video or Reel link (facebook.com or fb.watch)."
                VideoSourceType.LOCAL -> "Paste a valid video link first."
            }
            _studioState.update { it.copy(youtubeError = msg) }
            return
        }

        viewModelScope.launch {
            _studioState.update { it.copy(sourceType = platform, isFetchingYouTube = true, youtubeError = null) }
            val result = SocialLinkUtils.fetchMetadata(platform, url)
            result.onSuccess { meta ->
                _studioState.update {
                    it.copy(
                        isFetchingYouTube = false,
                        youtubeMetadata = meta,
                        youtubeManualTitle = meta.title,
                        youtubeError = null
                    )
                }
            }.onFailure { err ->
                Log.w(TAG, "Could not fetch ${platform.displayName} oEmbed", err)
                _studioState.update {
                    it.copy(
                        isFetchingYouTube = false,
                        youtubeError = if (platform == VideoSourceType.FACEBOOK) {
                            err.message ?: "Enter the Facebook video title and length below to continue."
                        } else {
                            "Could not fetch title automatically. You can type a title below and continue."
                        }
                    )
                }
            }
        }
    }

    fun onContextNotesChanged(notes: String) {
        _studioState.update { it.copy(contextNotes = notes) }
    }

    fun onClipCountChanged(count: Int) {
        _studioState.update { it.copy(clipCount = count.coerceIn(1, 10)) }
    }

    fun onTargetDurationChanged(seconds: Int) {
        _studioState.update { it.copy(targetDurationSeconds = seconds.coerceIn(15, 180)) }
    }

    fun onCaptionStyleChanged(style: CaptionStyle) {
        _studioState.update { it.copy(captionStyle = style) }
    }

    fun onAspectRatioChanged(ratio: ClipAspectRatio) {
        _studioState.update { it.copy(aspectRatio = ratio) }
    }

    fun onFitModeChanged(mode: ScreenFitMode) {
        _studioState.update { it.copy(fitMode = mode) }
    }

    fun onExportQualityChanged(quality: ExportQuality) {
        _studioState.update { it.copy(exportQuality = quality) }
    }

    fun startHighlightGeneration(
        skipKeyframes: Boolean = false,
        onNavigateToProcessing: () -> Unit
    ) {
        val state = _studioState.value
        val hasValidLocal = state.sourceType == VideoSourceType.LOCAL && state.localVideo != null
        val linkPlatform = if (state.sourceType.isLinkSource) state.sourceType else null
        val hasValidLink = linkPlatform != null && SocialLinkUtils.isValidUrlFor(linkPlatform, state.youtubeUrlInput)

        if (!hasValidLocal && !hasValidLink) {
            _studioState.update {
                it.copy(
                    validationError = if (state.sourceType == VideoSourceType.LOCAL) {
                        "Upload a video from your device first."
                    } else {
                        "Paste a valid ${state.sourceType.displayName} link first."
                    }
                )
            }
            return
        }

        _studioState.update { it.copy(validationError = null) }
        onNavigateToProcessing()

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val context = getApplication<Application>()
            var keyframes: List<SampledKeyframe> = emptyList()
            var samplingMs = 0L
            var videoDurationLog = 0
            try {
                val sourceType = state.sourceType
                val resolvedTitle: String
                val authorName: String?
                val sourceUriOrUrl: String
                val durationSeconds: Int
                val baseThumbnailPath: String?
                val resolvedVideoId: String?

                if (sourceType == VideoSourceType.LOCAL && state.localVideo != null) {
                    val lv = state.localVideo
                    if (lv.durationSeconds <= 1) {
                        throw IllegalStateException("Could not read this video's full length. Please re-select it from Files or Gallery.")
                    }
                    resolvedTitle = lv.displayName
                    authorName = null
                    sourceUriOrUrl = lv.uri
                    durationSeconds = lv.durationSeconds
                    videoDurationLog = durationSeconds
                    baseThumbnailPath = lv.thumbnailPath
                    resolvedVideoId = null

                    if (!skipKeyframes) {
                        _processingState.value = ProcessingState.Running(
                            stepIndex = 0,
                            statusLabel = "Scanning video frames",
                            detailLabel = "Sampling lightweight key moments for visual AI analysis…",
                            sourceTitle = resolvedTitle,
                            requestedClipCount = state.clipCount
                        )
                        val tSample = System.currentTimeMillis()
                        val frameCount = if (durationSeconds >= 180) 5 else 4
                        keyframes = VideoMetadataHelper.sampleKeyframes(
                            context = context,
                            uri = Uri.parse(lv.uri),
                            durationSeconds = durationSeconds,
                            maxFrames = frameCount
                        )
                        samplingMs = System.currentTimeMillis() - tSample
                    }
                } else {
                    val rawUrl = state.youtubeUrlInput.trim()
                    val extractedId = SocialLinkUtils.extractVideoId(sourceType, rawUrl)
                    var fetchedMeta = state.youtubeMetadata?.takeIf { it.sourceType == sourceType }
                    if (fetchedMeta == null && sourceType != VideoSourceType.FACEBOOK) {
                        _processingState.value = ProcessingState.Running(
                            stepIndex = 0,
                            statusLabel = "Fetching ${sourceType.displayName} details",
                            detailLabel = "Reading title and creator info from ${sourceType.displayName}…",
                            sourceTitle = state.youtubeManualTitle.ifBlank { "${sourceType.displayName} Video" },
                            requestedClipCount = state.clipCount
                        )
                        fetchedMeta = SocialLinkUtils.fetchMetadata(sourceType, rawUrl).getOrNull()
                    }
                    resolvedVideoId = fetchedMeta?.videoId?.takeIf { it.isNotBlank() } ?: extractedId
                    sourceUriOrUrl = fetchedMeta?.canonicalUrl
                        ?: SocialLinkUtils.canonicalUrl(sourceType, rawUrl, resolvedVideoId)
                    resolvedTitle = state.youtubeManualTitle.ifBlank {
                        fetchedMeta?.title ?: "${sourceType.displayName} Video"
                    }
                    authorName = fetchedMeta?.authorName
                    durationSeconds = (state.youtubeEstimatedMinutes * 60).coerceAtLeast(60)
                    baseThumbnailPath = fetchedMeta?.thumbnailUrl
                        ?: if (sourceType == VideoSourceType.YOUTUBE && resolvedVideoId != null) {
                            YouTubeUtils.thumbnailUrl(resolvedVideoId)
                        } else {
                            null
                        }
                }

                _processingState.value = ProcessingState.Running(
                    stepIndex = 1,
                    statusLabel = "Detecting top highlights",
                    detailLabel = "Gemini is finding ${state.clipCount} standout ~${state.targetDurationSeconds}s moments…",
                    sourceTitle = resolvedTitle,
                    requestedClipCount = state.clipCount
                )

                val drafts = aiService.detectHighlights(
                    sourceType = sourceType.name,
                    videoTitle = resolvedTitle,
                    authorName = authorName,
                    durationSeconds = durationSeconds,
                    requestedClipCount = state.clipCount,
                    targetClipLengthSeconds = state.targetDurationSeconds,
                    captionStyle = state.captionStyle,
                    contextNotes = state.contextNotes,
                    keyframes = keyframes,
                    preferFastModel = skipKeyframes,
                    onStatus = { statusText ->
                        _processingState.value = ProcessingState.Running(
                            stepIndex = 1,
                            statusLabel = "Detecting top highlights",
                            detailLabel = statusText,
                            sourceTitle = resolvedTitle,
                            requestedClipCount = state.clipCount
                        )
                    }
                )

                _processingState.value = ProcessingState.Running(
                    stepIndex = 2,
                    statusLabel = "Tailoring custom captions",
                    detailLabel = "Polishing ${state.captionStyle.displayName} hooks and clip thumbnails…",
                    sourceTitle = resolvedTitle,
                    requestedClipCount = drafts.size
                )

                val clipThumbnails = if (sourceType == VideoSourceType.LOCAL && state.localVideo != null) {
                    val uri = Uri.parse(state.localVideo.uri)
                    val prefix = "clip_${System.currentTimeMillis()}"
                    drafts.mapIndexed { idx, draft ->
                        VideoMetadataHelper.extractFrameThumbnail(
                            context = context,
                            uri = uri,
                            timestampSeconds = draft.startSeconds,
                            filePrefix = "${prefix}_$idx"
                        ) ?: baseThumbnailPath
                    }
                } else {
                    drafts.map { baseThumbnailPath }
                }

                _processingState.value = ProcessingState.Running(
                    stepIndex = 3,
                    statusLabel = "Saving to Clip Library",
                    detailLabel = "Preparing your clips for trimming and caption editing…",
                    sourceTitle = resolvedTitle,
                    requestedClipCount = drafts.size
                )

                val project = VideoProjectEntity(
                    sourceType = sourceType.name,
                    sourceUriOrUrl = sourceUriOrUrl,
                    youtubeVideoId = resolvedVideoId,
                    title = resolvedTitle,
                    authorName = authorName,
                    durationSeconds = durationSeconds,
                    thumbnailPath = baseThumbnailPath,
                    contextNotes = state.contextNotes.trim(),
                    requestedClipCount = state.clipCount,
                    targetDurationSeconds = state.targetDurationSeconds,
                    captionStyle = state.captionStyle.name
                )

                val savedProjectId = repository.saveProjectWithClips(project) { projectId ->
                    drafts.mapIndexed { idx, draft ->
                        GeneratedClipEntity(
                            projectId = projectId,
                            sourceType = sourceType.name,
                            sourceUriOrUrl = sourceUriOrUrl,
                            youtubeVideoId = resolvedVideoId,
                            projectTitle = resolvedTitle,
                            projectDurationSeconds = durationSeconds,
                            title = draft.title,
                            startSeconds = draft.startSeconds,
                            endSeconds = draft.endSeconds,
                            highlightScore = draft.highlightScore,
                            highlightReason = draft.highlightReason,
                            captionHook = draft.captionHook,
                            captionText = draft.captionText,
                            captionStyle = state.captionStyle.name,
                            aspectRatio = state.aspectRatio.name,
                            fitMode = state.fitMode.name,
                            exportQuality = state.exportQuality.name,
                            thumbnailPath = clipThumbnails.getOrNull(idx)
                        )
                    }
                }

                _processingState.value = ProcessingState.Completed(
                    projectId = savedProjectId,
                    generatedCount = drafts.size,
                    projectTitle = resolvedTitle
                )
                ClipNotificationHelper.showClipsReady(
                    context = context,
                    projectId = savedProjectId,
                    projectTitle = resolvedTitle,
                    clipCount = drafts.size
                )
            } catch (e: TimeoutCancellationException) {
                val diag = buildDiagnosticsReport(
                    context = context,
                    sourceType = state.sourceType.name,
                    durationSeconds = if (videoDurationLog > 0) videoDurationLog else state.youtubeEstimatedMinutes * 60,
                    clipCount = state.clipCount,
                    targetLength = state.targetDurationSeconds,
                    frameCount = keyframes.size,
                    samplingMs = samplingMs,
                    skipKeyframes = skipKeyframes,
                    errorSummary = "TimeoutCancellationException"
                )
                Log.e(TAG, "AI highlight detection timed out\n$diag", e)
                val isOnline = hasActiveNetwork(context)
                val appCheckErr = lastAppCheckError
                val hadFrames = state.sourceType == VideoSourceType.LOCAL && !skipKeyframes && keyframes.isNotEmpty()
                val msg = when {
                    !isOnline ->
                        "No active internet connection detected. Turn on Wi-Fi or mobile data and try again."
                    !appCheckErr.isNullOrBlank() ->
                        "Your phone is online, but App Check security verification failed/stalled: $appCheckErr. Tap Try Again (or clear app data if you upgraded from a debug build)."
                    hadFrames ->
                        "Your phone is online, but the AI request timed out after 60s (uploaded ~${aiService.lastPayloadKb} KB of video frames). Tap \"Try Without Frames (Fast)\" below to generate immediately using video details."
                    else ->
                        "Your phone is online, but the AI server took longer than 60s to reply (stage: ${aiService.lastFailureStage.ifBlank { "unknown" }}). Please wait a moment and tap Try Again."
                }
                _processingState.value = ProcessingState.Error(
                    message = msg,
                    showFastRetryOption = hadFrames,
                    diagnosticDetails = diag
                )
                ClipNotificationHelper.showError(context, "ClipForge stopped", msg)
            } catch (e: CancellationException) {
                _processingState.value = ProcessingState.Idle
                throw e
            } catch (e: Exception) {
                val diag = buildDiagnosticsReport(
                    context = context,
                    sourceType = state.sourceType.name,
                    durationSeconds = if (videoDurationLog > 0) videoDurationLog else state.youtubeEstimatedMinutes * 60,
                    clipCount = state.clipCount,
                    targetLength = state.targetDurationSeconds,
                    frameCount = keyframes.size,
                    samplingMs = samplingMs,
                    skipKeyframes = skipKeyframes,
                    errorSummary = "${e.javaClass.simpleName}: ${e.localizedMessage.orEmpty().take(160)}"
                )
                Log.e(TAG, "Failed to generate highlights\n$diag", e)
                val rawMessage = e.localizedMessage.orEmpty()
                val friendlyMessage = when {
                    rawMessage.contains("Default FirebaseApp is not initialized", ignoreCase = true) ->
                        "Firebase isn't configured in this APK build (missing google-services.json). Rebuild the APK with app/google-services.json included."
                    rawMessage.contains("App Check", ignoreCase = true) || rawMessage.contains("token is invalid", ignoreCase = true) ->
                        "Firebase App Check rejected the token even after refreshing. Check your internet connection, clear app data if you upgraded from a debug APK, and make sure this release APK was built from GitHub Actions with firebase_applet_config.xml."
                    else ->
                        rawMessage.takeIf { it.isNotBlank() }
                            ?: "Could not generate highlights right now. Please try again."
                }
                _processingState.value = ProcessingState.Error(
                    message = friendlyMessage,
                    showFastRetryOption = state.sourceType == VideoSourceType.LOCAL && !skipKeyframes,
                    diagnosticDetails = diag
                )
                ClipNotificationHelper.showError(context, "Could not finish clipping", friendlyMessage)
            } finally {
                keyframes.forEach { kf ->
                    if (!kf.bitmap.isRecycled) kf.bitmap.recycle()
                }
            }
        }
    }

    /**
     * Slices every uncovered part of a project's full video into sequential 1-minute clips
     * apart from the clips that were already generated, adds AI hooks/captions, and saves them
     * into the same project.
     */
    fun generateRemainingVideoClips(
        projectId: Long,
        chunkSeconds: Int = 60,
        onNavigateToProcessing: () -> Unit
    ) {
        val context = getApplication<Application>()
        onNavigateToProcessing()

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            try {
                val project = repository.getProject(projectId)
                    ?: throw IllegalStateException("Project not found.")
                val existingClips = repository.getClipsForProject(projectId)
                val totalDuration = project.durationSeconds.coerceAtLeast(15)
                val uncoveredSegments = computeUncoveredSegments(
                    totalDurationSeconds = totalDuration,
                    existingRanges = existingClips.map { it.startSeconds to it.endSeconds },
                    chunkSeconds = chunkSeconds
                ).take(60) // Cap at 60 extra 1-minute parts per run to keep memory/time fast.

                if (uncoveredSegments.isEmpty()) {
                    _processingState.value = ProcessingState.Completed(
                        projectId = projectId,
                        generatedCount = 0,
                        projectTitle = project.title
                    )
                    return@launch
                }

                val style = CaptionStyle.entries.firstOrNull { it.name == project.captionStyle }
                    ?: CaptionStyle.PUNCHY_VIRAL
                val sampleClip = existingClips.firstOrNull()
                val aspectRatio = sampleClip?.aspectRatio ?: _studioState.value.aspectRatio.name
                val fitMode = sampleClip?.fitMode ?: _studioState.value.fitMode.name
                val exportQuality = sampleClip?.exportQuality ?: _studioState.value.exportQuality.name

                _processingState.value = ProcessingState.Running(
                    stepIndex = 1,
                    statusLabel = "Clipping remaining video",
                    detailLabel = "Creating ${uncoveredSegments.size} new 1-minute clips covering all remaining parts…",
                    sourceTitle = project.title,
                    requestedClipCount = uncoveredSegments.size
                )

                val drafts = aiService.labelRemainingSegments(
                    videoTitle = project.title,
                    sourceType = project.sourceType,
                    captionStyle = style,
                    segments = uncoveredSegments,
                    partOffset = existingClips.size
                )

                _processingState.value = ProcessingState.Running(
                    stepIndex = 2,
                    statusLabel = "Extracting clip thumbnails",
                    detailLabel = "Preparing previews for ${drafts.size} full-video parts…",
                    sourceTitle = project.title,
                    requestedClipCount = drafts.size
                )

                val isLocal = project.sourceType == VideoSourceType.LOCAL.name
                val prefix = "part_${projectId}_${System.currentTimeMillis()}"
                val thumbnails = if (isLocal) {
                    val uri = Uri.parse(project.sourceUriOrUrl)
                    drafts.mapIndexed { idx, draft ->
                        VideoMetadataHelper.extractFrameThumbnail(
                            context = context,
                            uri = uri,
                            timestampSeconds = draft.startSeconds,
                            filePrefix = "${prefix}_$idx"
                        ) ?: project.thumbnailPath
                    }
                } else {
                    drafts.map { project.thumbnailPath }
                }

                _processingState.value = ProcessingState.Running(
                    stepIndex = 3,
                    statusLabel = "Saving remaining parts",
                    detailLabel = "Adding ${drafts.size} clips to ${project.title}…",
                    sourceTitle = project.title,
                    requestedClipCount = drafts.size
                )

                val newEntities = drafts.mapIndexed { idx, draft ->
                    GeneratedClipEntity(
                        projectId = projectId,
                        sourceType = project.sourceType,
                        sourceUriOrUrl = project.sourceUriOrUrl,
                        youtubeVideoId = project.youtubeVideoId,
                        projectTitle = project.title,
                        projectDurationSeconds = totalDuration,
                        title = draft.title,
                        startSeconds = draft.startSeconds,
                        endSeconds = draft.endSeconds,
                        highlightScore = draft.highlightScore,
                        highlightReason = draft.highlightReason,
                        captionHook = draft.captionHook,
                        captionText = draft.captionText,
                        captionStyle = style.name,
                        aspectRatio = aspectRatio,
                        fitMode = fitMode,
                        exportQuality = exportQuality,
                        thumbnailPath = thumbnails.getOrNull(idx)
                    )
                }

                repository.insertClips(newEntities)

                _processingState.value = ProcessingState.Completed(
                    projectId = projectId,
                    generatedCount = newEntities.size,
                    projectTitle = project.title
                )
                ClipNotificationHelper.showClipsReady(
                    context = context,
                    projectId = projectId,
                    projectTitle = project.title,
                    clipCount = newEntities.size
                )
            } catch (e: CancellationException) {
                _processingState.value = ProcessingState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to clip remaining parts", e)
                val msg = e.localizedMessage ?: "Could not generate remaining video clips."
                _processingState.value = ProcessingState.Error(msg)
                ClipNotificationHelper.showError(context, "Could not clip remaining parts", msg)
            }
        }
    }

    private fun computeUncoveredSegments(
        totalDurationSeconds: Int,
        existingRanges: List<Pair<Int, Int>>,
        chunkSeconds: Int
    ): List<Pair<Int, Int>> {
        val safeChunk = chunkSeconds.coerceAtLeast(15)
        val merged = mutableListOf<Pair<Int, Int>>()
        existingRanges
            .map { (s, e) -> s.coerceIn(0, totalDurationSeconds) to e.coerceIn(0, totalDurationSeconds) }
            .filter { (s, e) -> e > s }
            .sortedBy { it.first }
            .forEach { (s, e) ->
                if (merged.isEmpty() || s > merged.last().second) {
                    merged.add(s to e)
                } else {
                    val last = merged.removeAt(merged.lastIndex)
                    merged.add(last.first to maxOf(last.second, e))
                }
            }

        val gaps = mutableListOf<Pair<Int, Int>>()
        var cursor = 0
        for ((coveredStart, coveredEnd) in merged) {
            if (coveredStart - cursor >= 10) {
                gaps.add(cursor to coveredStart)
            }
            cursor = maxOf(cursor, coveredEnd)
        }
        if (totalDurationSeconds - cursor >= 10) {
            gaps.add(cursor to totalDurationSeconds)
        }

        val segments = mutableListOf<Pair<Int, Int>>()
        for ((gapStart, gapEnd) in gaps) {
            var pos = gapStart
            while (pos < gapEnd) {
                val end = (pos + safeChunk).coerceAtMost(gapEnd)
                if (end - pos >= 10) {
                    segments.add(pos to end)
                }
                pos = end
            }
        }
        return segments
    }

    fun cancelGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _processingState.value = ProcessingState.Idle
    }

    fun resetProcessingState() {
        _processingState.value = ProcessingState.Idle
    }

    // Library Actions
    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun onLibraryFilterChanged(filter: LibraryFilter) {
        _libraryFilter.value = filter
    }

    fun filterByProject(projectId: Long?) {
        _selectedProjectFilterId.value = projectId
    }

    fun toggleFavorite(clip: GeneratedClipEntity) {
        viewModelScope.launch {
            repository.setFavorite(clip.id, !clip.isFavorite)
        }
    }

    fun deleteClip(clipId: Long) {
        viewModelScope.launch {
            repository.deleteClip(clipId)
        }
    }

    fun deleteProject(projectId: Long) {
        viewModelScope.launch {
            if (_selectedProjectFilterId.value == projectId) {
                _selectedProjectFilterId.value = null
            }
            repository.deleteProject(projectId)
        }
    }

    // Editor Actions
    fun saveClipEdits(
        original: GeneratedClipEntity,
        title: String,
        startSeconds: Int,
        endSeconds: Int,
        captionHook: String,
        captionText: String,
        captionStyle: CaptionStyle,
        aspectRatio: ClipAspectRatio,
        fitMode: ScreenFitMode,
        exportQuality: ExportQuality
    ) {
        viewModelScope.launch {
            val safeStart = startSeconds.coerceIn(0, (original.projectDurationSeconds - 1).coerceAtLeast(0))
            val safeEnd = endSeconds.coerceIn(safeStart + 1, original.projectDurationSeconds.coerceAtLeast(safeStart + 1))
            val updated = original.copy(
                title = title.trim().ifBlank { original.title },
                startSeconds = safeStart,
                endSeconds = safeEnd,
                captionHook = captionHook.trim(),
                captionText = captionText.trim(),
                captionStyle = captionStyle.name,
                aspectRatio = aspectRatio.name,
                fitMode = fitMode.name,
                exportQuality = exportQuality.name
            )
            repository.updateClip(updated)
            _editorMessage.value = "Changes saved"
        }
    }

    fun regenerateCaption(
        clip: GeneratedClipEntity,
        startSeconds: Int,
        endSeconds: Int,
        currentCaption: String,
        style: CaptionStyle,
        onResult: (hook: String, caption: String) -> Unit
    ) {
        if (_isRegeneratingCaption.value) return
        viewModelScope.launch {
            _isRegeneratingCaption.value = true
            try {
                val draft = aiService.regenerateCaption(
                    clipTitle = clip.title,
                    highlightReason = clip.highlightReason,
                    startSeconds = startSeconds,
                    endSeconds = endSeconds,
                    existingCaption = currentCaption,
                    style = style
                )
                onResult(draft.captionHook, draft.captionText)
                _editorMessage.value = "Fresh AI caption ready"
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Caption regeneration timed out", e)
                _editorMessage.value = "AI request timed out. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Caption regeneration failed", e)
                _editorMessage.value = e.localizedMessage ?: "Failed to regenerate caption."
            } finally {
                _isRegeneratingCaption.value = false
            }
        }
    }

    fun exportLocalClip(
        clip: GeneratedClipEntity,
        startSeconds: Int,
        endSeconds: Int,
        aspectRatio: ClipAspectRatio,
        fitMode: ScreenFitMode,
        quality: ExportQuality
    ) {
        if (clip.sourceType != VideoSourceType.LOCAL.name) {
            _exportState.value = ExportState.Error("Attach your video file to export a real MP4 clip, or save the highlight plan.")
            return
        }
        val context = getApplication<Application>()
        val (w, h) = aspectRatio.resolutionFor(quality)
        activeExportJob?.cancel()
        activeExportJob = viewModelScope.launch {
            _exportState.value = ExportState.Exporting(
                progress = 0f,
                qualityLabel = "${quality.label} • ${aspectRatio.shortLabel} (${w}×${h})"
            )
            try {
                val result = ClipExporter.exportTrimmedClip(
                    context = context,
                    sourceUri = Uri.parse(clip.sourceUriOrUrl),
                    clipTitle = clip.title,
                    startSeconds = startSeconds,
                    endSeconds = endSeconds,
                    aspectRatio = aspectRatio,
                    fitMode = fitMode,
                    quality = quality,
                    onProgress = { progress ->
                        _exportState.value = ExportState.Exporting(
                            progress = progress,
                            qualityLabel = "${quality.label} • ${aspectRatio.shortLabel} (${w}×${h})"
                        )
                    }
                )
                repository.markExported(clip.id, result.outputUri)
                _exportState.value = ExportState.Done(
                    displayPath = result.displayPath,
                    outputUri = result.outputUri,
                    appliedQualityLabel = result.appliedQualityLabel,
                    note = result.note,
                    isVideo = true
                )
                _editorMessage.value = "Saved ${result.appliedQualityLabel} to ${result.displayPath}"
                ClipNotificationHelper.showExportDone(
                    context = context,
                    clipTitle = clip.title,
                    displayPath = result.displayPath,
                    outputUri = result.outputUri,
                    isVideo = true
                )
            } catch (e: CancellationException) {
                _exportState.value = ExportState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Clip export failed", e)
                val msg = e.localizedMessage ?: "Could not export this video clip."
                _exportState.value = ExportState.Error(msg)
                ClipNotificationHelper.showError(context, "MP4 export failed", msg)
            }
        }
    }

    fun attachLocalVideoToClip(clipId: Long, uri: Uri) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            try {
                val info = VideoMetadataHelper.inspectVideo(context, uri)
                if (info.durationSeconds <= 1) {
                    _editorMessage.value = "Could not read this video's duration. Try picking an MP4 from Files."
                    return@launch
                }
                repository.attachLocalVideoToClip(
                    clipId = clipId,
                    sourceUri = info.uri,
                    durationSeconds = info.durationSeconds,
                    thumbnailPath = info.thumbnailPath
                )
                _exportState.value = ExportState.Idle
                _editorMessage.value = "Video attached — ready to preview & export MP4"
            } catch (e: Exception) {
                Log.e(TAG, "Failed to attach local video to clip", e)
                _editorMessage.value = "Could not attach video file. Please try another file."
            }
        }
    }

    fun exportYouTubePlan(
        clip: GeneratedClipEntity,
        startSeconds: Int,
        endSeconds: Int,
        captionHook: String,
        captionText: String
    ) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            try {
                val platform = VideoSourceType.fromStored(clip.sourceType)
                val url = SocialLinkUtils.openExternalUrl(
                    sourceType = platform,
                    sourceUriOrUrl = clip.sourceUriOrUrl,
                    videoId = clip.youtubeVideoId,
                    startSeconds = startSeconds
                )
                val result = ClipExporter.exportYouTubeClipPlan(
                    context = context,
                    clipTitle = clip.title,
                    youtubeUrl = url,
                    startSeconds = startSeconds,
                    endSeconds = endSeconds,
                    captionHook = captionHook,
                    captionText = captionText,
                    highlightReason = clip.highlightReason,
                    sourceLabel = platform.displayName
                )
                _exportState.value = ExportState.Done(
                    displayPath = result.displayPath,
                    outputUri = result.outputUri,
                    appliedQualityLabel = "Highlight Plan (.txt)",
                    note = "Saved to Downloads/ClipForge. To export a real 4K MP4 clip, tap 'Attach Video File'.",
                    isVideo = false
                )
                _editorMessage.value = "Saved highlight plan to ${result.displayPath}"
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export highlight plan", e)
                _exportState.value = ExportState.Error(
                    e.localizedMessage ?: "Could not save highlight plan."
                )
            }
        }
    }

    fun resetExportState() {
        _exportState.value = ExportState.Idle
    }

    fun clearEditorMessage() {
        _editorMessage.value = null
    }

    // Presets
    fun updateDefaultClipCount(count: Int) {
        val safe = count.coerceIn(1, 10)
        prefs.edit().putInt(KEY_DEFAULT_COUNT, safe).apply()
        _presets.update { it.copy(defaultClipCount = safe) }
        _studioState.update { it.copy(clipCount = safe) }
    }

    fun updateDefaultDuration(seconds: Int) {
        val safe = seconds.coerceIn(15, 180)
        prefs.edit().putInt(KEY_DEFAULT_LENGTH, safe).apply()
        _presets.update { it.copy(defaultDurationSeconds = safe) }
        _studioState.update { it.copy(targetDurationSeconds = safe) }
    }

    fun updateDefaultCaptionStyle(style: CaptionStyle) {
        prefs.edit().putString(KEY_DEFAULT_CAPTION_STYLE, style.name).apply()
        _presets.update { it.copy(defaultCaptionStyle = style) }
        _studioState.update { it.copy(captionStyle = style) }
    }

    fun updateDefaultAspectRatio(ratio: ClipAspectRatio) {
        prefs.edit().putString(KEY_DEFAULT_ASPECT_RATIO, ratio.name).apply()
        _presets.update { it.copy(defaultAspectRatio = ratio) }
        _studioState.update { it.copy(aspectRatio = ratio) }
    }

    fun updateDefaultFitMode(mode: ScreenFitMode) {
        prefs.edit().putString(KEY_DEFAULT_FIT_MODE, mode.name).apply()
        _presets.update { it.copy(defaultFitMode = mode) }
        _studioState.update { it.copy(fitMode = mode) }
    }

    fun updateDefaultExportQuality(quality: ExportQuality) {
        prefs.edit().putString(KEY_DEFAULT_EXPORT_QUALITY, quality.name).apply()
        _presets.update { it.copy(defaultExportQuality = quality) }
        _studioState.update { it.copy(exportQuality = quality) }
    }

    private fun loadPresets(): CreatorPresetsState {
        val count = prefs.getInt(KEY_DEFAULT_COUNT, 3).coerceIn(1, 10)
        val length = prefs.getInt(KEY_DEFAULT_LENGTH, 60).coerceIn(15, 180)
        val styleName = prefs.getString(KEY_DEFAULT_CAPTION_STYLE, CaptionStyle.PUNCHY_VIRAL.name)
        val ratioName = prefs.getString(KEY_DEFAULT_ASPECT_RATIO, ClipAspectRatio.VERTICAL_9_16.name)
        val fitName = prefs.getString(KEY_DEFAULT_FIT_MODE, ScreenFitMode.FILL_CROP.name)
        val qualityName = prefs.getString(KEY_DEFAULT_EXPORT_QUALITY, ExportQuality.QUALITY_4K.name)
        val style = CaptionStyle.entries.firstOrNull { it.name == styleName } ?: CaptionStyle.PUNCHY_VIRAL
        val ratio = ClipAspectRatio.entries.firstOrNull { it.name == ratioName } ?: ClipAspectRatio.VERTICAL_9_16
        val fit = ScreenFitMode.entries.firstOrNull { it.name == fitName } ?: ScreenFitMode.FILL_CROP
        val quality = ExportQuality.entries.firstOrNull { it.name == qualityName } ?: ExportQuality.QUALITY_4K
        return CreatorPresetsState(
            defaultClipCount = count,
            defaultDurationSeconds = length,
            defaultCaptionStyle = style,
            defaultAspectRatio = ratio,
            defaultFitMode = fit,
            defaultExportQuality = quality
        )
    }

    private fun hasActiveNetwork(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            // Avoid falsely claiming offline if capability lookup fails on an older ROM.
            true
        }
    }

    private fun networkSummary(context: Context): String {
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "unknown"
            val network = cm.activeNetwork ?: return "NO_ACTIVE_NETWORK"
            val caps = cm.getNetworkCapabilities(network) ?: return "NO_CAPS"
            val transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "Other"
            }
            val inet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val valid = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            "$transport (internet=$inet, validated=$valid)"
        } catch (e: Exception) {
            "err: ${e.javaClass.simpleName}"
        }
    }

    private fun buildDiagnosticsReport(
        context: Context,
        sourceType: String,
        durationSeconds: Int,
        clipCount: Int,
        targetLength: Int,
        frameCount: Int,
        samplingMs: Long,
        skipKeyframes: Boolean,
        errorSummary: String
    ): String = buildString {
        appendLine("Build: v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE}, ${if (BuildConfig.DEBUG) "debug" else "release"})")
        appendLine("Net: ${networkSummary(context)}")
        appendLine("AppCheck: ${snapshotAppCheckStatus()}")
        appendLine("Video: $sourceType, ${durationSeconds}s, req=${clipCount}×${targetLength}s")
        appendLine("Frames: ${if (skipKeyframes) "skipped" else "$frameCount (${aiService.lastPayloadKb}KB, sample=${samplingMs}ms)"}")
        if (aiService.lastDiagnosticTrace.isNotBlank()) {
            appendLine(aiService.lastDiagnosticTrace)
        }
        append("Err: $errorSummary")
    }
}
