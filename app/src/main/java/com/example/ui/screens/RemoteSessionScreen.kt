package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.FileTransferRecord
import com.example.data.model.QualityPreset
import com.example.data.model.RemoteSession
import com.example.data.model.SessionRole
import com.example.data.model.SessionStatus
import com.example.data.model.TransferStatus
import com.example.service.RemoteNavAction
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldOnline
import com.example.ui.viewmodel.UiState
import com.example.webrtc.ConnectionQualityGrade
import com.example.webrtc.WebRtcEngine
import com.example.webrtc.WebRtcTelemetry
import org.webrtc.PeerConnection
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteSessionScreen(
    strings: AppStrings,
    session: RemoteSession?,
    role: SessionRole,
    webRtcEngine: WebRtcEngine,
    remoteVideoTrack: VideoTrack?,
    telemetry: WebRtcTelemetry,
    isAccessibilityEnabled: Boolean,
    fileTransfersState: UiState<List<FileTransferRecord>>,
    onToggleRemoteControl: (Boolean) -> Unit,
    onTogglePause: () -> Unit,
    onSelectQuality: (QualityPreset) -> Unit,
    onRetryConnection: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onSendTap: (Float, Float) -> Unit,
    onSendSwipe: (Float, Float, Float, Float) -> Unit,
    onSendNav: (RemoteNavAction) -> Unit,
    onSendText: (String) -> Unit,
    onSendFileUri: (Uri) -> Unit,
    onCancelFileTransfer: (String) -> Unit,
    onDisconnect: () -> Unit
) {
    BackHandler {
        onDisconnect()
    }

    var isFullScreen by remember { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var showKeyboardBar by remember { mutableStateOf(false) }
    var showFilesSheet by remember { mutableStateOf(false) }
    var keyboardInput by remember { mutableStateOf("") }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var surfaceSize by remember { mutableStateOf(IntSize(1, 1)) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let(onSendFileUri)
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(onSendFileUri)
    }

    val isPaused = session?.statusEnum() == SessionStatus.PAUSED
    val controlEnabled = session?.remoteControlEnabled == true
    val qualityGradeColor = when (telemetry.qualityGrade) {
        ConnectionQualityGrade.EXCELLENT, ConnectionQualityGrade.GOOD -> EmeraldOnline
        ConnectionQualityGrade.FAIR, ConnectionQualityGrade.CONNECTING -> AmberWarning
        ConnectionQualityGrade.POOR, ConnectionQualityGrade.DISCONNECTED -> CoralDanger
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050B16))
            .safeDrawingPadding()
    ) {
        // Top Telemetry & Session Controls
        if (!isFullScreen) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (role == SessionRole.CONTROLLER) {
                                session?.targetDeviceName ?: "Remote Device"
                            } else {
                                "Sharing to ${session?.controllerDeviceName ?: "Controller"}"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Circle, contentDescription = null, tint = qualityGradeColor, modifier = Modifier.size(10.dp))
                            Text(
                                text = "${telemetry.qualityGrade.name} • ${telemetry.icePathLabel} • ${telemetry.fps} FPS • ${telemetry.latencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconButton(
                                onClick = { showQualityMenu = true },
                                modifier = Modifier.testTag("session_quality_button")
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = strings.quality)
                            }
                            DropdownMenu(
                                expanded = showQualityMenu,
                                onDismissRequest = { showQualityMenu = false }
                            ) {
                                QualityPreset.entries.forEach { preset ->
                                    DropdownMenuItem(
                                        text = { Text(preset.name.replace("_", " ")) },
                                        onClick = {
                                            showQualityMenu = false
                                            onSelectQuality(preset)
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = onTogglePause,
                            modifier = Modifier.testTag("session_pause_resume_button")
                        ) {
                            Icon(
                                if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (isPaused) strings.resume else strings.pause
                            )
                        }

                        IconButton(
                            onClick = { isFullScreen = true },
                            modifier = Modifier.testTag("session_fullscreen_button")
                        ) {
                            Icon(Icons.Default.Fullscreen, contentDescription = strings.fullScreen)
                        }
                    }
                }
            }
        }

        // Main Video Stage / Host Sharing Status
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { surfaceSize = it },
            contentAlignment = Alignment.Center
        ) {
            if (role == SessionRole.CONTROLLER) {
                if (remoteVideoTrack != null && !isPaused) {
                    var renderedTrack by remember { mutableStateOf<VideoTrack?>(null) }
                    // Render live WebRTC SurfaceViewRenderer
                    AndroidView(
                        factory = { ctx ->
                            SurfaceViewRenderer(ctx).apply {
                                init(webRtcEngine.eglBase.eglBaseContext, null)
                                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                                setEnableHardwareScaler(true)
                                remoteVideoTrack.addSink(this)
                                renderedTrack = remoteVideoTrack
                            }
                        },
                        update = { view ->
                            if (renderedTrack !== remoteVideoTrack) {
                                renderedTrack?.removeSink(view)
                                remoteVideoTrack.addSink(view)
                                renderedTrack = remoteVideoTrack
                            }
                        },
                        onRelease = { view ->
                            renderedTrack?.removeSink(view)
                            view.release()
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(scaleX = zoomScale, scaleY = zoomScale)
                            .pointerInput(controlEnabled, surfaceSize) {
                                if (controlEnabled) {
                                    detectTapGestures { offset ->
                                        val nx = (offset.x / surfaceSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        val ny = (offset.y / surfaceSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        onSendTap(nx, ny)
                                    }
                                }
                            }
                            .pointerInput(controlEnabled, surfaceSize) {
                                if (controlEnabled) {
                                    var startX = 0f
                                    var startY = 0f
                                    var endX = 0f
                                    var endY = 0f
                                    detectDragGestures(
                                        onDragStart = { pos ->
                                            startX = pos.x
                                            startY = pos.y
                                            endX = pos.x
                                            endY = pos.y
                                        },
                                        onDrag = { change, _ ->
                                            endX = change.position.x
                                            endY = change.position.y
                                        },
                                        onDragEnd = {
                                            val w = surfaceSize.width.coerceAtLeast(1).toFloat()
                                            val h = surfaceSize.height.coerceAtLeast(1).toFloat()
                                            onSendSwipe(
                                                (startX / w).coerceIn(0f, 1f),
                                                (startY / h).coerceIn(0f, 1f),
                                                (endX / w).coerceIn(0f, 1f),
                                                (endY / h).coerceIn(0f, 1f)
                                            )
                                        }
                                    )
                                }
                            }
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        if (!isPaused) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                        } else {
                            Icon(Icons.Default.Pause, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(48.dp))
                        }
                        Text(
                            text = if (isPaused) strings.streamPaused else strings.waitingForStream,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = "ICE: ${telemetry.iceState.name} • ${telemetry.icePathLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF94A3B8)
                        )
                        if (telemetry.diagnosticNote.isNotBlank()) {
                            Text(
                                text = telemetry.diagnosticNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberWarning
                            )
                        }
                        if (telemetry.iceState == PeerConnection.IceConnectionState.DISCONNECTED ||
                            telemetry.iceState == PeerConnection.IceConnectionState.FAILED ||
                            telemetry.iceState == PeerConnection.IceConnectionState.CLOSED
                        ) {
                            OutlinedButton(
                                onClick = onRetryConnection,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("session_retry_connection_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.retryConnection, color = Color.White)
                            }
                        }
                    }
                }

                // Floating Zoom + Reconnect + Fullscreen Exit Controls
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (remoteVideoTrack != null &&
                        (telemetry.iceState == PeerConnection.IceConnectionState.DISCONNECTED ||
                            telemetry.iceState == PeerConnection.IceConnectionState.FAILED)
                    ) {
                        Button(
                            onClick = onRetryConnection,
                            colors = ButtonDefaults.buttonColors(containerColor = AmberWarning),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("session_overlay_retry_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.retryConnection, color = Color.Black)
                        }
                    }
                    Surface(color = Color.Black.copy(alpha = 0.55f), shape = CircleShape) {
                        Row {
                            IconButton(onClick = { zoomScale = (zoomScale - 0.25f).coerceAtLeast(1f) }) {
                                Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out", tint = Color.White)
                            }
                            IconButton(onClick = { zoomScale = (zoomScale + 0.25f).coerceAtMost(3f) }) {
                                Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in", tint = Color.White)
                            }
                            if (isFullScreen) {
                                IconButton(onClick = { isFullScreen = false }) {
                                    Icon(Icons.Default.FullscreenExit, contentDescription = "Exit full screen", tint = Color.White)
                                }
                            }
                        }
                    }
                }
            } else {
                // TARGET / HOST DEVICE VIEW
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .padding(24.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(EmeraldOnline.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Cast, contentDescription = null, tint = EmeraldOnline, modifier = Modifier.size(34.dp))
                        }
                        Text(
                            text = if (isPaused) strings.streamPaused else "Live Screen Sharing Active",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Connected to ${session?.controllerDeviceName ?: "Controller"}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (controlEnabled) strings.remoteControlOn else strings.remoteControlOff,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Instant kill switch for touch & navigation",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = controlEnabled,
                                onCheckedChange = onToggleRemoteControl,
                                modifier = Modifier.testTag("host_remote_control_switch")
                            )
                        }
                        if (controlEnabled && !isAccessibilityEnabled) {
                            Surface(
                                color = AmberWarning.copy(alpha = 0.14f),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = AmberWarning)
                                        Text(
                                            text = strings.accessibilityNeededWarning,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onOpenAccessibilitySettings,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("session_open_accessibility_button")
                                    ) {
                                        Text(strings.enableRemoteControl)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Optional Keyboard Input Bar
        if (showKeyboardBar && role == SessionRole.CONTROLLER) {
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = keyboardInput,
                        onValueChange = { keyboardInput = it },
                        placeholder = { Text(strings.sendTextHint) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("remote_keyboard_input")
                    )
                    Button(
                        onClick = {
                            onSendText(keyboardInput)
                            keyboardInput = ""
                        },
                        enabled = controlEnabled && keyboardInput.isNotBlank(),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("remote_keyboard_send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = strings.send)
                    }
                    IconButton(onClick = { showKeyboardBar = false }) {
                        Icon(Icons.Default.Close, contentDescription = strings.cancel)
                    }
                }
            }
        }

        // Bottom Remote Control & Session Action Bar
        if (!isFullScreen) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = controlEnabled,
                            onClick = { onToggleRemoteControl(!controlEnabled) },
                            label = {
                                Text(if (controlEnabled) strings.remoteControlOn else strings.remoteControlOff)
                            },
                            leadingIcon = {
                                Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldOnline.copy(alpha = 0.22f),
                                selectedLabelColor = EmeraldOnline
                            ),
                            modifier = Modifier.testTag("remote_control_toggle_chip")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { showFilesSheet = true },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("session_files_button")
                            ) {
                                Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.files)
                            }
                            Button(
                                onClick = onDisconnect,
                                colors = ButtonDefaults.buttonColors(containerColor = CoralDanger),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("session_disconnect_button")
                            ) {
                                Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.disconnect)
                            }
                        }
                    }

                    if (role == SessionRole.CONTROLLER) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            TextButton(
                                onClick = { onSendNav(RemoteNavAction.BACK) },
                                enabled = controlEnabled,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("remote_nav_back")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back)
                                Spacer(Modifier.width(4.dp))
                                Text(strings.back)
                            }
                            TextButton(
                                onClick = { onSendNav(RemoteNavAction.HOME) },
                                enabled = controlEnabled,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("remote_nav_home")
                            ) {
                                Icon(Icons.Default.Home, contentDescription = strings.home)
                                Spacer(Modifier.width(4.dp))
                                Text(strings.home)
                            }
                            TextButton(
                                onClick = { onSendNav(RemoteNavAction.RECENTS) },
                                enabled = controlEnabled,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("remote_nav_recents")
                            ) {
                                Icon(Icons.Default.ViewAgenda, contentDescription = strings.recentApps)
                                Spacer(Modifier.width(4.dp))
                                Text(strings.recentApps)
                            }
                            TextButton(
                                onClick = { showKeyboardBar = !showKeyboardBar },
                                enabled = controlEnabled,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("remote_nav_keyboard")
                            ) {
                                Icon(Icons.Default.Keyboard, contentDescription = strings.keyboard)
                                Spacer(Modifier.width(4.dp))
                                Text(strings.keyboard)
                            }
                        }
                    }
                }
            }
        }
    }

    // File Transfer Bottom Sheet
    if (showFilesSheet) {
        ModalBottomSheet(onDismissRequest = { showFilesSheet = false }) {
            val transfers = (fileTransfersState as? UiState.Success)?.data.orEmpty()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(strings.files, style = MaterialTheme.typography.headlineMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pick_photo_transfer_button")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.sendPhoto)
                    }
                    OutlinedButton(
                        onClick = { documentPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pick_document_transfer_button")
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.sendDocument)
                    }
                }

                Text(strings.fileHistory, style = MaterialTheme.typography.titleMedium)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(transfers, key = { it.id }) { item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(item.fileName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    Text(item.status, style = MaterialTheme.typography.labelSmall)
                                }
                                LinearProgressIndicator(
                                    progress = { (item.progressPercent.toFloat() / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (item.statusEnum() == TransferStatus.PENDING || item.statusEnum() == TransferStatus.TRANSFERRING) {
                                    TextButton(onClick = { onCancelFileTransfer(item.id) }) {
                                        Text(strings.cancel, color = CoralDanger)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
