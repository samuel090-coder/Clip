package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.CaptionStyle
import com.example.data.local.ClipAspectRatio
import com.example.data.local.ExportQuality
import com.example.data.local.ScreenFitMode
import com.example.data.local.VideoProjectEntity
import com.example.data.local.VideoSourceType
import com.example.ui.components.PulsingLiveDot
import com.example.ui.components.SourceBadge
import com.example.ui.components.formatDurationBadge
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonMint
import com.example.ui.theme.SparkCoral
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TimecodeTextStyle
import com.example.viewmodel.StudioUiState
import java.io.File
import kotlin.math.roundToInt

@Composable
fun StudioScreen(
    uiState: StudioUiState,
    recentProjects: List<VideoProjectEntity>,
    onSourceTypeChanged: (VideoSourceType) -> Unit,
    onLocalVideoPicked: (android.net.Uri) -> Unit,
    onClearLocalVideo: () -> Unit,
    onYouTubeUrlChanged: (String) -> Unit,
    onFetchYouTubeInfo: () -> Unit,
    onYouTubeManualTitleChanged: (String) -> Unit,
    onYouTubeDurationChanged: (Int) -> Unit,
    onContextNotesChanged: (String) -> Unit,
    onClipCountChanged: (Int) -> Unit,
    onTargetDurationChanged: (Int) -> Unit,
    onCaptionStyleChanged: (CaptionStyle) -> Unit,
    onAspectRatioChanged: (ClipAspectRatio) -> Unit,
    onFitModeChanged: (ScreenFitMode) -> Unit,
    onExportQualityChanged: (ExportQuality) -> Unit,
    onGenerateClick: () -> Unit,
    onOpenProjectInLibrary: (Long) -> Unit,
    onViewAllLibrary: () -> Unit,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Some photo pickers grant session-scoped URIs without persistable flag.
            }
            onLocalVideoPicked(uri)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioBg),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Hero Studio Header
            item {
                HeroStudioCard()
            }

            // Segmented Source Switcher
            item {
                SourceModeToggle(
                    selected = uiState.sourceType,
                    onSelect = onSourceTypeChanged
                )
            }

            // Active Source Input Card (Local Upload or YouTube URL)
            item {
                AnimatedContent(
                    targetState = uiState.sourceType,
                    label = "source_input_switch"
                ) { source ->
                    if (source == VideoSourceType.LOCAL) {
                        LocalUploadCard(
                            uiState = uiState,
                            onPickVideo = {
                                videoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            onClear = onClearLocalVideo
                        )
                    } else {
                        YouTubeLinkCard(
                            uiState = uiState,
                            onUrlChanged = onYouTubeUrlChanged,
                            onFetch = onFetchYouTubeInfo,
                            onTitleChanged = onYouTubeManualTitleChanged,
                            onDurationChanged = onYouTubeDurationChanged
                        )
                    }
                }
            }

            // Context Notes / Transcript Hints
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.video_context_label),
                            style = MaterialTheme.typography.titleSmall
                        )
                        OutlinedTextField(
                            value = uiState.contextNotes,
                            onValueChange = onContextNotesChanged,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.video_context_hint),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            colors = studioTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("context_notes_input")
                        )
                    }
                }
            }

            // AI Generation Settings Card
            item {
                AiSettingsCard(
                    uiState = uiState,
                    onClipCountChanged = onClipCountChanged,
                    onTargetDurationChanged = onTargetDurationChanged,
                    onCaptionStyleChanged = onCaptionStyleChanged,
                    onAspectRatioChanged = onAspectRatioChanged,
                    onFitModeChanged = onFitModeChanged,
                    onExportQualityChanged = onExportQualityChanged
                )
            }

            // Validation Error Banner
            if (uiState.validationError != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = uiState.validationError,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            // Primary Generate CTA
            item {
                GenerateGradientButton(
                    clipCount = uiState.clipCount,
                    onClick = onGenerateClick
                )
            }

            // Recent Projects Shelf
            if (recentProjects.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.recent_projects_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            TextButton(
                                onClick = onViewAllLibrary,
                                modifier = Modifier.testTag("view_all_library_button")
                            ) {
                                Text(stringResource(R.string.view_all_library))
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(recentProjects.take(8), key = { it.id }) { project ->
                                RecentProjectCard(
                                    project = project,
                                    onClick = { onOpenProjectInLibrary(project.id) }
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
private fun HeroStudioCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(178.dp)
            .clip(RoundedCornerShape(24.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_studio_hero),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xEE0B0B10),
                            Color(0xCC0B0B10),
                            Color(0x330B0B10)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ElectricViolet.copy(alpha = 0.24f),
                    border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PulsingLiveDot(color = NeonMint)
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.studio_tagline),
                    style = MaterialTheme.typography.labelSmall.copy(color = NeonMint)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.studio_headline),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        color = Color.White,
                        lineHeight = 27.sp
                    ),
                    modifier = Modifier.fillMaxWidth(0.84f)
                )
                Text(
                    text = stringResource(R.string.studio_subtitle),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = Color(0xFFC8C8DC)
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(0.82f)
                )
            }
        }
    }
}

