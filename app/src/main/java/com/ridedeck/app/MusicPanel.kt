package com.ridedeck.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar

/**
 * "Now playing" card: album art, title, artist, progress and transport controls for whatever
 * app is playing music. Shows an enable button until notification access is granted.
 */
class MusicPanel(context: Context, showVolume: Boolean) : LinearLayout(context) {

    private val art = ImageView(context)
    private val title = context.label("Nothing playing", 16f, Palette.TEXT, true)
    private val artist = context.label("", 13f, Palette.MUTED)
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal)
    private val playBtn = context.button("▶", size = 15f) { NowPlaying.playPause() }
    private val infoRow = LinearLayout(context)
    private val accessRow = LinearLayout(context)

    private val stateListener: (NowPlaying.State) -> Unit = { render(it) }

    init {
        orientation = VERTICAL
        background = context.roundRect(Palette.CARD, 14)
        setPadding(context.dp(8), context.dp(6), context.dp(8), context.dp(6))

        // Shown until the user grants notification access, which Android requires before any
        // app may see what another app is playing.
        accessRow.orientation = VERTICAL
        val msg = context.label("Allow notification access to see what's playing", 14f, Palette.TEXT, true)
        accessRow.addView(msg, linear(MATCH, WRAP))
        val btns = LinearLayout(context)
        btns.orientation = HORIZONTAL
        btns.addView(context.button("ENABLE", true, 14f) {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }, linear(0, WRAP, 1f).also { it.marginEnd = context.dp(6) })
        btns.addView(context.button("APP INFO", false, 14f) {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }, linear(0, WRAP, 1f))
        accessRow.addView(btns, linear(MATCH, WRAP).also { it.topMargin = context.dp(6) })
        accessRow.addView(
            context.label("Switch greyed out? Tap APP INFO, then the ⋮ menu, then Allow restricted settings.", 11f, Palette.MUTED),
            linear(MATCH, WRAP).also { it.topMargin = context.dp(4) }
        )
        addView(accessRow, linear(MATCH, WRAP))

        // Album art + track text. Tapping opens the music app.
        infoRow.orientation = HORIZONTAL
        infoRow.gravity = Gravity.CENTER_VERTICAL
        art.scaleType = ImageView.ScaleType.CENTER_CROP
        art.background = context.roundRect(Palette.CARD_ALT, 8)
        art.clipToOutline = true
        art.outlineProvider = ViewOutlineProvider.BACKGROUND
        infoRow.addView(art, linear(context.dp(38), context.dp(38)))
        val text = LinearLayout(context)
        text.orientation = VERTICAL
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        artist.maxLines = 1
        artist.ellipsize = TextUtils.TruncateAt.END
        text.addView(title)
        text.addView(artist)
        infoRow.addView(text, linear(0, WRAP, 1f).also { it.marginStart = context.dp(8) })
        infoRow.setOnClickListener { NowPlaying.openSource() }
        addView(infoRow, linear(MATCH, WRAP))

        progress.max = 1000
        progress.progressTintList = android.content.res.ColorStateList.valueOf(Palette.ACCENT)
        addView(progress, linear(MATCH, context.dp(4)).also { it.topMargin = context.dp(4) })

        val controls = LinearLayout(context)
        controls.orientation = HORIZONTAL
        controls.gravity = Gravity.CENTER
        fun add(v: View) {
            v.setPadding(context.dp(4), context.dp(8), context.dp(4), context.dp(8))
            controls.addView(v, linear(0, WRAP, 1f).also { it.setMargins(context.dp(2), 0, context.dp(2), 0) })
        }
        add(context.button("|◀", size = 15f) { NowPlaying.previous() })
        add(playBtn)
        add(context.button("▶|", size = 15f) { NowPlaying.next() })
        if (showVolume) {
            add(context.button("VOL−", size = 15f) { NowPlaying.volume(false) })
            add(context.button("VOL+", size = 15f) { NowPlaying.volume(true) })
        }
        addView(controls, linear(MATCH, WRAP).also { it.topMargin = context.dp(4) })
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        NowPlaying.retain(context, stateListener)
    }

    override fun onDetachedFromWindow() {
        NowPlaying.release(stateListener)
        super.onDetachedFromWindow()
    }

    /** Call from onResume so the card updates right after the user grants access. */
    fun refresh() {
        NowPlaying.refresh()
    }

    private fun render(s: NowPlaying.State) {
        val access = NowPlaying.hasAccess(context)
        accessRow.visibility = if (access) GONE else VISIBLE
        infoRow.visibility = if (access) VISIBLE else GONE
        title.text = when {
            !s.hasSession -> "Nothing playing"
            !s.title.isNullOrBlank() -> s.title
            else -> "Playing in " + (s.source ?: "a music app")
        }
        artist.text = if (s.hasSession) (s.artist ?: "") else NowPlaying.lastAppLabel()?.let { "Tap ▶ to resume $it" } ?: "Start music in any app"
        if (s.art != null) art.setImageBitmap(s.art) else art.setImageDrawable(null)
        playBtn.text = if (s.playing) "❚❚" else "▶"
        progress.progress = if (s.durationMs > 0) (s.positionMs * 1000 / s.durationMs).toInt() else 0
    }
}
