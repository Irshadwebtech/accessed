package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NetworkCell
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.PairedDevice
import com.example.data.model.PairingStatus
import com.example.data.model.PresenceStatus
import com.example.data.model.RemoteSession
import com.example.data.model.SessionStatus
import com.example.security.DeviceIdentityManager
import com.example.service.LocalDeviceSnapshot
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldOnline
import com.example.ui.viewmodel.GeneratedPairingLink
import com.example.ui.viewmodel.UiState
import java.text.DateFormat
import java.util.Date

@Composable
fun DashboardScreen(
    strings: AppStrings,
    localDeviceId: String,
    localSnapshot: LocalDeviceSnapshot,
    devicesState: UiState<List<PairedDevice>>,
    sessionsState: UiState<List<RemoteSession>>,
    generatedLink: GeneratedPairingLink?,
    onGenerateLink: () -> Unit,
    onOpenPairInput: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onConnectNow: (PairedDevice) -> Unit,
    onAcceptIncomingSession: (RemoteSession) -> Unit,
    onRejectIncomingSession: (RemoteSession) -> Unit,
    onResumeSession: (RemoteSession) -> Unit,
    onOpenWizard: () -> Unit
) {
    val context = LocalContext.current
    var showLinkDialog by remember { mutableStateOf(false) }

    val activeSessions = (sessionsState as? UiState.Success)?.data.orEmpty()
        .filter { it.statusEnum() in listOf(SessionStatus.REQUESTED, SessionStatus.ACTIVE, SessionStatus.PAUSED) }

    val incomingRequests = activeSessions.filter {
        it.statusEnum() == SessionStatus.REQUESTED && it.targetDeviceId == localDeviceId
    }
    val liveSessions = activeSessions.filter {
        it.statusEnum() == SessionStatus.ACTIVE || it.statusEnum() == SessionStatus.PAUSED
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Action Card
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                        MaterialTheme.colorScheme.surface
                                    )
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.appName,
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = strings.tagline,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = onRefreshTelemetry,
                                    modifier = Modifier.testTag("refresh_telemetry_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Refresh device telemetry")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onGenerateLink()
                                        showLinkDialog = true
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 50.dp)
                                        .testTag("generate_connection_link_button")
                                ) {
                                    Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(strings.generateConnectionLink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                OutlinedButton(
                                    onClick = onOpenPairInput,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 50.dp)
                                        .testTag("open_pairing_link_button")
                                ) {
                                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(strings.openPairingLink, maxLines = 1)
                                }
                            }

                            // Quick status bar for local device readiness
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            Icons.Default.Smartphone,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "${localSnapshot.deviceName} • ${localSnapshot.batteryPercent}%",
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = onOpenWizard,
                                        modifier = Modifier.testTag("open_wizard_quick_button")
                                    ) {
                                        Text(
                                            text = if (localSnapshot.accessibilityEnabled && localSnapshot.notificationsGranted) {
                                                strings.setupComplete
                                            } else {
                                                strings.navAssistant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Incoming Screen-Sharing Requests for THIS device
            if (incomingRequests.isNotEmpty()) {
                item {
                    Text(
                        text = strings.incomingRequests,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                items(incomingRequests, key = { "in_${it.id}" }) { req ->
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Default.Cast, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(req.controllerDeviceName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "${strings.allowScreenSharing} → ${req.targetDeviceName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { onAcceptIncomingSession(req) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("accept_incoming_session_${req.id}")
                                ) {
                                    Text(strings.approveSharePrompt)
                                }
                                OutlinedButton(
                                    onClick = { onRejectIncomingSession(req) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("reject_incoming_session_${req.id}")
                                ) {
                                    Text(strings.rejectRequest)
                                }
                            }
                        }
                    }
                }
            }

            // Active Sessions Banner
            if (liveSessions.isNotEmpty()) {
                item {
                    Text(
                        text = strings.activeSessions,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                items(liveSessions, key = { "live_${it.id}" }) { session ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = EmeraldOnline.copy(alpha = 0.14f)),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${session.controllerDeviceName} → ${session.targetDeviceName}",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "${session.status} • ${session.fps} FPS • ${session.latencyMs} ms",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = EmeraldOnline
                                )
                            }
                            Button(
                                onClick = { onResumeSession(session) },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("resume_session_${session.id}")
                            ) {
                                Text(strings.resume)
                            }
                        }
                    }
                }
            }

            // Paired Devices List
            item {
                Text(
                    text = strings.myDevices,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            when (devicesState) {
                is UiState.Loading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                is UiState.Error -> {
                    item {
                        Surface(
                            color = CoralDanger.copy(alpha = 0.15f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = devicesState.message,
                                color = CoralDanger,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }

                is UiState.Success -> {
                    val devices = devicesState.data
                    if (devices.isEmpty()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Devices,
                                        contentDescription = null,
                                        modifier = Modifier.size(44.dp),
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                    Text(
                                        text = strings.emptyDevices,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(devices, key = { it.id }) { device ->
                            DeviceCard(
                                strings = strings,
                                device = device,
                                isThisDevice = device.id == localDeviceId,
                                onConnectNow = { onConnectNow(device) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Connection Link Share Dialog
    if (showLinkDialog) {
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            title = { Text(strings.generateConnectionLink) },
            text = {
                if (generatedLink == null) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = strings.linkExpiresIn,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = generatedLink.fullUrl,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Text(
                            text = "Code: ${generatedLink.compactCode.take(22)}...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                if (generatedLink != null) {
                    Button(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "LinkAccess Pairing Invitation (expires in 15 min):\n${generatedLink.fullUrl}\n\nOpen directly in LinkAccess:\n${generatedLink.fullUrl.replace("https://${DeviceIdentityManager.HOSTING_DOMAIN}/pair", "linkaccess://pair")}\n\nPairing Code:\n${generatedLink.compactCode}"
                                )
                            }
                            context.startActivity(Intent.createChooser(sendIntent, strings.shareViaApps))
                        },
                        modifier = Modifier.testTag("share_pairing_link_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.shareViaApps)
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (generatedLink != null) {
                        TextButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("LinkAccess Pairing Link", generatedLink.fullUrl))
                            },
                            modifier = Modifier.testTag("copy_pairing_link_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.copyLink)
                        }
                    }
                    TextButton(onClick = { showLinkDialog = false }) {
                        Text(strings.cancel)
                    }
                }
            }
        )
    }
}

@Composable
private fun DeviceCard(
    strings: AppStrings,
    device: PairedDevice,
    isThisDevice: Boolean,
    onConnectNow: () -> Unit
) {
    val presence = device.presenceEnum()
    val pairing = device.pairingEnum()
    val statusColor = when {
        pairing == PairingStatus.REVOKED -> CoralDanger
        presence == PresenceStatus.ONLINE -> EmeraldOnline
        presence == PresenceStatus.IN_SESSION -> AmberWarning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusLabel = when {
        pairing == PairingStatus.REVOKED -> strings.revoked
        presence == PresenceStatus.ONLINE -> strings.online
        presence == PresenceStatus.IN_SESSION -> strings.inSession
        else -> strings.offline
    }
    val lastSeenDate = device.lastSeenAt?.toDate() ?: Date()
    val lastSeenFormatted = remember(lastSeenDate.time) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(lastSeenDate)
    }

    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("device_card_${device.id}")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Smartphone,
                            contentDescription = device.deviceName,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Column {
                        Text(
                            text = if (isThisDevice) "${device.deviceName} (This Phone)" else device.deviceName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${device.manufacturer} ${device.model} • Android ${device.androidVersion}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    color = statusColor.copy(alpha = 0.16f),
                    shape = CircleShape
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            text = if (device.batteryPercent >= 0) "${device.batteryPercent}%" else "--%",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = strings.batteryLabel, modifier = Modifier.size(16.dp))
                    }
                )
                AssistChip(
                    onClick = {},
                    label = { Text(device.networkType, style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(
                            if (device.networkType == "WIFI") Icons.Default.Wifi else Icons.Default.NetworkCell,
                            contentDescription = device.networkType,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            text = if (pairing == PairingStatus.TRUSTED) strings.trusted else strings.revoked,
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    leadingIcon = {
                        Icon(
                            if (pairing == PairingStatus.TRUSTED) Icons.Default.VerifiedUser else Icons.Default.PhonelinkLock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${strings.lastSeenLabel}: $lastSeenFormatted",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                AnimatedVisibility(visible = !isThisDevice && pairing == PairingStatus.TRUSTED) {
                    Button(
                        onClick = onConnectNow,
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("connect_now_${device.id}")
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.connectNow)
                    }
                }
            }
        }
    }
}
