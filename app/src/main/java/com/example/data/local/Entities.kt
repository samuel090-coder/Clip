package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class VideoSourceType(val displayName: String, val isLinkSource: Boolean) {
    LOCAL("Device", false),
    YOUTUBE("YouTube", true),
    TIKTOK("TikTok", true),
    FACEBOOK("Facebook", true);

    companion object {
        fun fromStored(value: String): VideoSourceType =
            entries.firstOrNull { it.name == value } ?: LOCAL
    }
}

enum class CaptionStyle(val displayName: String, val shortLabel: String, val description: String) {
    PUNCHY_VIRAL("Punchy Viral", "Viral", "Bold high-energy hooks for Reels & Shorts"),
    MINIMAL_CLEAN("Minimal Clean", "Minimal", "Crisp modern subtitles with calm tone"),
    BOLD_STORY("Bold Story", "Story", "Narrative tension that drives watch time"),
    EDUCATIONAL("Educational", "Edu", "Clear takeaway lines and key insights"),
    QUESTION_HOOK("Question Hook", "Hook", "Curiosity-driven openers that spark comments")
}

enum class ClipAspectRatio(
    val label: String,
    val shortLabel: String,
    val ratio: Float
) {
    VERTICAL_9_16("Reels / Shorts 9:16", "Reels 9:16", 9f / 16f),
    LANDSCAPE_16_9("Landscape 16:9", "Landscape", 16f / 9f),
    SQUARE_1_1("Square 1:1", "Square 1:1", 1f),
    PORTRAIT_4_5("Portrait 4:5", "Portrait 4:5", 4f / 5f);

    fun resolutionFor(quality: ExportQuality): Pair<Int, Int> {
        val base = quality.shortSidePx
        return when (this) {
            VERTICAL_9_16 -> base to ((base * 16) / 9).makeEven()
            LANDSCAPE_16_9 -> ((base * 16) / 9).makeEven() to base
            SQUARE_1_1 -> base to base
            PORTRAIT_4_5 -> base to ((base * 5) / 4).makeEven()
        }
    }

    private fun Int.makeEven(): Int = if (this % 2 == 0) this else this + 1
}

enum class ScreenFitMode(
    val label: String,
    val shortLabel: String,
    val description: String
) {
    DYNAMIC_SPLIT("Auto Split", "Split", "Mixes 2-panel & 3-panel views 5×/min (off on 16:9)"),
    FILL_CROP("Fill / Crop", "Fill", "Zoom to fill the entire frame edge-to-edge"),
    SCREEN_FIT("Screen Fit", "Fit", "Show the full video with letterbox padding")
}

enum class ExportQuality(
    val label: String,
    val shortLabel: String,
    val shortSidePx: Int,
    val bitrateBps: Int
) {
    QUALITY_4K("4K Ultra HD", "4K", 2160, 45_000_000),
    QUALITY_2K("2K QHD", "2K", 1440, 24_000_000),
    QUALITY_1080P("1080p Full HD", "1080p", 1080, 14_000_000)
}

@Entity(tableName = "video_projects")
data class VideoProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceType: String,
    val sourceUriOrUrl: String,
    val youtubeVideoId: String? = null,
    val title: String,
    val authorName: String? = null,
    val durationSeconds: Int,
    val thumbnailPath: String? = null,
    val contextNotes: String = "",
    val requestedClipCount: Int = 3,
    val targetDurationSeconds: Int = 60,
    val captionStyle: String = CaptionStyle.PUNCHY_VIRAL.name,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "generated_clips",
    foreignKeys = [
        ForeignKey(
            entity = VideoProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class GeneratedClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val sourceType: String,
    val sourceUriOrUrl: String,
    val youtubeVideoId: String? = null,
    val projectTitle: String,
    val projectDurationSeconds: Int,
    val title: String,
    val startSeconds: Int,
    val endSeconds: Int,
    val highlightScore: Int,
    val highlightReason: String,
    val captionHook: String,
    val captionText: String,
    val captionStyle: String = CaptionStyle.PUNCHY_VIRAL.name,
    val aspectRatio: String = ClipAspectRatio.VERTICAL_9_16.name,
    val fitMode: String = ScreenFitMode.DYNAMIC_SPLIT.name,
    val exportQuality: String = ExportQuality.QUALITY_4K.name,
    val thumbnailPath: String? = null,
    val isFavorite: Boolean = false,
    val exportedUri: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)
