package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.NotificationCategory
import com.example.data.preferences.NotificationPreferences

object NotificationHelper {
    const val EXTRA_DEEP_LINK_TYPE = "extra_deep_link_type"
    const val EXTRA_DEEP_LINK_ROOM_ID = "extra_deep_link_room_id"
    const val EXTRA_DEEP_LINK_PEER_UID = "extra_deep_link_peer_uid"
    const val EXTRA_FCM_DEEP_LINK_TYPE = "deepLinkType"
    const val EXTRA_FCM_DEEP_LINK_ROOM_ID = "deepLinkRoomId"
    const val EXTRA_FCM_PEER_UID = "peerUid"

    private const val CHANNEL_MESSAGES = "campus_connect_messages"
    private const val CHANNEL_DMS = "campus_connect_dms"
    private const val CHANNEL_BROADCASTS = "campus_connect_broadcasts"
    private const val CHANNEL_ARCADE = "campus_connect_arcade"
    private const val CHANNEL_SECURITY = "campus_connect_security"

    fun channelIdFor(category: NotificationCategory): String = when (category) {
        NotificationCategory.MESSAGE -> CHANNEL_MESSAGES
        NotificationCategory.DM -> CHANNEL_DMS
        NotificationCategory.GROUP -> CHANNEL_DMS
        NotificationCategory.BROADCAST -> CHANNEL_BROADCASTS
        NotificationCategory.ARCADE -> CHANNEL_ARCADE
        NotificationCategory.SECURITY -> CHANNEL_SECURITY
    }

    fun shouldNotifyCategory(prefs: NotificationPreferences, category: NotificationCategory): Boolean = when (category) {
        NotificationCategory.MESSAGE -> prefs.notifyInactiveChannels
        NotificationCategory.DM,
        NotificationCategory.GROUP -> prefs.notifyDirectMessages
        NotificationCategory.BROADCAST -> prefs.notifyBroadcasts
        NotificationCategory.ARCADE -> prefs.notifyArcade
        NotificationCategory.SECURITY -> prefs.notifySecurity
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val specs = listOf(
            Triple(CHANNEL_MESSAGES, "Channel Messages", NotificationManager.IMPORTANCE_DEFAULT),
            Triple(CHANNEL_DMS, "Direct Messages", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_BROADCASTS, "Campus Broadcasts", NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_ARCADE, "Campus Arcade", NotificationManager.IMPORTANCE_LOW),
            Triple(CHANNEL_SECURITY, "Account & Session Security", NotificationManager.IMPORTANCE_HIGH)
        )
        for ((id, name, importance) in specs) {
            if (manager.getNotificationChannel(id) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(id, name, importance).apply {
                        description = "CampusConnect $name notifications"
                    }
                )
            }
        }
    }

    // Backwards-compatible alias
    fun ensureChannel(context: Context) = ensureChannels(context)

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildDmNotificationDocId(
        threadId: String,
        lastMessageId: String,
        updatedMs: Long
    ): String {
        val raw = if (lastMessageId.isNotBlank()) "dm_$lastMessageId" else "dm_${threadId}_$updatedMs"
        return raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(128)
    }

    fun buildDeepLinkIntent(
        context: Context,
        deepLinkType: String,
        deepLinkRoomId: String
    ): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_DEEP_LINK_TYPE, deepLinkType)
        putExtra(EXTRA_DEEP_LINK_ROOM_ID, deepLinkRoomId)
        if (deepLinkType == "dm" && !deepLinkRoomId.startsWith("dm_")) {
            putExtra(EXTRA_DEEP_LINK_PEER_UID, deepLinkRoomId)
        }
    }

    fun postLocalAlert(
        context: Context,
        title: String,
        body: String,
        notificationId: Int = 1001,
        category: NotificationCategory = NotificationCategory.MESSAGE,
        deepLinkType: String = "channel",
        deepLinkRoomId: String = "general"
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val launchIntent = buildDeepLinkIntent(context, deepLinkType, deepLinkRoomId)
        val requestCode = "$deepLinkType:$deepLinkRoomId:$notificationId".hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = channelIdFor(category)
        val priority = when (category) {
            NotificationCategory.DM,
            NotificationCategory.GROUP,
            NotificationCategory.BROADCAST,
            NotificationCategory.SECURITY -> NotificationCompat.PRIORITY_HIGH
            NotificationCategory.ARCADE -> NotificationCompat.PRIORITY_LOW
            NotificationCategory.MESSAGE -> NotificationCompat.PRIORITY_DEFAULT
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission revoked mid-flight
        }
    }
}
