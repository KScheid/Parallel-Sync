package com.example.sync

import android.Manifest
import android.app.Notification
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

object BridgeNotificationHelper {

    const val CHANNEL_SYNC_STATUS = "bridgeline_sync_status"
    const val CHANNEL_MESSAGES = "bridgeline_messages"
    const val CHANNEL_APP_NOTIFS = "bridgeline_app_notifications"
    const val CHANNEL_CALL_LOGS = "bridgeline_call_logs"

    const val FOREGROUND_NOTIFICATION_ID = 1001
    const val EXTRA_OPEN_TAB = "extra_open_tab"
    const val EXTRA_THREAD_ID = "extra_thread_id"

    const val TAB_MESSAGES = "messages"
    const val TAB_CALLS = "calls"
    const val TAB_NOTIFICATIONS = "notifications"
    const val TAB_REMOTE = "remote"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val syncChannel = NotificationChannel(
            CHANNEL_SYNC_STATUS,
            "Parallel Background Sync",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps texts, call history, and alerts connected between your phones."
            setShowBadge(false)
        }

        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "Text Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when your other phone gets a text message."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 180L, 120L, 180L)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val appNotifChannel = NotificationChannel(
            CHANNEL_APP_NOTIFS,
            "App Notifications",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifications mirrored from apps on your other phone."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 160L)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val callLogChannel = NotificationChannel(
            CHANNEL_CALL_LOGS,
            "Missed Calls",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts when you miss a call on your other phone."
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        manager.createNotificationChannel(syncChannel)
        manager.createNotificationChannel(msgChannel)
        manager.createNotificationChannel(appNotifChannel)
        manager.createNotificationChannel(callLogChannel)
    }

    fun buildForegroundNotification(
        context: Context,
        deviceName: String,
        syncModeLabel: String,
        e2eeUnlocked: Boolean,
    ): Notification {
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_MESSAGES)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val lockLabel = if (e2eeUnlocked) "Connected" else "Passphrase needed"
        return NotificationCompat.Builder(context, CHANNEL_SYNC_STATUS)
            .setSmallIcon(R.drawable.ic_stat_parallel)
            .setContentTitle("Parallel — $deviceName")
            .setContentText("$syncModeLabel • $lockLabel")
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            .build()
    }

    fun postSmsNotification(
        context: Context,
        threadId: String,
        title: String,
        preview: String,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_MESSAGES)
            putExtra(EXTRA_THREAD_ID, threadId)
        }
        val notifId = 3000 + (threadId.hashCode() and 0x7FFF)
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_parallel)
            .setContentTitle(title)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(
            notifId,
            notification
        )
    }

    fun postMirroredAppNotification(
        context: Context,
        notifId: String,
        appName: String,
        sourceDeviceName: String,
        title: String,
        body: String,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_NOTIFICATIONS)
        }
        val systemNotifId = 40000 + (notifId.hashCode() and 0x7FFF)
        val pendingIntent = PendingIntent.getActivity(
            context,
            systemNotifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val header = if (title.isNotBlank()) "$appName • $title" else "$appName on $sourceDeviceName"
        val content = body.ifBlank { "Notification from $appName on $sourceDeviceName" }

        val notification = NotificationCompat.Builder(context, CHANNEL_APP_NOTIFS)
            .setSmallIcon(R.drawable.ic_stat_parallel)
            .setContentTitle(header)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setSubText("via $sourceDeviceName")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(
            systemNotifId,
            notification
        )
    }

    fun postCallLogNotification(
        context: Context,
        callId: String,
        title: String,
        body: String,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_CALLS)
        }
        val systemNotifId = 80000 + (callId.hashCode() and 0x7FFF)
        val pendingIntent = PendingIntent.getActivity(
            context,
            systemNotifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_CALL_LOGS)
            .setSmallIcon(R.drawable.ic_stat_parallel)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(
            systemNotifId,
            notification
        )
    }

    fun postTestNotification(context: Context): Boolean {
        if (!canPostNotifications(context)) return false
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_NOTIFICATIONS)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            999,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_APP_NOTIFS)
            .setSmallIcon(R.drawable.ic_stat_parallel)
            .setContentTitle("Parallel Alerts Working")
            .setContentText("Notifications from your linked phone will appear just like this.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(context).notify(9001, notification)
        return true
    }

    fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }
}
