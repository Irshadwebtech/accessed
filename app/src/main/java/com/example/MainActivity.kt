package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.model.AppLanguage
import com.example.data.model.ThemeMode
import com.example.data.repository.LinkAccessRepository
import com.example.security.DeviceIdentityManager
import com.example.service.LinkAccessMessagingService
import com.example.ui.LinkAccessAuthenticatedShell
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.LinkAccessTheme
import com.example.ui.viewmodel.LinkAccessViewModel
import com.example.webrtc.WebRtcEngine
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

class MainActivity : ComponentActivity() {

    private val incomingPairingUri = MutableStateFlow<String?>(null)
    private val pendingNotificationSessionId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureIncomingIntent(intent)

        setContent {
            val auth = remember { Firebase.auth }
            val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
            val pairingUri by incomingPairingUri.collectAsStateWithLifecycle()
            val notifSessionId by pendingNotificationSessionId.collectAsStateWithLifecycle()
            var preAuthLanguage by remember { mutableStateOf(AppLanguage.EN) }

            val user = currentUser
            if (user == null) {
                LinkAccessTheme(themeMode = ThemeMode.DARK) {
                    val layoutDir = if (preAuthLanguage == AppLanguage.UR) LayoutDirection.Rtl else LayoutDirection.Ltr
                    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                        AuthScreen(
                            strings = stringsFor(preAuthLanguage),
                            selectedLanguage = preAuthLanguage,
                            onLanguageSelected = { preAuthLanguage = it },
                            onAuthSuccess = {}
                        )
                    }
                }
            } else {
                val uid = user.uid
                key(uid) {
                    val viewModel: LinkAccessViewModel = viewModel(
                        key = uid,
                        factory = viewModelFactory {
                            initializer {
                                val app = checkNotNull(this[APPLICATION_KEY]) {
                                    "APPLICATION_KEY missing from CreationExtras"
                                }
                                val databaseId = app.getString(R.string.firestore_database_id)
                                val db = FirebaseFirestore.getInstance(databaseId)
                                val repo = LinkAccessRepository(db, auth)
                                val identity = DeviceIdentityManager(app.applicationContext)
                                val webrtc = WebRtcEngine(app.applicationContext)
                                LinkAccessViewModel(
                                    appContext = app.applicationContext,
                                    repository = repo,
                                    currentUserId = uid,
                                    identityManager = identity,
                                    webRtcEngine = webrtc
                                )
                            }
                        }
                    )

                    LinkAccessAuthenticatedShell(
                        viewModel = viewModel,
                        userEmail = user.email ?: user.displayName ?: "Authenticated Account",
                        incomingPairingUri = pairingUri,
                        pendingAcceptSessionId = notifSessionId,
                        onConsumeIncomingUri = { incomingPairingUri.value = null },
                        onConsumePendingAcceptSession = { pendingNotificationSessionId.value = null },
                        onSignedOut = {}
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        captureIncomingIntent(intent)
    }

    private fun captureIncomingIntent(intent: Intent?) {
        val action = intent?.getStringExtra(LinkAccessMessagingService.EXTRA_SESSION_ACTION)
        val sessionId = intent?.getStringExtra(LinkAccessMessagingService.EXTRA_SESSION_ID)
        if (action == LinkAccessMessagingService.ACTION_ACCEPT_INCOMING && !sessionId.isNullOrBlank()) {
            pendingNotificationSessionId.value = sessionId
        }

        val data = intent?.data ?: return
        if (data.scheme == "linkaccess" ||
            data.host == "gen-lang-client-0332298454.web.app" ||
            data.host == "gen-lang-client-0332298454.firebaseapp.com"
        ) {
            incomingPairingUri.value = data.toString()
        }
    }
}
