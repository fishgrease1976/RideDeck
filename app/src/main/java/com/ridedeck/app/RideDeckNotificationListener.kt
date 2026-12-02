package com.ridedeck.app

import android.service.notification.NotificationListenerService

/**
 * Intentionally empty. Android only lets an app read other apps' active media sessions
 * (the track that is currently playing) if the user has granted it "Notification access",
 * which is a grant to a NotificationListenerService. [NowPlaying] passes this component to
 * MediaSessionManager to prove that grant.
 */
class RideDeckNotificationListener : NotificationListenerService()