@Composable
private fun SourceModeToggle(
    selected: VideoSourceType,
    onSelect: (VideoSourceType) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SourceTabPill(
                    label = stringResource(R.string.studio_source_local),
                    icon = Icons.Filled.UploadFile,
                    selected = selected == VideoSourceType.LOCAL,
                    accent = NeonMint,
                    onClick = { onSelect(VideoSourceType.LOCAL) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("source_tab_local")
                )
                SourceTabPill(
                    label = "YouTube",
                    icon = Icons.Filled.Link,
                    selected = selected == VideoSourceType.YOUTUBE,
                    accent = SparkCoral,
                    onClick = { onSelect(VideoSourceType.YOUTUBE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("source_tab_youtube")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SourceTabPill(
                    label = "TikTok",
                    icon = Icons.Filled.Link,
                    selected = selected == VideoSourceType.TIKTOK,
                    accent = Color(0xFF25F4EE),
                    onClick = { onSelect(VideoSourceType.TIKTOK) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("source_tab_tiktok")
                )
                SourceTabPill(
                    label = "Facebook",
                    icon = Icons.Filled.Link,
                    selected = selected == VideoSourceType.FACEBOOK,
                    accent = Color(0xFF60A5FA),
                    onClick = { onSelect(VideoSourceType.FACEBOOK) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("source_tab_facebook")
                )
            }
        }
    }
}

@Composable
private fun SourceTabPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) StudioSurfaceElevated else Color.Transparent
    val border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.55f)) else null
    val contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = border
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(color = contentColor),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LocalUploadCard(
    uiState: StudioUiState,
    onPickVideo: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StudioSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (uiState.localVideo != null) NeonMint.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                uiState.isInspectingLocalVideo -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = NeonMint,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Reading video metadata…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                uiState.localVideo != null -> {
                    val video = uiState.localVideo
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 96.dp, height = 72.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(StudioSurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            if (video.thumbnailPath != null && File(video.thumbnailPath).exists()) {
                                AsyncImage(
                                    model = File(video.thumbnailPath),
                                    contentDescription = video.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.VideoFile,
                                    contentDescription = null,
                                    tint = NeonMint,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xCC0B0B10),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = formatDurationBadge(video.durationSeconds),
                                    style = TimecodeTextStyle.copy(
                                        color = Color.White,
                                        fontSize = 10.sp
                                    ),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = video.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (video.width > 0 && video.height > 0) {
                                    "${video.width}×${video.height} • Ready for AI frame scan"
                                } else {
                                    "Ready for AI frame scan"
                                },
                                style = MaterialTheme.typography.bodySmall.copy(color = NeonMint)
                            )
                        }
                        IconButton(onClick = onClear) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_delete),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onPickVideo,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("change_video_button")
                    ) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.change_video_cta))
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(StudioSurfaceElevated.copy(alpha = 0.65f))
                            .border(
                                width = 1.dp,
                                color = ElectricViolet.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable(onClick = onPickVideo)
                            .padding(vertical = 26.dp, horizontal = 18.dp)
                            .testTag("pick_video_button"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(ElectricViolet.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.UploadFile,
                                contentDescription = null,
                                tint = NeonMint,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.pick_video_cta),
                            style = MaterialTheme.typography.titleMedium.copy(color = Color.White)
                        )
                        Text(
                            text = stringResource(R.string.studio_source_local_desc),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeLinkCard(
    uiState: StudioUiState,
    onUrlChanged: (String) -> Unit,
    onFetch: () -> Unit,
    onTitleChanged: (String) -> Unit,
    onDurationChanged: (Int) -> Unit
) {
    val platform = uiState.sourceType.takeIf { it.isLinkSource } ?: VideoSourceType.YOUTUBE
    val accent = when (platform) {
        VideoSourceType.TIKTOK -> Color(0xFF25F4EE)
        VideoSourceType.FACEBOOK -> Color(0xFF60A5FA)
        else -> SparkCoral
    }
    val urlHint = when (platform) {
        VideoSourceType.TIKTOK -> "https://www.tiktok.com/@user/video/..."
        VideoSourceType.FACEBOOK -> "https://www.facebook.com/watch/?v=..."
        else -> stringResource(R.string.youtube_url_hint)
    }
    val buttonTextColor = if (platform == VideoSourceType.YOUTUBE) Color(0xFF1A0009) else Color(0xFF07070B)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StudioSurface,
        border = BorderStroke(
            1.dp,
            if (uiState.youtubeMetadata != null) accent.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_youtube_banner),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.28f,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(22.dp))
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "${platform.displayName} Video URL",
                    style = MaterialTheme.typography.titleSmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = uiState.youtubeUrlInput,
                        onValueChange = onUrlChanged,
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = urlHint,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = accent)
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = studioTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("youtube_url_input")
                    )
                    Button(
                        onClick = onFetch,
                        enabled = !uiState.isFetchingYouTube && uiState.youtubeUrlInput.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("fetch_youtube_button")
                    ) {
                        if (uiState.isFetchingYouTube) {
                            CircularProgressIndicator(
                                color = buttonTextColor,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.fetch_video_info),
                                color = buttonTextColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = uiState.youtubeError != null) {
                    Text(
                        text = uiState.youtubeError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall.copy(color = accent)
                    )
                }

                AnimatedVisibility(visible = uiState.youtubeMetadata != null) {
                    val meta = uiState.youtubeMetadata
                    if (meta != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xB80B0B10))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = meta.thumbnailUrl,
                                contentDescription = meta.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 88.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = meta.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = meta.authorName,
                                    style = MaterialTheme.typography.bodySmall.copy(color = NeonMint),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Editable title + duration stepper for accurate AI timestamps
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = uiState.youtubeManualTitle,
                        onValueChange = onTitleChanged,
                        singleLine = true,
                        label = { Text("Video title (optional)") },
                        shape = RoundedCornerShape(12.dp),
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StudioSurfaceElevated,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(52.dp)
                        ) {
                            IconButton(
                                onClick = { onDurationChanged(uiState.youtubeEstimatedMinutes - 1) }
                            ) {
                                Icon(Icons.Filled.Remove, contentDescription = "Decrease minutes", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${uiState.youtubeEstimatedMinutes}m",
                                style = TimecodeTextStyle.copy(
                                    color = NeonMint,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            IconButton(
                                onClick = { onDurationChanged(uiState.youtubeEstimatedMinutes + 1) }
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "Increase minutes", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Text(
                    text = "Note: ClipForge plays official ${platform.displayName} previews and uses AI to plan highlights and captions. It does not download or record copyrighted streams — attach your own video file to export MP4 clips.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                )
            }
        }
    }
}

@Composable
private fun AiSettingsCard(
    uiState: StudioUiState,
    onClipCountChanged: (Int) -> Unit,
    onTargetDurationChanged: (Int) -> Unit,
    onCaptionStyleChanged: (CaptionStyle) -> Unit,
    onAspectRatioChanged: (ClipAspectRatio) -> Unit,
    onFitModeChanged: (ScreenFitMode) -> Unit,
    onExportQualityChanged: (ExportQuality) -> Unit
) {
    val (resW, resH) = uiState.aspectRatio.resolutionFor(uiState.exportQuality)
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = ElectricViolet,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.clip_settings_title),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            // Clip Count Slider
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.clip_count_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ElectricViolet.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = if (uiState.clipCount == 1) "1 clip" else "${uiState.clipCount} clips",
                            style = TimecodeTextStyle.copy(
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Slider(
                    value = uiState.clipCount.toFloat(),
                    onValueChange = { onClipCountChanged(it.roundToInt()) },
                    valueRange = 1f..10f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = NeonMint,
                        activeTrackColor = ElectricViolet,
                        inactiveTrackColor = StudioSurfaceElevated
                    ),
                    modifier = Modifier.testTag("clip_count_slider")
                )
            }

            // Target Clip Length Chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.clip_length_label),
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(30 to "30s", 60 to "1 min", 90 to "90s").forEach { (sec, label) ->
                        StudioOptionChip(
                            label = label,
                            selected = uiState.targetDurationSeconds == sec,
                            accent = NeonMint,
                            onClick = { onTargetDurationChanged(sec) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("duration_chip_$sec")
                        )
                    }
                }
            }

            // Caption Style Chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.caption_style_label),
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CaptionStyle.entries.forEach { style ->
                        StudioOptionChip(
                            label = style.displayName,
                            selected = uiState.captionStyle == style,
                            accent = ElectricViolet,
                            onClick = { onCaptionStyleChanged(style) }
                        )
                    }
                }
            }

            // Aspect Ratio Selector (Reels / Landscape / Square / Portrait)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Ratio & Format",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "${resW}×${resH}",
                        style = TimecodeTextStyle.copy(color = NeonMint, fontWeight = FontWeight.Bold)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ClipAspectRatio.entries.forEach { ratio ->
                        StudioOptionChip(
                            label = ratio.shortLabel,
                            selected = uiState.aspectRatio == ratio,
                            accent = SparkCoral,
                            onClick = { onAspectRatioChanged(ratio) },
                            modifier = Modifier.testTag("studio_ratio_${ratio.name.lowercase()}")
                        )
                    }
                }
            }

            // Screen Fit vs Fill/Crop Selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Screen Fit Mode",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScreenFitMode.entries.forEach { mode ->
                        StudioOptionChip(
                            label = mode.label,
                            selected = uiState.fitMode == mode,
                            accent = NeonMint,
                            onClick = { onFitModeChanged(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("studio_fit_${mode.name.lowercase()}")
                        )
                    }
                }
                Text(
                    text = uiState.fitMode.description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            // Export Quality Selector (4K Ultra HD default)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Output Download Quality",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExportQuality.entries.forEach { quality ->
                        StudioOptionChip(
                            label = quality.shortLabel,
                            selected = uiState.exportQuality == quality,
                            accent = ElectricViolet,
                            onClick = { onExportQualityChanged(quality) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("studio_quality_${quality.shortLabel.lowercase()}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StudioOptionChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.2f) else StudioSurfaceElevated,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun GenerateGradientButton(
    clipCount: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(ElectricViolet, Color(0xFF5D7CFF), NeonMint)
                )
            )
            .clickable(onClick = onClick)
            .testTag("generate_clips_button"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = Color(0xFF0B0B10),
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = stringResource(R.string.generate_clips_cta, clipCount),
                style = MaterialTheme.typography.titleMedium.copy(
                    color = Color(0xFF0B0B10),
                    fontWeight = FontWeight.ExtraBold
                )
            )
        }
    }
}

@Composable
private fun RecentProjectCard(
    project: VideoProjectEntity,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(196.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .background(StudioSurfaceElevated)
            ) {
                val model: Any? = project.thumbnailPath?.let { path ->
                    if (path.startsWith("http")) path else File(path).takeIf { it.exists() }
                }
                if (model != null) {
                    AsyncImage(
                        model = model,
                        contentDescription = project.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                SourceBadge(
                    sourceType = project.sourceType,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xCC0B0B10),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                ) {
                    Text(
                        text = formatDurationBadge(project.durationSeconds),
                        style = TimecodeTextStyle.copy(color = Color.White, fontSize = 10.sp),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${project.requestedClipCount} clips • ${formatDurationBadge(project.targetDurationSeconds)}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

@Composable
fun studioTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = ElectricViolet,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedContainerColor = StudioSurfaceElevated,
    unfocusedContainerColor = StudioSurfaceElevated.copy(alpha = 0.7f),
    cursorColor = NeonMint
)
