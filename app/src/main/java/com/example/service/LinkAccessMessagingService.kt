package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.security.DeviceIdentityManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class LinkAccessMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.i(TAG, "Refreshed FCM registration token")
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FCM_TOKEN, token)
            .apply()

        val uid = Firebase.auth.currentUser?.uid ?: return
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val deviceId = DeviceIdentityManager(applicationContext).getOrCreateDeviceId()
                val db = FirebaseFirestore.getInstance(applicationContext.getString(R.string.firestore_database_id))
                val ref = db.collection("users").document(uid).collection("devices").document(deviceId)
                if (ref.get().await().exists()) {
                    ref.update(
                        mapOf(
                            "fcmToken" to token.take(512),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }.onFailure { err ->
                Log.w(TAG, "Token refresh Firestore sync skipped: ${err.message}")
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (!DeviceTelemetryHelper.areNotificationsEnabled(this)) return

        val data = message.data
        val type = data["type"] ?: "SESSION_REQUEST"
        val userId = data["userId"]
        val sessionId = data["sessionId"]
        val expiresAtMs = data["expiresAtEpochMs"]?.toLongOrNull()

        // Verify ownership and freshness before alerting user
        val signedInUid = Firebase.auth.currentUser?.uid
        if (userId != null && signedInUid != null && userId != signedInUid) {
            Log.w(TAG, "Ignoring FCM notification for non-matching user account")
            return
        }
        if (expiresAtMs != null && System.currentTimeMillis() > expiresAtMs) {
            Log.i(TAG, "Ignoring expired FCM session notification for $sessionId")
            return
        }
        if (type == "SESSION_REQUEST" && !sessionId.isNullOrBlank()) {
            if (isDuplicateSessionAlert(sessionId)) {
                Log.i(TAG, "Suppressing duplicate FCM alert for $sessionId")
                return
            }
        }

        val title = message.notification?.title
            ?: data["title"]
            ?: "LinkAccess Connection Request"
        val body = message.notification?.body
            ?: data["body"]
            ?: "Open LinkAccess to review and approve this remote support request."

        showConnectionNotification(
            title = title,
            body = body,
            sessionId = sessionId,
            userId = userId ?: signedInUid
        )
    }

    private fun isDuplicateSessionAlert(sessionId: String): Boolean {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getStringSet(KEY_SEEN_SESSIONS, emptySet()).orEmpty()
        if (sessionId in existing) return true
        val updated = (existing.toList().takeLast(24) + sessionId).toSet()
        prefs.edit().putStringSet(KEY_SEEN_SESSIONS, updated).apply()
        return false
    }

    private fun showConnectionNotification(
        title: String,
        body: String,
        sessionId: String?,
        userId: String?
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LinkAccess Connection Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Authorized incoming remote support request notifications"
            }
            manager.createNotificationChannel(channel)
        }

        val notifId = sessionId?.hashCode() ?: NOTIFICATION_ID

        val openIntent = PendingIntent.getActivity(
            this,
            notifId,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!sessionId.isNullOrBlank()) {
                    putExtra(EXTRA_SESSION_ID, sessionId)
                }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (!sessionId.isNullOrBlank() && !userId.isNullOrBlank()) {
            // Accept opens MainActivity for explicit MediaProjection OS prompt (never captures silently)
            val acceptPending = PendingIntent.getActivity(
                this,
                notifId + 1,
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_SESSION_ID, sessionId)
                    putExtra(EXTRA_SESSION_ACTION, ACTION_ACCEPT_INCOMING)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val declinePending = PendingIntent.getBroadcast(
                this,
                notifId + 2,
                Intent(this, SessionActionReceiver::class.java).apply {
                    action = SessionActionReceiver.ACTION_DECLINE_SESSION
                    putExtra(SessionActionReceiver.EXTRA_SESSION_ID, sessionId)
                    putExtra(SessionActionReceiver.EXTRA_USER_ID, userId)
                    putExtra(SessionActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Accept", acceptPending)
            builder.addAction(0, "Decline", declinePending)
        }

        manager.notify(notifId, builder.build())
    }

    companion object {
        private const val TAG = "LinkAccessFCM"
        private const val CHANNEL_ID = "linkaccess_fcm_alerts"
        const val NOTIFICATION_ID = 4110
        private const val PREFS_NAME = "linkaccess_fcm_prefs"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_SEEN_SESSIONS = "seen_fcm_session_ids"

        const val EXTRA_SESSION_ID = "extra_fcm_session_id"
        const val EXTRA_SESSION_ACTION = "extra_fcm_session_action"
        const val ACTION_ACCEPT_INCOMING = "ACCEPT_INCOMING"

        fun getCachedToken(context: Context): String? {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_FCM_TOKEN, null)
        }
    }
}
