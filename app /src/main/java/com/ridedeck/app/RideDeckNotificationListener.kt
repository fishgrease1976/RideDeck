package com.ridedeck.app

import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Android only lets an app see other apps' music (and their media notifications) once the user
 * grants "Notification access", which is a grant to a NotificationListenerService like this one.
 * [NowPlaying] uses it to find whichever music app is playing, and refreshes whenever a
 * notification appears or disappears.
 */
class RideDeckNotificationListener : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())

    override fun onListenerConnected() {
        instance = this
        main.post { NowPlaying.refresh() }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        main.post { NowPlaying.refresh() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        main.post { NowPlaying.refresh() }
    }

    companion object {
        @Volatile
        var instance: RideDeckNotificationListener? = null
    }
}
