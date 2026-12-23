package com.example.idasencontroller.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.example.idasencontroller.R

/**
 * Notification helpers for the widget move flow: a progress notification
 * while the service runs and result notifications afterwards.
 */
object DeskNotifications {

    const val CHANNEL_ID = "desk_move"
    const val MOVE_NOTIFICATION_ID = 1001
    const val RESULT_NOTIFICATION_ID = 1002

    private fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Desk moves",
            NotificationManager.IMPORTANCE_LOW
        )
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    /** Progress notification shown while the move service connects/moves. */
    fun progress(context: Context, heightMm: Int): Notification {
        ensureChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Moving desk")
            .setContentText("Moving to ${heightMm} mm")
            .setOngoing(true)
            .build()
    }

    /** Result notification posted after the move completes or fails. */
    fun result(context: Context, title: String, text: String) {
        // Posting notifications requires the runtime permission on API 33+.
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        context.getSystemService(NotificationManager::class.java).notify(
            RESULT_NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
        )
    }
}