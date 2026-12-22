package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.runtime.Composable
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
import com.example.data.media.YouTubeUtils
import com.example.ui.components.CaptionOverlayPreview
import com.example.ui.components.ScoreBadge
import com.example.ui.components.SourceBadge
import com.example.ui.components.WaveformTimelineBar
import com.example.ui.components.formatTimecode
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

    val isLocal = clip.sourceType == VideoSourceType.LOCAL.name
    var isPlaying by remember { mutableStateOf(false) }
    var playheadSeconds by remember { mutableFloatStateOf(startSeconds.toFloat()) }
    var playbackError by remember { mutableStateOf<String?>(null) }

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
                // Live Video / Thumbnail Frame Preview with Caption Overlay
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

                                    // Top meta badges
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SourceBadge(sourceType = clip.sourceType)
                                        ScoreBadge(score = clip.highlightScore)
                                    }

                                    // Live Caption Hook Overlay
                                    CaptionOverlayPreview(
                                        hookText = captionHook,
                                        style = captionStyle,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(horizontal = 10.dp, vertical = 14.dp)
                                    )
                                }
                            }

                            // Playback + Active Quality Badge Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isLocal && exoPlayer != null && playbackError == null) {
                                    Button(
                                        onClick = {
                                            if (isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = NeonMint),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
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
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (isPlaying) "Pause" else "Preview",
                                            color = Color(0xFF0B0B10),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else if (!isLocal && clip.youtubeVideoId != null) {
                                    Button(
                                        onClick = {
                                            val url = YouTubeUtils.timestampUrl(clip.youtubeVideoId, startSeconds)
                                            try {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            } catch (_: ActivityNotFoundException) {
                                                Toast.makeText(context, "No browser or YouTube app found to open this link.", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = SparkCoral),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("open_youtube_timestamp_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            tint = Color(0xFF1A0009),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "YouTube ${formatTimecode(startSeconds)}",
                                            color = Color(0xFF1A0009),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = ElectricViolet.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = "${exportQuality.shortLabel} • ${exportWidthPx}×${exportHeightPx}",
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
                                Text(
                                    text = playbackError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall.copy(color = SparkCoral)
                                )
                            } else if (!isLocal) {
                                Text(
                                    text = stringResource(R.string.editor_youtube_preview_note),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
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
                                            if (clip.youtubeVideoId != null) {
                                                appendLine()
                                                append(YouTubeUtils.timestampUrl(clip.youtubeVideoId, startSeconds))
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
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                    onExportClip(
                                        clip,
                                        startSeconds,
                                        endSeconds,
                                        aspectRatio,
                                        fitMode,
                                        exportQuality
                                    )
                                },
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
                        } else if (clip.youtubeVideoId != null) {
                            Button(
                                onClick = {
                                    val url = YouTubeUtils.timestampUrl(clip.youtubeVideoId, startSeconds)
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    } catch (_: ActivityNotFoundException) {
                                        Toast.makeText(context, "No browser or YouTube app found to open this link.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SparkCoral),
                                modifier = Modifier
                                    .weight(1.25f)
                                    .height(54.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    tint = Color(0xFF1A0009),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Open Clip",
                                    color = Color(0xFF1A0009),
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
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
