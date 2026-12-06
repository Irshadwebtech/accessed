package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AppLanguage { EN, UR }
enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class QualityPreset { AUTO, HD, BALANCED, LOW_BANDWIDTH }
enum class PresenceStatus { ONLINE, OFFLINE, IN_SESSION }
enum class PairingStatus { TRUSTED, REVOKED }
enum class PairingRequestStatus { PENDING, APPROVED, REJECTED, EXPIRED }
enum class SessionStatus { REQUESTED, ACTIVE, PAUSED, ENDED, REJECTED }
enum class SessionRole { CONTROLLER, TARGET }
enum class NotificationType { SESSION_REQUEST, PAIRING_APPROVED, SECURITY_ALERT, FILE_TRANSFER }
enum class TransferDirection { SEND, RECEIVE }
enum class TransferStatus { PENDING, TRANSFERRING, COMPLETED, FAILED, CANCELLED }
enum class AuditSeverity { INFO, WARNING, CRITICAL }

inline fun <reified T : Enum<T>> safeEnum(raw: String?, default: T): T {
    return enumValues<T>().firstOrNull { it.name == raw } ?: default
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserPreferences(
    @DocumentId val id: String = "",
    val userId: String = "",
    val language: String = AppLanguage.EN.name,
    val themeMode: String = ThemeMode.SYSTEM.name,
    val defaultQuality: String = QualityPreset.AUTO.name,
    val autoReconnect: Boolean = true,
    val requireConfirmBeforeControl: Boolean = true,
    val customTurnUrl: String? = null,
    val customTurnUsername: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun languageEnum(): AppLanguage = safeEnum(language, AppLanguage.EN)
    fun themeModeEnum(): ThemeMode = safeEnum(themeMode, ThemeMode.SYSTEM)
    fun defaultQualityEnum(): QualityPreset = safeEnum(defaultQuality, QualityPreset.AUTO)
}

@Keep
@IgnoreExtraProperties
data class PairedDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceName: String = "",
    val model: String = "",
    val manufacturer: String = "",
    val androidVersion: String = "",
    val sdkInt: Long = 34L,
    val batteryPercent: Long = -1L,
    val networkType: String = "UNKNOWN",
    val presenceStatus: String = PresenceStatus.OFFLINE.name,
    val pairingStatus: String = PairingStatus.TRUSTED.name,
    val keyFingerprint: String = "",
    val fcmToken: String? = null,
    val screenShareReady: Boolean = false,
    val remoteControlReady: Boolean = false,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun presenceEnum(): PresenceStatus = safeEnum(presenceStatus, PresenceStatus.OFFLINE)
    fun pairingEnum(): PairingStatus = safeEnum(pairingStatus, PairingStatus.TRUSTED)
}

@Keep
@IgnoreExtraProperties
data class PairingRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val tokenHash: String = "",
    val requesterDeviceId: String = "",
    val requesterDeviceName: String = "",
    val requesterEmail: String = "",
    val targetDeviceId: String? = null,
    val targetDeviceName: String? = null,
    val status: String = PairingRequestStatus.PENDING.name,
    val expiresAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): PairingRequestStatus = safeEnum(status, PairingRequestStatus.PENDING)
}

@Keep
@IgnoreExtraProperties
data class RemoteSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val controllerDeviceId: String = "",
    val controllerDeviceName: String = "",
    val targetDeviceId: String = "",
    val targetDeviceName: String = "",
    val status: String = SessionStatus.REQUESTED.name,
    val remoteControlEnabled: Boolean = false,
    val qualityPreset: String = QualityPreset.AUTO.name,
    val offerSdp: String? = null,
    val answerSdp: String? = null,
    val fps: Long = 0L,
    val latencyMs: Long = 0L,
    val endReason: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): SessionStatus = safeEnum(status, SessionStatus.REQUESTED)
    fun qualityEnum(): QualityPreset = safeEnum(qualityPreset, QualityPreset.AUTO)
}

@Keep
@IgnoreExtraProperties
data class IceCandidateDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val senderDeviceId: String = "",
    val sdpMid: String = "",
    val sdpMLineIndex: Long = 0L,
    val candidate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ConnectionHistory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionId: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val role: String = SessionRole.CONTROLLER.name,
    val outcome: String = "COMPLETED",
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppNotification(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val body: String = "",
    val type: String = NotificationType.SESSION_REQUEST.name,
    val deviceId: String? = null,
    val readFlag: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun typeEnum(): NotificationType = safeEnum(type, NotificationType.SESSION_REQUEST)
}

@Keep
@IgnoreExtraProperties
data class FileTransferRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sessionId: String = "",
    val deviceId: String = "",
    val fileName: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val direction: String = TransferDirection.SEND.name,
    val status: String = TransferStatus.PENDING.name,
    val progressPercent: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun directionEnum(): TransferDirection = safeEnum(direction, TransferDirection.SEND)
    fun statusEnum(): TransferStatus = safeEnum(status, TransferStatus.PENDING)
}

@Keep
@IgnoreExtraProperties
data class SecurityAuditLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val action: String = "",
    val deviceId: String? = null,
    val details: String = "",
    val severity: String = AuditSeverity.INFO.name,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun severityEnum(): AuditSeverity = safeEnum(severity, AuditSeverity.INFO)
}
