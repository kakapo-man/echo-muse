package jp.nuits.echomuse.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.IOException

/**
 * Muse's room drawn on the spot with Three.js (assets/room3d), so that Muse walks about and can be touched.
 * The page comes out of the app; nothing is loaded from the network.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
internal class RoomLive(context: Context, private val shape: Float) : WebView(context) {
    var onReady: () -> Unit = {}
    var onWords: (String) -> Unit = {}
    var onBroken: (String) -> Unit = {}

    private var lamps: Boolean? = null
    private var shown: RoomScene? = null
    private var ready = false
    private var chosen: Boolean? = settings().run { if (contains(WHOLE)) getBoolean(WHOLE, false) else null }

    private var pet = true
    var whole = false
        private set
    private var closed = false
    private val late = Runnable { if (!ready) broken("not ready in time") }

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        addJavascriptInterface(Bridge(), "Echo")
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val path = request.url.path.orEmpty().removePrefix("/")
                val type = when (path.substringAfterLast('.')) {
                    "html" -> "text/html"
                    "js" -> "text/javascript"
                    else -> null
                }
                if (request.url.host == HOST && type != null && ".." !in path) try {
                    return WebResourceResponse(type, "utf-8", context.assets.open("room3d/$path"))
                } catch (_: IOException) {
                }
                return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                broken("the page's process ended, crashed=${detail.didCrash()}")
                return true
            }
        }
    }

    fun show(scene: RoomScene, lampsLit: Boolean, crab: Boolean) {
        val spot = scene.spot
        whole = chosen ?: (scene == RoomScene.ROOM)
        if (lampsLit != lamps || crab != pet) {
            lamps = lampsLit
            pet = crab
            shown = scene
            ready = false
            removeCallbacks(late)
            postDelayed(late, READY_MS)
            loadUrl("https://$HOST/index.html?app=1&level=6&scale=0.75&shape=$shape&at=$spot&wide=${if (whole) 1 else 0}&night=${if (lampsLit) 1 else 0}&crab=${if (crab) 1 else 0}")
        } else if (scene != shown && ready) {
            shown = scene
            evaluateJavascript("room.setHome('$spot',${if (whole) 1 else 0})", null)
        }
    }

    /** From now on the whole room, or close to Muse, whatever it does. */
    fun changeView() {
        chosen = !whole
        whole = !whole
        settings().edit().putBoolean(WHOLE, whole).apply()
        evaluateJavascript("room.setWide($whole)", null)
    }

    private fun settings() = context.getSharedPreferences("room", Context.MODE_PRIVATE)

    override fun destroy() {
        closed = true
        removeCallbacks(late)
        super.destroy()
    }

    private fun broken(why: String) {
        if (!closed) onBroken(why)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun ready() = later {
            ready = true
            removeCallbacks(late)
            onReady()
        }

        @JavascriptInterface
        fun words(words: String) = later { onWords(words.take(40)) }

        /** Pictures per second, every 15 seconds. */
        @JavascriptInterface
        fun speed(fps: Double) = later {
            android.util.Log.i("EchoMuse", "room live, %.0f pictures/s".format(fps))
            if (fps < SLOWEST) broken("only $fps pictures a second")
        }

        /** The page calls from a thread of its own. */
        private fun later(what: () -> Unit) {
            this@RoomLive.post { if (!closed) what() }
        }
    }

    private companion object {
        const val WHOLE = "whole"
        const val HOST = "room.invalid"
        const val READY_MS = 30_000L
        const val SLOWEST = 10.0
    }
}
