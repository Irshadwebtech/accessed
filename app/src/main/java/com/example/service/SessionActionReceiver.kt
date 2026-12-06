package com.example.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.R
import com.example.data.model.SessionStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class SessionActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DECLINE_SESSION) return

        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() } ?: return
        val expectedUid = intent.getStringExtra(EXTRA_USER_ID)?.takeIf { it.isNotBlank() } ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, LinkAccessMessagingService.NOTIFICATION_ID)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(notificationId)

        val currentUid = Firebase.auth.currentUser?.uid
        if (currentUid == null || currentUid != expectedUid) {
            Log.w(TAG, "Ignoring decline action: signed-in owner mismatch")
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                val sessionRef = db.collection("users").document(currentUid)
                    .collection("sessions").document(sessionId)
                val snap = sessionRef.get().await()
                if (snap.exists() && snap.getString("status") == SessionStatus.REQUESTED.name) {
                    sessionRef.update(
                        mapOf(
                            "status" to SessionStatus.REJECTED.name,
                            "endReason" to "Declined by owner from notification",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decline session $sessionId from notification", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "LinkAccessSessAct"
        const val ACTION_DECLINE_SESSION = "com.example.action.DECLINE_REMOTE_SESSION"
        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_USER_ID = "extra_user_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}
