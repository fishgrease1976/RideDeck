package com.ridedeck.app

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * Full-screen map with: live location + ride trail, destination search, turn-by-turn
 * directions, street/dark styles, and "save this area for offline use".
 */
class MapActivity : Activity() {

    private lateinit var map: RideMap
    private lateinit var music: MusicPanel
    private lateinit var input: EditText
    private lateinit var goBtn: TextView
    private lateinit var voiceBtn: TextView
    private lateinit var voice: VoiceGuide
    private lateinit var suggestions: LinearLayout
    private lateinit var endBtn: TextView
    private lateinit var banner: LinearLayout
    private lateinit var bannerMain: TextView
    private lateinit var bannerSub: TextView
    private lateinit var status: TextView
    private lateinit var speed: TextView

    private val main = Handler(Looper.getMainLooper())
    // bēSPOKE is a bike app: routes always use the bike profile.
    private val bike = true
    private var route: Navigation.Route? = null
    private var dest: Navigation.Place? = null
    private var stepIdx = 0
    private var lastReroute = 0L
    private var busy = false
    private var trailSent = 0
    private var suggestSeq = 0
    private var spokenStep = -1
    private var spokenStage = 0
    private var muteWatcher = false

    private val rideListener = RideTracker.Listener { onRideUpdate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        voice = VoiceGuide(this)
        buildUi()
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        root.setBackgroundColor(Palette.BG)

        map = RideMap(this)
        map.onUserPan = { /* the RECENTER button is always available */ }
        root.addView(map, FrameLayout.LayoutParams(-1, -1))
        // Controls sit in their own layer so they stay clear of the camera cut-out and screen edges.
        val overlay = FrameLayout(this)
        overlay.applySafeInsets(0, 0, 0, 0)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        // ---- top-left: search, mode, back, and the turn-by-turn banner ----
        val top = LinearLayout(this)
        top.orientation = LinearLayout.VERTICAL
        val search = LinearLayout(this)
        search.orientation = LinearLayout.HORIZONTAL
        search.gravity = Gravity.CENTER_VERTICAL

        search.addView(button("◀ BACK", false, 15f) { finish() }, linear(WRAP, dp(44)))

        input = EditText(this)
        input.hint = "Where to?"
        input.setHintTextColor(Palette.MUTED)
        input.setTextColor(Palette.TEXT)
        input.textSize = 14f
        input.background = roundRect(Palette.CARD, 12)
        input.setPadding(dp(12), 0, dp(12), 0)
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.isSingleLine = true
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { startSearch(); true } else false
        }
        search.addView(input, linear(0, dp(44), 1f).also { it.setMargins(dp(6), 0, dp(6), 0) })

        goBtn = button("GO", true, 15f) { startSearch() }
        search.addView(goBtn, linear(WRAP, dp(44)))
        voiceBtn = button(if (voice.enabled) "VOICE ON" else "VOICE OFF", false, 15f) {
            voice.enabled = !voice.enabled
            voiceBtn.text = if (voice.enabled) "VOICE ON" else "VOICE OFF"
        }
        search.addView(voiceBtn, linear(WRAP, dp(44)).also { it.marginStart = dp(6) })
        top.addView(search, linear(MATCH, WRAP))

