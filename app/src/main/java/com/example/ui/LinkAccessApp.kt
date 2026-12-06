package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.AppLanguage
import com.example.data.model.RemoteSession
import com.example.data.model.SessionRole
import com.example.data.model.SessionStatus
import com.example.service.ScreenShareForegroundService
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.PairingApprovalScreen
import com.example.ui.screens.PermissionAssistantScreen
import com.example.ui.screens.RemoteSessionScreen
import com.example.ui.screens.SettingsSecurityScreen
import com.example.ui.screens.signOutLinkAccess
import com.example.ui.theme.LinkAccessTheme
import com.example.ui.viewmodel.LinkAccessViewModel
import com.example.ui.viewmodel.UiState
import kotlinx.serialization.Serializable

@Serializable data object DashboardRoute
@Serializable data object ActivityRoute
@Serializable data object AssistantRoute
@Serializable data object SettingsRoute
@Serializable data object PairingRoute

@Composable
fun LinkAccessAuthenticatedShell(
    viewModel: LinkAccessViewModel,
    userEmail: String,
    incomingPairingUri: String?,
    pendingAcceptSessionId: String? = null,
    onConsumeIncomingUri: () -> Unit,
    onConsumePendingAcceptSession: () -> Unit = {},
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val localDeviceId by viewModel.localDeviceId.collectAsStateWithLifecycle()
    val localFingerprint by viewModel.localFingerprint.collectAsStateWithLifecycle()
    val localSnapshot by viewModel.localSnapshot.collectAsStateWithLifecycle()
    val devicesState by viewModel.devicesState.collectAsStateWithLifecycle()
    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val notificationsState by viewModel.notificationsState.collectAsStateWithLifecycle()
    val fileTransfersState by viewModel.fileTransfersState.collectAsStateWithLifecycle()
    val auditLogsState by viewModel.auditLogsState.collectAsStateWithLifecycle()
    val generatedLink by viewModel.generatedLink.collectAsStateWithLifecycle()
    val pendingPairingPreview by viewModel.pendingPairingPreview.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val activeRole by viewModel.activeRole.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    val remoteVideoTrack by viewModel.remoteVideoTrack.collectAsStateWithLifecycle()
    val telemetry by viewModel.webRtcTelemetry.collectAsStateWithLifecycle()
    val serviceState by ScreenShareForegroundService.serviceState.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

    val strings = stringsFor(preferences.languageEnum())
    val layoutDirection = if (preferences.languageEnum() == AppLanguage.UR) LayoutDirection.Rtl else LayoutDirection.Ltr
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingMediaProjectionSession by remember { mutableStateOf<RemoteSession?>(null) }

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val targetSession = pendingMediaProjectionSession
        pendingMediaProjectionSession = null
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            if (targetSession != null) {
                viewModel.acceptIncomingSessionAsTarget(targetSession, result.resultCode, data)
            } else {
                // Quick permission readiness test completed by user
                viewModel.refreshLocalTelemetry()
            }
        }
    }

    LaunchedEffect(incomingPairingUri) {
        if (!incomingPairingUri.isNullOrBlank()) {
            viewModel.inspectPairingInput(incomingPairingUri)
            onConsumeIncomingUri()
            navController.navigate(PairingRoute) { launchSingleTop = true }
        }
    }

    LaunchedEffect(pendingAcceptSessionId, sessionsState, localDeviceId) {
        val targetId = pendingAcceptSessionId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val sessions = (sessionsState as? UiState.Success)?.data ?: return@LaunchedEffect
        val req = sessions.firstOrNull {
            it.id == targetId &&
                it.statusEnum() == SessionStatus.REQUESTED &&
                it.targetDeviceId == localDeviceId
        }
        onConsumePendingAcceptSession()
        if (req != null) {
            pendingMediaProjectionSession = req
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(mgr.createScreenCaptureIntent())
        }
    }

    LaunchedEffect(bannerMessage) {
        bannerMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissBanner()
        }
    }

    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissError()
        }
    }

    val unreadCount = (notificationsState as? UiState.Success)?.data?.count { !it.readFlag } ?: 0

    LinkAccessTheme(themeMode = preferences.themeModeEnum()) {
        CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
            if (activeSessionId != null && activeRole != null) {
                RemoteSessionScreen(
                    strings = strings,
                    session = activeSession,
                    role = activeRole ?: SessionRole.CONTROLLER,
                    webRtcEngine = viewModel.webRtcEngine,
                    remoteVideoTrack = remoteVideoTrack,
                    telemetry = telemetry,
                    isAccessibilityEnabled = localSnapshot.accessibilityEnabled,
                    fileTransfersState = fileTransfersState,
                    onToggleRemoteControl = viewModel::toggleRemoteControl,
                    onTogglePause = viewModel::togglePauseResume,
                    onSelectQuality = viewModel::changeQualityPreset,
                    onRetryConnection = viewModel::retryIceConnection,
                    onOpenAccessibilitySettings = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onSendTap = viewModel::sendTap,
                    onSendSwipe = viewModel::sendSwipe,
                    onSendNav = viewModel::sendNavAction,
                    onSendText = viewModel::sendRemoteText,
                    onSendFileUri = viewModel::startFileTransfer,
                    onCancelFileTransfer = viewModel::cancelFileTransfer,
                    onDisconnect = { viewModel.endActiveSession() }
                )
            } else {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStackEntry?.destination
                val isPairingRoute = currentDestination?.hasRoute<PairingRoute>() == true

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useNavRail = maxWidth >= 600.dp

                    Scaffold(
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        bottomBar = {
                            if (!useNavRail && !isPairingRoute) {
                                NavigationBar {
                                    NavigationBarItem(
                                        selected = currentDestination?.hasRoute<DashboardRoute>() == true,
                                        onClick = {
                                            navController.navigate(DashboardRoute) {
                                                popUpTo(DashboardRoute) { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = { Icon(Icons.Default.Devices, contentDescription = strings.navDevices) },
                                        label = { Text(strings.navDevices) },
                                        modifier = Modifier.testTag("nav_devices")
                                    )
                                    NavigationBarItem(
                                        selected = currentDestination?.hasRoute<ActivityRoute>() == true,
                                        onClick = {
                                            navController.navigate(ActivityRoute) {
                                                popUpTo(DashboardRoute)
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = {
                                            BadgedBox(
                                                badge = {
                                                    if (unreadCount > 0) Badge { Text("$unreadCount") }
                                                }
                                            ) {
                                                Icon(Icons.Default.Notifications, contentDescription = strings.navActivity)
                                            }
                                        },
                                        label = { Text(strings.navActivity) },
                                        modifier = Modifier.testTag("nav_activity")
                                    )
                                    NavigationBarItem(
                                        selected = currentDestination?.hasRoute<AssistantRoute>() == true,
                                        onClick = {
                                            navController.navigate(AssistantRoute) {
                                                popUpTo(DashboardRoute)
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = { Icon(Icons.Default.Build, contentDescription = strings.navAssistant) },
                                        label = { Text(strings.navAssistant) },
                                        modifier = Modifier.testTag("nav_assistant")
                                    )
                                    NavigationBarItem(
                                        selected = currentDestination?.hasRoute<SettingsRoute>() == true,
                                        onClick = {
                                            navController.navigate(SettingsRoute) {
                                                popUpTo(DashboardRoute)
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = { Icon(Icons.Default.Settings, contentDescription = strings.navSettings) },
                                        label = { Text(strings.navSettings) },
                                        modifier = Modifier.testTag("nav_settings")
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (useNavRail && !isPairingRoute) {
                                NavigationRail {
                                    NavigationRailItem(
                                        selected = currentDestination?.hasRoute<DashboardRoute>() == true,
                                        onClick = {
                                            navController.navigate(DashboardRoute) {
                                                popUpTo(DashboardRoute) { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = { Icon(Icons.Default.Devices, contentDescription = strings.navDevices) },
                                        label = { Text(strings.navDevices) }
                                    )
                                    NavigationRailItem(
                                        selected = currentDestination?.hasRoute<ActivityRoute>() == true,
                                        onClick = {
                                            navController.navigate(ActivityRoute) {
                                                popUpTo(DashboardRoute)
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = {
                                            BadgedBox(
                                                badge = {
                                                    if (unreadCount > 0) Badge { Text("$unreadCount") }
                                                }
                                            ) {
                                                Icon(Icons.Default.Notifications, contentDescription = strings.navActivity)
                                            }
                                        },
                                        label = { Text(strings.navActivity) }
                                    )
                                    NavigationRailItem(
                                        selected = currentDestination?.hasRoute<AssistantRoute>() == true,
                                        onClick = {
                                            navController.navigate(AssistantRoute) {
                                                popUpTo(DashboardRoute)
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = { Icon(Icons.Default.Build, contentDescription = strings.navAssistant) },
                                        label = { Text(strings.navAssistant) }
                                    )
                                    NavigationRailItem(
                                        selected = currentDestination?.hasRoute<SettingsRoute>() == true,
                                        onClick = {
                                            navController.navigate(SettingsRoute) {
                                                popUpTo(DashboardRoute)
                                                launchSingleTop = true
                                            }
                                        },
                                        icon = { Icon(Icons.Default.Settings, contentDescription = strings.navSettings) },
                                        label = { Text(strings.navSettings) }
                                    )
                                }
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                NavHost(
                                    navController = navController,
                                    startDestination = DashboardRoute
                                ) {
                                    composable<DashboardRoute> {
                                        DashboardScreen(
                                            strings = strings,
                                            localDeviceId = localDeviceId,
                                            localSnapshot = localSnapshot,
                                            devicesState = devicesState,
                                            sessionsState = sessionsState,
                                            generatedLink = generatedLink,
                                            onGenerateLink = viewModel::generateConnectionLink,
                                            onOpenPairInput = {
                                                viewModel.clearPendingPairing()
                                                navController.navigate(PairingRoute) { launchSingleTop = true }
                                            },
                                            onRefreshTelemetry = viewModel::refreshLocalTelemetry,
                                            onConnectNow = viewModel::startControllerSession,
                                            onAcceptIncomingSession = { req ->
                                                pendingMediaProjectionSession = req
                                                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                                projectionLauncher.launch(mgr.createScreenCaptureIntent())
                                            },
                                            onRejectIncomingSession = viewModel::rejectIncomingSession,
                                            onResumeSession = viewModel::rejoinSession,
                                            onOpenWizard = {
                                                navController.navigate(AssistantRoute) { launchSingleTop = true }
                                            }
                                        )
                                    }

                                    composable<ActivityRoute> {
                                        ActivityScreen(
                                            strings = strings,
                                            notificationsState = notificationsState,
                                            historyState = historyState,
                                            onMarkNotificationRead = viewModel::markNotificationRead
                                        )
                                    }

                                    composable<AssistantRoute> {
                                        PermissionAssistantScreen(
                                            strings = strings,
                                            localSnapshot = localSnapshot,
                                            isSharingActive = serviceState.isSharing,
                                            onRefreshStatus = viewModel::refreshLocalTelemetry,
                                            onStartQuickShareTest = {
                                                pendingMediaProjectionSession = null
                                                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                                projectionLauncher.launch(mgr.createScreenCaptureIntent())
                                            },
                                            onStopSharing = {
                                                ScreenShareForegroundService.stop(context)
                                                viewModel.endActiveSession()
                                            },
                                            onContinueToDevices = {
                                                navController.navigate(DashboardRoute) {
                                                    popUpTo(DashboardRoute) { inclusive = true }
                                                    launchSingleTop = true
                                                }
                                            }
                                        )
                                    }

                                    composable<SettingsRoute> {
                                        SettingsSecurityScreen(
                                            strings = strings,
                                            userEmail = userEmail,
                                            localDeviceId = localDeviceId,
                                            localFingerprint = localFingerprint,
                                            preferences = preferences,
                                            devicesState = devicesState,
                                            auditLogsState = auditLogsState,
                                            onUpdateSettings = viewModel::updateSettings,
                                            onRevokeDevice = viewModel::revokePairedDevice,
                                            onDeleteDevice = viewModel::deletePairedDevice,
                                            onSignOut = {
                                                signOutLinkAccess(credentialManager, scope, onSignedOut)
                                            }
                                        )
                                    }

                                    composable<PairingRoute> {
                                        PairingApprovalScreen(
                                            strings = strings,
                                            preview = pendingPairingPreview,
                                            localFingerprint = localFingerprint,
                                            onValidateInput = viewModel::inspectPairingInput,
                                            onApprove = {
                                                viewModel.approvePendingPairing()
                                                navController.popBackStack()
                                            },
                                            onDecline = {
                                                viewModel.declinePendingPairing()
                                                navController.popBackStack()
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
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
