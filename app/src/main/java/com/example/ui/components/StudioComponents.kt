package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.CaptionStyle
import com.example.data.local.VideoSourceType
import com.example.ui.theme.AmberScore
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonMint
import com.example.ui.theme.SparkCoral
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TimecodeTextStyle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun ScoreBadge(
    score: Int,
    modifier: Modifier = Modifier
) {
    val accentColor = when {
        score >= 88 -> NeonMint
        score >= 78 -> ElectricViolet
        else -> AmberScore
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = accentColor.copy(alpha = 0.16f),
        border = androidx.compose.foundation.BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = "$score",
                style = TimecodeTextStyle.copy(
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            )
        }
    }
}

@Composable
fun SourceBadge(
    sourceType: String,
    modifier: Modifier = Modifier
) {
    val parsed = VideoSourceType.fromStored(sourceType)
    val (tint, icon, label) = when (parsed) {
        VideoSourceType.LOCAL -> Triple(NeonMint, Icons.Filled.VideoFile, "Device")
        VideoSourceType.YOUTUBE -> Triple(SparkCoral, Icons.Filled.PlayArrow, "YouTube")
        VideoSourceType.TIKTOK -> Triple(Color(0xFF25F4EE), Icons.Filled.PlayArrow, "TikTok")
        VideoSourceType.FACEBOOK -> Triple(Color(0xFF60A5FA), Icons.Filled.PlayArrow, "Facebook")
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = tint.copy(alpha = 0.14f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = tint,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }
    }
}