        // Address suggestions appear here while typing.
        suggestions = LinearLayout(this)
        suggestions.orientation = LinearLayout.VERTICAL
        suggestions.background = roundRect(Palette.CARD, 12)
        suggestions.visibility = View.GONE
        top.addView(suggestions, linear(MATCH, WRAP).also { it.topMargin = dp(6) })

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!muteWatcher) onQueryChanged(s?.toString().orEmpty().trim())
            }
        })

        banner = card()
        banner.visibility = View.GONE
        bannerMain = label("", 24f, Palette.TEXT, true)
        bannerSub = label("", 15f, Palette.MUTED)
        banner.addView(bannerMain)
        banner.addView(bannerSub)
        top.addView(banner, linear(MATCH, WRAP).also { it.topMargin = dp(6) })

        status = label("", 12f, Palette.TEXT, true)
        status.background = roundRect(Palette.CARD, 10)
        status.setPadding(dp(10), dp(6), dp(10), dp(6))
        status.visibility = View.GONE
        top.addView(status, linear(WRAP, WRAP).also { it.topMargin = dp(6) })

        overlay.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.START).also {
            it.setMargins(dp(10), dp(8), dp(10), 0)
        })

        // ---- bottom-left: current speed ----
        speed = label("0.0 mph", 28f, Palette.TEXT, true)
        speed.background = roundRect(Palette.CARD, 12)
        speed.setPadding(dp(14), dp(8), dp(14), dp(8))
        overlay.addView(speed, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).also {
            it.setMargins(dp(10), 0, 0, dp(10))
        })

        // ---- bottom-right: music + map controls ----
        val right = LinearLayout(this)
        right.orientation = LinearLayout.VERTICAL
        music = MusicPanel(this, showVolume = false)
        right.addView(music, linear(MATCH, WRAP))

        val row1 = LinearLayout(this)
        row1.addView(button("RECENTER", false, 15f) { map.recenter() }, linear(0, WRAP, 1f).also { it.marginEnd = dp(4) })
        row1.addView(button("STYLE", false, 15f) {
            map.setStyle(if (map.style == "street") "dark" else "street")
        }, linear(0, WRAP, 1f))
        right.addView(row1, linear(MATCH, WRAP).also { it.topMargin = dp(6) })

        val row2 = LinearLayout(this)
        row2.addView(button("SAVE OFFLINE", false, 15f) { saveOffline() }, linear(0, WRAP, 1f).also { it.marginEnd = dp(4) })
        endBtn = button("END NAV", false, 15f) { endNavigation("") }
        endBtn.visibility = View.GONE
        row2.addView(endBtn, linear(0, WRAP, 1f))
        right.addView(row2, linear(MATCH, WRAP).also { it.topMargin = dp(6) })

        overlay.addView(right, FrameLayout.LayoutParams(dp(290), -2, Gravity.BOTTOM or Gravity.END).also {
            it.setMargins(0, 0, dp(10), dp(10))
        })

        setContentView(root)
    }

    // ---- lifecycle ----

    override fun onStart() {
        super.onStart()
        RideTracker.acquire(this)
        RideTracker.addListener(rideListener)
        map.setPath(RideTracker.path)
        trailSent = RideTracker.path.size
        if (!Perms.hasLocation(this)) Perms.request(this)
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
        main.removeCallbacksAndMessages(null)
        voice.shutdown()
        map.destroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) RideTracker.ensureUpdates(this)
    }

    // ---- location updates ----

    private fun onRideUpdate() {
        speed.text = if (RideTracker.paused) "PAUSED" else String.format(Locale.US, "%.1f mph", RideTracker.speedMph)
        if (RideTracker.hasFix) {
            map.setPosition(RideTracker.lat, RideTracker.lon, RideTracker.bearing)
            updateNavigation()
        }
        val path = RideTracker.path
        if (path.size < trailSent) trailSent = 0
        while (trailSent < path.size) map.appendPoint(path[trailSent++])
    }

    // ---- search + routing ----

    private fun startSearch() {
        val q = input.text.toString().trim()
        if (q.isEmpty() || busy) return
        suggestSeq++
        hideSuggestions()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        if (!RideTracker.hasPosition) {
            showStatus("Waiting for GPS fix…")
            return
        }
        busy = true
        showStatus("Searching…")
        val lat = RideTracker.lat
        val lon = RideTracker.lon
        Thread {
            val place = try { Navigation.search(q, lat, lon) } catch (e: Exception) { null }
            runOnUiThread {
                busy = false
                if (place == null) showStatus("No results (are you online?)") else requestRoute(place, silent = false)
            }
        }.start()
    }

    // ---- address suggestions ----

    private fun onQueryChanged(q: String) {
        main.removeCallbacksAndMessages(SUGGEST_TOKEN)
        suggestSeq++
        if (q.length < 3) {
            hideSuggestions()
            return
        }
        val id = suggestSeq
        val lat = RideTracker.lat
        val lon = RideTracker.lon
        // Wait a moment after the last keystroke so we don't query on every letter.
        main.postAtTime({
            Thread {
                val list = try { Navigation.suggest(q, lat, lon) } catch (e: Exception) { emptyList() }
                runOnUiThread { if (id == suggestSeq) showSuggestions(list) }
            }.start()
        }, SUGGEST_TOKEN, SystemClock.uptimeMillis() + 350)
    }

    private fun showSuggestions(list: List<Navigation.Place>) {
        suggestions.removeAllViews()
        if (list.isEmpty()) {
            suggestions.visibility = View.GONE
            return
        }
        for (place in list.take(5)) {
            val away = if (RideTracker.hasPosition)
                "  ·  " + Navigation.format(Navigation.distance(RideTracker.lat, RideTracker.lon, place.lat, place.lon))
            else ""
            val row = label(place.name + away, 15f, Palette.TEXT)
            row.maxLines = 1
            row.ellipsize = TextUtils.TruncateAt.END
            row.setPadding(dp(14), dp(11), dp(14), dp(11))
            row.setOnClickListener { chooseSuggestion(place) }
            suggestions.addView(row, linear(MATCH, WRAP))
        }
        suggestions.visibility = View.VISIBLE
    }

    private fun hideSuggestions() {
        main.removeCallbacksAndMessages(SUGGEST_TOKEN)
        suggestions.removeAllViews()
        suggestions.visibility = View.GONE
    }

    private fun chooseSuggestion(place: Navigation.Place) {
        suggestSeq++
        hideSuggestions()
        muteWatcher = true
        input.setText(place.name)
        input.setSelection(input.text.length)
        muteWatcher = false
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        requestRoute(place, silent = false)
    }

    private fun requestRoute(place: Navigation.Place, silent: Boolean) {
        if (!RideTracker.hasPosition) {
            showStatus("Waiting for GPS fix…")
            return
        }
        if (!silent) showStatus("Finding route…")
        val fromLat = RideTracker.lat
        val fromLon = RideTracker.lon
        val useBike = bike
        Thread {
            val r = try { Navigation.route(useBike, fromLat, fromLon, place.lat, place.lon) } catch (e: Exception) { null }
            runOnUiThread {
                if (r == null) {
                    if (!silent) showStatus("No route found (are you online?)")
                    return@runOnUiThread
                }
                dest = place
                route = r
                stepIdx = 0
                spokenStep = -1
                spokenStage = 0
                if (!silent) voice.speak(String.format(Locale.US, "Route ready. %.1f miles.", r.distM / 1609.344))
                lastReroute = SystemClock.elapsedRealtime()
                hideStatus()
                map.showRoute(r.coords)
                map.setDestination(place.lat, place.lon)
                endBtn.visibility = View.VISIBLE
                updateNavigation()
                if (!silent) {
                    map.fitRoute()
                    // Show the whole route for a moment, then follow the rider again.
                    main.postDelayed({ map.recenter() }, 3000)
                }
            }
        }.start()
    }

    private fun updateNavigation() {
        val r = route ?: return
        val steps = r.steps
        if (!RideTracker.hasFix) return
        val lat = RideTracker.lat
        val lon = RideTracker.lon

        // Off route? Re-route from here (at most every 10 s).
        var nearest = Double.MAX_VALUE
        for (c in r.coords) {
            val d = Navigation.distance(lat, lon, c[0], c[1])
            if (d < nearest) nearest = d
        }
        val now = SystemClock.elapsedRealtime()
        if (nearest > 80 && now - lastReroute > 10_000) {
            lastReroute = now
            voice.speak("Rerouting")
            dest?.let { requestRoute(it, silent = true) }
        }

        if (steps.size < 2) {
            showBanner("Follow the route", "")
            return
        }
        fun distTo(i: Int) = Navigation.distance(lat, lon, steps[i].lat, steps[i].lon)

        // Advance past maneuvers we've reached (but never past the final "arrive" step).
        while (stepIdx + 1 < steps.size - 1 && distTo(stepIdx + 1) < 25) stepIdx++
        val nextIdx = stepIdx + 1
        if (nextIdx == steps.size - 1 && distTo(nextIdx) < 25) {
            endNavigation("You have arrived")
            return
        }
        // Short spoken prompts: one about a quarter mile out, one right before the turn.
        val dNext = distTo(nextIdx)
        if (nextIdx != spokenStep) {
            spokenStep = nextIdx
            spokenStage = 0
        }
        val phrase = steps[nextIdx].text.replace(" onto ", " on ")
        if (dNext < 90) {
            if (spokenStage < 2) { voice.speak(phrase); spokenStage = 2 }
        } else if (dNext < 420 && spokenStage < 1) {
            voice.speak("In a quarter mile, " + phrase.replaceFirstChar { it.lowercase() })
            spokenStage = 1
        }
        var remaining = distTo(nextIdx)
        for (i in nextIdx until steps.size) remaining += steps[i].distM
        showBanner(
            "${Navigation.format(distTo(nextIdx))}  ·  ${steps[nextIdx].text}",
            "${Navigation.format(remaining)} remaining"
        )
    }

    private fun showBanner(mainText: String, sub: String) {
        banner.visibility = View.VISIBLE
        bannerMain.text = mainText
        bannerSub.text = sub
        bannerSub.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun endNavigation(message: String) {
        route = null
        dest = null
        map.clearRoute()
        map.clearDestination()
        banner.visibility = View.GONE
        endBtn.visibility = View.GONE
        if (message.isEmpty()) hideStatus() else { showStatus(message); voice.speak(message) }
    }

    // ---- offline ----

    private fun saveOffline() {
        if (busy) return
        map.getView { v ->
            busy = true
            val style = map.style
            showStatus("Saving map…")
            Thread {
                val n = MapCache.downloadArea(applicationContext, style, v[0], v[1], v[2], v[3], v[4].toInt()) { done, total ->
                    runOnUiThread { showStatus("Saving map… $done / $total") }
                }
                runOnUiThread {
                    busy = false
                    if (n < 0) showStatus("Area too large. Zoom in and try again.")
                    else showStatus("Saved $n tiles for offline use")
                }
            }.start()
        }
    }

    private fun showStatus(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    private fun hideStatus() {
        status.visibility = View.GONE
    }

    companion object {
        private val SUGGEST_TOKEN = Any()
    }
}
