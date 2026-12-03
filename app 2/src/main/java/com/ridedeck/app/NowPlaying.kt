package com.ridedeck.app

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap

/**
 * Follows whatever music app is currently playing (Spotify, YouTube Music, a podcast app, ...)
 * through Android's media-session API and lets bēSPOKE show and control it.
 *
 * Requires the user to grant bēSPOKE "Notification access" once, see [hasAccess].
 */
object NowPlaying {

    data class State(
        val title: String?,
        val artist: String?,
        val art: Bitmap?,
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val hasSession: Boolean,
        val source: String? = null
    )

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<(State) -> Unit>()
    private var appCtx: Context? = null
    private var refs = 0
    private var ticks = 0
    private var controller: MediaController? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (refs <= 0) return
            // Re-pick every few seconds so we follow whichever app is playing right now.
            if (++ticks % 4 == 0) refresh() else publish()
            main.postDelayed(this, 1000)
        }
    }

    fun hasAccess(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    /** Call when a view starts showing music. Pair with [release]. */
    fun retain(ctx: Context, listener: (State) -> Unit) {
        appCtx = ctx.applicationContext
        listeners.add(listener)
        if (refs++ == 0) {
            main.removeCallbacks(tick)
            main.post(tick)
        }
        refresh()
    }

    fun release(listener: (State) -> Unit) {
        listeners.remove(listener)
        if (refs > 0) refs--
        if (refs == 0) {
            main.removeCallbacks(tick)
            val ctx = appCtx
            val l = sessionsListener
            if (ctx != null && l != null) {
                (ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
                    .removeOnActiveSessionsChangedListener(l)
            }
            sessionsListener = null
            controller?.unregisterCallback(callback)
            controller = null
        }
    }

    /** Re-query music sessions, e.g. after returning from the notification-access settings. */
    fun refresh() {
        val ctx = appCtx ?: return
        if (!hasAccess(ctx)) {
            sessionsListener = null
            pick(null)
            return
        }
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(ctx, RideDeckNotificationListener::class.java)

        // After an app update Android can leave the listener unconnected until it is nudged.
        if (RideDeckNotificationListener.instance == null) {
            try {
                NotificationListenerService.requestRebind(component)
            } catch (e: Exception) {
                // Nothing more we can do; the settings toggle will reconnect it.
            }
        }

        val found = ArrayList<MediaController>()
        try {
            if (sessionsListener == null) {
                val l = MediaSessionManager.OnActiveSessionsChangedListener { refresh() }
                msm.addOnActiveSessionsChangedListener(l, component, main)
                sessionsListener = l
            }
            found.addAll(msm.getActiveSessions(component))
        } catch (e: SecurityException) {
            sessionsListener = null
        }

        // Some music apps show a media notification without listing an "active" session.
        // Reading the notification's session token finds those too.
        RideDeckNotificationListener.instance?.let { service ->
            try {
                for (sbn in service.activeNotifications) {
                    @Suppress("DEPRECATION")
                    val token = sbn.notification.extras
                        .getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION) ?: continue
                    if (found.none { it.sessionToken == token }) found.add(MediaController(ctx, token))
                }
            } catch (e: Exception) {
                // Notifications couldn't be read right now.
            }
        }
        pick(found)
    }

    private fun pick(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull()
        // Remember the last app that actually played, so ▶ can restart it later.
        if (next?.playbackState?.state == PlaybackState.STATE_PLAYING) rememberApp(next.packageName)
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = next
            controller?.registerCallback(callback, main)
        }
        publish()
    }

    private fun publish() {
        val s = current()
        listeners.toList().forEach { it(s) }
    }

    fun current(): State {
        val c = controller ?: return State(null, null, null, false, 0L, 0L, false)
        val m = c.metadata
        val ps = c.playbackState
        var title = m?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        var artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        var art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        // Some apps leave the session's track details empty but show them in their media
        // notification, so fall back to reading that.
        if (title.isNullOrBlank() || art == null) {
            notificationInfo(c.packageName)?.let { info ->
                if (title.isNullOrBlank()) {
                    title = info.title
                    if (artist.isNullOrBlank()) artist = info.text
                }
                if (art == null) art = info.art
            }
        }

        val playing = ps?.state == PlaybackState.STATE_PLAYING
        val duration = m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var pos = ps?.position ?: 0L
        if (pos < 0L) pos = 0L
        if (playing && ps != null && ps.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * ps.playbackSpeed).toLong()
        }
        if (duration > 0) pos = pos.coerceIn(0L, duration)
        return State(title, artist, art, playing, pos, duration, true, c.packageName)
    }

    private class NotifInfo(val title: String?, val text: String?, val art: Bitmap?)

    private fun notificationInfo(pkg: String): NotifInfo? {
        val service = RideDeckNotificationListener.instance ?: return null
        try {
            for (sbn in service.activeNotifications) {
                if (sbn.packageName != pkg) continue
                val n = sbn.notification
                @Suppress("DEPRECATION")
                val isMedia = n.extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION) != null ||
                    n.category == Notification.CATEGORY_TRANSPORT
                if (!isMedia) continue
                val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                val art = try {
                    appCtx?.let { n.getLargeIcon()?.loadDrawable(it)?.toBitmap() }
                } catch (e: Exception) {
                    null
                }
                return NotifInfo(title, text, art)
            }
        } catch (e: Exception) {
            // Notifications couldn't be read right now.
        }
        return null
    }

    // ---- Controls ----

    fun playPause() {
        val c = controller
        if (c == null) {
            startLastApp()
        } else if (current().playing) {
            c.transportControls.pause()
        } else {
            c.transportControls.play()
        }
    }

    // ---- last app played ----

    private fun prefs() = appCtx?.getSharedPreferences("bespoke_media", Context.MODE_PRIVATE)

    private fun rememberApp(pkg: String) {
        if (pkg != prefs()?.getString("last", null)) prefs()?.edit()?.putString("last", pkg)?.apply()
    }

    /** Name of the app that played last, for the "tap to resume" hint. */
    fun lastAppLabel(): String? {
        val ctx = appCtx ?: return null
        val pkg = prefs()?.getString("last", null) ?: return null
        return try {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Nothing is playing: ask the app that played last to start, without opening it. If it
     * doesn't respond, open it so one tap on its play button is all that's needed.
     */
    private fun startLastApp() {
        val ctx = appCtx ?: return
        val pkg = prefs()?.getString("last", null)
        if (pkg == null) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            return
        }
        val service = try {
            ctx.packageManager.queryIntentServices(
                Intent("android.media.browse.MediaBrowserService").setPackage(pkg), 0
            ).firstOrNull()?.serviceInfo
        } catch (e: Exception) {
            null
        }
        if (service == null) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            main.postDelayed({ openIfSilent(pkg) }, 3000)
            return
        }
        var browser: MediaBrowser? = null
        browser = MediaBrowser(ctx, ComponentName(service.packageName, service.name), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                try {
                    browser?.sessionToken?.let { MediaController(ctx, it).transportControls.play() }
                } catch (e: Exception) {
                    mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
                main.postDelayed({ refresh() }, 1500)
                main.postDelayed({ browser?.disconnect(); openIfSilent(pkg) }, 3000)
            }

            override fun onConnectionFailed() {
                mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                main.postDelayed({ openIfSilent(pkg) }, 3000)
            }
        }, null)
        try {
            browser?.connect()
        } catch (e: Exception) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
    }

    /** If nothing started playing, bring the app forward instead. */
    private fun openIfSilent(pkg: String) {
        refresh()
        if (current().playing) return
        val ctx = appCtx ?: return
        try {
            ctx.packageManager.getLaunchIntentForPackage(pkg)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?.let { ctx.startActivity(it) }
        } catch (e: Exception) {
            // The app can't be opened from here.
        }
    }

    fun next() {
        val c = controller
        if (c == null) mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) else c.transportControls.skipToNext()
    }

    fun previous() {
        val c = controller
        if (c == null) mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) else c.transportControls.skipToPrevious()
    }

    fun volume(up: Boolean) {
        val am = appCtx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
    }

    /** Opens the app that is playing the music. */
    fun openSource() {
        try {
            controller?.sessionActivity?.send()
        } catch (e: PendingIntent.CanceledException) {
            // The music app no longer offers a screen to open.
        }
    }

    private fun mediaKey(code: Int) {
        val am = appCtx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
