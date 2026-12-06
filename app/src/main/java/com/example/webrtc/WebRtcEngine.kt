package com.example.webrtc

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.net.Uri
import android.util.Log
import com.example.data.model.QualityPreset
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteControlCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

enum class ConnectionQualityGrade {
    CONNECTING,
    EXCELLENT,
    GOOD,
    FAIR,
    POOR,
    DISCONNECTED
}

data class WebRtcTelemetry(
    val fps: Int = 0,
    val latencyMs: Int = 0,
    val bitrateKbps: Int = 0,
    val iceState: PeerConnection.IceConnectionState = PeerConnection.IceConnectionState.NEW,
    val qualityGrade: ConnectionQualityGrade = ConnectionQualityGrade.CONNECTING,
    val turnConfigured: Boolean = false,
    val icePathLabel: String = "STUN / Checking",
    val diagnosticNote: String = "",
    val isRemoteVideoActive: Boolean = false
)

@Serializable
data class FileChunkPacket(
    val transferId: String,
    val action: String, // META, CHUNK, COMPLETE, CANCEL
    val fileName: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val chunkIndex: Int = 0,
    val totalChunks: Int = 0,
    val base64Data: String = ""
)

data class IncomingFileBuffer(
    val transferId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val totalChunks: Int,
    val output: ByteArrayOutputStream = ByteArrayOutputStream()
)

