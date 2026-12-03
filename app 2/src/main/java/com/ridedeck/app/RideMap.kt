package com.ridedeck.app

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.util.Locale

/** The Leaflet map (assets/map.html) wrapped as a view, with offline tile caching built in. */
@SuppressLint("SetJavaScriptEnabled")
class RideMap(context: Context) : FrameLayout(context) {

    private val web = WebView(context)
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val pending = ArrayList<String>()
    private var ready = false

    /** Called when the user drags the map (so the screen can stop auto-following). */
    var onUserPan: (() -> Unit)? = null

    var style = "street"
        private set

    private inner class Bridge {
        @JavascriptInterface
        fun onUserPan() {
            main.post { this@RideMap.onUserPan?.invoke() }
        }
    }

    init {
        setBackgroundColor(Palette.BG)
        web.setBackgroundColor(Palette.BG)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                ready = true
                pending.forEach { web.evaluateJavascript(it, null) }
                pending.clear()
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                MapCache.intercept(appContext, request)
        }
        web.loadUrl("file:///android_asset/map.html")
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        Thread { MapCache.trim(appContext) }.start()
    }

    private fun js(code: String) {
        if (ready) web.evaluateJavascript(code, null) else pending.add(code)
    }

    private fun coords(points: List<DoubleArray>): String =
        points.joinToString(",", "[", "]") { String.format(Locale.US, "[%.6f,%.6f]", it[0], it[1]) }

    fun setPosition(lat: Double, lon: Double, bearing: Float) =
        js(String.format(Locale.US, "setPosition(%.6f,%.6f,%.1f)", lat, lon, bearing))

    /** Adds one point to the recorded ride trail. */
    fun appendPoint(p: DoubleArray) =
        js(String.format(Locale.US, "appendPoint(%.6f,%.6f)", p[0], p[1]))

    fun recenter() = js("recenter()")
    fun setFollow(on: Boolean) = js("setFollow($on)")
    fun setPath(points: List<DoubleArray>) = js("setPath(${coords(points)})")
    fun clearPath() = js("clearPath()")
    fun showRoute(points: List<DoubleArray>) = js("showRoute(${coords(points)})")
    fun clearRoute() = js("clearRoute()")
    fun fitRoute() = js("fitRoute()")
    fun setDestination(lat: Double, lon: Double) =
        js(String.format(Locale.US, "setDestination(%.6f,%.6f)", lat, lon))
    fun clearDestination() = js("clearDestination()")

    fun setStyle(name: String) {
        style = name
        js("setStyle('$name')")
    }

    /** Reports the visible bounds and zoom: west, south, east, north, zoom. */
    fun getView(cb: (DoubleArray) -> Unit) {
        if (!ready) return
        web.evaluateJavascript("getView()") { raw ->
            val parts = raw?.trim('"')?.split(",")?.mapNotNull { it.toDoubleOrNull() }
            if (parts != null && parts.size == 5) cb(parts.toDoubleArray())
        }
    }

    fun onResume() = web.onResume()
    fun onPause() = web.onPause()

    fun destroy() {
        removeView(web)
        web.destroy()
    }
}
