package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.SosState
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.5 G7 — Keystore HMAC yedek zinciri ve SQLCipher/Room hata yedeği (çökmeme + SOS çalışması) testleri.
 */
class KeystoreAndStoreFallbacksTest {

    private class SimpleInMemoryLocalStore(
        private val delegate: InMemoryMessageStore = InMemoryMessageStore()
    ) : LocalStore, MessageStore by delegate {
        private val sightings = mutableListOf<String>()
        private val acks = mutableSetOf<String>()
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) { sightings.add(sightingId) }
        override fun pendingSightingIds(): List<String> = sightings.toList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks.add(itemKey) }
        override fun isAcked(itemKey: String): Boolean = itemKey in acks
    }

    @Test
    fun g7_keystoreDirectFailureFallsBackToAesGcmWrappedThenUnregisteredWithoutCrashing() {
        val logged = mutableListOf<Pair<HmacImportMode, String>>()

        // 1) Doğrudan Keystore HMAC başarısız -> AES-GCM sarılı dosya yedeği
        val importer1 = ResilientHmacKeyImporter(
            importDirectKeystore = { throw SecurityException("TEE HMAC unsupported") },
            importAesGcmWrappedFile = { /* başarılı */ },
            onFallbackLogged = { mode, detail -> logged.add(mode to detail) }
        )
        val out1 = importer1.importKey(ByteArray(32) { 1 })
        assertEquals("Doğrudan Keystore hatasında AES-GCM sarılı yedek seçilmeli", HmacImportMode.AES_GCM_WRAPPED_FILE, out1.mode)
        assertNotNull(out1.userMessage)
        assertEquals(1, logged.size)

        // 2) Her ikisi de başarısız -> kayıtsız yerel mod (ÇÖKMEZ)
        val importer2 = ResilientHmacKeyImporter(
            importDirectKeystore = { throw SecurityException("TEE broken") },
            importAesGcmWrappedFile = { throw IllegalStateException("Keystore unavailable") },
            onFallbackLogged = { mode, detail -> logged.add(mode to detail) }
        )
        val out2 = importer2.importKey(ByteArray(32) { 2 })
        assertEquals("Her iki Keystore yolu başarısızsa kayıtsız moda düşmeli (çökmemeli)", HmacImportMode.UNREGISTERED_FALLBACK, out2.mode)
        assertNotNull(out2.userMessage)
        assertEquals(2, logged.size)
    }

    @Test
    fun g7_sqlCipherOpenFailureDoesNotCrashAndSosBroadcastStillWorksInMemory() {
        val loggedErrors = mutableListOf<String>()
        val opener = ResilientLocalStoreOpener(
            openEncryptedStore = { throw UnsatisfiedLinkError("libsqlcipher.so load failed") },
            createInMemoryFallback = { SimpleInMemoryLocalStore() },
            onStoreFallbackLogged = { loggedErrors.add(it) }
        )

        val outcome = opener.openSafely()
        assertFalse("SQLCipher hatasında kalıcı depo false olmalı", outcome.isPersistentEncrypted)
        assertTrue(
            "Kullanıcıya 'Kayıtlar açılamadı' mesajı dönmeli",
            outcome.userMessage?.contains("Kayıtlar açılamadı") == true
        )
        assertEquals(1, loggedErrors.size)

        // Depo açılamasa bile SOS çağrısı bellekte yayınlanabilmeli
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        var advRunning = false
        val controller = VictimSosController(
            deviceKey = ByteArray(32) { 9 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                    advRunning = true; return true
                }
                override fun stopAdvertising() { advRunning = false }
                override fun isAdvertising() = advRunning
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = object : Clock { override fun monotonicMs() = 1_000L; override fun epochSecondsHint() = 1_770_000_000L },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )
        val ui = controller.triggerSos()
        assertEquals("SQLCipher açılamasa bile SOS ACTIVE olmalı", SosState.ACTIVE, ui.sosState)
        assertTrue("BLE yayını başlamış olmalı", advRunning)
        assertNull(ResilientLocalStoreOpener({ SimpleInMemoryLocalStore() }, { SimpleInMemoryLocalStore() }).openSafely().userMessage)
    }
}
