package com.example.security

import android.content.Context
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom

private val Context.identityDataStore by preferencesDataStore(name = "linkaccess_identity")

data class PairingLinkPayload(
    val uid: String,
    val requestId: String,
    val rawToken: String
)

class DeviceIdentityManager(private val context: Context) {
    private val keyDeviceId = stringPreferencesKey("device_id")
    private val secureRandom = SecureRandom()

    suspend fun getOrCreateDeviceId(): String {
        val prefs = context.identityDataStore.data.first()
        val existing = prefs[keyDeviceId]
        if (!existing.isNullOrBlank()) return existing

        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        val generated = "dev_" + bytes.joinToString("") { "%02x".format(it) }
        context.identityDataStore.edit { it[keyDeviceId] = generated }
        return generated
    }

    fun getOrCreateKeyFingerprint(): String {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (!keyStore.containsAlias(KEY_ALIAS)) {
                val generator = KeyPairGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_EC,
                    ANDROID_KEYSTORE
                )
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                )
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
                generator.initialize(spec)
                generator.generateKeyPair()
            }
            val cert = keyStore.getCertificate(KEY_ALIAS)
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            digest.joinToString(":") { "%02X".format(it) }.take(47)
        } catch (_: Exception) {
            val fallback = "${Build.MANUFACTURER}:${Build.MODEL}:${Build.BOARD}"
            val digest = MessageDigest.getInstance("SHA-256").digest(fallback.toByteArray())
            digest.joinToString(":") { "%02X".format(it) }.take(47)
        }
    }

    fun generateCryptographicToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun hashToken(rawToken: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawToken.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun buildPairingLink(uid: String, requestId: String, rawToken: String): String {
        return Uri.Builder()
            .scheme("https")
            .authority(HOSTING_DOMAIN)
            .path("/pair")
            .appendQueryParameter("uid", uid)
            .appendQueryParameter("req", requestId)
            .appendQueryParameter("token", rawToken)
            .build()
            .toString()
    }

    fun buildShortPairingCode(uid: String, requestId: String, rawToken: String): String {
        val payload = "$uid|$requestId|$rawToken"
        return Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun parsePairingInput(input: String): PairingLinkPayload? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        // Try URI first (supports https://linkaccess.app/pair?... and linkaccess://pair?...)
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("linkaccess://")) {
            val uri = Uri.parse(trimmed)
            val uid = uri.getQueryParameter("uid")?.trim().orEmpty()
            val req = uri.getQueryParameter("req")?.trim().orEmpty()
            val token = uri.getQueryParameter("token")?.trim().orEmpty()
            if (uid.isNotEmpty() && req.isNotEmpty() && token.length >= 16) {
                return PairingLinkPayload(uid, req, token)
            }
        }

        // Try compact pairing code
        return try {
            val decoded = String(Base64.decode(trimmed, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
            val parts = decoded.split("|")
            if (parts.size == 3 && parts[0].isNotBlank() && parts[1].isNotBlank() && parts[2].length >= 16) {
                PairingLinkPayload(parts[0], parts[1], parts[2])
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "LinkAccessDeviceIdentityKey"
        const val HOSTING_DOMAIN = "gen-lang-client-0332298454.web.app"
    }
}
