package com.example.ui.components

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.VideoSourceType
import com.example.data.media.SocialLinkUtils
import java.net.URLEncoder

/**
 * Policy-compliant inline embed player for TikTok and Facebook videos using each platform's
 * official embed URL inside WebView. No screen recording, no stream extraction, pauses strictly
 * on lifecycle pause/stop, and destroys WebView cleanly on dispose.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SocialEmbedPlayer(
    sourceType: VideoSourceType,
    canonicalUrl: String,
    videoId: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val originUrl = remember(context.packageName) { "https://${context.packageName}" }
    val embedSrc = remember(sourceType, canonicalUrl, videoId) {
        when (sourceType) {
            VideoSourceType.TIKTOK -> {
                if (SocialLinkUtils.isTikTokNumericId(videoId)) {
                    "https://www.tiktok.com/embed/v2/$videoId"
                } else {
                    canonicalUrl
                }
            }
            VideoSourceType.FACEBOOK -> {
                val encoded = URLEncoder.encode(canonicalUrl, "UTF-8")
                "https://www.facebook.com/plugins/video.php?href=$encoded&show_text=false&width=560"
            }
            else -> canonicalUrl
        }
    }

    val html = remember(embedSrc) {
        val safeSrc = embedSrc
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        """
<!DOCTYPE html>
<html>
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <meta name="referrer" content="strict-origin-when-cross-origin" />
  <style>
    * { margin: 0; padding: 0; box-sizing: border-box; }
    html, body { width: 100%; height: 100%; background: #000000; overflow: hidden; }
    iframe { position: fixed; top: 0; left: 0; width: 100%; height: 100%; border: 0; background: #000000; }
  </style>
</head>
<body>
  <iframe
    src="$safeSrc"
    allow="autoplay; encrypted-media; picture-in-picture"
    referrerpolicy="strict-origin-when-cross-origin"
    allowfullscreen>
  </iframe>
</body>
</html>
        """.trimIndent()
    }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = webViewRef ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> wv.onPause()
                Lifecycle.Event.ON_RESUME -> wv.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(webViewRef) {
        onDispose {
            val wv = webViewRef
            if (wv != null) {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.destroy()
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(Color.BLACK)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    allowFileAccess = false
                    allowContentAccess = false
                }
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val url = request?.url ?: return false
                        val host = url.host?.lowercase().orEmpty()
                        val path = url.path.orEmpty()
                        val isAllowedEmbed = url.scheme == "about" ||
                            (host.endsWith("tiktok.com") && path.startsWith("/embed/")) ||
                            (host.endsWith("facebook.com") && path.startsWith("/plugins/"))
                        if (isAllowedEmbed) return false

                        if (url.scheme == "https" &&
                            (host.endsWith("tiktok.com") || host.endsWith("facebook.com") || host == "fb.watch")
                        ) {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, url))
                            } catch (_: ActivityNotFoundException) {
                            }
                        }
                        return true
                    }
                }

                webViewRef = this
                loadDataWithBaseURL(
                    "$originUrl/",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
            }
        },
        modifier = modifier
    )
}
