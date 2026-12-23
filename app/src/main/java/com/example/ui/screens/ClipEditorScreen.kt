package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.CaptionStyle
import com.example.data.local.ClipAspectRatio
import com.example.data.local.ExportQuality
import com.example.data.local.GeneratedClipEntity
import com.example.data.local.ScreenFitMode
import com.example.data.local.VideoSourceType
import com.example.data.media.SocialLinkUtils
import com.example.ui.components.ScoreBadge
import com.example.ui.components.SocialEmbedPlayer
import com.example.ui.components.SourceBadge
import com.example.ui.components.WaveformTimelineBar
import com.example.ui.components.YouTubeClipPlayer
import com.example.ui.components.formatTimecode
import com.example.ui.components.rememberYouTubePlayerController
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonMint
import com.example.ui.theme.SparkCoral
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TimecodeTextStyle
import com.example.viewmodel.ExportState
import kotlinx.coroutines.delay
import java.io.File

@OptIn(UnstableApi::class)
@Composable
fun ClipEditorScreen(
    clip: GeneratedClipEntity?,
    exportState: ExportState,
    isRegeneratingCaption: Boolean,
    editorMessage: String?,
    onBack: () -> Unit,
    onToggleFavorite: (GeneratedClipEntity) -> Unit,
    onSaveEdits: (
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
    ) -> Unit,
    onRegenerateCaption: (
        clip: GeneratedClipEntity,
        startSeconds: Int,
        endSeconds: Int,
        currentCaption: String,
        style: CaptionStyle,
        onResult: (hook: String, caption: String) -> Unit
    ) -> Unit,
    onExportClip: (
        clip: GeneratedClipEntity,
        startSeconds: Int,
        endSeconds: Int,
        aspectRatio: ClipAspectRatio,
        fitMode: ScreenFitMode,
        quality: ExportQuality
    ) -> Unit,
    onAttachLocalVideo: (clipId: Long, uri: Uri) -> Unit,
    onExportYouTubePlan: (
        clip: GeneratedClipEntity,
        startSeconds: Int,
        endSeconds: Int,
        captionHook: String,
        captionText: String
    ) -> Unit,
    onClearMessage: () -> Unit,
    onResetExportState: () -> Unit
) {
    BackHandler {
        onResetExportState()
        onBack()
    }

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(editorMessage) {
        if (editorMessage != null) {
            snackbarHostState.showSnackbar(editorMessage)
            onClearMessage()
        }
    }

    if (clip == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(StudioBg)
                .statusBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Clip not found", style = MaterialTheme.typography.headlineMedium)
                Button(onClick = onBack) { Text("Back to Library") }
            }
        }
        return
    }

    var title by remember(clip.id) { mutableStateOf(clip.title) }
    var startSeconds by remember(clip.id) { mutableIntStateOf(clip.startSeconds) }
    var endSeconds by remember(clip.id) { mutableIntStateOf(clip.endSeconds) }
    var captionHook by remember(clip.id) { mutableStateOf(clip.captionHook) }
    var captionText by remember(clip.id) { mutableStateOf(clip.captionText) }
    var captionStyle by remember(clip.id) {
        mutableStateOf(
            CaptionStyle.entries.firstOrNull { it.name == clip.captionStyle } ?: CaptionStyle.PUNCHY_VIRAL
        )
    }
    var aspectRatio by remember(clip.id) {
        mutableStateOf(
            ClipAspectRatio.entries.firstOrNull { it.name == clip.aspectRatio } ?: ClipAspectRatio.VERTICAL_9_16
        )
    }
    var fitMode by remember(clip.id) {
        mutableStateOf(
            ScreenFitMode.entries.firstOrNull { it.name == clip.fitMode } ?: ScreenFitMode.FILL_CROP
        )
    }
    var exportQuality by remember(clip.id) {
        mutableStateOf(
            ExportQuality.entries.firstOrNull { it.name == clip.exportQuality } ?: ExportQuality.QUALITY_4K
        )
    }
    val (exportWidthPx, exportHeightPx) = aspectRatio.resolutionFor(exportQuality)

    val platform = VideoSourceType.fromStored(clip.sourceType)
    val isLocal = platform == VideoSourceType.LOCAL
    val hasYouTubePreview = platform == VideoSourceType.YOUTUBE && !clip.youtubeVideoId.isNullOrBlank()
    val hasSocialEmbedPreview = platform == VideoSourceType.TIKTOK || platform == VideoSourceType.FACEBOOK
    val platformAccent = when (platform) {
        VideoSourceType.TIKTOK -> Color(0xFF25F4EE)
        VideoSourceType.FACEBOOK -> Color(0xFF60A5FA)
        else -> SparkCoral
    }
    val platformButtonTextColor = if (platform == VideoSourceType.YOUTUBE) Color(0xFF1A0009) else Color(0xFF07070B)
    val ytController = rememberYouTubePlayerController()
    var ytError by remember(clip.id) { mutableStateOf<String?>(null) }
    var isPlaying by remember(clip.id) { mutableStateOf(false) }
    var playheadSeconds by remember { mutableFloatStateOf(startSeconds.toFloat()) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var showPreviewNotice by remember(clip.id) { mutableStateOf(true) }
    var isFullscreenPreview by remember(clip.id) { mutableStateOf(false) }
    var showDownloadConfirmDialog by remember(clip.id) { mutableStateOf(false) }

    val attachVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            onAttachLocalVideo(clip.id, uri)
        }
    }

    // ExoPlayer for local video playback clipped to [startSeconds, endSeconds]
    val exoPlayer = remember(clip.id, isLocal) {
        if (isLocal) {
            ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        playbackError = "Video file is no longer accessible. Re-upload it in Studio to preview."
                    }
                })
            }
        } else null
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer?.release()
        }
    }

    LaunchedEffect(exoPlayer, startSeconds, endSeconds, clip.sourceUriOrUrl) {
        if (exoPlayer != null) {
            try {
                playbackError = null
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startSeconds.coerceAtLeast(0) * 1000L)
                    .setEndPositionMs(endSeconds.coerceAtLeast(startSeconds + 1) * 1000L)
                    .build()
                val item = MediaItem.Builder()
                    .setUri(Uri.parse(clip.sourceUriOrUrl))
                    .setClippingConfiguration(clipping)
                    .build()
                exoPlayer.setMediaItem(item)
                exoPlayer.prepare()
                playheadSeconds = startSeconds.toFloat()
            } catch (e: Exception) {
                playbackError = "Could not load video preview."
            }
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, startSeconds) {
        while (exoPlayer != null && isPlaying) {
            val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            playheadSeconds = startSeconds + (posMs / 1000f)
            delay(180L)
        }
    }

    Scaffold(
        containerColor = StudioBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Surface(
                color = StudioBg,
                tonalElevation = 0.dp,
                modifier = Modifier.statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = {
                            onResetExportState()
                            onBack()
                        },
                        modifier = Modifier.testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.editor_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = clip.projectTitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onToggleFavorite(clip) },
                        modifier = Modifier.testTag("editor_favorite_button")
                    ) {
                        Icon(
                            imageVector = if (clip.isFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                            contentDescription = stringResource(R.string.cd_favorite),
                            tint = if (clip.isFavorite) NeonMint else Color.White
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(StudioBg),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Dismissible guidance banner with OK button
                item {
                    AnimatedVisibility(visible = showPreviewNotice) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ElectricViolet.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = NeonMint,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = if (isLocal) {
                                        "Preview your clip (tap Fullscreen anytime), then tap Export to download the MP4 to your phone."
                                    } else {
                                        "Watch the official ${platform.displayName} preview inside the app. To download a real MP4 clip, attach your own video file — or save the highlight plan."
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { showPreviewNotice = false },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("dismiss_preview_notice_button")
                                ) {
                                    Text(
                                        text = "OK",
                                        color = NeonMint,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Video / Embed Frame Preview (zero app text overlaid on the video frame)
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color(0xFF07070B),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Keep badges cleanly above the video so zero text overlaps the video frame.
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SourceBadge(sourceType = clip.sourceType)
                                ScoreBadge(score = clip.highlightScore)
                            }

                            if (!isFullscreenPreview) {
                                if (hasYouTubePreview && ytError == null && clip.youtubeVideoId != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.Black)
                                            .border(
                                                1.dp,
                                                ElectricViolet.copy(alpha = 0.55f),
                                                RoundedCornerShape(16.dp)
                                            )
                                    ) {
                                        YouTubeClipPlayer(
                                            videoId = clip.youtubeVideoId,
                                            startSeconds = startSeconds,
                                            endSeconds = endSeconds,
                                            controller = ytController,
                                            onPlayingChanged = { playing -> isPlaying = playing },
                                            onError = { err -> ytError = err },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("youtube_inline_player")
                                        )
                                    }
                                } else if (hasSocialEmbedPreview) {
                                    val embedRatio = if (platform == VideoSourceType.TIKTOK) 9f / 14f else 16f / 9f
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (platform == VideoSourceType.TIKTOK) 380.dp else 240.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .aspectRatio(
                                                    ratio = embedRatio,
                                                    matchHeightConstraintsFirst = platform == VideoSourceType.TIKTOK
                                                )
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(Color.Black)
                                                .border(
                                                    1.dp,
                                                    platformAccent.copy(alpha = 0.55f),
                                                    RoundedCornerShape(16.dp)
                                                )
                                        ) {
                                            SocialEmbedPlayer(
                                                sourceType = platform,
                                                canonicalUrl = clip.sourceUriOrUrl,
                                                videoId = clip.youtubeVideoId,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .testTag("social_inline_player")
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(276.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .aspectRatio(
                                                    ratio = aspectRatio.ratio,
                                                    matchHeightConstraintsFirst = aspectRatio != ClipAspectRatio.LANDSCAPE_16_9
                                                )
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(StudioSurfaceElevated)
                                                .border(
                                                    1.dp,
                                                    ElectricViolet.copy(alpha = 0.55f),
                                                    RoundedCornerShape(16.dp)
                                                )
                                        ) {
                                            if (isLocal && exoPlayer != null && playbackError == null) {
                                                val desiredResizeMode = if (fitMode == ScreenFitMode.FILL_CROP) {
                                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                                } else {
                                                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                                                }
                                                AndroidView(
                                                    factory = { ctx ->
                                                        PlayerView(ctx).apply {
                                                            player = exoPlayer
                                                            useController = false
                                                            resizeMode = desiredResizeMode
                                                        }
                                                    },
                                                    update = { view ->
                                                        if (view.resizeMode != desiredResizeMode) {
                                                            view.resizeMode = desiredResizeMode
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                val model: Any? = clip.thumbnailPath?.let { path ->
                                                    if (path.startsWith("http")) path else File(path).takeIf { it.exists() }
                                                }
                                                if (model != null) {
                                                    AsyncImage(
                                                        model = model,
                                                        contentDescription = title,
                                                        contentScale = if (fitMode == ScreenFitMode.FILL_CROP) {
                                                            ContentScale.Crop
                                                        } else {
                                                            ContentScale.Fit
                                                        },
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.Black),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Playing in Fullscreen",
                                        style = MaterialTheme.typography.bodyMedium.copy(color = NeonMint)
                                    )
                                }
                            }

                            // Playback + Fullscreen + External Open + Quality Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isLocal && exoPlayer != null && playbackError == null) {
                                    Button(
                                        onClick = {
                                            if (isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = NeonMint),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("editor_play_pause_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = stringResource(R.string.cd_play_pause),
                                            tint = Color(0xFF0B0B10),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (isPlaying) "Pause" else "Play",
                                            color = Color(0xFF0B0B10),
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                } else if (hasYouTubePreview && ytError == null) {
                                    Button(
                                        onClick = {
                                            if (isPlaying) ytController.pause() else ytController.play()
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = NeonMint),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("editor_play_pause_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = stringResource(R.string.cd_play_pause),
                                            tint = Color(0xFF0B0B10),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (isPlaying) "Pause" else "Play",
                                            color = Color(0xFF0B0B10),
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                if (!isLocal) {
                                    Button(
                                        onClick = {
                                            ytController.pause()
                                            val url = SocialLinkUtils.openExternalUrl(
                                                sourceType = platform,
                                                sourceUriOrUrl = clip.sourceUriOrUrl,
                                                videoId = clip.youtubeVideoId,
                                                startSeconds = startSeconds
                                            )
                                            try {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            } catch (_: ActivityNotFoundException) {
                                                Toast.makeText(context, "No browser or ${platform.displayName} app found.", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = platformAccent),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("open_external_video_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            tint = platformButtonTextColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = platform.displayName,
                                            color = platformButtonTextColor,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Spacer(Modifier.weight(1f))

                                if ((isLocal && exoPlayer != null && playbackError == null) ||
                                    (hasYouTubePreview && ytError == null) ||
                                    hasSocialEmbedPreview
                                ) {
                                    IconButton(
                                        onClick = {
                                            ytController.pause()
                                            isFullscreenPreview = true
                                        },
                                        modifier = Modifier.testTag("fullscreen_preview_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Fullscreen,
                                            contentDescription = "Fullscreen preview",
                                            tint = Color.White
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = ElectricViolet.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = if (!isLocal) {
                                            exportQuality.shortLabel
                                        } else {
                                            "${exportQuality.shortLabel} • ${exportWidthPx}×${exportHeightPx}"
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                        style = TimecodeTextStyle.copy(
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        ),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            // Ratio Selector (Reels 9:16, Landscape 16:9, Square 1:1, Portrait 4:5)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ClipAspectRatio.entries.forEach { ratio ->
                                    StudioOptionChip(
                                        label = ratio.shortLabel,
                                        selected = aspectRatio == ratio,
                                        accent = SparkCoral,
                                        onClick = { aspectRatio = ratio },
                                        modifier = Modifier.testTag("editor_ratio_${ratio.name.lowercase()}")
                                    )
                                }
                            }

                            // Screen Fit Mode + Quality Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ScreenFitMode.entries.forEach { mode ->
                                    StudioOptionChip(
                                        label = mode.label,
                                        selected = fitMode == mode,
                                        accent = NeonMint,
                                        onClick = { fitMode = mode },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("editor_fit_${mode.name.lowercase()}")
                                    )
                                }
                            }

                            // Output Quality (4K / 2K / 1080p)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ExportQuality.entries.forEach { q ->
                                    StudioOptionChip(
                                        label = q.shortLabel,
                                        selected = exportQuality == q,
                                        accent = ElectricViolet,
                                        onClick = { exportQuality = q },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("editor_quality_${q.shortLabel.lowercase()}")
                                    )
                                }
                            }

                            if (playbackError != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = playbackError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall.copy(color = SparkCoral)
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            attachVideoLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Re-Attach Video File")
                                    }
                                }
                            } else if (!isLocal) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (ytError != null) {
                                        Text(
                                            text = ytError.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall.copy(color = SparkCoral)
                                        )
                                    }
                                    Text(
                                        text = "${platform.displayName} streams cannot be recorded or ripped inside the app. Play your preview above, save the highlight plan, or attach your video file below to export a real 4K MP4 clip.",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            ytController.pause()
                                            attachVideoLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("attach_video_button")
                                    ) {
                                        Icon(Icons.Filled.UploadFile, contentDescription = null, tint = NeonMint, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Attach Video File to Export MP4", color = NeonMint)
                                    }
                                }
                            }
                        }
                    }
                }

                // AI Highlight Insight Banner
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ElectricViolet.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = NeonMint,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Why AI picked this clip • Score ${clip.highlightScore}/99",
                                    style = MaterialTheme.typography.labelLarge.copy(color = NeonMint)
                                )
                                Text(
                                    text = clip.highlightReason,
                                    style = MaterialTheme.typography.bodyMedium.copy(color = Color.White)
                                )
                            }
                        }
                    }
                }

                // Waveform Trim Timeline Card
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = StudioSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Trim Highlight Window", style = MaterialTheme.typography.titleMedium)

                            WaveformTimelineBar(
                                totalDurationSeconds = clip.projectDurationSeconds,
                                startSeconds = startSeconds,
                                endSeconds = endSeconds,
                                playheadSeconds = if (isLocal) playheadSeconds else null,
                                onRangeChange = { s, e ->
                                    startSeconds = s
                                    endSeconds = e
                                }
                            )

                            // Fine-tune +/- 5s steppers
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                FineTrimControl(
                                    label = "Start",
                                    onMinus = { startSeconds = (startSeconds - 5).coerceAtLeast(0) },
                                    onPlus = {
                                        startSeconds = (startSeconds + 5).coerceAtMost((endSeconds - 5).coerceAtLeast(0))
                                    }
                                )
                                FineTrimControl(
                                    label = "End",
                                    onMinus = {
                                        endSeconds = (endSeconds - 5).coerceAtLeast((startSeconds + 5).coerceAtMost(clip.projectDurationSeconds))
                                    },
                                    onPlus = {
                                        endSeconds = (endSeconds + 5).coerceAtMost(clip.projectDurationSeconds)
                                    }
                                )
                            }
                        }
                    }
                }

                // Title & Custom Caption Editor
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = StudioSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Title & AI Caption", style = MaterialTheme.typography.titleMedium)
                                OutlinedButton(
                                    onClick = {
                                        onRegenerateCaption(
                                            clip,
                                            startSeconds,
                                            endSeconds,
                                            captionText,
                                            captionStyle
                                        ) { newHook, newCaption ->
                                            captionHook = newHook
                                            captionText = newCaption
                                        }
                                    },
                                    enabled = !isRegeneratingCaption,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("regenerate_caption_button")
                                ) {
                                    if (isRegeneratingCaption) {
                                        CircularProgressIndicator(
                                            color = NeonMint,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = NeonMint,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.editor_regenerate_caption),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }

                            // Style chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CaptionStyle.entries.forEach { style ->
                                    StudioOptionChip(
                                        label = style.displayName,
                                        selected = captionStyle == style,
                                        accent = ElectricViolet,
                                        onClick = { captionStyle = style }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                label = { Text("Clip Title") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = studioTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_title_input")
                            )

                            OutlinedTextField(
                                value = captionHook,
                                onValueChange = { captionHook = it },
                                label = { Text("Opening Hook Overlay") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = studioTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_hook_input")
                            )

                            OutlinedTextField(
                                value = captionText,
                                onValueChange = { captionText = it },
                                label = { Text("Custom Post Caption & Hashtags") },
                                minLines = 3,
                                maxLines = 6,
                                shape = RoundedCornerShape(12.dp),
                                colors = studioTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("editor_caption_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val full = "$captionHook\n\n$captionText".trim()
                                        clipboard.setPrimaryClip(ClipData.newPlainText("ClipForge Caption", full))
                                        Toast.makeText(context, context.getString(R.string.editor_caption_copied), Toast.LENGTH_SHORT).show()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("copy_caption_button")
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.editor_copy_caption))
                                }

                                OutlinedButton(
                                    onClick = {
                                        val shareBody = buildString {
                                            appendLine(captionHook)
                                            appendLine()
                                            appendLine(captionText)
                                            if (!isLocal) {
                                                appendLine()
                                                append(
                                                    SocialLinkUtils.openExternalUrl(
                                                        sourceType = platform,
                                                        sourceUriOrUrl = clip.sourceUriOrUrl,
                                                        videoId = clip.youtubeVideoId,
                                                        startSeconds = startSeconds
                                                    )
                                                )
                                            }
                                        }.trim()
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareBody)
                                        }
                                        try {
                                            context.startActivity(Intent.createChooser(shareIntent, "Share Clip Caption"))
                                        } catch (_: ActivityNotFoundException) {
                                            Toast.makeText(context, "No app available to share text.", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("share_caption_button")
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.editor_share_caption))
                                }
                            }
                        }
                    }
                }

                // Export progress banner
                item {
                    AnimatedVisibility(visible = exportState !is ExportState.Idle) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = StudioSurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                when (exportState) {
                                    is ExportState.Done -> NeonMint.copy(alpha = 0.6f)
                                    is ExportState.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                                    else -> ElectricViolet.copy(alpha = 0.5f)
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (exportState) {
                                    is ExportState.Exporting -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "Exporting ${exportState.qualityLabel}…",
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                "${(exportState.progress * 100).toInt()}%",
                                                style = TimecodeTextStyle.copy(color = NeonMint)
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { exportState.progress },
                                            color = NeonMint,
                                            trackColor = StudioSurface,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(50))
                                        )
                                    }
                                    is ExportState.Done -> {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(Icons.Filled.Check, contentDescription = null, tint = NeonMint)
                                                Text(
                                                    text = "Saved ${exportState.appliedQualityLabel} to ${exportState.displayPath}",
                                                    style = MaterialTheme.typography.bodyMedium.copy(color = NeonMint)
                                                )
                                            }
                                            if (exportState.note != null) {
                                                Text(
                                                    text = exportState.note,
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val mime = if (exportState.isVideo) "video/mp4" else "text/plain"
                                                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                            setDataAndType(Uri.parse(exportState.outputUri), mime)
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        try {
                                                            context.startActivity(viewIntent)
                                                        } catch (_: ActivityNotFoundException) {
                                                            Toast.makeText(context, "Open your Gallery or Files app to view this file.", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                ) {
                                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(if (exportState.isVideo) "Play Video" else "Open File")
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        val mime = if (exportState.isVideo) "video/mp4" else "text/plain"
                                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                            type = mime
                                                            putExtra(Intent.EXTRA_STREAM, Uri.parse(exportState.outputUri))
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        try {
                                                            context.startActivity(Intent.createChooser(shareIntent, "Share Exported Clip"))
                                                        } catch (_: ActivityNotFoundException) {
                                                            Toast.makeText(context, "No app available to share this file.", Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                ) {
                                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Share")
                                                }
                                            }
                                        }
                                    }
                                    is ExportState.Error -> {
                                        Text(
                                            text = exportState.message,
                                            style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.error)
                                        )
                                    }
                                    ExportState.Idle -> {}
                                }
                            }
                        }
                    }
                }

                // Bottom Save + Export Actions
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onSaveEdits(
                                    clip,
                                    title,
                                    startSeconds,
                                    endSeconds,
                                    captionHook,
                                    captionText,
                                    captionStyle,
                                    aspectRatio,
                                    fitMode,
                                    exportQuality
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("save_clip_button")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.editor_save_changes))
                        }

                        if (isLocal) {
                            Button(
                                onClick = { showDownloadConfirmDialog = true },
                                enabled = exportState !is ExportState.Exporting,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier
                                    .weight(1.25f)
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.horizontalGradient(listOf(ElectricViolet, NeonMint))
                                    )
                                    .testTag("export_clip_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = null,
                                        tint = Color(0xFF0B0B10),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Export ${exportQuality.shortLabel}",
                                        color = Color(0xFF0B0B10),
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = { showDownloadConfirmDialog = true },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = platformAccent),
                                modifier = Modifier
                                    .weight(1.25f)
                                    .height(54.dp)
                                    .testTag("download_youtube_plan_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = null,
                                    tint = platformButtonTextColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Save Plan",
                                    color = platformButtonTextColor,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Fullscreen preview dialog (clean video playback with zero recording and zero overlays over the video)
    if (isFullscreenPreview) {
        val fsYtController = rememberYouTubePlayerController()
        Dialog(
            onDismissRequest = { isFullscreenPreview = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SourceBadge(sourceType = clip.sourceType)
                    IconButton(
                        onClick = {
                            fsYtController.pause()
                            isFullscreenPreview = false
                        },
                        modifier = Modifier.testTag("close_fullscreen_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close fullscreen",
                            tint = Color.White
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isLocal && exoPlayer != null && playbackError == null -> {
                            val desiredResizeMode = if (fitMode == ScreenFitMode.FILL_CROP) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } else {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        player = exoPlayer
                                        useController = true
                                        resizeMode = desiredResizeMode
                                    }
                                },
                                update = { view ->
                                    if (view.resizeMode != desiredResizeMode) {
                                        view.resizeMode = desiredResizeMode
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        hasYouTubePreview && ytError == null && clip.youtubeVideoId != null -> {
                            YouTubeClipPlayer(
                                videoId = clip.youtubeVideoId,
                                startSeconds = startSeconds,
                                endSeconds = endSeconds,
                                controller = fsYtController,
                                onPlayingChanged = {},
                                onError = { err -> ytError = err },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        hasSocialEmbedPreview -> {
                            SocialEmbedPlayer(
                                sourceType = platform,
                                canonicalUrl = clip.sourceUriOrUrl,
                                videoId = clip.youtubeVideoId,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            fsYtController.pause()
                            isFullscreenPreview = false
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("Back", color = Color.White)
                    }
                    Button(
                        onClick = {
                            fsYtController.pause()
                            exoPlayer?.pause()
                            isFullscreenPreview = false
                            showDownloadConfirmDialog = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonMint),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("finish_fullscreen_button")
                    ) {
                        Text("Finish", color = Color(0xFF0B0B10), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Download / Save or Cancel (returns to Results/Library page)
    if (showDownloadConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadConfirmDialog = false },
            containerColor = StudioSurfaceElevated,
            title = {
                Text(
                    text = if (isLocal) "Download MP4 Clip?" else "Save Highlight Plan?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = if (isLocal) {
                        "Export this trimmed ${exportQuality.shortLabel} clip to Movies/ClipForge on your phone, or cancel to go back to your results."
                    } else {
                        "Save this ${platform.displayName} highlight plan (.txt with timestamps, hook, and caption) to Downloads/ClipForge. To export a real MP4 clip, attach your own video file in the editor. Tap Cancel to return to your results."
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDownloadConfirmDialog = false
                        if (isLocal) {
                            onSaveEdits(
                                clip,
                                title,
                                startSeconds,
                                endSeconds,
                                captionHook,
                                captionText,
                                captionStyle,
                                aspectRatio,
                                fitMode,
                                exportQuality
                            )
                            onExportClip(
                                clip,
                                startSeconds,
                                endSeconds,
                                aspectRatio,
                                fitMode,
                                exportQuality
                            )
                        } else {
                            onExportYouTubePlan(
                                clip,
                                startSeconds,
                                endSeconds,
                                captionHook,
                                captionText
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonMint),
                    modifier = Modifier.testTag("confirm_download_dialog_button")
                ) {
                    Text(
                        text = if (isLocal) "Download" else "Save Plan",
                        color = Color(0xFF0B0B10),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDownloadConfirmDialog = false
                        ytController.pause()
                        exoPlayer?.pause()
                        onBack()
                    },
                    modifier = Modifier.testTag("cancel_download_dialog_button")
                ) {
                    Text("Cancel", color = SparkCoral)
                }
            }
        )
    }
}

@Composable
private fun FineTrimControl(
    label: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMinus) {
                Icon(Icons.Filled.Remove, contentDescription = "Nudge $label earlier", modifier = Modifier.size(18.dp))
            }
            Text(
                text = "$label ±5s",
                style = MaterialTheme.typography.labelSmall.copy(color = Color.White)
            )
            IconButton(onClick = onPlus) {
                Icon(Icons.Filled.Add, contentDescription = "Nudge $label later", modifier = Modifier.size(18.dp))
            }
        }
    }
}
