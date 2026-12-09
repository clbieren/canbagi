package com.canbagi.app.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UploadAndOfflineReconnectTest {

    private class FakeLocalStore : LocalStore {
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

    @Test
    fun debugCryptoProvider_persistsSingleSignerAndRegisteredDeviceKeyAcrossRestarts() {
        AppCryptoProvider.resetCacheForTest()
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val s1 = AppCryptoProvider.createSignerProvider(ctx).getSigner()
        val s2 = AppCryptoProvider.createSignerProvider(ctx).getSigner()
        assertArrayEquals(
            "Aynı süreçte VictimSosController, VolunteerPipeline ve Kayıt aynı device_id kullanmalı",
            DeviceIdDeriver.derive(s1.publicKeyX509()),
            DeviceIdDeriver.derive(s2.publicKeyX509())
        )

        val issuedKey = ByteArray(32) { (0x90 + it).toByte() }
        AppCryptoProvider.saveRegisteredDeviceKey(ctx, issuedKey)
        assertTrue(AppCryptoProvider.hasRegisteredDeviceKey(ctx))

        // Süreç yeniden başlamış gibi önbelleği sıfırla
        AppCryptoProvider.resetCacheForTest()
        val s3 = AppCryptoProvider.createSignerProvider(ctx).getSigner()
        assertArrayEquals(
            "Yeniden başlatmada bile debug device_id kalıcı kalmalı",
            DeviceIdDeriver.derive(s1.publicKeyX509()),
            DeviceIdDeriver.derive(s3.publicKeyX509())
        )
        assertArrayEquals(
            "Sunucudan alınan k_cihaz kalıcı yüklenmeli",
            issuedKey,
            AppCryptoProvider.loadDeviceKey(ctx)
        )
    }

    @Test
    fun victimSosController_queuesOwnSosInStoreHiddenFromNearbyList() {
        var nowMs = 5_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val store = FakeLocalStore()
        val nearby = NearbyCallsRepository(store = store, clock = clock)
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val synthKey = ByteArray(32) { (0x40 + it).toByte() }

        val ctrl = VictimSosController(
            deviceKey = synthKey,
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode) = true
                override fun stopAdvertising() {}
                override fun isAdvertising() = true
                override fun lastSuccessMonotonicMs(): Long? = nowMs
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = true
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            onFullPacketEmitted = { msgIdHex, seq, kisaIdHex, ageMin, batPct, isTombstone, encoded ->
                store.upsert(
                    StoredMessageRecord(
                        key = "self:$msgIdHex:$seq",
                        messageIdHex = msgIdHex,
                        kisaIdHex = kisaIdHex,
                        seq = seq,
                        ageMinutes = ageMin,
                        batteryPercent = batPct,
                        payloadBytes = encoded,
                        trustLevel = TrustLevel.LOW_UNREGISTERED,
                        isTombstone = isTombstone,
                        firstSeenMs = nowMs,
                        lastUpdatedMs = nowMs
                    ),
                    nowMs
                )
                nearby.onStoreChanged()
            }
        )

        ctrl.triggerSos()
        assertEquals("Göndericinin kendi SOS'u Çevremde listesinde görünmemeli", 0, nearby.calls.value.size)
        assertEquals("Göndericinin kendi SOS'u bekleyen yükleme sayacına eklenmeli", 1, nearby.pendingUploadCount.value)
        assertTrue(OfflineReconnectSyncCoordinator.hasPendingOwnSos(store))
    }

    @Test
    fun offlineToOnlineReconnect_ordersPreRegSelfSosAndReceiverRegistrationCorrectly() {
        val log = mutableListOf<String>()
        val store = FakeLocalStore()
        // Senaryo A: Çevrimdışı gönderici (kayıtsızken self: SOS üretti, sonra Wi-Fi geldi)
        store.upsert(
            StoredMessageRecord("self:m1:0", "m1", "aabbccdd", 0, 0, 80, ByteArray(160), TrustLevel.LOW_UNREGISTERED, false, 100L, 100L),
            100L
        )
        var victimReg = false
        OfflineReconnectSyncCoordinator.executeReconnectSync(
            consentAccepted = true,
            serverUrl = "http://192.168.1.25:8080",
            isOnlineOrLoopback = true,
            isDeviceRegistered = { victimReg },
            store = store,
            registerDevice = { log.add("REG"); victimReg = true; true },
            syncOutbox = { log.add("SYNC"); store.markUploaded("self:m1:0"); OutboxSyncSummary(1, 0, 0, 0) }
        )
        assertEquals("Önce TLV 0x05 ile bekleyen self yüklenmeli, sonra register olmalı", listOf("SYNC", "REG"), log)

        // Senaryo B: Çevrimdışı alıcı (kayıtsızken msg + sight yakaladı, sonra Wi-Fi geldi)
        val rxLog = mutableListOf<String>()
        val rxStore = FakeLocalStore()
        rxStore.upsert(
            StoredMessageRecord("msg:m2:0", "m2", "11223344", 0, 0, 70, ByteArray(160), TrustLevel.LOW_UNREGISTERED, false, 100L, 100L),
            100L
        )
        rxStore.upsert(
            StoredMessageRecord("sight:m2:0", null, "11223344", 0, 0, null, ByteArray(90), TrustLevel.HIGH_REGISTERED, false, 100L, 100L),
            100L
        )
        var rxReg = false
        OfflineReconnectSyncCoordinator.executeReconnectSync(
            consentAccepted = true,
            serverUrl = "http://192.168.1.25:8080",
            isOnlineOrLoopback = true,
            isDeviceRegistered = { rxReg },
            store = rxStore,
            registerDevice = { rxLog.add("REG"); rxReg = true; true },
            syncOutbox = { rxLog.add("SYNC"); OutboxSyncSummary(2, 0, 0, 0) }
        )
        assertEquals("Alıcıda önce register olunmalı, sonra sighting+msg yüklenmeli", listOf("REG", "SYNC"), rxLog)

        assertTrue(OfflineReconnectSyncCoordinator.isDebugLoopbackUrl("http://127.0.0.1:8080", isDebug = true))
        assertTrue(OfflineReconnectSyncCoordinator.isDebugLoopbackUrl("http://localhost:8080", isDebug = true))
        assertFalse(OfflineReconnectSyncCoordinator.isDebugLoopbackUrl("http://127.0.0.1:8080", isDebug = false))
    }
}
