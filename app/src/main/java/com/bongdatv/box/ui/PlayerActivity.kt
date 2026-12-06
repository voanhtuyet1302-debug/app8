package com.bongdatv.box.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.bongdatv.box.databinding.ActivityPlayerBinding
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Man hinh trinh chieu tran dau toan man hinh tren Android TV Box (Android 9.0+):
 * 1. Tu dong bat luong video .m3u8 thuc te tu trang tran dau de phat bang Media3 ExoPlayer toan man hinh
 *    (khong co bat ky chu binh luan, khung chat hay quang cao nao).
 * 2. Dong thoi ho tro che do Cinema Video-Only an toan bo chat/binh luan chu tren khung Web neu luong ma hoa rieng.
 */
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private var exoPlayer: ExoPlayer? = null
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val switchedToExo = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        hideSystemBars()

        val matchUrl = intent.getStringExtra(EXTRA_MATCH_URL).orEmpty()
        if (matchUrl.isBlank()) {
            finish()
            return
        }

        if (isDirectStreamUrl(matchUrl)) {
            playWithNativeExoPlayer(matchUrl, matchUrl)
        } else {
            playInVideoOnlyMode(matchUrl)
        }
    }

    private fun isDirectStreamUrl(url: String): Boolean {
        val low = url.lowercase()
        if (low.contains("doubleclick") || low.contains("googlesyndication")) return false
        return low.contains(".m3u8") || low.endsWith(".mp4")
    }

    @OptIn(UnstableApi::class)
    private fun playWithNativeExoPlayer(streamUrl: String, refererUrl: String) {
        exoPlayer?.release()
        exoPlayer = null

        // Dung WebView ngam de tiet kiem RAM cho dau TV Box ngay khi da bat duoc luong .m3u8
        binding.videoWebView.stopLoading()
        binding.videoWebView.loadUrl("about:blank")
        binding.videoWebView.visibility = View.GONE

        binding.exoPlayerView.visibility = View.VISIBLE
        binding.playerLoading.visibility = View.GONE

        val headers = mutableMapOf<String, String>()
        if (refererUrl.isNotBlank()) {
            headers["Referer"] = refererUrl
            extractOrigin(refererUrl)?.let { headers["Origin"] = it }
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(TV_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)

        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpFactory)

        exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { player ->
                binding.exoPlayerView.player = player
                player.setMediaItem(MediaItem.fromUri(streamUrl))
                player.prepare()
                player.playWhenReady = true
            }
    }

    private fun extractOrigin(url: String): String? {
        return try {
            val uri = URI(url)
            if (uri.scheme != null && uri.host != null) {
                "${uri.scheme}://${uri.host}"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun playInVideoOnlyMode(matchPageUrl: String) {
        binding.exoPlayerView.visibility = View.GONE
        binding.videoWebView.visibility = View.VISIBLE

        binding.videoWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(true)
            userAgentString = TV_USER_AGENT
        }

        binding.videoWebView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (customFullscreenView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customFullscreenView = view
                customViewCallback = callback
                binding.fullscreenVideoContainer.visibility = View.VISIBLE
                binding.fullscreenVideoContainer.addView(view)
                binding.videoWebView.visibility = View.GONE
                binding.playerLoading.visibility = View.GONE
            }

            override fun onHideCustomView() {
                binding.fullscreenVideoContainer.removeAllViews()
                binding.fullscreenVideoContainer.visibility = View.GONE
                customFullscreenView = null
                customViewCallback?.onCustomViewHidden()
                binding.videoWebView.visibility = View.VISIBLE
            }
        }

        binding.videoWebView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (isDirectStreamUrl(reqUrl) && switchedToExo.compareAndSet(false, true)) {
                    val reqReferer = request?.requestHeaders?.get("Referer") ?: matchPageUrl
                    mainHandler.post {
                        playWithNativeExoPlayer(reqUrl, reqReferer)
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val target = request?.url?.toString().orEmpty()
                if (isDirectStreamUrl(target) && switchedToExo.compareAndSet(false, true)) {
                    mainHandler.post { playWithNativeExoPlayer(target, matchPageUrl) }
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (switchedToExo.get()) return
                injectVideoOnlyCinemaCss()
                mainHandler.postDelayed({
                    if (!switchedToExo.get()) injectVideoOnlyCinemaCss()
                }, 1500L)
                mainHandler.postDelayed({
                    if (!switchedToExo.get()) {
                        injectVideoOnlyCinemaCss()
                        binding.playerLoading.visibility = View.GONE
                    }
                }, 3200L)
            }
        }

        binding.videoWebView.loadUrl(matchPageUrl)
    }

    private fun injectVideoOnlyCinemaCss() {
        val js = """
            (function() {
                var styleId = 'bongdatv-cinema-only';
                if (!document.getElementById(styleId)) {
                    var st = document.createElement('style');
                    st.id = styleId;
                    st.innerHTML =
                        'html, body { margin: 0 !important; padding: 0 !important; width: 100vw !important; height: 100vh !important; overflow: hidden !important; background: #000 !important; } ' +
                        'header, footer, nav, aside, #chat, .chat, .chat-box, .box-chat, .live-chat, ' +
                        '[id*="chat"], [class*="chat"], [id*="Chat"], [class*="Chat"], ' +
                        '[id*="comment"], [class*="comment"], [class*="binh-luan"], [class*="khung-chat"], ' +
                        '[class*="banner"], [class*="popup"], [class*="modal"], [class*="quang-cao"], [class*="marquee"] ' +
                        '{ display: none !important; visibility: hidden !important; width: 0 !important; height: 0 !important; opacity: 0 !important; pointer-events: none !important; }';
                    document.head.appendChild(st);
                }

                var playerSelectors = [
                    '#player', '.player-box', '.box-video', '.video-player',
                    '.embed-responsive', '.player-wrapper', '[class*="player-container"]',
                    'iframe[allowfullscreen]', 'iframe[src*="player"]', 'iframe[src*="live"]',
                    'video'
                ];
                var target = null;
                for (var i = 0; i < playerSelectors.length; i++) {
                    var el = document.querySelector(playerSelectors[i]);
                    if (el && el.offsetWidth >= 180) {
                        target = el;
                        break;
                    }
                }

                if (target) {
                    target.style.setProperty('position', 'fixed', 'important');
                    target.style.setProperty('top', '0', 'important');
                    target.style.setProperty('left', '0', 'important');
                    target.style.setProperty('width', '100vw', 'important');
                    target.style.setProperty('height', '100vh', 'important');
                    target.style.setProperty('max-width', '100vw', 'important');
                    target.style.setProperty('max-height', '100vh', 'important');
                    target.style.setProperty('z-index', '2147483647', 'important');
                    target.style.setProperty('background', '#000', 'important');
                    var p = target.parentElement;
                    while (p && p !== document.body && p !== document.documentElement) {
                        p.style.setProperty('transform', 'none', 'important');
                        p.style.setProperty('z-index', '2147483647', 'important');
                        p.style.setProperty('overflow', 'visible', 'important');
                        p = p.parentElement;
                    }
                }

                var vid = document.querySelector('video');
                if (vid) {
                    vid.muted = false;
                    vid.play().catch(function(){});
                }
            })();
        """.trimIndent()

        binding.videoWebView.evaluateJavascript(js, null)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (exoPlayer != null) {
                    exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() }
                } else {
                    val toggleJs = """
                        (function() {
                            var v = document.querySelector('video');
                            if (v) {
                                v.muted = false;
                                if (v.paused) v.play(); else v.pause();
                            } else {
                                var btn = document.querySelector('.vjs-big-play-button, .jw-icon-playback, [class*="play"], [class*="Play"]');
                                if (btn) btn.click();
                            }
                        })();
                    """.trimIndent()
                    binding.videoWebView.evaluateJavascript(toggleJs, null)
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                finish()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun hideSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        exoPlayer?.release()
        exoPlayer = null
        binding.videoWebView.apply {
            stopLoading()
            loadUrl("about:blank")
            destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MATCH_URL = "extra_match_url"
        const val EXTRA_MATCH_TITLE = "extra_match_title"
        private const val TV_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
