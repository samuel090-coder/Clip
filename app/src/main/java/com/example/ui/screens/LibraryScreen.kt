package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.GeneratedClipEntity
import com.example.data.local.VideoProjectEntity
import com.example.ui.components.ScoreBadge
import com.example.ui.components.SourceBadge
import com.example.ui.components.formatDurationBadge
import com.example.ui.components.formatRange
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonMint
import com.example.ui.theme.SparkCoral
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TimecodeTextStyle
import com.example.viewmodel.LibraryFilter
import java.io.File

@Composable
fun LibraryScreen(
    clips: List<GeneratedClipEntity>,
    projects: List<VideoProjectEntity>,
    searchQuery: String,
    activeFilter: LibraryFilter,
    selectedProjectFilterId: Long?,
    onSearchChanged: (String) -> Unit,
    onFilterChanged: (LibraryFilter) -> Unit,
    onClearProjectFilter: () -> Unit,
    onDeleteProject: (Long) -> Unit,
    onClipRemainingParts: (Long) -> Unit,
    onClipClick: (Long) -> Unit,
    onToggleFavorite: (GeneratedClipEntity) -> Unit,
    onDeleteClip: (Long) -> Unit,
    onGoToStudio: () -> Unit,
    contentPadding: PaddingValues
) {
    val activeProject = projects.firstOrNull { it.id == selectedProjectFilterId }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioBg),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.library_title),
                            style = MaterialTheme.typography.headlineLarge
                        )
                        Text(
                            text = "${clips.size} clip${if (clips.size == 1) "" else "s"} across ${projects.size} project${if (projects.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }

            // Search bar
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChanged,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search_clips_hint),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChanged("") }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = studioTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_search_input")
                )
            }

            // Filter Pills
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LibraryFilter.entries.forEach { filter ->
                        StudioOptionChip(
                            label = filter.label,
                            selected = activeFilter == filter,
                            accent = when (filter) {
                                LibraryFilter.YOUTUBE -> SparkCoral
                                LibraryFilter.TIKTOK -> Color(0xFF25F4EE)
                                LibraryFilter.FACEBOOK -> Color(0xFF60A5FA)
                                LibraryFilter.LOCAL -> NeonMint
                                else -> ElectricViolet
                            },
                            onClick = { onFilterChanged(filter) }
                        )
                    }
                }
            }

            // Active project filter chip banner + "Clip Rest (1m)" action
            if (activeProject != null) {
                val coveredSec = clips.sumOf { (it.endSeconds - it.startSeconds).coerceAtLeast(0) }
                    .coerceAtMost(activeProject.durationSeconds)
                val hasRemainingParts = activeProject.durationSeconds - coveredSec >= 10

                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ElectricViolet.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Showing project • ${clips.size} clip${if (clips.size == 1) "" else "s"}",
                                        style = MaterialTheme.typography.labelSmall.copy(color = NeonMint)
                                    )
                                    Text(
                                        text = activeProject.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${formatDurationBadge(coveredSec)} of ${formatDurationBadge(activeProject.durationSeconds)} clipped",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onDeleteProject(activeProject.id) }) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = stringResource(R.string.action_delete_project),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    IconButton(onClick = onClearProjectFilter) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Clear project filter",
                                            tint = Color.White
                                        )
                                    }
                                }
                            }

                            if (hasRemainingParts) {
                                Button(
                                    onClick = { onClipRemainingParts(activeProject.id) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonMint),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("clip_remaining_parts_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color(0xFF0B0B10),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Clip Rest of Video (1-min parts)",
                                        color = Color(0xFF0B0B10),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (clips.isEmpty()) {
                item {
                    EmptyLibraryState(
                        isFiltering = searchQuery.isNotBlank() || activeFilter != LibraryFilter.ALL || selectedProjectFilterId != null,
                        onGoToStudio = onGoToStudio
                    )
                }
            } else {
                items(clips, key = { it.id }) { clip ->
                    ClipLibraryCard(
                        clip = clip,
                        onClick = { onClipClick(clip.id) },
                        onToggleFavorite = { onToggleFavorite(clip) },
                        onDelete = { onDeleteClip(clip.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ClipLibraryCard(
    clip: GeneratedClipEntity,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("clip_card_${clip.id}"),
        shape = RoundedCornerShape(20.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 104.dp, height = 112.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StudioSurfaceElevated)
                ) {
                    val model: Any? = clip.thumbnailPath?.let { path ->
                        if (path.startsWith("http")) path else File(path).takeIf { it.exists() }
                    }
                    if (model != null) {
                        AsyncImage(
                            model = model,
                            contentDescription = clip.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PlayCircleOutline,
                            contentDescription = null,
                            tint = NeonMint,
                            modifier = Modifier
                                .size(34.dp)
                                .align(Alignment.Center)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x400B0B10))
                    )
                    ScoreBadge(
                        score = clip.highlightScore,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xCC0B0B10),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = formatDurationBadge(clip.endSeconds - clip.startSeconds),
                            style = TimecodeTextStyle.copy(color = Color.White, fontSize = 10.sp),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SourceBadge(sourceType = clip.sourceType)
                        if (clip.exportedUri != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = ElectricViolet.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    text = "Exported",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = Color(0xFFE7E0FF),
                                        fontSize = 10.sp
                                    ),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = clip.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = formatRange(clip.startSeconds, clip.endSeconds),
                        style = TimecodeTextStyle.copy(
                            color = NeonMint,
                            fontWeight = FontWeight.SemiBold
                        )
                    )

                    Text(
                        text = clip.captionText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = ElectricViolet,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = clip.captionHook,
                        style = MaterialTheme.typography.labelMedium.copy(color = Color.White),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (clip.isFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                            contentDescription = stringResource(R.string.cd_favorite),
                            tint = if (clip.isFavorite) NeonMint else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryState(
    isFiltering: Boolean,
    onGoToStudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_library),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(176.dp)
                .clip(RoundedCornerShape(20.dp))
        )
        Text(
            text = if (isFiltering) "No matching clips" else stringResource(R.string.library_empty_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Text(
            text = if (isFiltering) {
                "Try clearing your search or choosing another filter."
            } else {
                stringResource(R.string.library_empty_desc)
            },
            style = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            textAlign = TextAlign.Center
        )
        if (!isFiltering) {
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onGoToStudio,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("empty_library_studio_cta")
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.library_empty_cta))
            }
        }
    }
}
