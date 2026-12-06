package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.AppNotification
import com.example.data.model.AuditSeverity
import com.example.data.model.ConnectionHistory
import com.example.data.model.FileTransferRecord
import com.example.data.model.IceCandidateDoc
import com.example.data.model.NotificationType
import com.example.data.model.PairedDevice
import com.example.data.model.PairingRequest
import com.example.data.model.PairingRequestStatus
import com.example.data.model.PairingStatus
import com.example.data.model.PresenceStatus
import com.example.data.model.QualityPreset
import com.example.data.model.RemoteSession
import com.example.data.model.SecurityAuditLog
import com.example.data.model.SessionRole
import com.example.data.model.SessionStatus
import com.example.data.model.ThemeMode
import com.example.data.model.TransferDirection
import com.example.data.model.TransferStatus
import com.example.data.model.UserPreferences
import com.example.service.LocalDeviceSnapshot
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date

class LinkAccessRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> observeSubcollection(
        uid: String,
        collectionName: String,
        orderField: String = "createdAt",
        clazz: Class<T>
    ): Flow<List<T>> = flow {
        val current = requireUserId()
        check(current == uid) { "Signed-in user mismatch" }
        val path = "users/$uid/$collectionName"
        emitAll(
            userDoc(uid).collection(collectionName)
                .orderBy(orderField, Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(clazz, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeDevices(uid: String): Flow<List<PairedDevice>> =
        observeSubcollection(uid, "devices", "lastSeenAt", PairedDevice::class.java)

    fun observePairingRequests(uid: String): Flow<List<PairingRequest>> =
        observeSubcollection(uid, "pairing_requests", "createdAt", PairingRequest::class.java)

    fun observeSessions(uid: String): Flow<List<RemoteSession>> =
        observeSubcollection(uid, "sessions", "createdAt", RemoteSession::class.java)

    fun observeSession(uid: String, sessionId: String): Flow<RemoteSession?> = flow {
        val current = requireUserId()
        check(current == uid) { "Signed-in user mismatch" }
        val path = "users/$uid/sessions/$sessionId"
        emitAll(
            userDoc(uid).collection("sessions").document(sessionId)
                .snapshots()
                .map { it.toObject(RemoteSession::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeIceCandidates(uid: String, sessionId: String): Flow<List<IceCandidateDoc>> = flow {
        val current = requireUserId()
        check(current == uid) { "Signed-in user mismatch" }
        val path = "users/$uid/sessions/$sessionId/ice_candidates"
        emitAll(
            userDoc(uid).collection("sessions").document(sessionId)
                .collection("ice_candidates")
                .snapshots()
                .map { it.toObjects(IceCandidateDoc::class.java, ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeHistory(uid: String): Flow<List<ConnectionHistory>> =
        observeSubcollection(uid, "history", "createdAt", ConnectionHistory::class.java)

    fun observeNotifications(uid: String): Flow<List<AppNotification>> =
        observeSubcollection(uid, "notifications", "createdAt", AppNotification::class.java)

    fun observeFileTransfers(uid: String): Flow<List<FileTransferRecord>> =
        observeSubcollection(uid, "file_transfers", "createdAt", FileTransferRecord::class.java)

    fun observeAuditLogs(uid: String): Flow<List<SecurityAuditLog>> =
        observeSubcollection(uid, "audit_logs", "createdAt", SecurityAuditLog::class.java)

    fun observePreferences(uid: String): Flow<UserPreferences> = flow {
        val current = requireUserId()
        check(current == uid) { "Signed-in user mismatch" }
        val path = "users/$uid/preferences/settings"
        emitAll(
            userDoc(uid).collection("preferences").document("settings")
                .snapshots()
                .map { snap ->
                    snap.toObject(UserPreferences::class.java, ServerTimestampBehavior.ESTIMATE)
                        ?: UserPreferences(userId = uid)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfileAndPreferences(
        displayName: String,
        email: String,
        photoUrl: String?
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val profilePath = "users/$uid"
        return try {
            val profileRef = userDoc(uid)
            val existingProfile = profileRef.get().await()
            val safeName = displayName.trim().ifBlank { "LinkAccess User" }.take(80)
            val safeEmail = email.trim().ifBlank { "user@linkaccess.app" }.take(120)
            if (!existingProfile.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "photoUrl" to photoUrl?.take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                profileRef.set(payload).await()
            } else {
                val updatePayload = mapOf(
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "photoUrl" to photoUrl?.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                profileRef.update(updatePayload).await()
            }

            val prefRef = profileRef.collection("preferences").document("settings")
            if (!prefRef.get().await().exists()) {
                prefRef.set(
                    mapOf(
                        "userId" to uid,
                        "language" to AppLanguage.EN.name,
                        "themeMode" to ThemeMode.SYSTEM.name,
                        "defaultQuality" to QualityPreset.AUTO.name,
                        "autoReconnect" to true,
                        "requireConfirmBeforeControl" to true,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, profilePath)
            Result.failure(e)
        }
    }

    suspend fun updatePreferences(
        language: AppLanguage,
        themeMode: ThemeMode,
        defaultQuality: QualityPreset,
        autoReconnect: Boolean,
        requireConfirmBeforeControl: Boolean,
        customTurnUrl: String,
        customTurnUsername: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/preferences/settings"
        return try {
            val payload = mapOf(
                "language" to language.name,
                "themeMode" to themeMode.name,
                "defaultQuality" to defaultQuality.name,
                "autoReconnect" to autoReconnect,
                "requireConfirmBeforeControl" to requireConfirmBeforeControl,
                "customTurnUrl" to customTurnUrl.trim().take(200),
                "customTurnUsername" to customTurnUsername.trim().take(120),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            userDoc(uid).collection("preferences").document("settings").update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertLocalDevice(
        deviceId: String,
        snapshot: LocalDeviceSnapshot,
        keyFingerprint: String,
        fcmToken: String?,
        presenceStatus: PresenceStatus,
        screenShareReady: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/devices/$deviceId"
        return try {
            val ref = userDoc(uid).collection("devices").document(deviceId)
            val existing = ref.get().await()
            val safeFcm = fcmToken?.trim()?.takeIf { it.isNotBlank() }?.take(512)
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "deviceName" to snapshot.deviceName,
                    "model" to snapshot.model,
                    "manufacturer" to snapshot.manufacturer,
                    "androidVersion" to snapshot.androidVersion,
                    "sdkInt" to snapshot.sdkInt,
                    "batteryPercent" to snapshot.batteryPercent,
                    "networkType" to snapshot.networkType.name,
                    "presenceStatus" to presenceStatus.name,
                    "pairingStatus" to PairingStatus.TRUSTED.name,
                    "keyFingerprint" to keyFingerprint.take(128),
                    "fcmToken" to safeFcm,
                    "screenShareReady" to screenShareReady,
                    "remoteControlReady" to snapshot.accessibilityEnabled,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            } else {
                val payload = mapOf(
                    "deviceName" to snapshot.deviceName,
                    "model" to snapshot.model,
                    "manufacturer" to snapshot.manufacturer,
                    "androidVersion" to snapshot.androidVersion,
                    "sdkInt" to snapshot.sdkInt,
                    "batteryPercent" to snapshot.batteryPercent,
                    "networkType" to snapshot.networkType.name,
                    "presenceStatus" to presenceStatus.name,
                    "fcmToken" to safeFcm,
                    "screenShareReady" to screenShareReady,
                    "remoteControlReady" to snapshot.accessibilityEnabled,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.update(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun revokeDevice(deviceId: String, deviceName: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/devices/$deviceId"
        return try {
            userDoc(uid).collection("devices").document(deviceId).update(
                mapOf(
                    "pairingStatus" to PairingStatus.REVOKED.name,
                    "presenceStatus" to PresenceStatus.OFFLINE.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Immediately terminate any active/requested/paused sessions involving the revoked device
            val activeSnap = userDoc(uid).collection("sessions")
                .whereIn("status", listOf(SessionStatus.REQUESTED.name, SessionStatus.ACTIVE.name, SessionStatus.PAUSED.name))
                .get()
                .await()
            activeSnap.documents.forEach { doc ->
                val ctrlId = doc.getString("controllerDeviceId")
                val tgtId = doc.getString("targetDeviceId")
                if (ctrlId == deviceId || tgtId == deviceId) {
                    doc.reference.update(
                        mapOf(
                            "status" to SessionStatus.ENDED.name,
                            "endReason" to "Device trust revoked by owner",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            appendAuditLog(uid, "DEVICE_REVOKED", deviceId, "Revoked trust and terminated sessions for $deviceName", AuditSeverity.WARNING)
            appendNotification(
                uid,
                "Device Revoked",
                "$deviceName has been removed from trusted devices.",
                NotificationType.SECURITY_ALERT,
                deviceId
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeDevice(deviceId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/devices/$deviceId"
        return try {
            userDoc(uid).collection("devices").document(deviceId).delete().await()
            appendAuditLog(uid, "DEVICE_DELETED", deviceId, "Deleted paired device record", AuditSeverity.INFO)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun createPairingRequest(
        requestId: String,
        tokenHash: String,
        requesterDeviceId: String,
        requesterDeviceName: String,
        requesterEmail: String,
        ttlMinutes: Long = 15L
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/pairing_requests/$requestId"
        return try {
            val expiresAt = Timestamp(Date(System.currentTimeMillis() + ttlMinutes * 60_000L))
            userDoc(uid).collection("pairing_requests").document(requestId).set(
                mapOf(
                    "userId" to uid,
                    "tokenHash" to tokenHash,
                    "requesterDeviceId" to requesterDeviceId,
                    "requesterDeviceName" to requesterDeviceName.take(80),
                    "requesterEmail" to requesterEmail.take(120),
                    "status" to PairingRequestStatus.PENDING.name,
                    "expiresAt" to expiresAt,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            appendAuditLog(
                uid,
                "PAIRING_LINK_CREATED",
                requesterDeviceId,
                "Generated single-use pairing link expiring in $ttlMinutes min",
                AuditSeverity.INFO
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun fetchPairingRequest(uid: String, requestId: String): Result<PairingRequest?> {
        val currentUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        if (currentUid != uid) {
            return Result.failure(SecurityException("Pairing link belongs to a different account."))
        }
        val path = "users/$uid/pairing_requests/$requestId"
        return try {
            val snap = userDoc(uid).collection("pairing_requests").document(requestId).get().await()
            Result.success(snap.toObject(PairingRequest::class.java, ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun approvePairingRequest(
        requestId: String,
        targetDeviceId: String,
        targetDeviceName: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/pairing_requests/$requestId"
        return try {
            userDoc(uid).collection("pairing_requests").document(requestId).update(
                mapOf(
                    "status" to PairingRequestStatus.APPROVED.name,
                    "targetDeviceId" to targetDeviceId,
                    "targetDeviceName" to targetDeviceName.take(80),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            appendNotification(
                uid,
                "Device Paired",
                "$targetDeviceName is now linked as a trusted device.",
                NotificationType.PAIRING_APPROVED,
                targetDeviceId
            )
            appendAuditLog(
                uid,
                "PAIRING_APPROVED",
                targetDeviceId,
                "Owner approved pairing for $targetDeviceName",
                AuditSeverity.INFO
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun rejectOrExpirePairingRequest(
        requestId: String,
        status: PairingRequestStatus
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/pairing_requests/$requestId"
        return try {
            userDoc(uid).collection("pairing_requests").document(requestId).update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            appendAuditLog(
                uid,
                "PAIRING_${status.name}",
                null,
                "Pairing request marked ${status.name}",
                AuditSeverity.WARNING
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun createRemoteSession(
        sessionId: String,
        controllerDeviceId: String,
        controllerDeviceName: String,
        targetDeviceId: String,
        targetDeviceName: String,
        qualityPreset: QualityPreset
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/sessions/$sessionId"
        return try {
            userDoc(uid).collection("sessions").document(sessionId).set(
                mapOf(
                    "userId" to uid,
                    "controllerDeviceId" to controllerDeviceId,
                    "controllerDeviceName" to controllerDeviceName.take(80),
                    "targetDeviceId" to targetDeviceId,
                    "targetDeviceName" to targetDeviceName.take(80),
                    "status" to SessionStatus.REQUESTED.name,
                    "remoteControlEnabled" to false,
                    "qualityPreset" to qualityPreset.name,
                    "fps" to 0L,
                    "latencyMs" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            appendNotification(
                uid,
                "Remote Connection Request",
                "$controllerDeviceName requested to view $targetDeviceName.",
                NotificationType.SESSION_REQUEST,
                targetDeviceId
            )
            appendAuditLog(
                uid,
                "SESSION_REQUESTED",
                targetDeviceId,
                "$controllerDeviceName requested session with $targetDeviceName",
                AuditSeverity.INFO
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSessionOffer(sessionId: String, offerSdp: String): Result<Unit> =
        updateSessionFields(sessionId, mapOf("offerSdp" to offerSdp.take(30000)))

    suspend fun updateSessionAnswerAndActivate(sessionId: String, answerSdp: String): Result<Unit> =
        updateSessionFields(
            sessionId,
            mapOf(
                "answerSdp" to answerSdp.take(30000),
                "status" to SessionStatus.ACTIVE.name
            )
        )

    suspend fun updateSessionStatus(
        sessionId: String,
        status: SessionStatus,
        endReason: String? = null
    ): Result<Unit> {
        val map = mutableMapOf<String, Any>("status" to status.name)
        if (!endReason.isNullOrBlank()) {
            map["endReason"] = endReason.take(120)
        }
        return updateSessionFields(sessionId, map)
    }

    suspend fun updateSessionRemoteControl(sessionId: String, enabled: Boolean): Result<Unit> =
        updateSessionFields(sessionId, mapOf("remoteControlEnabled" to enabled))

    suspend fun updateSessionQuality(sessionId: String, preset: QualityPreset): Result<Unit> =
        updateSessionFields(sessionId, mapOf("qualityPreset" to preset.name))

    suspend fun updateSessionStats(sessionId: String, fps: Int, latencyMs: Int): Result<Unit> =
        updateSessionFields(
            sessionId,
            mapOf(
                "fps" to fps.coerceIn(0, 120).toLong(),
                "latencyMs" to latencyMs.coerceIn(0, 60000).toLong()
            )
        )

    private suspend fun updateSessionFields(sessionId: String, fields: Map<String, Any>): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/sessions/$sessionId"
        return try {
            val payload = fields.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            userDoc(uid).collection("sessions").document(sessionId).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addIceCandidate(
        sessionId: String,
        senderDeviceId: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val docRef = userDoc(uid).collection("sessions").document(sessionId).collection("ice_candidates").document()
        return try {
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "senderDeviceId" to senderDeviceId,
                    "sdpMid" to sdpMid.ifBlank { "0" }.take(64),
                    "sdpMLineIndex" to sdpMLineIndex.coerceIn(0, 16),
                    "candidate" to candidate.take(2048),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun recordSessionHistory(
        sessionId: String,
        deviceId: String,
        deviceName: String,
        role: SessionRole,
        outcome: String,
        durationSeconds: Long
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val docRef = userDoc(uid).collection("history").document()
        return try {
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "sessionId" to sessionId,
                    "deviceId" to deviceId,
                    "deviceName" to deviceName.take(80),
                    "role" to role.name,
                    "outcome" to outcome,
                    "durationSeconds" to durationSeconds.coerceIn(0L, 864000L),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            appendAuditLog(uid, "SESSION_$outcome", deviceId, "Session $sessionId $outcome (${durationSeconds}s)", AuditSeverity.INFO)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun createFileTransferRecord(
        transferId: String,
        sessionId: String,
        deviceId: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        direction: TransferDirection
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/file_transfers/$transferId"
        return try {
            userDoc(uid).collection("file_transfers").document(transferId).set(
                mapOf(
                    "userId" to uid,
                    "sessionId" to sessionId,
                    "deviceId" to deviceId,
                    "fileName" to fileName.take(200),
                    "mimeType" to mimeType.take(100),
                    "sizeBytes" to sizeBytes.coerceIn(0L, 104857600L),
                    "direction" to direction.name,
                    "status" to TransferStatus.PENDING.name,
                    "progressPercent" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateFileTransferProgress(
        transferId: String,
        status: TransferStatus,
        progressPercent: Int
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/file_transfers/$transferId"
        return try {
            userDoc(uid).collection("file_transfers").document(transferId).update(
                mapOf(
                    "status" to status.name,
                    "progressPercent" to progressPercent.coerceIn(0, 100),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markNotificationRead(notificationId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/notifications/$notificationId"
        return try {
            userDoc(uid).collection("notifications").document(notificationId).update(
                mapOf(
                    "readFlag" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun logAuditEvent(
        action: String,
        deviceId: String?,
        details: String,
        severity: AuditSeverity = AuditSeverity.INFO
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        return try {
            appendAuditLog(uid, action, deviceId, details, severity)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "users/$uid/audit_logs")
            Result.failure(e)
        }
    }

    private suspend fun appendNotification(
        uid: String,
        title: String,
        body: String,
        type: NotificationType,
        deviceId: String?
    ) {
        val ref = userDoc(uid).collection("notifications").document()
        val payload = mapOf(
            "userId" to uid,
            "title" to title.take(120),
            "body" to body.take(300),
            "type" to type.name,
            "deviceId" to deviceId?.take(128),
            "readFlag" to false,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        ref.set(payload).await()
    }

    private suspend fun appendAuditLog(
        uid: String,
        action: String,
        deviceId: String?,
        details: String,
        severity: AuditSeverity
    ) {
        val ref = userDoc(uid).collection("audit_logs").document()
        val payload = mapOf(
            "userId" to uid,
            "action" to action.take(80),
            "deviceId" to deviceId?.take(128),
            "details" to details.take(300),
            "severity" to severity.name,
            "createdAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }
        ref.set(payload).await()
    }
}
