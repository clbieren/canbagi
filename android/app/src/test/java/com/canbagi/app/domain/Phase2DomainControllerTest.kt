package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 2 B2 & B3 birim testleri:
 * - Çalışma zamanı yayın stratejisi seçimi (Coded / Ext 1M / Legacy)
 * - SOS düğmesi -> BLE yayını başlatma
 * - 112 ACTION_DIAL düğmesinin BLE yayınını DURDURMADIĞI (ADR-002 kanıtı)
 * - OutboxUploader sahte UploadApi ile senkronizasyon ve ACK
 */
class Phase2DomainControllerTest {

    private class FakeAdvertiser : BleAdvertiser {
        var startedCount = 0
        var stoppedCount = 0
        private var active = false
        var lastMode: AdvertisingTransportMode? = null
        override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
            startedCount++; active = true; lastMode = mode; return true
        }
        override fun stopAdvertising() { stoppedCount++; active = false }
        override fun isAdvertising(): Boolean = active
    }

    private class FakeGattServer : GattServerTransport {
        private var running = false
        override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean { running = true; return true }
        override fun stopServer() { running = false }
        override fun isRunning(): Boolean = running
    }

    private class FakeLocalStore(private val delegate: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by delegate {
        private val sightings = LinkedHashMap<String, ByteArray>()
        private val acks = HashSet<String>()
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) { sightings[sightingId] = canonicalBytes }
        override fun pendingSightingIds(): List<String> = sightings.keys.toList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks.add(itemKey) }
        override fun isAcked(itemKey: String): Boolean = acks.contains(itemKey)
    }

    @Test
    fun advertisingStrategySelector_picksBestSupportedModeFromHardwareProfile() {
        assertEquals(
            AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_CODED,
            AdvertisingStrategySelector.select(BleHardwareProfile(true, true, true, 1650))
        )
        assertEquals(
            AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_1M,
            AdvertisingStrategySelector.select(BleHardwareProfile(true, true, false, 1650))
        )
        assertEquals(
            AdvertisingTransportMode.LEGACY_1M_ONLY,
            AdvertisingStrategySelector.select(BleHardwareProfile(true, false, false, 31))
        )
    }

    @Test
    fun sosTriggerStartsBleAnd112DialerDoesNotStopBleAdvertising() {
        val adv = FakeAdvertiser()
        val gatt = FakeGattServer()
        var dialCount = 0
        val signer = JvmEcdsaP256Signer()
        val controller = VictimSosController(
            deviceKey = ByteArray(32) { 7 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = gatt,
            locationSource = object : LocationSource { override fun lastKnownLocation() = LocationSnapshot(GeoPoint(37.5, 36.9), 15, 3) },
            clock = object : Clock { override fun monotonicMs() = 10_000L; override fun epochSecondsHint() = 1_764_200_000L },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer(): Boolean { dialCount++; return true } },
            hardwareProfile = BleHardwareProfile(true, true, true, 1650)
        )

        controller.selectPeopleCount(3)
        val afterSos = controller.triggerSos()
        assertEquals(SosState.ACTIVE, afterSos.sosState)
        assertTrue(afterSos.protectionModeActive)
        assertTrue(adv.isAdvertising())
        assertTrue(gatt.isRunning())
        assertEquals(1, adv.startedCount)

        // 112'yi Ara (ACTION_DIAL) çağrıldığında BLE yayını KESİNLİKLE durmamalı!
        val after112 = controller.open112Dialer()
        assertEquals(1, dialCount)
        assertEquals(1, after112.dialerOpenedCount)
        assertTrue("112 çağrısı BLE yayınını durdurmamalı", adv.isAdvertising())
        assertEquals(0, adv.stoppedCount)

        // Güvendeyim ile temiz kapatma
        val afterSafe = controller.markSafeAndStop()
        assertEquals(SosState.CLOSED, afterSafe.sosState)
        assertFalse(adv.isAdvertising())
        assertFalse(gatt.isRunning())
    }

    @Test
    fun outboxUploader_uploadsOnlyWhenOnlineAndMarksAcked() {
        val store = FakeLocalStore()
        store.upsert(
            StoredMessageRecord("msg:1", "1", "01020304", 1, 0, 40, ByteArray(140) { 1 }, TrustLevel.HIGH_REGISTERED, false, 0, 0),
            nowMs = 1_000L
        )
        var online = false
        val uploader = OutboxUploader(
            store = store,
            uploadApi = object : UploadApi { override fun uploadRecord(itemKey: String, payloadBytes: ByteArray) = true },
            connectivity = object : ConnectivityMonitor {
                override fun isInternetAvailable() = online
                override fun observeConnectivity(onChanged: (Boolean) -> Unit) = {}
            },
            clock = object : Clock { override fun monotonicMs() = 2_000L; override fun epochSecondsHint() = 100L }
        )

        assertEquals(0, uploader.syncOnce())
        assertFalse(store.isAcked("msg:1"))

        online = true
        assertEquals(1, uploader.syncOnce())
        assertTrue(store.isAcked("msg:1"))
        assertEquals(0, uploader.syncOnce()) // ikinci turda tekrar yüklemez
    }
}
