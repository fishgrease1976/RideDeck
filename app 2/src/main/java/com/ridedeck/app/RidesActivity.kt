package com.ridedeck.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saved rides: shows each one and lets you share the GPX file or delete it. */
class RidesActivity : Activity() {

    private lateinit var list: LinearLayout
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Palette.BG)
        root.applySafeInsets(dp(22), dp(10), dp(20), dp(10))

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.addView(button("◀ BACK", false, 16f) { finish() }, linear(WRAP, dp(46)))
        val title = label("SAVED RIDES", 22f, Palette.TEXT, true)
        header.addView(title, linear(WRAP, WRAP).also { it.marginStart = dp(16) })
        root.addView(header, linear(MATCH, dp(54)))

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.addView(list)
        root.addView(scroll, linear(MATCH, 0, 1f))
        setContentView(root)
        refresh()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun refresh() {
        list.removeAllViews()
        val rides = RideStore.list(this)
        if (rides.isEmpty()) {
            val empty = label("No saved rides yet. Press START RIDE, then STOP RIDE, and the ride is saved here.", 16f, Palette.MUTED)
            empty.setPadding(0, dp(16), 0, 0)
            list.addView(empty, linear(MATCH, WRAP))
            return
        }
        val dateFmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        for (e in rides) {
            val row = card()
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL

            val text = LinearLayout(this)
            text.orientation = LinearLayout.VERTICAL
            val nameView = label(e.name, 17f, Palette.TEXT, true)
            nameView.maxLines = 1
            nameView.ellipsize = android.text.TextUtils.TruncateAt.END
            text.addView(nameView)
            val t = e.seconds
            val time = String.format(Locale.US, "%d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
            text.addView(
                label(
                    String.format(Locale.US, "%s  ·  %.2f mi  ·  %s  ·  %.1f mph avg", dateFmt.format(Date(e.startedMs)), e.miles, time, e.avgMph),
                    14f, Palette.MUTED
                )
            )
            row.addView(text, linear(0, WRAP, 1f))

            row.addView(button("SHARE", false, 14f) { share(e) }, linear(WRAP, dp(44)).also { it.marginStart = dp(8) })
            row.addView(button("RENAME", false, 14f) {
                promptText("Rename ride", e.name, "SAVE") { text ->
                    Thread {
                        RideStore.rename(e, text)
                        runOnUiThread { if (!isDestroyed) refresh() }
                    }.start()
                }
            }, linear(WRAP, dp(44)).also { it.marginStart = dp(8) })
            val del = button("DELETE", false, 14f) {}
            del.setOnClickListener {
                if (del.tag == true) {
                    RideStore.delete(e)
                    refresh()
                } else {
                    // First tap asks, second tap deletes.
                    del.tag = true
                    del.text = "SURE?"
                    main.postDelayed({ if (del.isAttachedToWindow) { del.tag = false; del.text = "DELETE" } }, 3000)
                }
            }
            row.addView(del, linear(WRAP, dp(44)).also { it.marginStart = dp(8) })
            list.addView(row, linear(MATCH, WRAP).also { it.bottomMargin = dp(8) })
        }
    }

    private fun share(e: RideStore.Entry) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", e.file)
        val send = Intent(Intent.ACTION_SEND)
        send.type = "application/gpx+xml"
        send.putExtra(Intent.EXTRA_STREAM, uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Share ride"))
    }
}
