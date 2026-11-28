package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.1 Görev 8 — Hata yolu davranış ve Türkçe panik mesajı (<=120 karakter, jargonsuz, eylemli) testleri.
 */
class ErrorPathsAndMessagesTest {

    private val forbiddenJargon = listOf(
        "http", "json", "exception", "sql", "tlv", "jwt", "keystore",
        "ecdsa", "hmac", "429", "400", "gatt", "ble", "outbox", "nullpointer", "ioexception", "stacktrace"
    )

    private val actionHints = listOf(
        "kontrol edin", "bekleyin", "deneyin", "açın", "arayın", "temizleyin", "yeniden başlatın", "onaylayın"
    )

    @Test
    fun g8_allErrorMessagesAreShortPanicSafeJargonFreeAndActionable() {
        for (c in UserErrorCase.entries) {
            val msg = UserErrorMessages.messageFor(c)
            assertTrue(
                "${c.name} mesajı ${UserErrorMessages.MAX_LENGTH} karakteri aşmamalı (mevcut=${msg.length}): $msg",
                msg.length <= UserErrorMessages.MAX_LENGTH
            )
            val lower = msg.lowercase()
            for (j in forbiddenJargon) {
                assertFalse("${c.name} teknik jargon ('$j') içermemeli: $msg", lower.contains(j))
            }
            assertTrue(
                "${c.name} mesajı kullanıcıya 'ne yapmalıyım' eylemi içermeli: $msg",
                actionHints.any { lower.contains(it) }
            )
        }
    }

    @Test
    fun g8_permanentUploadRejectionStopsRetryLoopAndBluetoothOffFailsCleanly() {
        val store = object : LocalStore {
            private val delegate = InMemoryMessageStore()
            private val acks = LinkedHashMap<String, Long>()
            override fun upsert(record: StoredMessageRecord, nowMs: Long) = delegate.upsert(record, nowMs)
            override fun findByKey(key: String) = delegate.findByKey(key)
            override fun allRecords() = delegate.allRecords()
            override fun pruneExpired(nowMs: Long) = delegate.pruneExpired(nowMs)
            override fun markUploaded(key: String) = delegate.markUploaded(key)
            override fun count() = delegate.count()
            override fun totalPayloadBytes() = delegate.totalPayloadBytes()
            override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
            override fun pendingSightingIds(): List<String> = emptyList()
            override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
            override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
        }
        store.upsert(
            StoredMessageRecord(
                key = "msg:bad:1", messageIdHex = "bad", kisaIdHex = "bad", seq = 1,
                ageMinutes = 0, batteryPercent = 50, payloadBytes = ByteArray(10),
                trustLevel = TrustLevel.LOW_UNREGISTERED, isTombstone = false,
                firstSeenMs = 1L, lastUpdatedMs = 1L
            ),
            nowMs = 1L
        )
        var calls = 0
        val rejectingApi = object : VerifiedUploadApi {
            override fun uploadWithAck(itemKey: String, payloadBytes: ByteArray): VerifiedUploadOutcome {
                calls++
                return VerifiedUploadOutcome.PermanentRejected("INVALID_SIGNATURE")
            }
        }
        val syncer = VerifiedOutboxSyncer(
            store = store,
            uploadApi = rejectingApi,
            connectivity = object : ConnectivityMonitor {
                override fun isInternetAvailable(): Boolean = true
                override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit = {}
            },
            clock = object : Clock {
                override fun monotonicMs(): Long = 100L
                override fun epochSecondsHint(): Long = 1_770_000_000L
            }
        )
        val s1 = syncer.syncOnce()
        val s2 = syncer.syncOnce()
        assertEquals(1, s1.permanentRejectedCount)
        assertEquals("Kalıcı reddedilen kayıt tekrar denenmemeli", 1, calls)
        assertEquals(0, s2.pendingRemaining)

        // Bluetooth kapalıyken SOS başlatma denemesi
        val btOffAdv = object : BleAdvertiser {
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode) = false
            override fun stopAdvertising() {}
            override fun isAdvertising() = false
        }
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 1 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = btOffAdv,
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = false
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = object : Clock {
                override fun monotonicMs(): Long = 1L
                override fun epochSecondsHint(): Long = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )
        val ui = ctrl.triggerSos()
        assertFalse("Bluetooth kapalıyken yayın aktif görünmemeli", ui.protectionModeActive)
        assertEquals(
            PrerequisiteAction.ENABLE_BLUETOOTH,
            PrerequisiteChecker.evaluate(false, emptyList(), true, true).action
        )
    }

    @Test
    fun g8_consentRevokedDuringActiveSosStopsBroadcastAndHasClearMessage() {
        val consent = InMemoryConsentStore(ConsentRecord(accepted = true, acceptedEpochSec = 1L))
        var advActive = false
        val adv = object : BleAdvertiser {
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                advActive = true; return true
            }
            override fun stopAdvertising() { advActive = false }
            override fun isAdvertising() = advActive
        }
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 2 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = object : Clock {
                override fun monotonicMs(): Long = 1L
                override fun epochSecondsHint(): Long = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { consent.load().accepted }
        )
        ctrl.triggerSos()
        assertTrue(advActive)
        consent.saveConsent(false, 2L)
        ctrl.stopIfConsentRevoked()
        assertFalse(advActive)
        assertTrue(UserErrorMessages.messageFor(UserErrorCase.CONSENT_REVOKED_DURING_SOS).contains("112"))
    }
}
