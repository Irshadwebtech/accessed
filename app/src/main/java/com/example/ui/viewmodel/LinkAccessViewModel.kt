package com.example.ui.viewmodel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AppLanguage
import com.example.data.model.AppNotification
import com.example.data.model.AuditSeverity
import com.example.data.model.ConnectionHistory
import com.example.data.model.FileTransferRecord
import com.example.data.model.IceCandidateDoc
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
import com.example.data.repository.LinkAccessRepository
import com.example.data.repository.unwrapFirestoreRootError
import com.example.security.DeviceIdentityManager
import com.example.security.PairingLinkPayload
import com.example.service.DeviceTelemetryHelper
import com.example.service.LinkAccessMessagingService
import com.example.service.LocalDeviceSnapshot
import com.example.service.NetworkTransportType
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteControlCommand
import com.example.service.RemoteNavAction
import com.example.service.ScreenShareForegroundService
import com.example.webrtc.TurnCredentialProvider
import com.example.webrtc.WebRtcEngine
import com.example.webrtc.WebRtcTelemetry
import com.google.firebase.Timestamp
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.VideoTrack
import java.io.File
import java.util.UUID

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class GeneratedPairingLink(
    val requestId: String,
    val fullUrl: String,
    val compactCode: String,
    val expiresAtMillis: Long
)

data class PendingPairingPreview(
    val payload: PairingLinkPayload,
    val request: PairingRequest?,
    val isValid: Boolean,
    val errorReason: String? = null
)

