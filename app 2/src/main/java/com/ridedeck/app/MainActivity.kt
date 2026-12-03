package com.ridedeck.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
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
    private lateinit var pauseButton: TextView
    private lateinit var mphLabel: TextView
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
        root.applySafeInsets(dp(22), dp(10), dp(20), dp(10))

        // ---- left: header + map ----
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val logo = label("bēSPOKE", 18f, Palette.TEXT, true)
        logo.gravity = Gravity.CENTER_VERTICAL
        logo.letterSpacing = 0.04f
        header.addView(logo, linear(WRAP, MATCH).also { it.marginStart = dp(16) })
        // Small version number, so you can tell which build is installed.
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        val ver = label("v$version", 12f, Palette.MUTED)
        ver.gravity = Gravity.CENTER_VERTICAL
        header.addView(ver, linear(0, MATCH, 1f).also { it.marginStart = dp(8) })
        statusText = label("GPS SEARCHING", 15f, Palette.MUTED, true)
        header.addView(statusText, linear(WRAP, WRAP).also { it.marginEnd = dp(12) })
        header.addView(button("RIDES", false, 18f) {
            startActivity(Intent(this, RidesActivity::class.java))
        }, linear(WRAP, dp(48)).also { it.marginEnd = dp(8) })
        header.addView(button("MAP + NAV", false, 18f) {
            startActivity(Intent(this, MapActivity::class.java))
        }, linear(WRAP, dp(48)))
        left.addView(header, linear(MATCH, dp(54)))

        // Tapping the preview map opens the full-screen map.
        map = RideMap(this)
        val mapFrame = FrameLayout(this)
        mapFrame.addView(map, FrameLayout.LayoutParams(-1, -1))
        val tapCatcher = View(this)
        tapCatcher.setOnClickListener { startActivity(Intent(this, MapActivity::class.java)) }
        mapFrame.addView(tapCatcher, FrameLayout.LayoutParams(-1, -1))
        left.addView(mapFrame, linear(MATCH, 0, 1f))
        root.addView(left, linear(0, MATCH, 6f))

        // ---- right: stats, ride button, music. Everything is weighted and auto-sized,
        // so it fills the screen cleanly on 16:9 and on longer phone screens alike. ----
        val right = LinearLayout(this)
        right.orientation = LinearLayout.VERTICAL
        right.setPadding(dp(10), 0, 0, 0)

        val speedCard = rectCard()
        speedCard.gravity = Gravity.CENTER
        speedText = label("0.0", 60f, Palette.TEXT, true)
        speedText.gravity = Gravity.CENTER
        speedText.autoSize(40, 120)
        speedCard.addView(speedText, linear(MATCH, 0, 3f))
        mphLabel = label("MPH", 18f, Palette.ACCENT, true)
        mphLabel.gravity = Gravity.CENTER
        speedCard.addView(mphLabel, linear(MATCH, WRAP))
        right.addView(speedCard, linear(MATCH, 0, 2.6f))

        val stats = LinearLayout(this)
        stats.orientation = LinearLayout.HORIZONTAL
        distanceText = label("0.00", 30f, Palette.TEXT, true)
        elapsedText = label("00:00:00", 30f, Palette.TEXT, true)
        stats.addView(statCard(distanceText, "MILES"), linear(0, MATCH, 1f).also { it.setMargins(0, dp(6), dp(5), dp(6)) })
        stats.addView(statCard(elapsedText, "TIME"), linear(0, MATCH, 1.25f).also { it.setMargins(dp(5), dp(6), 0, dp(6)) })
        right.addView(stats, linear(MATCH, 0, 1.7f))

        val avgCard = rectCard()
        avgCard.orientation = LinearLayout.HORIZONTAL
        avgCard.gravity = Gravity.CENTER_VERTICAL
        val avgLabel = label("AVG SPEED", 15f, Palette.MUTED, true)
        avgLabel.gravity = Gravity.CENTER_VERTICAL
        avgCard.addView(avgLabel, linear(0, MATCH, 1f))
        avgText = label("0.0 mph", 22f, Palette.TEXT, true)
        avgText.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        avgText.autoSize(14, 30)
        avgCard.addView(avgText, linear(0, MATCH, 1f))
        right.addView(avgCard, linear(MATCH, 0, 0.95f))

        // PAUSE appears next to STOP RIDE once a ride is running.
        val rideRow = LinearLayout(this)
        rideRow.orientation = LinearLayout.HORIZONTAL
        pauseButton = button("PAUSE", false, 17f) { RideTracker.togglePause() }
        pauseButton.visibility = View.GONE
        rideRow.addView(pauseButton, linear(0, MATCH, 1f).also { it.marginEnd = dp(6) })
        rideButton = button("START RIDE", true, 17f) { toggleRide() }
        rideRow.addView(rideButton, linear(0, MATCH, 1.2f))
        right.addView(rideRow, linear(MATCH, 0, 1.05f).also { it.setMargins(0, dp(6), 0, dp(6)) })

        music = MusicPanel(this, showVolume = true)
        right.addView(music, linear(MATCH, WRAP))

        root.addView(right, linear(0, MATCH, 4.4f))
        setContentView(root)
    }

    private fun statCard(value: TextView, caption: String): LinearLayout {
        val c = rectCard()
        c.gravity = Gravity.CENTER
        value.gravity = Gravity.CENTER
        value.autoSize(16, 48)
        c.addView(value, linear(MATCH, 0, 3f))
        val cap = label(caption, 14f, Palette.MUTED, true)
        cap.gravity = Gravity.CENTER
        cap.autoSize(11, 18)
        c.addView(cap, linear(MATCH, 0, 1.3f))
        return c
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
            val points = ArrayList(RideTracker.path)
            val miles = RideTracker.distanceMiles
            RideTracker.stopRide()
            val seconds = RideTracker.elapsedSec
            stopService(Intent(this, RideService::class.java))
            Thread {
                val saved = RideStore.save(applicationContext, points, miles, seconds)
                runOnUiThread {
                    if (saved == null) {
                        Toast.makeText(this, "Ride too short to save.", Toast.LENGTH_LONG).show()
                    } else if (!isFinishing && !isDestroyed) {
                        // Already saved under a date-based name; this lets you give it a better one.
                        promptText("Name this ride", saved.name, "SAVE") { text ->
                            Thread { RideStore.rename(saved, text) }.start()
                            Toast.makeText(this, "Ride saved. See RIDES.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }.start()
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

        val paused = RideTracker.paused
        pauseButton.visibility = if (riding) View.VISIBLE else View.GONE
        pauseButton.text = if (paused) "RESUME" else "PAUSE"
        pauseButton.setTextColor(if (paused) Palette.BG else Palette.ACCENT)
        pauseButton.background = roundRect(if (paused) Palette.WARN else Palette.CARD_ALT, 12)
        mphLabel.text = when {
            paused && RideTracker.autoPaused -> "AUTO-PAUSED"
            paused -> "PAUSED"
            else -> "MPH"
        }
        mphLabel.setTextColor(if (paused) Palette.WARN else Palette.ACCENT)

        statusText.text = when {
            !Perms.hasLocation(this) -> "LOCATION PERMISSION NEEDED"
            RideTracker.hasFix -> "GPS ACTIVE"
            else -> "GPS SEARCHING"
        }
        // Green when GPS is locked on, red when it isn't (searching, or no permission).
        statusText.setTextColor(if (Perms.hasLocation(this) && RideTracker.hasFix) Palette.ACCENT else Palette.DANGER)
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
