package com.ridedeck.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : Activity(), LocationListener {
    private lateinit var map: WebView
    private lateinit var speedText: TextView
    private lateinit var distanceText: TextView
    private lateinit var elapsedText: TextView
    private lateinit var avgText: TextView
    private lateinit var statusText: TextView
    private lateinit var locationManager: LocationManager
    private var riding = false
    private var startTime = 0L
    private var elapsedBefore = 0L
    private var distanceMeters = 0.0
    private var lastLocation: Location? = null
    private var currentSpeed = 0.0
    private var locationUpdates = false

    private val bg = 0xFF10151D.toInt()
    private val panel = 0xFF1B2430.toInt()
    private val white = 0xFFF4F7FA.toInt()
    private val muted = 0xFF9AA9B8.toInt()
    private val accent = 0xFF56D6A0.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        buildUi()
        requestLocation()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(bg); setPadding(dp(10), dp(8), dp(10), dp(8)) }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = label("RID EDECK", 18, white, true)
        header.addView(logo, LinearLayout.LayoutParams(0, dp(42), 1f))
        statusText = label("GPS SEARCHING", 12, muted, true)
        header.addView(statusText)
        left.addView(header)
        map = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/map.html")
        }
        left.addView(map, LinearLayout.LayoutParams(0, 0, 1f).also { it.width = 0 })
        // Reapply map layout weight correctly
        (map.parent as LinearLayout).removeView(map)
        left.addView(map, LinearLayout.LayoutParams(0, 0, 1f))
        root.addView(left, LinearLayout.LayoutParams(0, -1, 6f))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
        val speedPanel = card()
        speedPanel.orientation = LinearLayout.VERTICAL
        speedPanel.gravity = Gravity.CENTER
        speedText = label("0.0", 46, white, true)
        speedPanel.addView(speedText)
        speedPanel.addView(label("MPH", 14, accent, true))
        right.addView(speedPanel, LinearLayout.LayoutParams(-1, 0, 2.5f))

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val distCard = card(); distCard.orientation = LinearLayout.VERTICAL; distCard.gravity = Gravity.CENTER
        distanceText = label("0.00", 24, white, true); distCard.addView(distanceText); distCard.addView(label("MILES", 11, muted, true))
        stats.addView(distCard, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(4), dp(5), dp(4), dp(5)) })
        val timeCard = card(); timeCard.orientation = LinearLayout.VERTICAL; timeCard.gravity = Gravity.CENTER
        elapsedText = label("00:00", 24, white, true); timeCard.addView(elapsedText); timeCard.addView(label("TIME", 11, muted, true))
        stats.addView(timeCard, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(4), dp(5), dp(4), dp(5)) })
        right.addView(stats, LinearLayout.LayoutParams(-1, 0, 1.2f))

        val avgCard = card(); avgCard.orientation = LinearLayout.HORIZONTAL; avgCard.gravity = Gravity.CENTER_VERTICAL
        avgCard.addView(label("AVG SPEED", 12, muted, true), LinearLayout.LayoutParams(0, -2, 1f))
        avgText = label("0.0 mph", 17, white, true); avgCard.addView(avgText)
        right.addView(avgCard, LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val rideButton = button("START RIDE", accent)
        rideButton.setOnClickListener { toggleRide(rideButton) }
        controls.addView(rideButton, LinearLayout.LayoutParams(0, dp(54), 1f).apply { setMargins(dp(4), dp(3), dp(4), dp(3)) })
        right.addView(controls)

        val music = card().apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(5), dp(8), dp(5)) }
        music.addView(label("♫  MEDIA", 12, accent, true))
        music.addView(label("Control your phone's active music app", 11, muted, false))
        val mediaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf("|◀", "▶ / ❚❚", "▶|", "VOL−", "VOL+").forEach { symbol ->
            val b = Button(this).apply { text = symbol; textSize = 12f; setTextColor(white); setBackgroundColor(panel); isAllCaps = false }
            b.setOnClickListener { mediaKey(symbol) }
            mediaRow.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
        music.addView(mediaRow)
        right.addView(music, LinearLayout.LayoutParams(-1, 0, 1.4f).apply { setMargins(dp(4), dp(5), dp(4), dp(2)) })
        root.addView(right, LinearLayout.LayoutParams(0, -1, 4f))
        setContentView(root)
    }

    private fun requestLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 100)
        } else startGps()
    }

    private fun startGps() {
        if (locationUpdates) return
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this)
            locationUpdates = true
            statusText.text = "GPS ACTIVE"
        } catch (_: SecurityException) { statusText.text = "LOCATION PERMISSION NEEDED" }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) startGps()
    }

    override fun onLocationChanged(location: Location) {
        val previous = lastLocation
        if (riding && previous != null) {
            val segment = previous.distanceTo(location)
            if (segment in 0.5f..100f) distanceMeters += segment
        }
        lastLocation = location
        currentSpeed = if (location.hasSpeed()) location.speed.toDouble() else 0.0
        speedText.text = String.format(Locale.US, "%.1f", currentSpeed * 2.236936)
        distanceText.text = String.format(Locale.US, "%.2f", distanceMeters / 1609.344)
        val elapsed = rideElapsed()
        elapsedText.text = formatTime(elapsed)
        val avg = if (elapsed > 0) distanceMeters * 3600.0 / elapsed / 1609.344 else 0.0
        avgText.text = String.format(Locale.US, "%.1f mph", avg)
        map.evaluateJavascript("setPosition(${location.latitude},${location.longitude},${location.bearing})", null)
    }

    private fun toggleRide(button: Button) {
        if (!riding) {
            riding = true; startTime = SystemClock.elapsedRealtime(); button.text = "STOP RIDE"; button.setBackgroundColor(0xFFFF6B6B.toInt())
            lastLocation = null
        } else {
            elapsedBefore += SystemClock.elapsedRealtime() - startTime; riding = false; button.text = "START RIDE"; button.setBackgroundColor(accent)
        }
        elapsedText.text = formatTime(rideElapsed())
    }
    private fun rideElapsed(): Long = elapsedBefore + if (riding) SystemClock.elapsedRealtime() - startTime else 0L
    private fun formatTime(ms: Long): String { val total = ms / 1000; return String.format(Locale.US, "%02d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60) }

    private fun mediaKey(key: String) {
        val event = when (key) { "|◀" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; "▶|" -> KeyEvent.KEYCODE_MEDIA_NEXT; "▶ / ❚❚" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; "VOL−" -> KeyEvent.KEYCODE_VOLUME_DOWN; else -> KeyEvent.KEYCODE_VOLUME_UP }
        val down = KeyEvent(KeyEvent.ACTION_DOWN, event); val up = KeyEvent(KeyEvent.ACTION_UP, event)
        try { (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).dispatchMediaKeyEvent(down); (getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).dispatchMediaKeyEvent(up) } catch (_: Exception) {}
    }
    private fun card() = LinearLayout(this).apply { setBackgroundColor(panel); setPadding(dp(8), dp(5), dp(8), dp(5)) }
    private fun label(text: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply { this.text = text; textSize = size.toFloat(); setTextColor(color); if (bold) setTypeface(null, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; maxLines = 1 }
    private fun button(text: String, color: Int) = Button(this).apply { this.text = text; textSize = 15f; setTextColor(bg); setBackgroundColor(color); isAllCaps = false; setTypeface(null, android.graphics.Typeface.BOLD) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    override fun onPause() { super.onPause(); if (locationUpdates) locationManager.removeUpdates(this); locationUpdates = false }
    override fun onResume() { super.onResume(); if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startGps() }
}
