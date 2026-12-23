package com.example.ui.components

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private val SAFE_YOUTUBE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")

class YouTubePlayerController internal constructor() {
    internal var webView: WebView? = null
    internal var isReady: Boolean = false

    fun play() {
        webView?.post {
            webView?.evaluateJavascript("if (window.cfPlay) window.cfPlay();", null)
        }
    }

    fun pause() {
        webView?.post {
            webView?.evaluateJavascript("if (window.cfPause) window.cfPause();", null)
        }
    }

    fun seekToRange(startSeconds: Int, endSeconds: Int, autoPlay: Boolean = false) {
        val safeStart = startSeconds.coerceAtLeast(0)
        val safeEnd = endSeconds.coerceAtLeast(safeStart + 1)
        webView?.post {
            webView?.evaluateJavascript(
                "if (window.cfUpdateRange) window.cfUpdateRange($safeStart, $safeEnd, $autoPlay);",
                null
            )
        }
    }
}

@Composable
fun rememberYouTubePlayerController(): YouTubePlayerController =
    remember { YouTubePlayerController() }

/**
 * Policy-compliant inline YouTube clip preview powered by the official YouTube IFrame Player API.
 * Strictly pauses on lifecycle ON_PAUSE/ON_STOP and destroys WebView on dispose (no background play).
 * Leaves the video frame completely free of app-drawn text overlays.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeClipPlayer(
    videoId: String,
    startSeconds: Int,
    endSeconds: Int,
    controller: YouTubePlayerController,
    onPlayingChanged: (Boolean) -> Unit,
    onError: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnPlayingChanged by rememberUpdatedState(onPlayingChanged)
    val currentOnError by rememberUpdatedState(onError)

    val isValidId = remember(videoId) { SAFE_YOUTUBE_ID_REGEX.matches(videoId) }
    val safeStart = startSeconds.coerceAtLeast(0)
    val safeEnd = endSeconds.coerceAtLeast(safeStart + 1)
    val originUrl = remember(context.packageName) { "https://${context.packageName}" }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(isValidId) {
        if (!isValidId) {
            currentOnError("Invalid YouTube video ID. Tap YouTube below to open the original link.")
        }
    }

    // Keep trim start/end range in sync when the user adjusts sliders
    LaunchedEffect(safeStart, safeEnd, controller.isReady) {
        if (controller.isReady) {
            controller.seekToRange(safeStart, safeEnd, autoPlay = false)
        }
    }

    // Pause strictly on background/stop and resume WebView cleanly when foregrounded
    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = webViewRef ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    wv.evaluateJavascript("if (window.cfPause) window.cfPause();", null)
                    wv.onPause()
                    currentOnPlayingChanged(false)
                }
                Lifecycle.Event.ON_RESUME -> {
                    wv.onResume()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Destroy WebView completely when leaving the editor screen
    DisposableEffect(webViewRef) {
        onDispose {
            val wv = webViewRef
            controller.webView = null
            controller.isReady = false
            if (wv != null) {
                wv.removeJavascriptInterface("ClipForgeBridge")
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.destroy()
            }
        }
    }

    if (!isValidId) return

    val html = remember(videoId, originUrl) {
        buildYouTubeIFrameHtml(
            videoId = videoId,
            startSeconds = safeStart,
            endSeconds = safeEnd,
            originUrl = originUrl
        )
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
                    cacheMode = WebSettings.LOAD_DEFAULT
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
                        // Allow internal YouTube embed & player subresources
                        val isEmbedNav = path.startsWith("/embed/") &&
                            (host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com"))
                        if (isEmbedNav || url.scheme == "about") {
                            return false
                        }
                        // Open watch links / YouTube logo taps externally in YouTube app or browser
                        if (url.scheme == "https" &&
                            (host.endsWith("youtube.com") || host == "youtu.be" || host.endsWith("google.com"))
                        ) {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, url))
                            } catch (_: ActivityNotFoundException) {
                            }
                        }
                        return true
                    }
                }

                val bridge = object {
                    @JavascriptInterface
                    fun onReady() {
                        mainHandler.post {
                            controller.isReady = true
                            currentOnError(null)
                        }
                    }

                    @JavascriptInterface
                    fun onStateChanged(state: Int) {
                        mainHandler.post {
                            // YT.PlayerState.PLAYING == 1, BUFFERING == 3
                            currentOnPlayingChanged(state == 1)
                        }
                    }

                    @JavascriptInterface
                    fun onPlayerError(errorCode: Int) {
                        mainHandler.post {
                            currentOnPlayingChanged(false)
                            val message = when (errorCode) {
                                101, 150 -> "The owner disabled embedded playback for this video. Tap the YouTube button to watch it there, or attach your video file."
                                100 -> "This YouTube video is private or removed."
                                153 -> "YouTube blocked inline playback in this WebView. Tap the YouTube button to watch directly."
                                else -> "Could not play preview inline (error $errorCode). Tap the YouTube button to watch it."
                            }
                            currentOnError(message)
                        }
                    }
                }
                addJavascriptInterface(bridge, "ClipForgeBridge")

                controller.webView = this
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

private fun buildYouTubeIFrameHtml(
    videoId: String,
    startSeconds: Int,
    endSeconds: Int,
    originUrl: String
): String {
    return """
<!DOCTYPE html>
<html>
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <meta name="referrer" content="strict-origin-when-cross-origin" />
  <style>
    * { margin: 0; padding: 0; box-sizing: border-box; }
    html, body { width: 100%; height: 100%; background: #000000; overflow: hidden; }
    #player { position: fixed; top: 0; left: 0; width: 100%; height: 100%; border: 0; }
  </style>
</head>
<body>
  <div id="player"></div>
  <script>
    var cfStart = $startSeconds;
    var cfEnd = $endSeconds;
    var cfPlayer = null;
    var cfMonitor = null;

    var tag = document.createElement('script');
    tag.src = 'https://www.youtube.com/iframe_api';
    var firstScriptTag = document.getElementsByTagName('script')[0];
    firstScriptTag.parentNode.insertBefore(tag, firstScriptTag);

    function onYouTubeIframeAPIReady() {
      cfPlayer = new YT.Player('player', {
        width: '100%',
        height: '100%',
        videoId: '$videoId',
        host: 'https://www.youtube-nocookie.com',
        playerVars: {
          playsinline: 1,
          rel: 0,
          modestbranding: 1,
          controls: 1,
          fs: 0,
          start: cfStart,
          end: cfEnd,
          origin: '$originUrl'
        },
        events: {
          onReady: function() {
            if (window.ClipForgeBridge) window.ClipForgeBridge.onReady();
            startRangeMonitor();
          },
          onStateChange: function(event) {
            if (window.ClipForgeBridge) window.ClipForgeBridge.onStateChanged(event.data);
            if (event.data === YT.PlayerState.ENDED && cfPlayer) {
              cfPlayer.seekTo(cfStart, true);
              cfPlayer.pauseVideo();
            }
          },
          onError: function(event) {
            if (window.ClipForgeBridge) window.ClipForgeBridge.onPlayerError(event.data);
          }
        }
      });
    }

    function startRangeMonitor() {
      if (cfMonitor) clearInterval(cfMonitor);
      cfMonitor = setInterval(function() {
        if (!cfPlayer || typeof cfPlayer.getCurrentTime !== 'function') return;
        if (typeof cfPlayer.getPlayerState === 'function' && cfPlayer.getPlayerState() === 1) {
          var t = cfPlayer.getCurrentTime();
          if (t >= cfEnd) {
            cfPlayer.pauseVideo();
            cfPlayer.seekTo(cfStart, true);
          }
        }
      }, 400);
    }

    window.cfPlay = function() {
      if (!cfPlayer) return;
      var t = 0;
      try { t = cfPlayer.getCurrentTime() || 0; } catch (e) {}
      if (t < cfStart || t >= cfEnd - 0.5) {
        cfPlayer.seekTo(cfStart, true);
      }
      cfPlayer.playVideo();
    };

    window.cfPause = function() {
      if (cfPlayer && typeof cfPlayer.pauseVideo === 'function') {
        cfPlayer.pauseVideo();
      }
    };

    window.cfUpdateRange = function(newStart, newEnd, autoPlay) {
      cfStart = Math.max(0, newStart);
      cfEnd = Math.max(cfStart + 1, newEnd);
      if (cfPlayer && typeof cfPlayer.seekTo === 'function') {
        cfPlayer.seekTo(cfStart, true);
        if (autoPlay) cfPlayer.playVideo();
      }
    };
  </script>
</body>
</html>
    """.trimIndent()
}
