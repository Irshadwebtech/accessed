package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenShareForegroundService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var sessionId: String? = null
    private var isPaused: Boolean = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system/user status chip or lockscreen")
            stopSharingInternal(notifyListeners = true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                sessionId = intent.getStringExtra(EXTRA_SESSION_ID)
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }

                startForegroundWithNotification(isPaused = false)

                if (resultCode == Activity.RESULT_OK && dataIntent != null) {
                    val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjection?.unregisterCallback(projectionCallback)
                    mediaProjection?.stop()
                    mediaProjection = projectionManager.getMediaProjection(resultCode, dataIntent)?.apply {
                        registerCallback(projectionCallback, null)
                    }
                    isPaused = false
                    _activeProjectionIntent.value = dataIntent
                    _activeResultCode.value = resultCode
                    _serviceState.value = ShareServiceState(
                        isSharing = true,
                        isPaused = false,
                        sessionId = sessionId
                    )
                    onProjectionStartedCallback?.invoke(resultCode, dataIntent)
                } else {
                    Log.w(TAG, "Invalid MediaProjection permission data; stopping service")
                    stopSharingInternal(notifyListeners = true)
                }
            }

            ACTION_TOGGLE_PAUSE -> {
                isPaused = !isPaused
                _serviceState.value = _serviceState.value.copy(isPaused = isPaused)
                updateNotification(isPaused)
                onPauseToggledCallback?.invoke(isPaused)
            }

            ACTION_STOP -> {
                stopSharingInternal(notifyListeners = true)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopSharingInternal(notifyListeners = false)
        super.onDestroy()
    }

    private fun startForegroundWithNotification(isPaused: Boolean) {
        val notification = buildNotification(isPaused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(isPaused: Boolean) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(isPaused))
    }

    private fun buildNotification(isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenShareForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pausePendingIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, ScreenShareForegroundService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusText = if (isPaused) {
            "Screen sharing paused — tap Resume or Stop"
        } else {
            "Your screen is currently being shared via LinkAccess"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("LinkAccess Active Session")
            .setContentText(statusText)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(
                0,
                if (isPaused) "Resume" else "Pause",
                pausePendingIntent
            )
            .addAction(
                0,
                "Stop Sharing",
                stopPendingIntent
            )
            .build()
    }

    private fun stopSharingInternal(notifyListeners: Boolean) {
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        RemoteControlAccessibilityService.setSessionAuthorization(false)
        _activeProjectionIntent.value = null
        _activeResultCode.value = Activity.RESULT_CANCELED
        _serviceState.value = ShareServiceState(isSharing = false, isPaused = false, sessionId = null)
        if (notifyListeners) {
            onSharingStoppedCallback?.invoke()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LinkAccess Active Screen Sharing",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Visible notification shown whenever LinkAccess is sharing your screen"
                setShowBadge(true)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    data class ShareServiceState(
        val isSharing: Boolean = false,
        val isPaused: Boolean = false,
        val sessionId: String? = null
    )

    companion object {
        private const val TAG = "LinkAccessFGS"
        private const val CHANNEL_ID = "linkaccess_session_channel"
        private const val NOTIFICATION_ID = 4107

        const val ACTION_START = "com.example.action.START_SCREEN_SHARE"
        const val ACTION_TOGGLE_PAUSE = "com.example.action.TOGGLE_PAUSE_SHARE"
        const val ACTION_STOP = "com.example.action.STOP_SCREEN_SHARE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"
        const val EXTRA_SESSION_ID = "extra_session_id"

        private val _serviceState = MutableStateFlow(ShareServiceState())
        val serviceState: StateFlow<ShareServiceState> = _serviceState.asStateFlow()

        private val _activeProjectionIntent = MutableStateFlow<Intent?>(null)
        val activeProjectionIntent: StateFlow<Intent?> = _activeProjectionIntent.asStateFlow()

        private val _activeResultCode = MutableStateFlow(Activity.RESULT_CANCELED)
        val activeResultCode: StateFlow<Int> = _activeResultCode.asStateFlow()

        var onProjectionStartedCallback: ((Int, Intent) -> Unit)? = null
        var onPauseToggledCallback: ((Boolean) -> Unit)? = null
        var onSharingStoppedCallback: (() -> Unit)? = null

        fun start(context: Context, sessionId: String, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenShareForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_PROJECTION_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun togglePause(context: Context) {
            context.startService(
                Intent(context, ScreenShareForegroundService::class.java).apply {
                    action = ACTION_TOGGLE_PAUSE
                }
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, ScreenShareForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
            )
        }
    }
}
