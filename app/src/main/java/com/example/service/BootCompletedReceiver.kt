package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

/**
 * Restores LinkAccess readiness notice after device restart without ever bypassing
 * Android's explicit user confirmation for screen sharing or remote control.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        Log.i("LinkAccessBoot", "Device rebooted; trusted pairing preserved. Fresh MediaProjection approval required per session.")

        if (!DeviceTelemetryHelper.areNotificationsEnabled(context)) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LinkAccess Device Readiness",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("LinkAccess Ready")
            .setContentText("Paired device identity restored. Open LinkAccess to reconnect.")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        manager.notify(4108, notification)
    }

    companion object {
        private const val CHANNEL_ID = "linkaccess_boot_channel"
    }
}