class LinkAccessViewModel(
    private val appContext: Context,
    private val repository: LinkAccessRepository,
    private val currentUserId: String,
    private val identityManager: DeviceIdentityManager,
    val webRtcEngine: WebRtcEngine
) : ViewModel() {

    private val auth: FirebaseAuth = Firebase.auth

    private val _localDeviceId = MutableStateFlow("")
    val localDeviceId: StateFlow<String> = _localDeviceId.asStateFlow()

    private val _localFingerprint = MutableStateFlow("")
    val localFingerprint: StateFlow<String> = _localFingerprint.asStateFlow()

    private val _localSnapshot = MutableStateFlow(DeviceTelemetryHelper.captureSnapshot(appContext))
    val localSnapshot: StateFlow<LocalDeviceSnapshot> = _localSnapshot.asStateFlow()

    private val _generatedLink = MutableStateFlow<GeneratedPairingLink?>(null)
    val generatedLink: StateFlow<GeneratedPairingLink?> = _generatedLink.asStateFlow()

    private val _pendingPairingPreview = MutableStateFlow<PendingPairingPreview?>(null)
    val pendingPairingPreview: StateFlow<PendingPairingPreview?> = _pendingPairingPreview.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _activeRole = MutableStateFlow<SessionRole?>(null)
    val activeRole: StateFlow<SessionRole?> = _activeRole.asStateFlow()

    private val _activeSession = MutableStateFlow<RemoteSession?>(null)
    val activeSession: StateFlow<RemoteSession?> = _activeSession.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _turnCredentialInput = MutableStateFlow("")
    val turnCredentialInput: StateFlow<String> = _turnCredentialInput.asStateFlow()

    val remoteVideoTrack: StateFlow<VideoTrack?> = webRtcEngine.remoteVideoTrack
    val webRtcTelemetry: StateFlow<WebRtcTelemetry> = webRtcEngine.telemetry
    val shareServiceState = ScreenShareForegroundService.serviceState

    val preferences: StateFlow<UserPreferences> = repository.observePreferences(currentUserId)
        .catch { emit(UserPreferences(userId = currentUserId)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UserPreferences(userId = currentUserId))

    val devicesState: StateFlow<UiState<List<PairedDevice>>> = repository.observeDevices(currentUserId)
        .map<List<PairedDevice>, UiState<List<PairedDevice>>> { UiState.Success(it) }
        .catch { err -> emit(UiState.Error(unwrapFirestoreRootError(err).localizedMessage ?: "Failed to load devices")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val sessionsState: StateFlow<UiState<List<RemoteSession>>> = repository.observeSessions(currentUserId)
        .map<List<RemoteSession>, UiState<List<RemoteSession>>> { UiState.Success(it) }
        .catch { err -> emit(UiState.Error(unwrapFirestoreRootError(err).localizedMessage ?: "Failed to load sessions")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val historyState: StateFlow<UiState<List<ConnectionHistory>>> = repository.observeHistory(currentUserId)
        .map<List<ConnectionHistory>, UiState<List<ConnectionHistory>>> { UiState.Success(it) }
        .catch { err -> emit(UiState.Error(unwrapFirestoreRootError(err).localizedMessage ?: "Failed to load history")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val notificationsState: StateFlow<UiState<List<AppNotification>>> = repository.observeNotifications(currentUserId)
        .map<List<AppNotification>, UiState<List<AppNotification>>> { UiState.Success(it) }
        .catch { err -> emit(UiState.Error(unwrapFirestoreRootError(err).localizedMessage ?: "Failed to load notifications")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val fileTransfersState: StateFlow<UiState<List<FileTransferRecord>>> = repository.observeFileTransfers(currentUserId)
        .map<List<FileTransferRecord>, UiState<List<FileTransferRecord>>> { UiState.Success(it) }
        .catch { err -> emit(UiState.Error(unwrapFirestoreRootError(err).localizedMessage ?: "Failed to load file transfers")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val auditLogsState: StateFlow<UiState<List<SecurityAuditLog>>> = repository.observeAuditLogs(currentUserId)
        .map<List<SecurityAuditLog>, UiState<List<SecurityAuditLog>>> { UiState.Success(it) }
        .catch { err -> emit(UiState.Error(unwrapFirestoreRootError(err).localizedMessage ?: "Failed to load audit logs")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private var sessionObserverJob: Job? = null
    private var iceObserverJob: Job? = null
    private val processedIceIds = mutableSetOf<String>()
    private var lastOfferHandled: String? = null
    private var lastAnswerHandled: String? = null
    private var sessionStartEpochMs: Long = 0L

    init {
        bootstrapIdentityAndPresence()
        observeWebRtcCallbacks()
        observeNetworkChanges()
        observeServiceCallbacks()
    }

    private fun bootstrapIdentityAndPresence() {
        viewModelScope.launch {
            val user = auth.currentUser
            repository.ensureUserProfileAndPreferences(
                displayName = user?.displayName.orEmpty(),
                email = user?.email.orEmpty(),
                photoUrl = user?.photoUrl?.toString()
            )
            val devId = identityManager.getOrCreateDeviceId()
            val fp = identityManager.getOrCreateKeyFingerprint()
            _localDeviceId.value = devId
            _localFingerprint.value = fp
            syncLocalPresence()
        }

        viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                syncLocalPresence()
            }
        }
    }

    fun refreshLocalTelemetry() {
        _localSnapshot.value = DeviceTelemetryHelper.captureSnapshot(appContext)
        viewModelScope.launch { syncLocalPresence() }
    }

    private suspend fun syncLocalPresence() {
        val devId = _localDeviceId.value.ifBlank { return }
        val fp = _localFingerprint.value.ifBlank { return }
        val snap = DeviceTelemetryHelper.captureSnapshot(appContext)
        _localSnapshot.value = snap
        val presence = when {
            _activeSessionId.value != null -> PresenceStatus.IN_SESSION
            snap.networkType == NetworkTransportType.OFFLINE -> PresenceStatus.OFFLINE
            else -> PresenceStatus.ONLINE
        }
        val cachedFcm = LinkAccessMessagingService.getCachedToken(appContext)
            ?: runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull()
        repository.upsertLocalDevice(
            deviceId = devId,
            snapshot = snap,
            keyFingerprint = fp,
            fcmToken = cachedFcm,
            presenceStatus = presence,
            screenShareReady = true
        )
    }

    fun retryIceConnection() {
        val sessionId = _activeSessionId.value ?: return
        if (_activeRole.value == SessionRole.CONTROLLER) {
            webRtcEngine.restartIce { newOffer ->
                viewModelScope.launch {
                    repository.updateSessionOffer(sessionId, newOffer)
                }
            }
            _bannerMessage.value = "Reconnecting peer stream..."
        }
    }

    private fun observeNetworkChanges() {
        viewModelScope.launch {
            var previousType: NetworkTransportType? = null
            DeviceTelemetryHelper.observeNetworkChanges(appContext).collectLatest { type ->
                _localSnapshot.value = DeviceTelemetryHelper.captureSnapshot(appContext)
                if (previousType != null && previousType != type && type != NetworkTransportType.OFFLINE) {
                    val sessionId = _activeSessionId.value
                    if (sessionId != null && _activeRole.value == SessionRole.CONTROLLER && preferences.value.autoReconnect) {
                        webRtcEngine.restartIce { newOffer ->
                            viewModelScope.launch {
                                repository.updateSessionOffer(sessionId, newOffer)
                            }
                        }
                        _bannerMessage.value = "Network changed to $type — reconnecting stream..."
                    }
                }
                previousType = type
                syncLocalPresence()
            }
        }
    }

    private fun observeWebRtcCallbacks() {
        viewModelScope.launch {
            webRtcEngine.localIceCandidates.collect { candidate ->
                val sessionId = _activeSessionId.value ?: return@collect
                val devId = _localDeviceId.value.ifBlank { return@collect }
                repository.addIceCandidate(
                    sessionId = sessionId,
                    senderDeviceId = devId,
                    sdpMid = candidate.sdpMid ?: "0",
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp
                )
            }
        }

        viewModelScope.launch {
            webRtcEngine.errors.collect { msg ->
                _errorMessage.value = msg
            }
        }

        viewModelScope.launch {
            webRtcEngine.fileEvents.collect { event ->
                when (event) {
                    is WebRtcEngine.FileTransferEvent.Progress -> {
                        repository.updateFileTransferProgress(
                            event.transferId,
                            TransferStatus.TRANSFERRING,
                            event.progressPercent
                        )
                    }

                    is WebRtcEngine.FileTransferEvent.Completed -> {
                        repository.updateFileTransferProgress(
                            event.transferId,
                            TransferStatus.COMPLETED,
                            100
                        )
                        val outDir = File(appContext.filesDir, "received_files").apply { mkdirs() }
                        val safeName = event.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                        runCatching {
                            File(outDir, safeName).writeBytes(event.bytes)
                        }
                        _bannerMessage.value = "File transfer complete: ${event.fileName}"
                    }

                    is WebRtcEngine.FileTransferEvent.Failed -> {
                        repository.updateFileTransferProgress(event.transferId, TransferStatus.FAILED, 0)
                        _errorMessage.value = event.reason
                    }

                    is WebRtcEngine.FileTransferEvent.Cancelled -> {
                        repository.updateFileTransferProgress(event.transferId, TransferStatus.CANCELLED, 0)
                        _bannerMessage.value = "File transfer cancelled"
                    }
                }
            }
        }

        viewModelScope.launch {
            webRtcEngine.telemetry.collect { stats ->
                val sessionId = _activeSessionId.value
                if (sessionId != null && _activeRole.value == SessionRole.TARGET && stats.fps > 0) {
                    repository.updateSessionStats(sessionId, stats.fps, stats.latencyMs)
                }
            }
        }
    }

    private fun observeServiceCallbacks() {
        ScreenShareForegroundService.onPauseToggledCallback = { paused ->
            webRtcEngine.setCapturePaused(paused)
            val sessionId = _activeSessionId.value
            if (sessionId != null) {
                viewModelScope.launch {
                    repository.updateSessionStatus(
                        sessionId,
                        if (paused) SessionStatus.PAUSED else SessionStatus.ACTIVE
                    )
                }
            }
        }

        ScreenShareForegroundService.onSharingStoppedCallback = {
            val sessionId = _activeSessionId.value
            if (sessionId != null) {
                endActiveSession("Screen sharing stopped on target device")
            }
        }
    }

    fun generateConnectionLink() {
        viewModelScope.launch {
            val devId = _localDeviceId.value.ifBlank { identityManager.getOrCreateDeviceId() }
            val snap = DeviceTelemetryHelper.captureSnapshot(appContext)
            val email = auth.currentUser?.email ?: "owner@linkaccess.app"
            val requestId = "pair_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val rawToken = identityManager.generateCryptographicToken()
            val tokenHash = identityManager.hashToken(rawToken)
            val ttlMin = 15L

            val result = repository.createPairingRequest(
                requestId = requestId,
                tokenHash = tokenHash,
                requesterDeviceId = devId,
                requesterDeviceName = snap.deviceName,
                requesterEmail = email,
                ttlMinutes = ttlMin
            )
            result.onSuccess {
                _generatedLink.value = GeneratedPairingLink(
                    requestId = requestId,
                    fullUrl = identityManager.buildPairingLink(currentUserId, requestId, rawToken),
                    compactCode = identityManager.buildShortPairingCode(currentUserId, requestId, rawToken),
                    expiresAtMillis = System.currentTimeMillis() + ttlMin * 60_000L
                )
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Unable to create pairing link"
            }
        }
    }

    fun inspectPairingInput(rawInput: String) {
        val parsed = identityManager.parsePairingInput(rawInput)
        if (parsed == null) {
            _pendingPairingPreview.value = PendingPairingPreview(
                payload = PairingLinkPayload("", "", ""),
                request = null,
                isValid = false,
                errorReason = "Invalid pairing link or code format."
            )
            return
        }
        viewModelScope.launch {
            val res = repository.fetchPairingRequest(parsed.uid, parsed.requestId)
            res.onSuccess { req ->
                if (req == null) {
                    _pendingPairingPreview.value = PendingPairingPreview(
                        payload = parsed,
                        request = null,
                        isValid = false,
                        errorReason = "Pairing request not found."
                    )
                    return@onSuccess
                }
                val expectedHash = identityManager.hashToken(parsed.rawToken)
                val expired = (req.expiresAt?.toDate()?.time ?: 0L) < System.currentTimeMillis()
                when {
                    req.tokenHash != expectedHash -> {
                        _pendingPairingPreview.value = PendingPairingPreview(
                            parsed, req, false, "Security token mismatch."
                        )
                    }
                    req.statusEnum() != PairingRequestStatus.PENDING -> {
                        _pendingPairingPreview.value = PendingPairingPreview(
                            parsed, req, false, "This pairing link has already been used (${req.status})."
                        )
                    }
                    expired -> {
                        repository.rejectOrExpirePairingRequest(parsed.requestId, PairingRequestStatus.EXPIRED)
                        _pendingPairingPreview.value = PendingPairingPreview(
                            parsed, req, false, "Pairing link expired. Generate a fresh link from the controller."
                        )
                    }
                    else -> {
                        _pendingPairingPreview.value = PendingPairingPreview(parsed, req, true, null)
                    }
                }
            }.onFailure { err ->
                _pendingPairingPreview.value = PendingPairingPreview(
                    payload = parsed,
                    request = null,
                    isValid = false,
                    errorReason = err.localizedMessage ?: "Failed to validate pairing link."
                )
            }
        }
    }

    fun approvePendingPairing() {
        val preview = _pendingPairingPreview.value ?: return
        if (!preview.isValid) return
        viewModelScope.launch {
            val devId = _localDeviceId.value.ifBlank { identityManager.getOrCreateDeviceId() }
            val snap = DeviceTelemetryHelper.captureSnapshot(appContext)
            syncLocalPresence()
            repository.approvePairingRequest(
                requestId = preview.payload.requestId,
                targetDeviceId = devId,
                targetDeviceName = snap.deviceName
            ).onSuccess {
                _pendingPairingPreview.value = null
                _bannerMessage.value = "Device paired and registered securely."
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Pairing approval failed"
            }
        }
    }

    fun declinePendingPairing() {
        val preview = _pendingPairingPreview.value ?: return
        viewModelScope.launch {
            if (preview.payload.requestId.isNotBlank()) {
                repository.rejectOrExpirePairingRequest(
                    preview.payload.requestId,
                    PairingRequestStatus.REJECTED
                )
            }
            _pendingPairingPreview.value = null
        }
    }

    fun clearPendingPairing() {
        _pendingPairingPreview.value = null
    }

    fun startControllerSession(targetDevice: PairedDevice) {
        if (targetDevice.pairingEnum() == PairingStatus.REVOKED) {
            _errorMessage.value = "This device has been revoked. Pair again to reconnect."
            return
        }
        viewModelScope.launch {
            val ctrlId = _localDeviceId.value.ifBlank { identityManager.getOrCreateDeviceId() }
            val snap = DeviceTelemetryHelper.captureSnapshot(appContext)
            val sessionId = "sess_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val quality = preferences.value.defaultQualityEnum()

            val iceConfig = TurnCredentialProvider.resolveIceServers(
                auth = auth,
                customTurnUrl = preferences.value.customTurnUrl.orEmpty(),
                customTurnUsername = preferences.value.customTurnUsername.orEmpty(),
                customTurnCredential = _turnCredentialInput.value
            )

            repository.createRemoteSession(
                sessionId = sessionId,
                controllerDeviceId = ctrlId,
                controllerDeviceName = snap.deviceName,
                targetDeviceId = targetDevice.id,
                targetDeviceName = targetDevice.deviceName,
                qualityPreset = quality
            ).onSuccess {
                attachToSession(sessionId, SessionRole.CONTROLLER)
                webRtcEngine.initializePeerConnection(
                    iceServers = iceConfig.iceServers,
                    turnConfigured = iceConfig.turnConfigured,
                    diagnosticSource = iceConfig.sourceLabel,
                    isController = true
                )
                webRtcEngine.createOffer { offerSdp ->
                    viewModelScope.launch {
                        repository.updateSessionOffer(sessionId, offerSdp)
                    }
                }
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Unable to start remote session"
            }
        }
    }

    fun acceptIncomingSessionAsTarget(
        session: RemoteSession,
        mediaProjectionResultCode: Int,
        mediaProjectionData: Intent
    ) {
        if (mediaProjectionResultCode != Activity.RESULT_OK) {
            _errorMessage.value = "Screen sharing permission was declined."
            return
        }
        viewModelScope.launch {
            attachToSession(session.id, SessionRole.TARGET)
            RemoteControlAccessibilityService.setSessionAuthorization(session.remoteControlEnabled)

            ScreenShareForegroundService.start(
                appContext,
                session.id,
                mediaProjectionResultCode,
                mediaProjectionData
            )

            val iceConfig = TurnCredentialProvider.resolveIceServers(
                auth = auth,
                customTurnUrl = preferences.value.customTurnUrl.orEmpty(),
                customTurnUsername = preferences.value.customTurnUsername.orEmpty(),
                customTurnCredential = _turnCredentialInput.value
            )

            webRtcEngine.initializePeerConnection(
                iceServers = iceConfig.iceServers,
                turnConfigured = iceConfig.turnConfigured,
                diagnosticSource = iceConfig.sourceLabel,
                isController = false
            )
            webRtcEngine.startScreenShareCapture(
                mediaProjectionIntent = mediaProjectionData,
                preset = session.qualityEnum(),
                onProjectionStopped = {
                    endActiveSession("Screen sharing stopped on device")
                }
            )

            val offer = session.offerSdp
            if (!offer.isNullOrBlank()) {
                lastOfferHandled = offer
                webRtcEngine.handleRemoteOfferAndCreateAnswer(offer) { answerSdp ->
                    viewModelScope.launch {
                        repository.updateSessionAnswerAndActivate(session.id, answerSdp)
                    }
                }
            } else {
                repository.updateSessionStatus(session.id, SessionStatus.ACTIVE)
            }
            repository.logAuditEvent(
                action = "SCREEN_SHARE_APPROVED",
                deviceId = _localDeviceId.value,
                details = "Owner approved live screen sharing for session ${session.id}",
                severity = AuditSeverity.INFO
            )
        }
    }

    fun rejectIncomingSession(session: RemoteSession) {
        viewModelScope.launch {
            repository.updateSessionStatus(session.id, SessionStatus.REJECTED, "Rejected by device owner")
            repository.recordSessionHistory(
                sessionId = session.id,
                deviceId = session.controllerDeviceId,
                deviceName = session.controllerDeviceName,
                role = SessionRole.TARGET,
                outcome = "REJECTED",
                durationSeconds = 0L
            )
            _bannerMessage.value = "Connection request rejected."
        }
    }

    fun rejoinSession(session: RemoteSession) {
        val role = if (session.controllerDeviceId == _localDeviceId.value) SessionRole.CONTROLLER else SessionRole.TARGET
        attachToSession(session.id, role)
        if (role == SessionRole.CONTROLLER) {
            viewModelScope.launch {
                val iceConfig = TurnCredentialProvider.resolveIceServers(
                    auth = auth,
                    customTurnUrl = preferences.value.customTurnUrl.orEmpty(),
                    customTurnUsername = preferences.value.customTurnUsername.orEmpty(),
                    customTurnCredential = _turnCredentialInput.value
                )
                webRtcEngine.initializePeerConnection(
                    iceServers = iceConfig.iceServers,
                    turnConfigured = iceConfig.turnConfigured,
                    diagnosticSource = iceConfig.sourceLabel,
                    isController = true
                )
                webRtcEngine.createOffer { offerSdp ->
                    viewModelScope.launch {
                        repository.updateSessionOffer(session.id, offerSdp)
                    }
                }
            }
        }
    }

    private fun attachToSession(sessionId: String, role: SessionRole) {
        _activeSessionId.value = sessionId
        _activeRole.value = role
        sessionStartEpochMs = System.currentTimeMillis()
        processedIceIds.clear()
        lastOfferHandled = null
        lastAnswerHandled = null

        sessionObserverJob?.cancel()
        sessionObserverJob = viewModelScope.launch {
            repository.observeSession(currentUserId, sessionId).collectLatest { session ->
                _activeSession.value = session
                if (session == null) return@collectLatest

                if (role == SessionRole.TARGET) {
                    RemoteControlAccessibilityService.setSessionAuthorization(
                        session.remoteControlEnabled && session.statusEnum() == SessionStatus.ACTIVE
                    )
                    val offer = session.offerSdp
                    if (!offer.isNullOrBlank() && offer != lastOfferHandled) {
                        lastOfferHandled = offer
                        webRtcEngine.handleRemoteOfferAndCreateAnswer(offer) { answer ->
                            viewModelScope.launch {
                                repository.updateSessionAnswerAndActivate(sessionId, answer)
                            }
                        }
                    }
                } else {
                    val answer = session.answerSdp
                    if (!answer.isNullOrBlank() && answer != lastAnswerHandled) {
                        lastAnswerHandled = answer
                        webRtcEngine.handleRemoteAnswer(answer)
                    }
                }

                if (session.statusEnum() == SessionStatus.ENDED || session.statusEnum() == SessionStatus.REJECTED) {
                    cleanupLocalSessionState()
                }
            }
        }

        iceObserverJob?.cancel()
        iceObserverJob = viewModelScope.launch {
            repository.observeIceCandidates(currentUserId, sessionId).collectLatest { candidates ->
                val myDevId = _localDeviceId.value
                candidates.forEach { doc ->
                    if (doc.senderDeviceId != myDevId && processedIceIds.add(doc.id)) {
                        webRtcEngine.addRemoteIceCandidate(
                            sdpMid = doc.sdpMid,
                            sdpMLineIndex = doc.sdpMLineIndex.toInt(),
                            candidateStr = doc.candidate
                        )
                    }
                }
            }
        }
    }

    fun toggleRemoteControl(enabled: Boolean) {
        val sessionId = _activeSessionId.value ?: return
        viewModelScope.launch {
            if (_activeRole.value == SessionRole.TARGET) {
                RemoteControlAccessibilityService.setSessionAuthorization(enabled)
            }
            repository.updateSessionRemoteControl(sessionId, enabled)
            repository.logAuditEvent(
                action = if (enabled) "REMOTE_CONTROL_ENABLED" else "REMOTE_CONTROL_DISABLED",
                deviceId = _localDeviceId.value,
                details = "Remote control toggled ${if (enabled) "ON" else "OFF"} for session $sessionId",
                severity = AuditSeverity.INFO
            )
        }
    }

    fun togglePauseResume() {
        val session = _activeSession.value ?: return
        val currentlyPaused = session.statusEnum() == SessionStatus.PAUSED
        val nextStatus = if (currentlyPaused) SessionStatus.ACTIVE else SessionStatus.PAUSED
        viewModelScope.launch {
            if (_activeRole.value == SessionRole.TARGET) {
                ScreenShareForegroundService.togglePause(appContext)
            }
            repository.updateSessionStatus(session.id, nextStatus)
        }
    }

    fun changeQualityPreset(preset: QualityPreset) {
        val sessionId = _activeSessionId.value ?: return
        webRtcEngine.applyQualityPreset(preset)
        viewModelScope.launch {
            repository.updateSessionQuality(sessionId, preset)
        }
    }

    fun sendTap(normalizedX: Float, normalizedY: Float) {
        val session = _activeSession.value ?: return
        if (!session.remoteControlEnabled) return
        webRtcEngine.sendControlCommand(
            RemoteControlCommand(type = "TAP", x = normalizedX, y = normalizedY)
        )
    }

    fun sendSwipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val session = _activeSession.value ?: return
        if (!session.remoteControlEnabled) return
        webRtcEngine.sendControlCommand(
            RemoteControlCommand(type = "SWIPE", x = x1, y = y1, endX = x2, endY = y2, durationMs = 220L)
        )
    }

    fun sendNavAction(action: RemoteNavAction) {
        val session = _activeSession.value ?: return
        if (!session.remoteControlEnabled) return
        webRtcEngine.sendControlCommand(RemoteControlCommand(type = "NAV", navAction = action))
    }

    fun sendRemoteText(text: String) {
        val session = _activeSession.value ?: return
        if (!session.remoteControlEnabled || text.isBlank()) return
        webRtcEngine.sendControlCommand(RemoteControlCommand(type = "TEXT", text = text))
    }

    fun startFileTransfer(uri: Uri) {
        val session = _activeSession.value ?: return
        val transferId = "ft_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        var fileName = "shared_file"
        var sizeBytes = 0L
        val mimeType = appContext.contentResolver.getType(uri) ?: "application/octet-stream"

        appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
            }
        }

        if (sizeBytes > WebRtcEngine.MAX_FILE_SIZE_BYTES) {
            _errorMessage.value = "File is too large (${sizeBytes / (1024 * 1024)} MB). Max allowed is 25 MB."
            return
        }

        viewModelScope.launch {
            val peerDeviceId = if (_activeRole.value == SessionRole.CONTROLLER) {
                session.targetDeviceId
            } else {
                session.controllerDeviceId
            }
            repository.createFileTransferRecord(
                transferId = transferId,
                sessionId = session.id,
                deviceId = peerDeviceId,
                fileName = fileName,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                direction = TransferDirection.SEND
            ).onSuccess {
                webRtcEngine.sendFileOverDataChannel(transferId, uri, fileName, mimeType, sizeBytes)
            }
        }
    }

    fun cancelFileTransfer(transferId: String) {
        webRtcEngine.cancelFileTransfer(transferId)
        viewModelScope.launch {
            repository.updateFileTransferProgress(transferId, TransferStatus.CANCELLED, 0)
        }
    }

    fun endActiveSession(reason: String = "Disconnected by user") {
        val session = _activeSession.value
        val sessionId = _activeSessionId.value ?: return
        val role = _activeRole.value ?: SessionRole.CONTROLLER
        val duration = ((System.currentTimeMillis() - sessionStartEpochMs) / 1000L).coerceAtLeast(0L)

        viewModelScope.launch {
            repository.updateSessionStatus(sessionId, SessionStatus.ENDED, reason)
            if (session != null) {
                val peerId = if (role == SessionRole.CONTROLLER) session.targetDeviceId else session.controllerDeviceId
                val peerName = if (role == SessionRole.CONTROLLER) session.targetDeviceName else session.controllerDeviceName
                repository.recordSessionHistory(
                    sessionId = sessionId,
                    deviceId = peerId,
                    deviceName = peerName,
                    role = role,
                    outcome = "COMPLETED",
                    durationSeconds = duration
                )
            }
            cleanupLocalSessionState()
        }
    }

    private fun cleanupLocalSessionState() {
        sessionObserverJob?.cancel()
        sessionObserverJob = null
        iceObserverJob?.cancel()
        iceObserverJob = null
        RemoteControlAccessibilityService.setSessionAuthorization(false)
        if (ScreenShareForegroundService.serviceState.value.isSharing) {
            ScreenShareForegroundService.stop(appContext)
        }
        webRtcEngine.closeSession()
        _activeSessionId.value = null
        _activeRole.value = null
        _activeSession.value = null
    }

    fun revokePairedDevice(device: PairedDevice) {
        viewModelScope.launch {
            repository.revokeDevice(device.id, device.deviceName)
                .onSuccess { _bannerMessage.value = "${device.deviceName} revoked." }
                .onFailure { _errorMessage.value = it.localizedMessage ?: "Failed to revoke device" }
        }
    }

    fun deletePairedDevice(device: PairedDevice) {
        viewModelScope.launch {
            repository.removeDevice(device.id)
                .onSuccess { _bannerMessage.value = "${device.deviceName} removed." }
                .onFailure { _errorMessage.value = it.localizedMessage ?: "Failed to remove device" }
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch { repository.markNotificationRead(notificationId) }
    }

    fun updateSettings(
        language: AppLanguage = preferences.value.languageEnum(),
        themeMode: ThemeMode = preferences.value.themeModeEnum(),
        defaultQuality: QualityPreset = preferences.value.defaultQualityEnum(),
        autoReconnect: Boolean = preferences.value.autoReconnect,
        requireConfirmBeforeControl: Boolean = preferences.value.requireConfirmBeforeControl,
        customTurnUrl: String = preferences.value.customTurnUrl.orEmpty(),
        customTurnUsername: String = preferences.value.customTurnUsername.orEmpty(),
        turnCredential: String = _turnCredentialInput.value
    ) {
        _turnCredentialInput.value = turnCredential
        viewModelScope.launch {
            repository.updatePreferences(
                language = language,
                themeMode = themeMode,
                defaultQuality = defaultQuality,
                autoReconnect = autoReconnect,
                requireConfirmBeforeControl = requireConfirmBeforeControl,
                customTurnUrl = customTurnUrl,
                customTurnUsername = customTurnUsername
            )
        }
    }

    fun dismissBanner() {
        _bannerMessage.value = null
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    override fun onCleared() {
        cleanupLocalSessionState()
        webRtcEngine.release()
        super.onCleared()
    }
}
