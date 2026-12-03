package com.ridedeck.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * Single source of truth for GPS + ride statistics, shared by the dashboard and the
 * full-screen map. Location updates run while at least one screen is visible or a ride
 * is in progress (the ride itself is kept alive in the background by [RideService]).
 */
object RideTracker {

    /** A beep sounds each time this many miles are completed during a ride. */
    const val BEEP_EVERY_MILES = 5.0

    /** The ride pauses by itself after being stopped this long, and resumes when you move. */
    const val AUTO_PAUSE_MS = 15_000L
    private const val STOPPED_BELOW_MPH = 1.0
    private const val MOVING_ABOVE_MPH = 2.0

    fun interface Listener {
        fun onRideUpdate()
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<Listener>()

    private var lm: LocationManager? = null
    private var updatesRequested = false
    private var refs = 0
    private var lastFixAt = 0L
    private var lastRideLoc: Location? = null
    private var activeSince = 0L      // when the current un-paused stretch began
    private var accumulatedMs = 0L     // moving time from earlier stretches
    private var stoppedSince = 0L      // 0 = not currently stopped
    private var movingFixes = 0
    private var segment = 0
    private var nextBeepAt = BEEP_EVERY_MILES

    var riding = false
        private set
    var manualPaused = false
        private set
    var autoPaused = false
        private set

    /** True while the ride clock and distance are on hold (by you or automatically). */
    val paused: Boolean get() = riding && (manualPaused || autoPaused)
    var hasFix = false
        private set
    var lat = 0.0
        private set
    var lon = 0.0
        private set
    var bearing = 0f
        private set
    var speedMph = 0.0
        private set
    var distanceMiles = 0.0
        private set

    /** Recorded ride track as [lat, lon, timeMs, altitude, segment] per point. */
    val path = ArrayList<DoubleArray>()

    /** True once we know roughly where we are, even from a last-known fix before GPS locks. */
    val hasPosition: Boolean get() = hasFix || lat != 0.0 || lon != 0.0

    val elapsedSec: Long
        get() {
            val ms = if (riding && !paused) accumulatedMs + (SystemClock.elapsedRealtime() - activeSince) else accumulatedMs
            return ms / 1000
        }

    val avgMph: Double
        get() = if (elapsedSec > 0) distanceMiles / (elapsedSec / 3600.0) else 0.0

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onLocation(location)
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private val tick = object : Runnable {
        override fun run() {
            if (hasFix && SystemClock.elapsedRealtime() - lastFixAt > 8000) {
                hasFix = false
                speedMph = 0.0
            }
            checkAutoPause()
            notifyListeners()
            if (refs > 0) main.postDelayed(this, 1000)
        }
    }

    fun addListener(l: Listener) {
        listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    private fun notifyListeners() {
        listeners.toList().forEach { it.onRideUpdate() }
    }

    /** Call from onStart. Pair with [release] in onStop. */
    fun acquire(ctx: Context) {
        refs++
        ensureUpdates(ctx)
    }

    fun release() {
        if (refs > 0) refs--
        if (refs == 0) stopUpdates()
    }

    /** Safe to call repeatedly, e.g. after the location permission has just been granted. */
    fun ensureUpdates(ctx: Context) {
        if (updatesRequested || refs == 0) return
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = ctx.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            lm = manager
            updatesRequested = true
            manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let {
                lat = it.latitude
                lon = it.longitude
            }
            main.removeCallbacks(tick)
            main.post(tick)
        } catch (e: SecurityException) {
            updatesRequested = false
        } catch (e: IllegalArgumentException) {
            // No GPS provider on this device.
            updatesRequested = false
        }
    }

    private fun stopUpdates() {
        lm?.removeUpdates(listener)
        lm = null
        updatesRequested = false
        hasFix = false
        speedMph = 0.0
        main.removeCallbacks(tick)
    }

    fun startRide(ctx: Context) {
        distanceMiles = 0.0
        nextBeepAt = BEEP_EVERY_MILES
        accumulatedMs = 0L
        path.clear()
        lastRideLoc = null
        activeSince = SystemClock.elapsedRealtime()
        manualPaused = false
        autoPaused = false
        stoppedSince = 0L
        movingFixes = 0
        segment = 0
        riding = true
        acquire(ctx) // the ride itself holds a reference so GPS stays on in the background
        notifyListeners()
    }

    fun stopRide() {
        if (!riding) return
        if (!paused) accumulatedMs += SystemClock.elapsedRealtime() - activeSince
        riding = false
        manualPaused = false
        autoPaused = false
        release()
        notifyListeners()
    }

    // ---- pausing ----

    /** Pause button: puts the ride on hold until [resumeManually]. */
    fun pauseManually() {
        if (!riding || paused) return
        holdClock(0L)
        manualPaused = true
        notifyListeners()
    }

    /** Resume button: works for both a manual pause and an automatic one. */
    fun resumeManually() {
        if (!paused) return
        resumeClock()
        notifyListeners()
    }

    fun togglePause() {
        if (paused) resumeManually() else pauseManually()
    }

    /** Stops the ride clock. [stoppedFor] is time already spent standing still, not counted as riding. */
    private fun holdClock(stoppedFor: Long) {
        val now = SystemClock.elapsedRealtime()
        accumulatedMs += maxOf(0L, now - activeSince - stoppedFor)
    }

    private fun resumeClock() {
        manualPaused = false
        autoPaused = false
        activeSince = SystemClock.elapsedRealtime()
        stoppedSince = activeSince // gives 15 s of grace if you are still standing still
        movingFixes = 0
        lastRideLoc = null         // don't count the gap as distance
        segment++                  // the saved GPX starts a new track segment
    }

    private fun checkAutoPause() {
        if (!riding || paused || stoppedSince == 0L) return
        val now = SystemClock.elapsedRealtime()
        if (now - stoppedSince >= AUTO_PAUSE_MS) {
            holdClock(now - stoppedSince)
            autoPaused = true
            movingFixes = 0
        }
    }

    private fun onLocation(l: Location) {
        hasFix = true
        lastFixAt = SystemClock.elapsedRealtime()
        lat = l.latitude
        lon = l.longitude
        if (l.hasBearing()) bearing = l.bearing
        val rawMph = if (l.hasSpeed()) l.speed * 2.23694 else 0.0
        speedMph = if (rawMph < 0.5) 0.0 else rawMph

        if (riding && !manualPaused) {
            if (autoPaused) {
                // Two quick fixes at walking pace or faster count as "moving again".
                movingFixes = if (l.hasSpeed() && rawMph >= MOVING_ABOVE_MPH) movingFixes + 1 else 0
                if (movingFixes >= 2) resumeClock()
            } else if (l.hasSpeed() && rawMph < STOPPED_BELOW_MPH) {
                if (stoppedSince == 0L) stoppedSince = SystemClock.elapsedRealtime()
                checkAutoPause()
            } else {
                stoppedSince = 0L
            }
        }

        if (riding && !paused && l.accuracy <= 30f) {
            val last = lastRideLoc
            if (last == null) {
                lastRideLoc = l
                path.add(doubleArrayOf(l.latitude, l.longitude, l.time.toDouble(), if (l.hasAltitude()) l.altitude else 0.0, segment.toDouble()))
            } else {
                val d = last.distanceTo(l)
                if (d >= 3f) {
                    distanceMiles += d / 1609.344
                    if (distanceMiles >= nextBeepAt) {
                        while (distanceMiles >= nextBeepAt) nextBeepAt += BEEP_EVERY_MILES
                        beep()
                    }
                    path.add(doubleArrayOf(l.latitude, l.longitude, l.time.toDouble(), if (l.hasAltitude()) l.altitude else 0.0, segment.toDouble()))
                    lastRideLoc = l
                }
            }
        }
        notifyListeners()
    }

    /** One short beep on the music stream, so it is heard over whatever is playing. */
    private fun beep() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 500)
            main.postDelayed({ tone.release() }, 800)
        } catch (e: RuntimeException) {
            // The device couldn't start the tone generator; skip the beep.
        }
    }
}
