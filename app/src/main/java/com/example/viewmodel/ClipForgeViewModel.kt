package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.HighlightAiService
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
import com.example.data.media.VideoMetadataHelper
import com.example.data.media.YouTubeMetadata
import com.example.data.media.YouTubeUtils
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

    data class Error(val message: String) : ProcessingState
}

sealed interface ExportState {
    data object Idle : ExportState
    data class Exporting(val progress: Float, val qualityLabel: String) : ExportState
    data class Done(
        val displayPath: String,
        val outputUri: String,
        val appliedQualityLabel: String,
        val note: String? = null
    ) : ExportState
    data class Error(val message: String) : ExportState
}

data class StudioUiState(
    val sourceType: VideoSourceType = VideoSourceType.LOCAL,
    val localVideo: LocalVideoInfo? = null,
    val isInspectingLocalVideo: Boolean = false,
    val youtubeUrlInput: String = "",
    val youtubeMetadata: YouTubeMetadata? = null,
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
        _studioState.update { it.copy(sourceType = type, validationError = null, youtubeError = null) }
    }

    fun onLocalVideoPicked(uri: Uri) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            _studioState.update { it.copy(isInspectingLocalVideo = true, validationError = null) }
            try {
                val info = VideoMetadataHelper.inspectVideo(context, uri)
                _studioState.update {
                    it.copy(
                        localVideo = info,
                        sourceType = VideoSourceType.LOCAL,
                        isInspectingLocalVideo = false
                    )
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
        val extractedId = YouTubeUtils.extractVideoId(url)
        _studioState.update {
            it.copy(
                youtubeUrlInput = url,
                youtubeError = null,
                validationError = null,
                youtubeMetadata = if (it.youtubeMetadata?.videoId == extractedId) it.youtubeMetadata else null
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
        val url = _studioState.value.youtubeUrlInput.trim()
        if (!YouTubeUtils.isValidYouTubeUrl(url)) {
            _studioState.update { it.copy(youtubeError = "Enter a valid YouTube link (watch, youtu.be, shorts, or live).") }
            return
        }
        viewModelScope.launch {
            _studioState.update { it.copy(isFetchingYouTube = true, youtubeError = null) }
            val result = YouTubeUtils.fetchMetadata(url)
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
                Log.w(TAG, "Could not fetch YouTube oEmbed", err)
                _studioState.update {
                    it.copy(
                        isFetchingYouTube = false,
                        youtubeError = "Could not fetch title automatically. You can type a title below and continue."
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

    fun startHighlightGeneration(onNavigateToProcessing: () -> Unit) {
        val state = _studioState.value
        val hasValidLocal = state.sourceType == VideoSourceType.LOCAL && state.localVideo != null
        val ytVideoId = YouTubeUtils.extractVideoId(state.youtubeUrlInput)
        val hasValidYoutube = state.sourceType == VideoSourceType.YOUTUBE && ytVideoId != null

        if (!hasValidLocal && !hasValidYoutube) {
            _studioState.update {
                it.copy(
                    validationError = if (state.sourceType == VideoSourceType.LOCAL) {
                        "Upload a video from your device first."
                    } else {
                        "Paste a valid YouTube link first."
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
            try {
                val sourceType = state.sourceType
                val resolvedTitle: String
                val authorName: String?
                val sourceUriOrUrl: String
                val durationSeconds: Int
                val baseThumbnailPath: String?
                val resolvedYoutubeId: String?

                if (sourceType == VideoSourceType.LOCAL && state.localVideo != null) {
                    val lv = state.localVideo
                    resolvedTitle = lv.displayName
                    authorName = null
                    sourceUriOrUrl = lv.uri
                    durationSeconds = lv.durationSeconds.coerceAtLeast(15)
                    baseThumbnailPath = lv.thumbnailPath
                    resolvedYoutubeId = null

                    _processingState.value = ProcessingState.Running(
                        stepIndex = 0,
                        statusLabel = "Scanning video frames",
                        detailLabel = "Sampling key moments across your video for visual AI analysis…",
                        sourceTitle = resolvedTitle,
                        requestedClipCount = state.clipCount
                    )
                    keyframes = VideoMetadataHelper.sampleKeyframes(
                        context = context,
                        uri = Uri.parse(lv.uri),
                        durationSeconds = durationSeconds,
                        maxFrames = 6
                    )
                } else {
                    val id = ytVideoId!!
                    resolvedYoutubeId = id
                    sourceUriOrUrl = YouTubeUtils.canonicalUrl(id)
                    var fetchedMeta = state.youtubeMetadata
                    if (fetchedMeta == null) {
                        _processingState.value = ProcessingState.Running(
                            stepIndex = 0,
                            statusLabel = "Fetching YouTube details",
                            detailLabel = "Reading title and creator info from YouTube…",
                            sourceTitle = state.youtubeManualTitle.ifBlank { "YouTube Video" },
                            requestedClipCount = state.clipCount
                        )
                        fetchedMeta = YouTubeUtils.fetchMetadata(sourceUriOrUrl).getOrNull()
                    }
                    resolvedTitle = state.youtubeManualTitle.ifBlank {
                        fetchedMeta?.title ?: "YouTube Video ($id)"
                    }
                    authorName = fetchedMeta?.authorName
                    durationSeconds = (state.youtubeEstimatedMinutes * 60).coerceAtLeast(60)
                    baseThumbnailPath = fetchedMeta?.thumbnailUrl ?: YouTubeUtils.thumbnailUrl(id)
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
                    keyframes = keyframes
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
                    youtubeVideoId = resolvedYoutubeId,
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
                            youtubeVideoId = resolvedYoutubeId,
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
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI highlight detection timed out", e)
                _processingState.value = ProcessingState.Error(
                    "AI analysis timed out. Check your connection and try again."
                )
            } catch (e: CancellationException) {
                _processingState.value = ProcessingState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to generate highlights", e)
                val rawMessage = e.localizedMessage.orEmpty()
                val friendlyMessage = if (rawMessage.contains("Default FirebaseApp is not initialized", ignoreCase = true)) {
                    "Firebase isn't configured in this APK build (missing google-services.json). Rebuild the APK with app/google-services.json included."
                } else {
                    rawMessage.takeIf { it.isNotBlank() }
                        ?: "Could not generate highlights right now. Please try again."
                }
                _processingState.value = ProcessingState.Error(friendlyMessage)
            } finally {
                keyframes.forEach { kf ->
                    if (!kf.bitmap.isRecycled) kf.bitmap.recycle()
                }
            }
        }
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
            _exportState.value = ExportState.Error("YouTube links can be opened at their exact timestamp on YouTube.")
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
                    note = result.note
                )
                _editorMessage.value = "Saved ${result.appliedQualityLabel} to ${result.displayPath}"
            } catch (e: CancellationException) {
                _exportState.value = ExportState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Clip export failed", e)
                _exportState.value = ExportState.Error(
                    e.localizedMessage ?: "Could not export this video clip."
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
}
