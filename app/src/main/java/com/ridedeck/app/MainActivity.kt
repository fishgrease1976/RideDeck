package com.ridedeck.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.util.Locale

/** Landscape dashboard: map on the left; speed, stats, ride button and now-playing on the right. */
class MainActivity : Activity() {

    private lateinit var map: RideMap
    private lateinit var music: MusicPanel
    private lateinit var speedText: TextView
    private lateinit var distanceText: TextView
    private lateinit var elapsedText: TextView
    private lateinit var avgText: TextView
    private lateinit var statusText: TextView
    private lateinit var rideButton: TextView
    private var pendingStart = false
    private var trailSent = 0

    private val rideListener = RideTracker.Listener { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        buildUi()
    }

    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.HORIZONTAL
        root.setBackgroundColor(Palette.BG)
        root.setPadding(dp(10), dp(8), dp(10), dp(8))

        // ---- left: header + map ----
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val logo = label("RIDEDECK", 18f, Palette.TEXT, true)
        header.addView(logo, linear(0, dp(42), 1f))
        statusText = label("GPS SEARCHING", 12f, Palette.MUTED, true)
        header.addView(statusText, linear(WRAP, WRAP).also { it.marginEnd = dp(10) })
        header.addView(button("MAP + NAV") {
            startActivity(Intent(this, MapActivity::class.java))
        }, linear(WRAP, dp(38)))
        left.addView(header, linear(MATCH, WRAP))

        // Tapping the preview map opens the full-screen map.
        map = RideMap(this)
        val mapFrame = FrameLayout(this)
        mapFrame.addView(map, FrameLayout.LayoutParams(-1, -1))
        val tapCatcher = View(this)
        tapCatcher.setOnClickListener { startActivity(Intent(this, MapActivity::class.java)) }
        mapFrame.addView(tapCatcher, FrameLayout.LayoutParams(-1, -1))
        left.addView(mapFrame, linear(MATCH, 0, 1f))
        root.addView(left, linear(0, MATCH, 6f))

        // ---- right: stats, ride button, music ----
        val right = LinearLayout(this)
        right.orientation = LinearLayout.VERTICAL
        right.setPadding(dp(8), 0, 0, 0)

        val speedCard = rectCard()
        speedCard.gravity = Gravity.CENTER
        speedText = label("0.0", 46f, Palette.TEXT, true)
        speedText.gravity = Gravity.CENTER
        speedCard.addView(speedText)
        speedCard.addView(label("MPH", 14f, Palette.ACCENT, true).also { it.gravity = Gravity.CENTER })
        right.addView(speedCard, linear(MATCH, 0, 2.2f))

        val stats = LinearLayout(this)
        stats.orientation = LinearLayout.HORIZONTAL
        val distCard = rectCard()
        distCard.gravity = Gravity.CENTER
        distanceText = label("0.00", 24f, Palette.TEXT, true)
        distCard.addView(distanceText)
        distCard.addView(label("MILES", 11f, Palette.MUTED, true))
        stats.addView(distCard, linear(0, MATCH, 1f).also { it.setMargins(dp(4), dp(5), dp(4), dp(5)) })
        val timeCard = rectCard()
        timeCard.gravity = Gravity.CENTER
        elapsedText = label("00:00:00", 24f, Palette.TEXT, true)
        timeCard.addView(elapsedText)
        timeCard.addView(label("TIME", 11f, Palette.MUTED, true))
        stats.addView(timeCard, linear(0, MATCH, 1f).also { it.setMargins(dp(4), dp(5), dp(4), dp(5)) })
        right.addView(stats, linear(MATCH, 0, 1.1f))

        val avgCard = rectCard()
        avgCard.orientation = LinearLayout.HORIZONTAL
        avgCard.gravity = Gravity.CENTER_VERTICAL
        avgCard.addView(label("AVG SPEED", 12f, Palette.MUTED, true), linear(0, WRAP, 1f))
        avgText = label("0.0 mph", 17f, Palette.TEXT, true)
        avgCard.addView(avgText)
        right.addView(avgCard, linear(MATCH, dp(44)).also { it.setMargins(dp(4), dp(2), dp(4), dp(4)) })

        rideButton = button("START RIDE", true) { toggleRide() }
        rideButton.textSize = 15f
        right.addView(rideButton, linear(MATCH, dp(48)).also { it.setMargins(dp(4), dp(2), dp(4), dp(4)) })

        music = MusicPanel(this, showVolume = true)
        right.addView(music, linear(MATCH, WRAP).also { it.setMargins(dp(4), dp(2), dp(4), dp(2)) })

        root.addView(right, linear(0, MATCH, 4f))
        setContentView(root)
    }

    private fun rectCard(): LinearLayout {
        val c = card()
        c.setPadding(dp(8), dp(5), dp(8), dp(5))
        return c
    }

    // ---- lifecycle ----

    override fun onStart() {
        super.onStart()
        RideTracker.acquire(this)
        RideTracker.addListener(rideListener)
        map.setPath(RideTracker.path)
        trailSent = RideTracker.path.size
        if (!Perms.hasLocation(this)) Perms.request(this)
        render()
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        music.refresh()
    }

    override fun onPause() {
        map.onPause()
        super.onPause()
    }

    override fun onStop() {
        RideTracker.removeListener(rideListener)
        RideTracker.release()
        super.onStop()
    }

    override fun onDestroy() {
        map.destroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == Perms.REQUEST && Perms.hasLocation(this)) {
            RideTracker.ensureUpdates(this)
            if (pendingStart) {
                pendingStart = false
                beginRide()
            }
        } else {
            pendingStart = false
        }
        render()
    }

    // ---- ride control ----

    private fun toggleRide() {
        if (RideTracker.riding) {
            RideTracker.stopRide()
            stopService(Intent(this, RideService::class.java))
        } else if (Perms.hasLocation(this)) {
            beginRide()
        } else {
            pendingStart = true
            Perms.request(this)
        }
        render()
    }

    private fun beginRide() {
        map.clearPath()
        trailSent = 0
        RideTracker.startRide(this)
        // Keeps GPS recording alive if the screen turns off or you switch to your music app.
        ContextCompat.startForegroundService(this, Intent(this, RideService::class.java))
        render()
    }

    // ---- display ----

    private fun render() {
        val riding = RideTracker.riding
        rideButton.text = if (riding) "STOP RIDE" else "START RIDE"
        rideButton.background = roundRect(if (riding) Palette.DANGER else Palette.ACCENT, 12)

        statusText.text = when {
            !Perms.hasLocation(this) -> "LOCATION PERMISSION NEEDED"
            RideTracker.hasFix -> "GPS ACTIVE"
            else -> "GPS SEARCHING"
        }
        speedText.text = String.format(Locale.US, "%.1f", RideTracker.speedMph)
        distanceText.text = String.format(Locale.US, "%.2f", RideTracker.distanceMiles)
        val t = RideTracker.elapsedSec
        elapsedText.text = String.format(Locale.US, "%02d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
        avgText.text = String.format(Locale.US, "%.1f mph", RideTracker.avgMph)

        if (RideTracker.hasFix) {
            map.setPosition(RideTracker.lat, RideTracker.lon, RideTracker.bearing)
        }
        // Only new, filtered trail points are sent, so standing still doesn't grow the line.
        val path = RideTracker.path
        if (path.size < trailSent) trailSent = 0
        while (trailSent < path.size) map.appendPoint(path[trailSent++])
    }
}
