package com.example.webrtc

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.PeerConnection
import java.net.HttpURLConnection
import java.net.URL

data class ResolvedIceConfig(
    val iceServers: List<PeerConnection.IceServer>,
    val turnConfigured: Boolean,
    val sourceLabel: String
)

object TurnCredentialProvider {
    private const val TAG = "LinkAccessTURN"
    private const val ENDPOINT_URL =
        "https://us-central1-gen-lang-client-0332298454.cloudfunctions.net/getIceServers"

    private val defaultStunServers: List<PeerConnection.IceServer> by lazy {
        listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
    }

    suspend fun resolveIceServers(
        auth: FirebaseAuth,
        customTurnUrl: String,
        customTurnUsername: String,
        customTurnCredential: String
    ): ResolvedIceConfig {
        if (customTurnUrl.isNotBlank()) {
            val servers = defaultStunServers.toMutableList()
            val builder = PeerConnection.IceServer.builder(customTurnUrl.trim())
            if (customTurnUsername.isNotBlank()) builder.setUsername(customTurnUsername.trim())
            if (customTurnCredential.isNotBlank()) builder.setPassword(customTurnCredential.trim())
            servers.add(builder.createIceServer())
            return ResolvedIceConfig(
                iceServers = servers,
                turnConfigured = true,
                sourceLabel = "Custom TURN Override"
            )
        }

        val token = runCatching { auth.currentUser?.getIdToken(false)?.await()?.token }.getOrNull()
        if (!token.isNullOrBlank()) {
            val remoteConfig = fetchBackendIceServers(token)
            if (remoteConfig != null) {
                return remoteConfig
            }
        }

        return ResolvedIceConfig(
            iceServers = defaultStunServers,
            turnConfigured = false,
            sourceLabel = "Default Google STUN"
        )
    }

    private suspend fun fetchBackendIceServers(idToken: String): ResolvedIceConfig? =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(ENDPOINT_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 3500
                    readTimeout = 3500
                    setRequestProperty("Authorization", "Bearer $idToken")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                }
                connection.outputStream.use { it.write("{}".toByteArray()) }

                if (connection.responseCode !in 200..299) {
                    return@withContext null
                }

                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val turnEnabled = json.optBoolean("turnEnabled", false)
                val serversArray = json.optJSONArray("iceServers") ?: return@withContext null

                val parsed = mutableListOf<PeerConnection.IceServer>()
                for (i in 0 until serversArray.length()) {
                    val item = serversArray.optJSONObject(i) ?: continue
                    val urlsJson = item.optJSONArray("urls") ?: continue
                    val urls = buildList {
                        for (j in 0 until urlsJson.length()) {
                            urlsJson.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                    if (urls.isEmpty()) continue
                    val builder = PeerConnection.IceServer.builder(urls)
                    val user = item.optString("username")
                    val cred = item.optString("credential")
                    if (user.isNotBlank()) builder.setUsername(user)
                    if (cred.isNotBlank()) builder.setPassword(cred)
                    parsed.add(builder.createIceServer())
                }

                if (parsed.isEmpty()) return@withContext null
                ResolvedIceConfig(
                    iceServers = parsed,
                    turnConfigured = turnEnabled,
                    sourceLabel = if (turnEnabled) "Central Ephemeral TURN" else "Central STUN"
                )
            } catch (e: Exception) {
                Log.d(TAG, "Central TURN endpoint unavailable, using STUN fallback: ${e.message}")
                null
            } finally {
                connection?.disconnect()
            }
        }
}
