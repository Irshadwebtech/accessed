package com.example

import com.example.data.model.AppLanguage
import com.example.data.model.PresenceStatus
import com.example.data.model.QualityPreset
import com.example.data.model.safeEnum
import com.example.service.RemoteControlCommand
import com.example.service.RemoteNavAction
import com.example.ui.i18n.stringsFor
import com.example.webrtc.FileChunkPacket
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkAccessUnitTest {

    @Test
    fun bilingualStringsAndSafeEnumFallbackWork() {
        val en = stringsFor(AppLanguage.EN)
        val ur = stringsFor(AppLanguage.UR)
        assertEquals("Connect Now", en.connectNow)
        assertEquals("ابھی جڑیں", ur.connectNow)
        assertEquals("Setup Complete", en.setupComplete)
        assertEquals("سیٹ اپ مکمل", ur.setupComplete)

        assertEquals(PresenceStatus.ONLINE, safeEnum("ONLINE", PresenceStatus.OFFLINE))
        assertEquals(PresenceStatus.OFFLINE, safeEnum("UNKNOWN_VALUE", PresenceStatus.OFFLINE))
        assertEquals(QualityPreset.BALANCED, safeEnum("BALANCED", QualityPreset.AUTO))
    }

    @Test
    fun remoteControlAndFileChunkSerializationRoundTripsCleanly() {
        val json = Json { ignoreUnknownKeys = true }
        val cmd = RemoteControlCommand(
            type = "TAP",
            x = 0.42f,
            y = 0.78f,
            navAction = RemoteNavAction.HOME
        )
        val encodedCmd = json.encodeToString(cmd)
        val decodedCmd = json.decodeFromString<RemoteControlCommand>(encodedCmd)
        assertEquals("TAP", decodedCmd.type)
        assertEquals(0.42f, decodedCmd.x, 0.001f)
        assertEquals(RemoteNavAction.HOME, decodedCmd.navAction)

        val packet = FileChunkPacket(
            transferId = "ft_123",
            action = "META",
            fileName = "report.pdf",
            mimeType = "application/pdf",
            sizeBytes = 4096L,
            totalChunks = 1
        )
        val encodedPacket = json.encodeToString(packet)
        val decodedPacket = json.decodeFromString<FileChunkPacket>(encodedPacket)
        assertTrue(decodedPacket.fileName == "report.pdf")
        assertEquals(4096L, decodedPacket.sizeBytes)
    }
}