@Composable
fun CaptionOverlayPreview(
    hookText: String,
    style: CaptionStyle,
    modifier: Modifier = Modifier
) {
    if (hookText.isBlank()) return
    val (bgColor, textColor, borderColor, uppercase) = when (style) {
        CaptionStyle.PUNCHY_VIRAL -> Quad(
            Color(0xD90B0B10),
            NeonMint,
            NeonMint.copy(alpha = 0.7f),
            true
        )
        CaptionStyle.MINIMAL_CLEAN -> Quad(
            Color(0x990B0B10),
            Color.White,
            Color.White.copy(alpha = 0.25f),
            false
        )
        CaptionStyle.BOLD_STORY -> Quad(
            Color(0xE62B2054),
            Color.White,
            ElectricViolet.copy(alpha = 0.8f),
            false
        )
        CaptionStyle.EDUCATIONAL -> Quad(
            Color(0xE614141D),
            Color(0xFFFFE082),
            AmberScore.copy(alpha = 0.65f),
            false
        )
        CaptionStyle.QUESTION_HOOK -> Quad(
            Color(0xE6471C2C),
            Color.White,
            SparkCoral.copy(alpha = 0.75f),
            false
        )
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (uppercase) hookText.uppercase() else hookText,
            style = MaterialTheme.typography.titleSmall.copy(
                color = textColor,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = if (uppercase) 0.8.sp else 0.sp
            ),
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun WaveformTimelineBar(
    totalDurationSeconds: Int,
    startSeconds: Int,
    endSeconds: Int,
    playheadSeconds: Float? = null,
    onRangeChange: (newStart: Int, newEnd: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeTotal = totalDurationSeconds.coerceAtLeast(10)
    val minGapSeconds = 5.coerceAtMost(safeTotal - 1)
    var barWidthPx by remember { mutableFloatStateOf(1f) }
    var activeHandle by remember { mutableFloatStateOf(0f) } // -1 start, 1 end, 0 none

    val bars = remember(safeTotal) {
        List(52) { i ->
            val wave = abs(sin(i * 0.42 + 0.7) * 0.55 + sin(i * 1.15) * 0.3 + 0.15)
            wave.toFloat().coerceIn(0.18f, 0.95f)
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val mintColor = MaterialTheme.colorScheme.secondary
    val dimColor = Color(0xFF343449)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatTimecode(startSeconds),
                style = TimecodeTextStyle.copy(color = mintColor, fontWeight = FontWeight.Bold)
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = StudioSurfaceElevated
            ) {
                Text(
                    text = "Clip ${formatDurationBadge(endSeconds - startSeconds)}",
                    style = TimecodeTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
            Text(
                text = formatTimecode(endSeconds),
                style = TimecodeTextStyle.copy(color = mintColor, fontWeight = FontWeight.Bold)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101018))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeTotal, startSeconds, endSeconds) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val startX = (startSeconds.toFloat() / safeTotal) * barWidthPx
                            val endX = (endSeconds.toFloat() / safeTotal) * barWidthPx
                            val distStart = abs(offset.x - startX)
                            val distEnd = abs(offset.x - endX)
                            activeHandle = when {
                                distStart <= 56f && distStart <= distEnd -> -1f
                                distEnd <= 56f -> 1f
                                offset.x in startX..endX -> 2f // slide whole window
                                distStart < distEnd -> -1f
                                else -> 1f
                            }
                        },
                        onDragEnd = { activeHandle = 0f },
                        onDragCancel = { activeHandle = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaSeconds = ((dragAmount / barWidthPx) * safeTotal).roundToInt()
                            if (deltaSeconds == 0) return@detectHorizontalDragGestures

                            when (activeHandle) {
                                -1f -> {
                                    val newStart = (startSeconds + deltaSeconds)
                                        .coerceIn(0, (endSeconds - minGapSeconds).coerceAtLeast(0))
                                    onRangeChange(newStart, endSeconds)
                                }
                                1f -> {
                                    val newEnd = (endSeconds + deltaSeconds)
                                        .coerceIn((startSeconds + minGapSeconds).coerceAtMost(safeTotal), safeTotal)
                                    onRangeChange(startSeconds, newEnd)
                                }
                                2f -> {
                                    val windowLen = endSeconds - startSeconds
                                    val newStart = (startSeconds + deltaSeconds)
                                        .coerceIn(0, (safeTotal - windowLen).coerceAtLeast(0))
                                    onRangeChange(newStart, newStart + windowLen)
                                }
                            }
                        }
                    )
                }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                val w = size.width
                val h = size.height
                val startX = (startSeconds.toFloat() / safeTotal) * w
                val endX = (endSeconds.toFloat() / safeTotal) * w

                // Highlighted clip window background
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.24f),
                            mintColor.copy(alpha = 0.20f)
                        ),
                        startX = startX,
                        endX = endX
                    ),
                    topLeft = Offset(startX, 2f),
                    size = Size((endX - startX).coerceAtLeast(8f), h - 4f),
                    cornerRadius = CornerRadius(10f, 10f)
                )

                // Waveform bars
                val slotWidth = w / bars.size
                val barW = (slotWidth * 0.54f).coerceAtLeast(2f)
                bars.forEachIndexed { idx, amp ->
                    val cx = idx * slotWidth + slotWidth / 2f
                    val bh = amp * (h * 0.66f)
                    val top = (h - bh) / 2f
                    val inRange = cx in startX..endX
                    drawRoundRect(
                        color = if (inRange) mintColor else dimColor,
                        topLeft = Offset(cx - barW / 2f, top),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // Active trim handles
                val handleW = 10f
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset((startX - handleW / 2f).coerceAtLeast(0f), 0f),
                    size = Size(handleW, h),
                    cornerRadius = CornerRadius(6f, 6f)
                )
                drawRoundRect(
                    color = mintColor,
                    topLeft = Offset((endX - handleW / 2f).coerceAtMost(w - handleW), 0f),
                    size = Size(handleW, h),
                    cornerRadius = CornerRadius(6f, 6f)
                )

                // Small grip dots inside handles
                drawCircle(Color.White, radius = 3f, center = Offset((startX).coerceIn(5f, w - 5f), h / 2f))
                drawCircle(Color(0xFF0B0B10), radius = 3f, center = Offset((endX).coerceIn(5f, w - 5f), h / 2f))

                // Playhead line
                if (playheadSeconds != null) {
                    val px = (playheadSeconds / safeTotal.toFloat()).coerceIn(0f, 1f) * w
                    drawLine(
                        color = Color.White,
                        start = Offset(px, 0f),
                        end = Offset(px, h),
                        strokeWidth = 3f
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "00:00",
                style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
            Text(
                text = "Drag handles or slide window",
                style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
            Text(
                text = formatTimecode(safeTotal),
                style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
    }
}

@Composable
fun PulsingLiveDot(color: Color = NeonMint, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
    )
}
