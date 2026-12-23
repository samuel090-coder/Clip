package com.example.data.media

import android.util.Log
import com.example.data.local.VideoSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "SocialLinkUtils"

data class SocialVideoMetadata(
    val sourceType: VideoSourceType,
    val videoId: String,
    val canonicalUrl: String,
    val title: String,
    val authorName: String,
    val thumbnailUrl: String?
)

object SocialLinkUtils {
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val tiktokIdRegex = Regex("""tiktok\.com/@[^/]+/video/(\d{10,25})""")
    private val tiktokShortRegex = Regex("""(?:vm|vt)\.tiktok\.com/([a-zA-Z0-9_-]+)""")
    private val facebookVideoIdRegex = Regex("""(?:facebook\.com|fb\.com)/(?:[^?#]+/)?(?:videos|reel|reels)/(\d{5,25})""")
    private val facebookWatchIdRegex = Regex("""(?:facebook\.com|fb\.com)/watch/?\?.*?v=(\d{5,25})""")
    private val facebookShortRegex = Regex("""(?:fb\.watch|facebook\.com/share/[vr])/([a-zA-Z0-9_-]+)""")

    fun isValidUrlFor(sourceType: VideoSourceType, rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        return when (sourceType) {
            VideoSourceType.LOCAL -> false
            VideoSourceType.YOUTUBE -> YouTubeUtils.isValidYouTubeUrl(trimmed)
            VideoSourceType.TIKTOK -> isValidTikTokUrl(trimmed)
            VideoSourceType.FACEBOOK -> isValidFacebookUrl(trimmed)
        }
    }

    fun isValidTikTokUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return false
        val lower = trimmed.lowercase()
        return lower.contains("tiktok.com/") &&
            (tiktokIdRegex.containsMatchIn(trimmed) || tiktokShortRegex.containsMatchIn(trimmed) || lower.contains("/video/") || lower.contains("/t/"))
    }

    fun isValidFacebookUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return false
        val lower = trimmed.lowercase()
        return lower.contains("facebook.com/") || lower.contains("fb.watch/") || lower.contains("fb.com/")
    }

    fun extractVideoId(sourceType: VideoSourceType, rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        return when (sourceType) {
            VideoSourceType.LOCAL -> null
            VideoSourceType.YOUTUBE -> YouTubeUtils.extractVideoId(trimmed)
            VideoSourceType.TIKTOK -> {
                tiktokIdRegex.find(trimmed)?.groupValues?.get(1)
                    ?: tiktokShortRegex.find(trimmed)?.groupValues?.get(1)
            }
            VideoSourceType.FACEBOOK -> {
                facebookVideoIdRegex.find(trimmed)?.groupValues?.get(1)
                    ?: facebookWatchIdRegex.find(trimmed)?.groupValues?.get(1)
                    ?: facebookShortRegex.find(trimmed)?.groupValues?.get(1)
            }
        }
    }

    fun canonicalUrl(sourceType: VideoSourceType, rawUrl: String, videoId: String?): String {
        val trimmed = rawUrl.trim()
        return when (sourceType) {
            VideoSourceType.YOUTUBE -> if (!videoId.isNullOrBlank()) YouTubeUtils.canonicalUrl(videoId) else trimmed
            else -> trimmed
        }
    }

    fun openExternalUrl(
        sourceType: VideoSourceType,
        sourceUriOrUrl: String,
        videoId: String?,
        startSeconds: Int
    ): String {
        return when (sourceType) {
            VideoSourceType.YOUTUBE -> if (!videoId.isNullOrBlank()) {
                YouTubeUtils.timestampUrl(videoId, startSeconds)
            } else {
                sourceUriOrUrl
            }
            else -> sourceUriOrUrl
        }
    }

    fun detectLinkPlatform(rawUrl: String): VideoSourceType? {
        val lower = rawUrl.trim().lowercase()
        return when {
            lower.contains("youtube.com/") || lower.contains("youtu.be/") -> VideoSourceType.YOUTUBE
            lower.contains("tiktok.com/") -> VideoSourceType.TIKTOK
            lower.contains("facebook.com/") || lower.contains("fb.watch/") || lower.contains("fb.com/") -> VideoSourceType.FACEBOOK
            else -> null
        }
    }

    suspend fun fetchMetadata(
        sourceType: VideoSourceType,
        rawUrl: String
    ): Result<SocialVideoMetadata> = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        when (sourceType) {
            VideoSourceType.YOUTUBE -> {
                YouTubeUtils.fetchMetadata(trimmed).map { yt ->
                    SocialVideoMetadata(
                        sourceType = VideoSourceType.YOUTUBE,
                        videoId = yt.videoId,
                        canonicalUrl = yt.canonicalUrl,
                        title = yt.title,
                        authorName = yt.authorName,
                        thumbnailUrl = yt.thumbnailUrl
                    )
                }
            }
            VideoSourceType.TIKTOK -> fetchTikTokMetadata(trimmed)
            VideoSourceType.FACEBOOK -> {
                if (!isValidFacebookUrl(trimmed)) {
                    Result.failure(IllegalArgumentException("Enter a valid Facebook video or Reel link."))
                } else {
                    // Meta's Graph oEmbed endpoint requires an app access token, so Facebook uses manual title/duration honestly.
                    Result.failure(
                        IllegalStateException(
                            "Facebook doesn't provide public auto-titles without a Meta app token. Enter the video title and length below to continue."
                        )
                    )
                }
            }
            VideoSourceType.LOCAL -> Result.failure(IllegalArgumentException("Local videos do not use link metadata."))
        }
    }

    private fun fetchTikTokMetadata(rawUrl: String): Result<SocialVideoMetadata> {
        if (!isValidTikTokUrl(rawUrl)) {
            return Result.failure(IllegalArgumentException("Enter a valid TikTok video link."))
        }
        val encoded = URLEncoder.encode(rawUrl, "UTF-8")
        val endpoint = "https://www.tiktok.com/oembed?url=$encoded"
        return try {
            val request = Request.Builder()
                .url(endpoint)
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(
                        IllegalStateException("Could not load TikTok info (HTTP ${response.code}).")
                    )
                }
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val embedVideoId = json.optString("embed_product_id")
                    .ifBlank { extractVideoId(VideoSourceType.TIKTOK, rawUrl).orEmpty() }
                val title = json.optString("title").ifBlank { "TikTok Video" }
                val author = json.optString("author_name").ifBlank { "TikTok Creator" }
                val thumb = json.optString("thumbnail_url").takeIf { it.isNotBlank() }

                Result.success(
                    SocialVideoMetadata(
                        sourceType = VideoSourceType.TIKTOK,
                        videoId = embedVideoId,
                        canonicalUrl = rawUrl,
                        title = title,
                        authorName = author,
                        thumbnailUrl = thumb
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "TikTok oEmbed lookup failed for $rawUrl", e)
            Result.failure(e)
        }
    }

    fun isTikTokNumericId(id: String?): Boolean =
        !id.isNullOrBlank() && id.all { it.isDigit() } && id.length >= 10
}
