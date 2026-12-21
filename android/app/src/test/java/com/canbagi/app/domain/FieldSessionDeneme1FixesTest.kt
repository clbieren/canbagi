package com.canbagi.app.domain

import android.os.Looper
import com.canbagi.app.AppProcessRuntime
import com.canbagi.app.MainActivity
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SyncCodec
import com.canbagi.core.sync.SyncEngine
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FieldSessionDeneme1FixesTest {

    private class FakeLocalStore(
        private val delegate: InMemoryMessageStore = InMemoryMessageStore()
    ) : LocalStore, MessageStore by delegate {
        private val acks = LinkedHashMap<String, Long>()
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {
            acks[itemKey] = ackedAtMs
        }
        override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
    }

    private class MutableClock(var now: Long = 10_000L) : Clock {
        override fun monotonicMs(): Long = now
        override fun epochSecondsHint(): Long = 1_770_000_000L + (now / 1_000L)
    }

    @Test
    fun mainActivityRecreationThreeTimes_reusesSingleProcessBleRuntime_andPreservesSosAndVolunteerFgs() {
        AppProcessRuntime.resetForTest()
        val app = RuntimeEnvironment.getApplication()
        var baseline: AppProcessRuntime? = null

        repeat(3) {
            val controller = Robolectric.buildActivity(MainActivity::class.java)
                .create()
                .start()
                .resume()
            shadowOf(Looper.getMainLooper()).idle()

            val current = AppProcessRuntime.getOrCreate(app)
            if (baseline == null) {
                baseline = current
            } else {
                assertSame("bleScanner tekil kalmalı", baseline!!.bleScanner, current.bleScanner)
                assertSame("volunteerPipeline tekil kalmalı", baseline!!.volunteerPipeline, current.volunteerPipeline)
                assertSame("gattClient tekil kalmalı", baseline!!.gattClient, current.gattClient)
                assertSame("sharedGattServer tekil kalmalı", baseline!!.sharedGattServer, current.sharedGattServer)
                assertSame("victimController tekil kalmalı", baseline!!.victimController, current.victimController)
                assertSame("syncEngine tekil kalmalı", baseline!!.syncEngine, current.syncEngine)
            }

            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }

        assertFalse(
            "SOS FGS aktifken Activity kapanışında BLE kaynakları durdurulmamalı",
            ActivityDisposePolicy.shouldStopBleResources(
                isChangingConfigurations = false,
                volunteerFgsActive = false,
                sosFgsActive = true
            )
        )
    }

    @Test
    fun weakSignalBeacon_uses14sGattBudget_andRetriesEarlyOn8dBApproach() {
        val clock = MutableClock(20_000L)
        val recordedTimeouts = mutableListOf<Long>()
        val attempts = AtomicInteger(0)

        val gattClient = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                attempts.incrementAndGet()
                recordedTimeouts.add(timeoutMs)
                onResult(Result.failure(RuntimeException("GATT status=8: timeout")))
            }
            override fun cancelAll() {}
        }

        val pipeline = VolunteerCapturePipeline(
            observerSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair()),
            store = FakeLocalStore(),
            gattClient = gattClient,
            clock = clock,
            replayDedupWindowMs = 100L,
            gattTimeoutMs = 10_000L,
            weakSignalGattTimeoutMs = 14_000L,
            weakSignalRssiThresholdDbm = -78,
            earlyRetryRssiGainDb = 8,
            gattErrorBackoffBaseMs = 60_000L
        )

        val key = ByteArray(32) { 0x33 }
        val payloadWeak = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 70,
                accuracyMeters = 12,
                kisaId = byteArrayOf(0x11, 0x22, 0x33, 0x44),
                seq = 0,
                ageMinutes = 0,
                location = GeoPoint(39.9, 32.8),
                fullPacketAvailable = true
            ),
            key
        )
        val payloadStrong = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 70,
                accuracyMeters = 12,
                kisaId = byteArrayOf(0x55, 0x66, 0x77, 0x88.toByte()),
                seq = 0,
                ageMinutes = 0,
                location = GeoPoint(39.9, 32.8),
                fullPacketAvailable = true
            ),
            key
        )

        // Zayıf sinyal (-84 dBm) -> 14_000L bütçe
        pipeline.onBleFrame(ScannedBleFrame("weak1", -84, BlePhyType.LE_1M, payloadWeak, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals(1, attempts.get())
        assertEquals(14_000L, recordedTimeouts.last())

        // Güçlü sinyal (-65 dBm) -> 10_000L bütçe
        clock.now += 2_000L
        pipeline.onBleFrame(ScannedBleFrame("strong1", -65, BlePhyType.LE_1M, payloadStrong, true, "AA:BB:CC:DD:EE:02", true))
        assertEquals(2, attempts.get())
        assertEquals(10_000L, recordedTimeouts.last())

        // 12 sn sonra +9 dB iyileşme (-84 -> -75 dBm) -> 60 sn beklemeden erken retry açılmalı!
        clock.now += 10_000L
        pipeline.onBleFrame(ScannedBleFrame("weak1", -75, BlePhyType.LE_1M, payloadWeak, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("+9 dB yaklaşmada erken GATT retry tetiklenmeli", 3, attempts.get())
        assertEquals(10_000L, recordedTimeouts.last())
    }

    @Test
    fun ownSosAndMarkSafeTombstone_stayHiddenFromOwnNearbyList_andClosePeerCallOverOfflineRelay() {
        val clock = MutableClock(50_000L)

        // Gönderici A
        val signerA = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val devKeyA = ByteArray(32) { (0x40 + it).toByte() }
        val storeA = FakeLocalStore()
        val nearbyA = NearbyCallsRepository(store = storeA, clock = clock)
        val syncEngineA = SyncEngine(
            localSigner = signerA,
            serverPublicKeyX509 = ByteArray(0),
            store = storeA
        )

        var lastEmittedFullA: ByteArray? = null
        val victimA = VictimSosController(
            deviceKey = devKeyA,
            signerProvider = object : SignerProvider { override fun getSigner() = signerA },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode) = true
                override fun stopAdvertising() {}
                override fun isAdvertising() = true
                override fun lastSuccessMonotonicMs(): Long? = clock.now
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
                lastEmittedFullA = encoded.copyOf()
                storeA.upsert(
                    StoredMessageRecord(
                        key = "self:$msgIdHex:$seq",
                        messageIdHex = msgIdHex,
                        kisaIdHex = kisaIdHex,
                        seq = seq,
                        ageMinutes = ageMin,
                        batteryPercent = batPct,
                        payloadBytes = encoded.copyOf(),
                        trustLevel = TrustLevel.LOW_UNREGISTERED,
                        isTombstone = isTombstone,
                        firstSeenMs = clock.now,
                        lastUpdatedMs = clock.now
                    ),
                    clock.now
                )
                syncEngineA.registerLocalEmissionMeta(encoded, isTombstone, clock.now)
                nearbyA.onStoreChanged()
            }
        )

        // Kurtarıcı B
        val signerB = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val storeB = FakeLocalStore()
        val nearbyB = NearbyCallsRepository(store = storeB, clock = clock)
        val syncEngineB = SyncEngine(
            localSigner = signerB,
            serverPublicKeyX509 = ByteArray(0),
            store = storeB
        )

        // 1) A SOS başlatır (self:<id>:0); kendi Çevremde listesi boş kalmalı
        victimA.triggerSos()
        assertEquals("Göndericinin kendi SOS'u Çevremde'de görünmemeli", 0, nearbyA.calls.value.size)

        // 2) B doğrudan seq=0 tam paketini alır -> B'de 1 aktif çağrı
        syncEngineB.ingestDirectFullPacketUnverified(
            sourcePayload = lastEmittedFullA!!,
            batteryPercent = 80,
            isTombstone = false,
            nowMs = clock.now
        )
        nearbyB.onStoreChanged()
        assertEquals("B'de 1 aktif çağrı görünmeli", 1, nearbyB.calls.value.size)

        // 3) A çevrimdışı 'Güvendeyim' (seq=1, isTombstone=true) basar
        clock.now += 5_000L
        victimA.markSafeAndStop()
        assertEquals("Göndericinin kendi tombstone'u da Çevremde'de görünmemeli", 0, nearbyA.calls.value.size)

        // 4) A'nın özet vektöründe aynı messageId için TEK giriş olmalı (seq=1, isTombstone=true)
        val summaryABytes = syncEngineA.buildSummaryVectorBytes(0)
        val summaryA = SyncCodec.decodeSummary(summaryABytes)
        assertEquals("Aynı messageId için yalnızca 1 özet girişi olmalı", 1, summaryA.entries.size)
        assertEquals(1, summaryA.entries[0].seq)
        assertTrue(summaryA.entries[0].isTombstone)

        // 5) B çevrimdışı SYNC_V1 aktarımıyla A'nın seq=1 tombstone'unu alır -> B'deki çağrı 1 -> 0 kapanır
        val summaryBBytes = syncEngineB.buildSummaryVectorBytes(0)
        val transferAtoB = syncEngineA.buildTransferFrameBytes(
            peerDeviceId = syncEngineB.localDeviceId,
            peerSummaryBytes = summaryBBytes,
            nowEpochSec = clock.epochSecondsHint()
        )
        val receiveReport = syncEngineB.receiveTransferFrameBytes(
            frameBytes = transferAtoB,
            nowMs = clock.now,
            resolveSourcePublicKey = { null },
            resolveCarrierPublicKey = { null },
            allowUnverifiedSource = true
        )
        assertEquals("B tombstone kaydını kabul etmeli", 1, receiveReport.acceptedRecords)
        nearbyB.onStoreChanged()
        assertEquals("Tombstone sonrası B'nin Çevremde listesi 0'a düşmeli", 0, nearbyB.calls.value.size)
    }
}
