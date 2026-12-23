package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import com.example.data.media.SocialLinkUtils
import com.example.data.media.SocialVideoMetadata
import com.example.data.media.VideoMetadataHelper
import com.example.data.media.YouTubeUtils
import com.example.notifications.ClipNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
private const val KEY_DEFAULT_LENGTH = "default_clip_length"
private const val KEY_DEFAULT_CAPTION_STYLE = "default_caption_style"
private const val KEY_DEFAULT_ASPECT_RATIO = "default_aspect_ratio"
private const val KEY_DEFAULT_FIT_MODE = "default_fit_mode"
private const val KEY_DEFAULT_EXPORT_QUALITY = "default_export_quality"
private const val MIN_REMAINDER_SECONDS = 5
private const val MAX_SPLIT_PARTS = 240

enum class LibraryFilter(val label: String) {
    ALL("All"),
    LOCAL("Device"),
    YOUTUBE("YouTube"),
    TIKTOK("TikTok"),
    FACEBOOK("Facebook"),
    SAVED("Saved")
}

sealed interface ProcessingState {
    data object Idle : ProcessingState
    data class Running(
        val stepIndex: Int, // 0 = reading video, 1 = slicing parts, 2 = extracting thumbnails, 3 = saving
        val statusLabel: String,
        val detailLabel: String,
        val sourceTitle: String,
        val totalParts: Int
    ) : ProcessingState

    data class Completed(
        val projectId: Long,
        val generatedCount: Int,
        val projectTitle: String
    ) : ProcessingState

    data class Error(val message: String) : ProcessingState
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
    val youtubeEstimatedMinutes: Int = 30,
    val targetDurationSeconds: Int = 60,
    val captionStyle: CaptionStyle = CaptionStyle.PUNCHY_VIRAL,
    val aspectRatio: ClipAspectRatio = ClipAspectRatio.VERTICAL_9_16,
    val fitMode: ScreenFitMode = ScreenFitMode.DYNAMIC_SPLIT,
    val exportQuality: ExportQuality = ExportQuality.QUALITY_4K,
    val validationError: String? = null
) {
    val activeDurationSeconds: Int
        get() = if (sourceType == VideoSourceType.LOCAL) {
            localVideo?.durationSeconds ?: 0
        } else {
            (youtubeEstimatedMinutes * 60).coerceAtLeast(60)
        }

    val estimatedClipCount: Int
        get() = computeSplitSegments(activeDurationSeconds, targetDurationSeconds).size
}

data class CreatorPresetsState(
    val defaultDurationSeconds: Int = 60,
    val defaultCaptionStyle: CaptionStyle = CaptionStyle.PUNCHY_VIRAL,
    val defaultAspectRatio: ClipAspectRatio = ClipAspectRatio.VERTICAL_9_16,
    val defaultFitMode: ScreenFitMode = ScreenFitMode.DYNAMIC_SPLIT,
    val defaultExportQuality: ExportQuality = ExportQuality.QUALITY_4K
)

fun computeSplitSegments(
    totalDurationSeconds: Int,
    chunkSeconds: Int
): List<Pair<Int, Int>> {
    if (totalDurationSeconds <= 0) return emptyList()
    val safeChunk = chunkSeconds.coerceIn(15, 180)
    if (totalDurationSeconds <= safeChunk) {
        return listOf(0 to totalDurationSeconds)
    }

    val segments = mutableListOf<Pair<Int, Int>>()
    var start = 0
    while (start < totalDurationSeconds && segments.size < MAX_SPLIT_PARTS) {
        val remaining = totalDurationSeconds - start
        if (remaining < MIN_REMAINDER_SECONDS && segments.isNotEmpty()) {
            break
        }
        val end = (start + safeChunk).coerceAtMost(totalDurationSeconds)
        segments.add(start to end)
        start = end
    }
    return segments
}

class ClipForgeViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = ClipForgeRepository(
        ClipForgeDatabase.getInstance(application).clipForgeDao()
    )

    private var activeSplitJob: Job? = null
    private var activeExportJob: Job? = null

    private val initialPresets = loadPresets()
    private val _presets = MutableStateFlow(initialPresets)
    val presets: StateFlow<CreatorPresetsState> = _presets.asStateFlow()

    private val _studioState = MutableStateFlow(
        StudioUiState(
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
                LibraryFilter.SAVED -> clip.isFavorite
            }
            val matchesQuery = q.isEmpty() ||
                clip.title.lowercase().contains(q) ||
                clip.captionText.lowercase().contains(q) ||
                clip.captionHook.lowercase().contains(q) ||
                clip.projectTitle.lowercase().contains(q)
            matchesProject && matchesFilter && matchesQuery
        }.sortedWith(
            compareByDescending<GeneratedClipEntity> { it.projectId }
                .thenBy { it.startSeconds }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _exportState = MutableStateFlow<ExportState>(ExportState.Idle)
    val exportState: StateFlow<ExportState> = _exportState.asStateFlow()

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

    fun onTargetDurationChanged(seconds: Int) {
        _studioState.update { it.copy(targetDurationSeconds = seconds.coerceIn(15, 180)) }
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

    /**
     * Splits the full video duration into sequential equal-length clips offline (zero AI / zero API).
     * Example: 30-minute video with 1-minute clip length -> 30 clips (0:00-1:00 ... 29:00-30:00).
     */
    fun startVideoSplit(onNavigateToProcessing: () -> Unit) {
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

        activeSplitJob?.cancel()
        activeSplitJob = viewModelScope.launch {
            val context = getApplication<Application>()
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
                    baseThumbnailPath = lv.thumbnailPath
                    resolvedVideoId = null
                } else {
                    val rawUrl = state.youtubeUrlInput.trim()
                    val extractedId = SocialLinkUtils.extractVideoId(sourceType, rawUrl)
                    var fetchedMeta = state.youtubeMetadata?.takeIf { it.sourceType == sourceType }
                    if (fetchedMeta == null && sourceType != VideoSourceType.FACEBOOK) {
                        _processingState.value = ProcessingState.Running(
                            stepIndex = 0,
                            statusLabel = "Reading ${sourceType.displayName} details",
                            detailLabel = "Fetching video title and thumbnail…",
                            sourceTitle = state.youtubeManualTitle.ifBlank { "${sourceType.displayName} Video" },
                            totalParts = 0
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

                val chunkSeconds = state.targetDurationSeconds.coerceIn(15, 180)
                val segments = computeSplitSegments(durationSeconds, chunkSeconds)
                if (segments.isEmpty()) {
                    throw IllegalStateException("Video duration is too short to split.")
                }

                _processingState.value = ProcessingState.Running(
                    stepIndex = 1,
                    statusLabel = "Slicing into ${segments.size} parts",
                    detailLabel = "Creating sequential ${formatShortDuration(chunkSeconds)} clips covering the full video…",
                    sourceTitle = resolvedTitle,
                    totalParts = segments.size
                )

                val clipThumbnails: List<String?> = if (sourceType == VideoSourceType.LOCAL && state.localVideo != null) {
                    val uri = Uri.parse(state.localVideo.uri)
                    val prefix = "part_${System.currentTimeMillis()}"
                    _processingState.value = ProcessingState.Running(
                        stepIndex = 2,
                        statusLabel = "Creating clip thumbnails",
                        detailLabel = "0 of ${segments.size} previews ready…",
                        sourceTitle = resolvedTitle,
                        totalParts = segments.size
                    )
                    VideoMetadataHelper.extractBatchThumbnails(
                        context = context,
                        uri = uri,
                        timestampsSeconds = segments.map { it.first },
                        filePrefix = prefix,
                        onProgress = { done, total ->
                            _processingState.value = ProcessingState.Running(
                                stepIndex = 2,
                                statusLabel = "Creating clip thumbnails",
                                detailLabel = "$done of $total previews ready…",
                                sourceTitle = resolvedTitle,
                                totalParts = total
                            )
                        }
                    ).map { it ?: baseThumbnailPath }
                } else {
                    List(segments.size) { baseThumbnailPath }
                }

                _processingState.value = ProcessingState.Running(
                    stepIndex = 3,
                    statusLabel = "Saving to Clip Library",
                    detailLabel = "Saving all ${segments.size} parts to your library…",
                    sourceTitle = resolvedTitle,
                    totalParts = segments.size
                )

                val project = VideoProjectEntity(
                    sourceType = sourceType.name,
                    sourceUriOrUrl = sourceUriOrUrl,
                    youtubeVideoId = resolvedVideoId,
                    title = resolvedTitle,
                    authorName = authorName,
                    durationSeconds = durationSeconds,
                    thumbnailPath = baseThumbnailPath,
                    contextNotes = "",
                    requestedClipCount = segments.size,
                    targetDurationSeconds = chunkSeconds,
                    captionStyle = state.captionStyle.name
                )

                val totalParts = segments.size
                val savedProjectId = repository.saveProjectWithClips(project) { projectId ->
                    segments.mapIndexed { idx, (startSec, endSec) ->
                        val partNum = idx + 1
                        val rangeLabel = "${formatClock(startSec)} – ${formatClock(endSec)}"
                        GeneratedClipEntity(
                            projectId = projectId,
                            sourceType = sourceType.name,
                            sourceUriOrUrl = sourceUriOrUrl,
                            youtubeVideoId = resolvedVideoId,
                            projectTitle = resolvedTitle,
                            projectDurationSeconds = durationSeconds,
                            title = "Part $partNum of $totalParts — $resolvedTitle".take(80),
                            startSeconds = startSec,
                            endSeconds = endSec,
                            highlightScore = 0,
                            highlightReason = "Auto-split part $partNum ($rangeLabel)",
                            captionHook = "Part $partNum / $totalParts",
                            captionText = "Part $partNum of $totalParts ($rangeLabel) — $resolvedTitle #Part$partNum",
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
                    generatedCount = totalParts,
                    projectTitle = resolvedTitle
                )
                ClipNotificationHelper.showClipsReady(
                    context = context,
                    projectId = savedProjectId,
                    projectTitle = resolvedTitle,
                    clipCount = totalParts
                )
            } catch (e: CancellationException) {
                _processingState.value = ProcessingState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to split video", e)
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Could not split this video. Please try again."
                _processingState.value = ProcessingState.Error(msg)
                ClipNotificationHelper.showError(context, "Could not finish splitting", msg)
            }
        }
    }

    fun cancelProcessing() {
        activeSplitJob?.cancel()
        activeSplitJob = null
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

    fun exportLocalClip(
        clip: GeneratedClipEntity,
        startSeconds: Int,
        endSeconds: Int,
        aspectRatio: ClipAspectRatio,
        fitMode: ScreenFitMode,
        quality: ExportQuality
    ) {
        if (clip.sourceType != VideoSourceType.LOCAL.name) {
            _exportState.value = ExportState.Error("Attach your video file to export a real MP4 clip, or save the clip plan.")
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
                    appliedQualityLabel = "Clip Plan (.txt)",
                    note = "Saved to Downloads/ClipForge. To export a real 4K MP4 clip, tap 'Attach Video File'.",
                    isVideo = false
                )
                _editorMessage.value = "Saved clip plan to ${result.displayPath}"
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export clip plan", e)
                _exportState.value = ExportState.Error(
                    e.localizedMessage ?: "Could not save clip plan."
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
        val length = prefs.getInt(KEY_DEFAULT_LENGTH, 60).coerceIn(15, 180)
        val styleName = prefs.getString(KEY_DEFAULT_CAPTION_STYLE, CaptionStyle.PUNCHY_VIRAL.name)
        val ratioName = prefs.getString(KEY_DEFAULT_ASPECT_RATIO, ClipAspectRatio.VERTICAL_9_16.name)
        val fitName = prefs.getString(KEY_DEFAULT_FIT_MODE, ScreenFitMode.DYNAMIC_SPLIT.name)
        val qualityName = prefs.getString(KEY_DEFAULT_EXPORT_QUALITY, ExportQuality.QUALITY_4K.name)
        val style = CaptionStyle.entries.firstOrNull { it.name == styleName } ?: CaptionStyle.PUNCHY_VIRAL
        val ratio = ClipAspectRatio.entries.firstOrNull { it.name == ratioName } ?: ClipAspectRatio.VERTICAL_9_16
        val fit = ScreenFitMode.entries.firstOrNull { it.name == fitName } ?: ScreenFitMode.DYNAMIC_SPLIT
        val quality = ExportQuality.entries.firstOrNull { it.name == qualityName } ?: ExportQuality.QUALITY_4K
        return CreatorPresetsState(
            defaultDurationSeconds = length,
            defaultCaptionStyle = style,
            defaultAspectRatio = ratio,
            defaultFitMode = fit,
            defaultExportQuality = quality
        )
    }

    private fun formatClock(totalSeconds: Int): String {
        val safe = totalSeconds.coerceAtLeast(0)
        val h = safe / 3600
        val m = (safe % 3600) / 60
        val s = safe % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%02d:%02d", m, s)
    }

    private fun formatShortDuration(seconds: Int): String {
        return when {
            seconds % 60 == 0 -> "${seconds / 60}-minute"
            else -> "${seconds}s"
        }
    }
}
