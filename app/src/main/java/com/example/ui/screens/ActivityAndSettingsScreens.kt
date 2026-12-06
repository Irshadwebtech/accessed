package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.data.model.AppNotification
import com.example.data.model.AuditSeverity
import com.example.data.model.ConnectionHistory
import com.example.data.model.PairedDevice
import com.example.data.model.PairingStatus
import com.example.data.model.QualityPreset
import com.example.data.model.SecurityAuditLog
import com.example.data.model.ThemeMode
import com.example.data.model.UserPreferences
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralDanger
import com.example.ui.theme.EmeraldOnline
import com.example.ui.viewmodel.UiState
import java.text.DateFormat
import java.util.Date

@Composable
fun ActivityScreen(
    strings: AppStrings,
    notificationsState: UiState<List<AppNotification>>,
    historyState: UiState<List<ConnectionHistory>>,
    onMarkNotificationRead: (String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TabRow(selectedTabIndex = selectedTab, modifier = Modifier.widthIn(max = 760.dp)) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(strings.notifications) },
                icon = { Icon(Icons.Default.Notifications, contentDescription = null) },
                modifier = Modifier.testTag("tab_notifications")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(strings.connectionHistory) },
                icon = { Icon(Icons.Default.History, contentDescription = null) },
                modifier = Modifier.testTag("tab_history")
            )
        }

        if (selectedTab == 0) {
            when (notificationsState) {
                is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is UiState.Error -> Box(Modifier.padding(24.dp)) {
                    Text(notificationsState.message, color = CoralDanger)
                }
                is UiState.Success -> {
                    val itemsList = notificationsState.data
                    if (itemsList.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(strings.emptyNotifications, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(itemsList, key = { it.id }) { item ->
                                ElevatedCard(
                                    colors = CardDefaults.elevatedCardColors(
                                        containerColor = if (item.readFlag) {
                                            MaterialTheme.colorScheme.surface
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                                            Text(item.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (!item.readFlag) {
                                            TextButton(
                                                onClick = { onMarkNotificationRead(item.id) },
                                                modifier = Modifier.testTag("mark_read_${item.id}")
                                            ) {
                                                Icon(Icons.Default.MarkEmailRead, contentDescription = "Mark read")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            when (historyState) {
                is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is UiState.Error -> Box(Modifier.padding(24.dp)) {
                    Text(historyState.message, color = CoralDanger)
                }
                is UiState.Success -> {
                    val itemsList = historyState.data
                    if (itemsList.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(strings.emptyHistory, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(itemsList, key = { it.id }) { item ->
                                val timeStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                    .format(item.createdAt?.toDate() ?: Date())
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                                            Text(item.deviceName, style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                text = "${item.role} • ${item.outcome} • ${item.durationSeconds}s",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(timeStr, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsSecurityScreen(
    strings: AppStrings,
    userEmail: String,
    localDeviceId: String,
    localFingerprint: String,
    preferences: UserPreferences,
    devicesState: UiState<List<PairedDevice>>,
    auditLogsState: UiState<List<SecurityAuditLog>>,
    onUpdateSettings: (
        AppLanguage,
        ThemeMode,
        QualityPreset,
        Boolean,
        Boolean,
        String,
        String,
        String
    ) -> Unit,
    onRevokeDevice: (PairedDevice) -> Unit,
    onDeleteDevice: (PairedDevice) -> Unit,
    onSignOut: () -> Unit
) {
    var turnUrl by remember(preferences.customTurnUrl) { mutableStateOf(preferences.customTurnUrl.orEmpty()) }
    var turnUser by remember(preferences.customTurnUsername) { mutableStateOf(preferences.customTurnUsername.orEmpty()) }
    var turnPass by remember { mutableStateOf("") }
    var showTurnGuide by remember { mutableStateOf(false) }

    val devices = (devicesState as? UiState.Success)?.data.orEmpty()
    val logs = (auditLogsState as? UiState.Success)?.data.orEmpty()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Account & Sign Out
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(userEmail, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Keystore Fingerprint: $localFingerprint",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        OutlinedButton(
                            onClick = onSignOut,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralDanger),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(strings.signOut)
                        }
                    }
                }
            }

            // Language, Theme & Stream Preferences
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(strings.settings, style = MaterialTheme.typography.titleLarge)

                        Text(strings.languageLabel, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = preferences.languageEnum() == lang,
                                    onClick = {
                                        onUpdateSettings(
                                            lang,
                                            preferences.themeModeEnum(),
                                            preferences.defaultQualityEnum(),
                                            preferences.autoReconnect,
                                            preferences.requireConfirmBeforeControl,
                                            turnUrl,
                                            turnUser,
                                            turnPass
                                        )
                                    },
                                    label = { Text(if (lang == AppLanguage.EN) "English" else "اردو") },
                                    modifier = Modifier.testTag("settings_lang_${lang.name.lowercase()}")
                                )
                            }
                        }

                        Text(strings.themeLabel, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.themeModeEnum() == mode,
                                    onClick = {
                                        onUpdateSettings(
                                            preferences.languageEnum(),
                                            mode,
                                            preferences.defaultQualityEnum(),
                                            preferences.autoReconnect,
                                            preferences.requireConfirmBeforeControl,
                                            turnUrl,
                                            turnUser,
                                            turnPass
                                        )
                                    },
                                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                    modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}")
                                )
                            }
                        }

                        Text(strings.qualityLabel, style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QualityPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = preferences.defaultQualityEnum() == preset,
                                    onClick = {
                                        onUpdateSettings(
                                            preferences.languageEnum(),
                                            preferences.themeModeEnum(),
                                            preset,
                                            preferences.autoReconnect,
                                            preferences.requireConfirmBeforeControl,
                                            turnUrl,
                                            turnUser,
                                            turnPass
                                        )
                                    },
                                    label = { Text(preset.name.replace("_", " ")) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto-reconnect on network switch", style = MaterialTheme.typography.bodyLarge)
                            Switch(
                                checked = preferences.autoReconnect,
                                onCheckedChange = { checked ->
                                    onUpdateSettings(
                                        preferences.languageEnum(),
                                        preferences.themeModeEnum(),
                                        preferences.defaultQualityEnum(),
                                        checked,
                                        preferences.requireConfirmBeforeControl,
                                        turnUrl,
                                        turnUser,
                                        turnPass
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // STUN / TURN Configuration
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.SettingsEthernet, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(strings.turnConfigTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Automatic: STUN + centralized ephemeral TURN when backend is configured. Leave blank for zero-config mode.",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldOnline
                        )
                        OutlinedTextField(
                            value = turnUrl,
                            onValueChange = { turnUrl = it },
                            label = { Text("TURN URL (optional, e.g. turn:relay.example.com:3478)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = turnUser,
                            onValueChange = { turnUser = it },
                            label = { Text("TURN Username") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = turnPass,
                            onValueChange = { turnPass = it },
                            label = { Text("TURN Credential (session only)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    onUpdateSettings(
                                        preferences.languageEnum(),
                                        preferences.themeModeEnum(),
                                        preferences.defaultQualityEnum(),
                                        preferences.autoReconnect,
                                        preferences.requireConfirmBeforeControl,
                                        turnUrl,
                                        turnUser,
                                        turnPass
                                    )
                                },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("save_turn_config_button")
                            ) {
                                Text("Save Relay Config")
                            }
                            TextButton(
                                onClick = { showTurnGuide = true },
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("open_turn_guide_button")
                            ) {
                                Icon(Icons.Default.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.turnGuideButton)
                            }
                        }
                    }
                }
            }

            // Security Management: Trusted Devices & Revocation
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text(strings.securityManagement, style = MaterialTheme.typography.titleLarge)
                }
            }

            items(devices.filter { it.id != localDeviceId }, key = { "sec_${it.id}" }) { device ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(device.deviceName, style = MaterialTheme.typography.titleMedium)
                            Text(device.keyFingerprint.take(24), style = MaterialTheme.typography.labelSmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (device.pairingEnum() == PairingStatus.TRUSTED) {
                                OutlinedButton(
                                    onClick = { onRevokeDevice(device) },
                                    modifier = Modifier.testTag("revoke_device_${device.id}")
                                ) {
                                    Text(strings.revokeDevice, color = AmberWarning)
                                }
                            }
                            TextButton(
                                onClick = { onDeleteDevice(device) },
                                modifier = Modifier.testTag("delete_device_${device.id}")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = strings.removeDevice, tint = CoralDanger)
                            }
                        }
                    }
                }
            }

            // Security Audit Logs
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text(strings.auditLogsTitle, style = MaterialTheme.typography.titleLarge)
                }
            }

            items(logs.take(15), key = { it.id }) { log ->
                val badgeColor = when (log.severityEnum()) {
                    AuditSeverity.CRITICAL -> CoralDanger
                    AuditSeverity.WARNING -> AmberWarning
                    AuditSeverity.INFO -> EmeraldOnline
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(log.action, style = MaterialTheme.typography.labelSmall, color = badgeColor)
                            Text(
                                text = DateFormat.getTimeInstance(DateFormat.SHORT).format(log.createdAt?.toDate() ?: Date()),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Text(log.details, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    if (showTurnGuide) {
        AlertDialog(
            onDismissRequest = { showTurnGuide = false },
            title = { Text(strings.turnGuideButton) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "1. When is TURN needed?\nSTUN connects most Wi-Fi phones directly. On mobile data (4G/5G CGNAT) or strict office Wi-Fi, a TURN server relays encrypted media so WebRTC never stalls."
                    )
                    Text(
                        "2. Server Format\nUse turn:your-domain.com:3478 (UDP/TCP) or turns:your-domain.com:5349 (TLS). Enter your TURN username and session credential above."
                    )
                    Text(
                        "3. Quick Self-Hosted Coturn\nInstall coturn on an Ubuntu VPS and set: listening-port=3478, tls-listening-port=5349, lt-cred-mech, realm=linkaccess.app, user=linkaccess:strong-password."
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showTurnGuide = false }) {
                    Text("OK")
                }
            }
        )
    }
}
