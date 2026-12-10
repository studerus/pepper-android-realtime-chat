package ch.fhnw.pepper_realtime.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import ch.fhnw.pepper_realtime.R
import ch.fhnw.pepper_realtime.service.YouTubeSearchService

@Suppress("SpellCheckingInspection")
class YouTubePlayerDialog(
    private val context: Context,
    private val eventListener: PlayerEventListener?
) {

    interface PlayerEventListener {
        fun onPlayerOpened()
        fun onPlayerClosed()
    }

    companion object {
        private const val TAG = "YouTubePlayerDialog"
        internal const val PLAYER_ORIGIN = "https://pepper-realtime.fhnw.ch"
        private const val JS_BRIDGE_NAME = "PepperYouTubeBridge"
        private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,20}$")

        internal fun isValidVideoId(videoId: String): Boolean = VIDEO_ID_REGEX.matches(videoId)

        /**
         * Direct top-level YouTube embed URL (no nested <iframe> wrapper).
         */
        internal fun buildEmbedUrl(videoId: String): String =
            "https://www.youtube.com/embed/$videoId" +
                "?autoplay=1" +
                "&mute=0" +
                "&playsinline=1" +
                "&rel=0" +
                "&modestbranding=1" +
                "&fs=1"

        /**
         * Explicit HTTPS Referer required by YouTube's embed validation (avoids Error 152/153).
         */
        internal fun buildEmbedHeaders(): Map<String, String> =
            mapOf("Referer" to "$PLAYER_ORIGIN/")

        internal fun buildMobileFallbackUrl(videoId: String): String =
            "https://m.youtube.com/watch?v=$videoId&autoplay=1"

        internal fun shouldAllowUrlInWebView(url: String): Boolean =
            url.startsWith(PLAYER_ORIGIN) ||
                url.contains("youtube.com") ||
                url.contains("youtube-nocookie.com") ||
                url.contains("youtu.be") ||
                url.contains("googlevideo.com") ||
                url.contains("ytimg.com") ||
                url.contains("google.com") ||
                url == "about:blank"

        /**
         * Pure ES5 helper injected into the top-level /embed/ page:
         * - Automatically unmutes and starts playback if YouTube starts muted or paused.
         * - Detects YouTube embed errors (.ytp-error, e.g. Error 150/152/153) and notifies
         *   the native bridge to seamlessly fall back to m.youtube.com.
         */
        internal const val EMBED_AUTO_UNMUTE_JS = """
(function() {
  if (window.__pepperEmbedHelper) return;
  window.__pepperEmbedHelper = true;
  try {
    document.documentElement.style.backgroundColor = '#000';
    if (document.body) document.body.style.backgroundColor = '#000';
  } catch (e) {}
  var attempts = 0;
  var timer = setInterval(function() {
    attempts++;
    try {
      var err = document.querySelector('.ytp-error, .ytp-error-content-wrap');
      if (err && err.offsetWidth > 0 && err.offsetHeight > 0) {
        clearInterval(timer);
        if (window.$JS_BRIDGE_NAME) {
          window.$JS_BRIDGE_NAME.onEmbedError(152);
        }
        return;
      }
      var unmuteBtn = document.querySelector('.ytp-unmute, button[aria-label*="Unmute"], button[aria-label*="unmute"], button[aria-label*="Ton"], button[aria-label*="Stummschaltung"]');
      if (unmuteBtn && unmuteBtn.offsetWidth > 0 && typeof unmuteBtn.click === 'function') {
        unmuteBtn.click();
      }
      var v = document.querySelector('video');
      if (v) {
        if (v.muted) v.muted = false;
        if (v.volume < 1.0) v.volume = 1.0;
        if (v.paused) {
          var playBtn = document.querySelector('.ytp-large-play-button');
          if (playBtn && playBtn.offsetWidth > 0 && typeof playBtn.click === 'function') {
            playBtn.click();
          } else {
            var p = v.play();
            if (p && typeof p.catch === 'function') p.catch(function() {});
          }
        }
        if (!v.muted && !v.paused && v.readyState >= 2) {
          if (window.$JS_BRIDGE_NAME && typeof window.$JS_BRIDGE_NAME.onVideoPlaying === 'function') {
            window.$JS_BRIDGE_NAME.onVideoPlaying(window.innerWidth || 0, window.innerHeight || 0, v.videoWidth || 0, v.videoHeight || 0);
          }
          clearInterval(timer);
          return;
        }
      }
    } catch (e) {}
    if (attempts >= 25) {
      clearInterval(timer);
    }
  }, 350);
})();
        """

        /**
         * Pure ES5 helper injected on m.youtube.com fallback pages to automatically unmute
         * playback and hide heavy recommendation/comment feeds on Pepper's old tablet CPU.
         */
        internal const val MOBILE_AUTO_UNMUTE_JS = """
(function() {
  if (window.__pepperUnmuteInstalled) return;
  window.__pepperUnmuteInstalled = true;
  try {
    var style = document.createElement('style');
    style.type = 'text/css';
    style.innerHTML = 'ytm-item-section-renderer, ytm-comment-section-renderer, ytm-related-chip-cloud-renderer { display: none !important; }';
    if (document.head) document.head.appendChild(style);
  } catch (e) {}
  var attempts = 0;
  var timer = setInterval(function() {
    attempts++;
    try {
      var btn = document.querySelector('.ytp-unmute, .ytm-mute-button, button[aria-label*="Unmute"], button[aria-label*="unmute"], button[aria-label*="Ton"], button[aria-label*="Stummschaltung"]');
      if (btn && btn.offsetWidth > 0 && typeof btn.click === 'function') {
        btn.click();
      }
      var v = document.querySelector('video');
      if (v) {
        if (v.muted) v.muted = false;
        if (v.volume < 1.0) v.volume = 1.0;
        if (v.paused) {
          var p = v.play();
          if (p && typeof p.catch === 'function') p.catch(function() {});
        }
        if (!v.muted && !v.paused && v.readyState >= 2) {
          clearInterval(timer);
          return;
        }
      }
    } catch (e) {}
    if (attempts >= 25) {
      clearInterval(timer);
    }
  }, 350);
})();
        """
    }

    private var dialog: Dialog? = null
    private var webView: WebView? = null
    private var audioManager: AudioManager? = null
    private var closed = false
    private var currentVideoId: String = ""
    private var fallbackActive = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { }

    init {
        try {
            audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        } catch (ignored: Exception) {
        }
    }

    private inner class PlayerJsBridge {
        @JavascriptInterface
        fun onEmbedError(errorCode: Int) {
            mainHandler.post {
                if (closed) return@post
                Log.w(TAG, "YouTube embed error code=$errorCode - falling back to m.youtube.com")
                triggerMobileFallback()
            }
        }

        @JavascriptInterface
        fun onVideoPlaying(viewportW: Int, viewportH: Int, videoW: Int, videoH: Int) {
            Log.i(TAG, "YouTube video playing unmuted (viewport=${viewportW}x${viewportH}, video=${videoW}x${videoH})")
        }
    }

    fun playVideo(video: YouTubeSearchService.YouTubeVideo?) {
        if (video == null) {
            Log.e(TAG, "Cannot play null video")
            return
        }

        Log.i(TAG, "Opening YouTube player for: ${video.title}")

        createDialog(video)
        eventListener?.onPlayerOpened()
    }

    private fun createDialog(video: YouTubeSearchService.YouTubeVideo) {
        val dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_youtube_player, null)

        val videoTitle: TextView = dialogView.findViewById(R.id.youtube_video_title)
        val channelTitle: TextView = dialogView.findViewById(R.id.youtube_channel_title)
        val closeButton: Button = dialogView.findViewById(R.id.youtube_close_button)
        webView = dialogView.findViewById(R.id.youtube_webview)

        videoTitle.text = video.title
        channelTitle.text = video.channelTitle

        setupWebView(video.videoId)

        closeButton.setOnClickListener { closePlayer() }

        // Use a direct fullscreen black Dialog instead of AlertDialog!
        // AlertDialog wraps its custom view in a WRAP_CONTENT FrameLayout over a white Material
        // card, which collapses viewport-sized (height: 100%) /embed/ WebViews to 0px height
        // and exposes a white screen while audio plays.
        val fullScreenDialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        try {
            fullScreenDialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        } catch (ignored: Exception) {
        }
        fullScreenDialog.window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
        fullScreenDialog.setContentView(
            dialogView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        fullScreenDialog.setCancelable(true)
        fullScreenDialog.setCanceledOnTouchOutside(false)
        fullScreenDialog.setOnCancelListener { closePlayer() }
        fullScreenDialog.show()
        fullScreenDialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        dialog = fullScreenDialog

        try {
            webView?.onResume()
            webView?.resumeTimers()
        } catch (ignored: Exception) {
        }

        try {
            @Suppress("DEPRECATION")
            audioManager?.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            )
        } catch (ignored: Exception) {
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun setupWebView(videoId: String) {
        val wv = webView ?: return
        currentVideoId = videoId
        fallbackActive = false

        // Hardware layer proven on Pepper MT8127 for HTML5 video decoding
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        val webSettings = wv.settings
        webSettings.javaScriptEnabled = true
        webSettings.javaScriptCanOpenWindowsAutomatically = true
        webSettings.domStorageEnabled = true
        webSettings.loadWithOverviewMode = true
        webSettings.useWideViewPort = true
        webSettings.builtInZoomControls = false
        webSettings.displayZoomControls = false
        webSettings.mediaPlaybackRequiresUserGesture = false
        webSettings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        // Remove "wv" from User-Agent so YouTube treats WebView as standard Chrome
        webSettings.userAgentString = webSettings.userAgentString.replace("; wv", "")

        // Keep WebView disk cache intact across videos so YouTube's JS player loads quickly
        webSettings.cacheMode = WebSettings.LOAD_DEFAULT
        webSettings.allowFileAccess = true
        webSettings.allowContentAccess = true
        webSettings.loadsImagesAutomatically = true
        webSettings.blockNetworkImage = false
        webSettings.blockNetworkLoads = false
        webSettings.setGeolocationEnabled(false)
        @Suppress("DEPRECATION")
        webSettings.databaseEnabled = false

        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(wv, true)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to configure CookieManager: ${e.message}")
        }

        wv.addJavascriptInterface(PlayerJsBridge(), JS_BRIDGE_NAME)

        wv.webViewClient = object : WebViewClient() {
            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                Log.d(TAG, "WebView attempting to load: $url")
                return !shouldAllowUrlInWebView(url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url?.toString() ?: ""
                return !shouldAllowUrlInWebView(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                Log.d(TAG, "YouTube page loaded: $url (wv=${view.width}x${view.height})")
                when {
                    url.contains("youtube.com/embed/") -> view.evaluateJavascript(EMBED_AUTO_UNMUTE_JS, null)
                    url.contains("m.youtube.com") -> view.evaluateJavascript(MOBILE_AUTO_UNMUTE_JS, null)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onReceivedError(view: WebView, errorCode: Int, description: String, failingUrl: String) {
                @Suppress("DEPRECATION")
                super.onReceivedError(view, errorCode, description, failingUrl)
                Log.e(TAG, "WebView error: $errorCode - $description for URL: $failingUrl")
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest?, error: WebResourceError?) {
                super.onReceivedError(view, request, error)
                try {
                    val url = request?.url?.toString() ?: ""
                    val desc = error?.description ?: ""
                    Log.e(TAG, "WebView error: $desc for URL: $url")
                } catch (ignored: Exception) {
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                Log.d(TAG, "WebView console: ${message.message()} [${message.sourceId()}:${message.lineNumber()}]")
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                try {
                    request.grant(request.resources)
                    Log.d(TAG, "Granted WebView permission request")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to grant WebView permissions", e)
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                Log.d(TAG, "WebView custom view shown")
                super.onShowCustomView(view, callback)
            }

            override fun onHideCustomView() {
                Log.d(TAG, "WebView custom view hidden")
                super.onHideCustomView()
            }
        }

        wv.setBackgroundColor(Color.BLACK)

        if (!isValidVideoId(videoId)) {
            Log.w(TAG, "Invalid YouTube videoId '$videoId' - loading mobile fallback")
            triggerMobileFallback()
            return
        }

        val embedUrl = buildEmbedUrl(videoId)
        Log.i(TAG, "Loading direct YouTube embed player: $embedUrl")
        wv.loadUrl(embedUrl, buildEmbedHeaders())
    }

    private fun triggerMobileFallback() {
        if (closed || fallbackActive) return
        fallbackActive = true
        val wv = webView ?: return
        val mobileUrl = buildMobileFallbackUrl(currentVideoId)
        Log.i(TAG, "Loading mobile YouTube fallback: $mobileUrl")
        wv.loadUrl(mobileUrl)
    }

    fun closePlayer() {
        if (closed) return
        closed = true
        Log.i(TAG, "Closing YouTube player")

        webView?.let { wv ->
            try {
                wv.removeJavascriptInterface(JS_BRIDGE_NAME)
            } catch (ignored: Exception) {
            }
            try {
                wv.onPause()
                wv.pauseTimers()
            } catch (ignored: Exception) {
            }
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearHistory()
            // Keep WebView disk cache intact so subsequent videos start much faster
            wv.destroy()
        }
        webView = null

        try {
            @Suppress("DEPRECATION")
            audioManager?.abandonAudioFocus(audioFocusChangeListener)
        } catch (ignored: Exception) {
        }

        dialog?.let {
            if (it.isShowing) {
                it.dismiss()
            }
        }

        eventListener?.onPlayerClosed()
    }
}