class WebRtcEngine(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val eglBase: EglBase = EglBase.create()
    private val factory: PeerConnectionFactory

    private var peerConnection: PeerConnection? = null
    private var videoCapturer: VideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null

    private var controlDataChannel: DataChannel? = null
    private var fileDataChannel: DataChannel? = null
    private var statsJob: Job? = null

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    private val _telemetry = MutableStateFlow(WebRtcTelemetry())
    val telemetry: StateFlow<WebRtcTelemetry> = _telemetry.asStateFlow()

    private val _localIceCandidates = MutableSharedFlow<IceCandidate>(extraBufferCapacity = 64)
    val localIceCandidates: SharedFlow<IceCandidate> = _localIceCandidates.asSharedFlow()

    private val _fileEvents = MutableSharedFlow<FileTransferEvent>(extraBufferCapacity = 32)
    val fileEvents: SharedFlow<FileTransferEvent> = _fileEvents.asSharedFlow()

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    private val pendingIceCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false
    private val incomingFileBuffers = mutableMapOf<String, IncomingFileBuffer>()
    private val activeCancelledTransfers = mutableSetOf<String>()

    sealed interface FileTransferEvent {
        data class Progress(val transferId: String, val progressPercent: Int) : FileTransferEvent
        data class Completed(val transferId: String, val fileName: String, val bytes: ByteArray) : FileTransferEvent
        data class Failed(val transferId: String, val reason: String) : FileTransferEvent
        data class Cancelled(val transferId: String) : FileTransferEvent
    }

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
    }

    fun initializePeerConnection(
        turnUrl: String = "",
        turnUsername: String = "",
        turnCredential: String = "",
        isController: Boolean
    ) {
        val iceServers = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val hasTurn = turnUrl.isNotBlank()
        if (hasTurn) {
            val builder = PeerConnection.IceServer.builder(turnUrl.trim())
            if (turnUsername.isNotBlank()) builder.setUsername(turnUsername.trim())
            if (turnCredential.isNotBlank()) builder.setPassword(turnCredential.trim())
            iceServers.add(builder.createIceServer())
        }
        initializePeerConnection(
            iceServers = iceServers,
            turnConfigured = hasTurn,
            diagnosticSource = if (hasTurn) "Custom TURN" else "Default STUN",
            isController = isController
        )
    }

    fun initializePeerConnection(
        iceServers: List<PeerConnection.IceServer>,
        turnConfigured: Boolean,
        diagnosticSource: String,
        isController: Boolean
    ) {
        closePeerConnectionOnly()

        _telemetry.value = _telemetry.value.copy(
            turnConfigured = turnConfigured,
            icePathLabel = diagnosticSource,
            diagnosticNote = "Initializing peer connection...",
            qualityGrade = ConnectionQualityGrade.CONNECTING
        )

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        peerConnection = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                val safeState = state ?: PeerConnection.IceConnectionState.NEW
                val grade = when (safeState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> ConnectionQualityGrade.GOOD
                    PeerConnection.IceConnectionState.CHECKING -> ConnectionQualityGrade.CONNECTING
                    PeerConnection.IceConnectionState.DISCONNECTED -> ConnectionQualityGrade.FAIR
                    PeerConnection.IceConnectionState.FAILED,
                    PeerConnection.IceConnectionState.CLOSED -> ConnectionQualityGrade.DISCONNECTED
                    else -> ConnectionQualityGrade.CONNECTING
                }
                val note = when (safeState) {
                    PeerConnection.IceConnectionState.CHECKING -> "Negotiating ICE peer path..."
                    PeerConnection.IceConnectionState.DISCONNECTED -> "Connection interrupted — attempting ICE restart"
                    PeerConnection.IceConnectionState.FAILED -> "Strict NAT/CGNAT detected — enable TURN relay or switch networks"
                    else -> ""
                }
                _telemetry.value = _telemetry.value.copy(
                    iceState = safeState,
                    qualityGrade = grade,
                    diagnosticNote = note
                )
                if (safeState == PeerConnection.IceConnectionState.FAILED) {
                    _errors.tryEmit("WebRTC ICE connection failed. Check network or TURN relay availability.")
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}

            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate?.let { _localIceCandidates.tryEmit(it) }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}

            override fun onDataChannel(channel: DataChannel?) {
                channel ?: return
                attachDataChannelObserver(channel)
            }

            override fun onRenegotiationNeeded() {}

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    track.setEnabled(true)
                    _remoteVideoTrack.value = track
                    _telemetry.value = _telemetry.value.copy(isRemoteVideoActive = true)
                }
            }

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) {
                    track.setEnabled(true)
                    _remoteVideoTrack.value = track
                    _telemetry.value = _telemetry.value.copy(isRemoteVideoActive = true)
                }
            }
        })

        if (isController) {
            peerConnection?.addTransceiver(
                org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
            )
            val ctrl = peerConnection?.createDataChannel("linkaccess-control", DataChannel.Init().apply {
                ordered = true
            })
            ctrl?.let { attachDataChannelObserver(it) }

            val files = peerConnection?.createDataChannel("linkaccess-files", DataChannel.Init().apply {
                ordered = true
            })
            files?.let { attachDataChannelObserver(it) }
        }

        startStatsPolling()
    }

    fun startScreenShareCapture(
        mediaProjectionIntent: Intent,
        preset: QualityPreset = QualityPreset.AUTO,
        onProjectionStopped: () -> Unit
    ) {
        stopCaptureOnly()
        val (width, height, fps) = dimensionsForPreset(preset)

        val capturer = ScreenCapturerAndroid(mediaProjectionIntent, object : MediaProjection.Callback() {
            override fun onStop() {
                onProjectionStopped()
            }
        })
        videoCapturer = capturer
        surfaceTextureHelper = SurfaceTextureHelper.create("LinkAccessScreenThread", eglBase.eglBaseContext)
        videoSource = factory.createVideoSource(capturer.isScreencast)
        capturer.initialize(surfaceTextureHelper, context.applicationContext, videoSource?.capturerObserver)
        capturer.startCapture(width, height, fps)

        val track = factory.createVideoTrack("linkaccess_screen_video", videoSource)
        track.setEnabled(true)
        localVideoTrack = track
        peerConnection?.addTrack(track, listOf("linkaccess_stream"))
    }

    fun applyQualityPreset(preset: QualityPreset) {
        val (width, height, fps) = dimensionsForPreset(preset)
        runCatching {
            videoCapturer?.changeCaptureFormat(width, height, fps)
        }
        val maxBitrate = when (preset) {
            QualityPreset.HD -> 3_500_000
            QualityPreset.BALANCED -> 1_800_000
            QualityPreset.LOW_BANDWIDTH -> 750_000
            QualityPreset.AUTO -> 2_200_000
        }
        peerConnection?.senders?.forEach { sender ->
            if (sender.track()?.kind() == "video") {
                val params = sender.parameters
                params.encodings.forEach { enc ->
                    enc.maxBitrateBps = maxBitrate
                    enc.maxFramerate = fps
                }
                sender.parameters = params
            }
        }
    }

    fun setCapturePaused(paused: Boolean) {
        localVideoTrack?.setEnabled(!paused)
    }

    fun createOffer(onSdpReady: (String) -> Unit) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp ?: return
                pc.setLocalDescription(SimpleSdpObserver(), sdp)
                onSdpReady(sdp.description)
            }

            override fun onCreateFailure(error: String?) {
                _errors.tryEmit("Failed to create WebRTC offer: ${error ?: "unknown"}")
            }
        }, constraints)
    }

    fun handleRemoteOfferAndCreateAnswer(offerSdp: String, onAnswerReady: (String) -> Unit) {
        val pc = peerConnection ?: return
        val remoteSdp = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIceCandidates()
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answer: SessionDescription?) {
                        answer ?: return
                        pc.setLocalDescription(SimpleSdpObserver(), answer)
                        onAnswerReady(answer.description)
                    }

                    override fun onCreateFailure(error: String?) {
                        _errors.tryEmit("Failed to create WebRTC answer: ${error ?: "unknown"}")
                    }
                }, MediaConstraints())
            }

            override fun onSetFailure(error: String?) {
                _errors.tryEmit("Failed to set remote offer: ${error ?: "unknown"}")
            }
        }, remoteSdp)
    }

    fun handleRemoteAnswer(answerSdp: String) {
        val pc = peerConnection ?: return
        val remoteSdp = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIceCandidates()
            }

            override fun onSetFailure(error: String?) {
                _errors.tryEmit("Failed to set remote answer: ${error ?: "unknown"}")
            }
        }, remoteSdp)
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidateStr: String) {
        val candidate = IceCandidate(sdpMid, sdpMLineIndex, candidateStr)
        if (!remoteDescriptionSet || peerConnection == null) {
            pendingIceCandidates.add(candidate)
        } else {
            peerConnection?.addIceCandidate(candidate)
        }
    }

    fun restartIce(onOfferReady: (String) -> Unit) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp ?: return
                pc.setLocalDescription(SimpleSdpObserver(), sdp)
                onOfferReady(sdp.description)
            }
        }, constraints)
    }

    fun sendControlCommand(command: RemoteControlCommand): Boolean {
        val channel = controlDataChannel
        if (channel == null || channel.state() != DataChannel.State.OPEN) {
            return false
        }
        val payload = json.encodeToString(command).toByteArray(Charsets.UTF_8)
        return channel.send(DataChannel.Buffer(ByteBuffer.wrap(payload), false))
    }

    fun sendFileOverDataChannel(
        transferId: String,
        uri: Uri,
        fileName: String,
        mimeType: String,
        sizeBytes: Long
    ) {
        val channel = fileDataChannel
        if (channel == null || channel.state() != DataChannel.State.OPEN) {
            _fileEvents.tryEmit(FileTransferEvent.Failed(transferId, "WebRTC file channel not connected"))
            return
        }
        if (sizeBytes > MAX_FILE_SIZE_BYTES) {
            _fileEvents.tryEmit(FileTransferEvent.Failed(transferId, "File exceeds 25 MB direct transfer limit"))
            return
        }

        scope.launch {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Unable to read selected file")
                val chunkSize = 12 * 1024
                val totalChunks = ((bytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)

                sendPacket(
                    channel,
                    FileChunkPacket(
                        transferId = transferId,
                        action = "META",
                        fileName = fileName,
                        mimeType = mimeType,
                        sizeBytes = bytes.size.toLong(),
                        totalChunks = totalChunks
                    )
                )

                for (index in 0 until totalChunks) {
                    if (activeCancelledTransfers.remove(transferId)) {
                        sendPacket(channel, FileChunkPacket(transferId = transferId, action = "CANCEL"))
                        _fileEvents.tryEmit(FileTransferEvent.Cancelled(transferId))
                        return@launch
                    }
                    val from = index * chunkSize
                    val to = minOf(from + chunkSize, bytes.size)
                    val slice = bytes.copyOfRange(from, to)
                    val encoded = android.util.Base64.encodeToString(slice, android.util.Base64.NO_WRAP)
                    sendPacket(
                        channel,
                        FileChunkPacket(
                            transferId = transferId,
                            action = "CHUNK",
                            chunkIndex = index,
                            totalChunks = totalChunks,
                            base64Data = encoded
                        )
                    )
                    val progress = (((index + 1) * 100) / totalChunks).coerceIn(1, 99)
                    _fileEvents.tryEmit(FileTransferEvent.Progress(transferId, progress))
                    delay(8L)
                }

                sendPacket(channel, FileChunkPacket(transferId = transferId, action = "COMPLETE"))
                _fileEvents.tryEmit(FileTransferEvent.Completed(transferId, fileName, bytes))
            } catch (e: Exception) {
                Log.e(TAG, "File transfer error", e)
                _fileEvents.tryEmit(FileTransferEvent.Failed(transferId, e.localizedMessage ?: "Transfer failed"))
            }
        }
    }

    fun cancelFileTransfer(transferId: String) {
        activeCancelledTransfers.add(transferId)
        fileDataChannel?.let { channel ->
            if (channel.state() == DataChannel.State.OPEN) {
                sendPacket(channel, FileChunkPacket(transferId = transferId, action = "CANCEL"))
            }
        }
    }

    private fun sendPacket(channel: DataChannel, packet: FileChunkPacket) {
        val raw = json.encodeToString(packet).toByteArray(Charsets.UTF_8)
        channel.send(DataChannel.Buffer(ByteBuffer.wrap(raw), false))
    }

    private fun attachDataChannelObserver(channel: DataChannel) {
        when (channel.label()) {
            "linkaccess-control" -> controlDataChannel = channel
            "linkaccess-files" -> fileDataChannel = channel
        }
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {}
            override fun onMessage(buffer: DataChannel.Buffer?) {
                buffer ?: return
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                val payload = String(bytes, Charsets.UTF_8)

                when (channel.label()) {
                    "linkaccess-control" -> {
                        runCatching {
                            val cmd = json.decodeFromString<RemoteControlCommand>(payload)
                            RemoteControlAccessibilityService.dispatchRemoteCommand(cmd)
                        }
                    }

                    "linkaccess-files" -> handleIncomingFilePacket(payload)
                }
            }
        })
    }

    private fun handleIncomingFilePacket(payload: String) {
        runCatching {
            val packet = json.decodeFromString<FileChunkPacket>(payload)
            when (packet.action) {
                "META" -> {
                    incomingFileBuffers[packet.transferId] = IncomingFileBuffer(
                        transferId = packet.transferId,
                        fileName = packet.fileName,
                        mimeType = packet.mimeType,
                        sizeBytes = packet.sizeBytes,
                        totalChunks = packet.totalChunks
                    )
                    _fileEvents.tryEmit(FileTransferEvent.Progress(packet.transferId, 0))
                }

                "CHUNK" -> {
                    val buf = incomingFileBuffers[packet.transferId] ?: return
                    val chunk = android.util.Base64.decode(packet.base64Data, android.util.Base64.NO_WRAP)
                    buf.output.write(chunk)
                    val progress = (((packet.chunkIndex + 1) * 100) / packet.totalChunks.coerceAtLeast(1)).coerceIn(1, 99)
                    _fileEvents.tryEmit(FileTransferEvent.Progress(packet.transferId, progress))
                }

                "COMPLETE" -> {
                    val buf = incomingFileBuffers.remove(packet.transferId) ?: return
                    _fileEvents.tryEmit(
                        FileTransferEvent.Completed(
                            transferId = buf.transferId,
                            fileName = buf.fileName,
                            bytes = buf.output.toByteArray()
                        )
                    )
                }

                "CANCEL" -> {
                    incomingFileBuffers.remove(packet.transferId)
                    _fileEvents.tryEmit(FileTransferEvent.Cancelled(packet.transferId))
                }
            }
        }
    }

    private fun flushPendingIceCandidates() {
        val pc = peerConnection ?: return
        pendingIceCandidates.forEach { pc.addIceCandidate(it) }
        pendingIceCandidates.clear()
    }

    private fun startStatsPolling() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive) {
                delay(2000L)
                val pc = peerConnection ?: continue
                pc.getStats { report ->
                    var fps = 0
                    var rttMs = 0
                    var kbps = 0
                    var detectedPath: String? = null
                    report.statsMap.values.forEach { stats ->
                        if (stats.type == "inbound-rtp" || stats.type == "outbound-rtp") {
                            val kind = stats.members["kind"]?.toString()
                            if (kind == "video") {
                                (stats.members["framesPerSecond"] as? Number)?.toInt()?.let { fps = it }
                            }
                        }
                        if (stats.type == "candidate-pair") {
                            val nominated = stats.members["nominated"] as? Boolean ?: false
                            if (nominated) {
                                val rttSec = (stats.members["currentRoundTripTime"] as? Number)?.toDouble() ?: 0.0
                                rttMs = (rttSec * 1000.0).toInt().coerceIn(0, 60000)
                                val bitrate = (stats.members["availableOutgoingBitrate"] as? Number)?.toDouble() ?: 0.0
                                kbps = (bitrate / 1000.0).toInt().coerceAtLeast(0)

                                val localId = stats.members["localCandidateId"]?.toString()
                                val remoteId = stats.members["remoteCandidateId"]?.toString()
                                val localType = report.statsMap[localId]?.members?.get("candidateType")?.toString()
                                val remoteType = report.statsMap[remoteId]?.members?.get("candidateType")?.toString()
                                detectedPath = when {
                                    localType == "relay" || remoteType == "relay" -> "TURN Relay"
                                    localType == "srflx" || remoteType == "srflx" || localType == "prflx" -> "STUN P2P"
                                    localType == "host" -> "Direct LAN"
                                    else -> null
                                }
                            }
                        }
                    }
                    val currentIce = _telemetry.value.iceState
                    val grade = when {
                        currentIce == PeerConnection.IceConnectionState.FAILED ||
                            currentIce == PeerConnection.IceConnectionState.CLOSED -> ConnectionQualityGrade.DISCONNECTED
                        currentIce == PeerConnection.IceConnectionState.CHECKING ||
                            currentIce == PeerConnection.IceConnectionState.NEW -> ConnectionQualityGrade.CONNECTING
                        rttMs in 1..80 -> ConnectionQualityGrade.EXCELLENT
                        rttMs in 81..180 || rttMs == 0 -> ConnectionQualityGrade.GOOD
                        rttMs in 181..350 -> ConnectionQualityGrade.FAIR
                        else -> ConnectionQualityGrade.POOR
                    }
                    _telemetry.value = _telemetry.value.copy(
                        fps = fps,
                        latencyMs = rttMs,
                        bitrateKbps = kbps,
                        icePathLabel = detectedPath ?: _telemetry.value.icePathLabel,
                        qualityGrade = grade
                    )
                }
            }
        }
    }

    private fun dimensionsForPreset(preset: QualityPreset): Triple<Int, Int, Int> = when (preset) {
        QualityPreset.HD -> Triple(1080, 1920, 30)
        QualityPreset.BALANCED -> Triple(720, 1280, 24)
        QualityPreset.LOW_BANDWIDTH -> Triple(480, 854, 15)
        QualityPreset.AUTO -> Triple(720, 1280, 24)
    }

    private fun stopCaptureOnly() {
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
    }

    private fun closePeerConnectionOnly() {
        statsJob?.cancel()
        statsJob = null
        stopCaptureOnly()
        runCatching { controlDataChannel?.close() }
        controlDataChannel = null
        runCatching { fileDataChannel?.close() }
        fileDataChannel = null
        runCatching { peerConnection?.close() }
        peerConnection = null
        remoteDescriptionSet = false
        pendingIceCandidates.clear()
        _remoteVideoTrack.value = null
        _telemetry.value = WebRtcTelemetry()
    }

    fun closeSession() {
        closePeerConnectionOnly()
    }

    fun release() {
        closePeerConnectionOnly()
        runCatching { factory.dispose() }
        runCatching { eglBase.release() }
    }

    companion object {
        private const val TAG = "LinkAccessWebRTC"
        const val MAX_FILE_SIZE_BYTES = 25L * 1024L * 1024L
    }
}

open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}
