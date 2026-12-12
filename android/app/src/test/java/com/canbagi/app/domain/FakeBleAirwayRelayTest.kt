package com.canbagi.app.domain

import com.canbagi.app.spike.SpikeConfig
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.PowerTier
import com.canbagi.core.SosLifecycle
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SyncEngine
import com.canbagi.core.sync.SyncEngineConfig
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.LocationPrivacyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.UUID

/**
 * Faz 14 G4 — FakeBleAirway ile 3 cihazli (A -> B -> C) SYNC_V1 aktarım kırmızı->yeşil testleri.
 */
class FakeBleAirwayRelayTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeBleAirwayNode(
        val name: String,
        val rawBleAddress: String,
        val syncServer: RelayGattSessionHandler
    ) {
        val visiblePeers = mutableSetOf<FakeBleAirwayNode>()
        var carrierAdvertising: Boolean = false
        var carrierUuid: UUID? = null
    }

    private class FakeRelayAirwayTransport(
        private val localNode: FakeBleAirwayNode
    ) : RelayGattClientTransport {
        var sessionCount = 0

        override fun exchangeWithCarrier(
            peerHandle: String,
            clientSummaryBytes: ByteArray,
            pendingServerAcksFrameBytes: ByteArray?,
            timeoutMs: Long,
            onResult: (Result<RelayExchangeOutput>) -> Unit
        ) {
            sessionCount++
            val target = localNode.visiblePeers.firstOrNull { it.rawBleAddress == peerHandle && it.carrierAdvertising }
            if (target == null) {
                onResult(Result.failure(IllegalStateException("PEER_NOT_VISIBLE")))
                return
            }
            val srv = target.syncServer
            srv.onConnectionStateChanged(localNode.rawBleAddress, connected = true)
            srv.onMtuChanged(localNode.rawBleAddress, 247)
            try {
                // 1) Istemci özetini parcalayip SYNC_TRANSFER'a yaz
                val sumChunks = RelayTransportChunker.split(clientSummaryBytes, sessionId = 100 + sessionCount, maxChunkBytes = 244)
                for (ch in sumChunks) {
                    val wr = srv.onCharacteristicWrite(localNode.rawBleAddress, SpikeConfig.SYNC_TRANSFER_CHAR_UUID, ch)
                    if (!wr.success) {
                        onResult(Result.failure(IllegalStateException("WRITE_FAILED:${wr.errorCode}")))
                        return
                    }
                }
                // 2) Sunucunun hazirladigi TRANSFER_FRAME parçalarını oku
                val reassembler = RelayChunkReassembler()
                var transferBytes: ByteArray? = null
                var safety = 0
                while (transferBytes == null && safety++ < 64) {
                    val rd = srv.onCharacteristicRead(localNode.rawBleAddress, SpikeConfig.SYNC_TRANSFER_CHAR_UUID)
                    if (!rd.success) {
                        onResult(Result.failure(IllegalStateException("READ_FAILED:${rd.errorCode}")))
                        return
                    }
                    transferBytes = reassembler.acceptChunk(rd.payload)
                }
                if (transferBytes == null) {
                    onResult(Result.failure(IllegalStateException("INCOMPLETE_TRANSFER")))
                    return
                }
                // 3) Varsa bekleyen ACK çerçevesini SYNC_ACK'a yaz
                if (pendingServerAcksFrameBytes != null) {
                    val ackChunks = RelayTransportChunker.split(pendingServerAcksFrameBytes, sessionId = 500 + sessionCount, maxChunkBytes = 244)
                    for (ch in ackChunks) {
                        srv.onCharacteristicWrite(localNode.rawBleAddress, SpikeConfig.SYNC_ACK_CHAR_UUID, ch)
                    }
                }
                onResult(Result.success(RelayExchangeOutput(transferFrameBytes = transferBytes, ackSent = pendingServerAcksFrameBytes != null)))
            } finally {
                srv.onConnectionStateChanged(localNode.rawBleAddress, connected = false)
            }
        }
    }

    @Test
    fun g4_threeDeviceRelayReachesCWithin15Seconds_neverReRelaysHop1AndNeverRefetchesDuplicate() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L + nowMs / 1_000L
        }
        val serverKey = JvmEcdsaP256Signer().publicKeyX509()
        val signerA = JvmEcdsaP256Signer()
        val signerB = JvmEcdsaP256Signer()
        val signerC = JvmEcdsaP256Signer()
        val keyA = ByteArray(32) { (0x10 + it).toByte() }
        val msgIdA = ByteArray(16) { (0x50 + it).toByte() }

        // 1) A SOS oluşturur
        val lifecycleA = SosLifecycle(
            deviceKey = keyA,
            signer = signerA,
            isTestBuild = true,
            privacyMode = LocationPrivacyMode.PRECISE_PLAIN,
            monotonicMsProvider = { clock.monotonicMs() },
            epochSecHintProvider = { clock.epochSecondsHint() }
        )
        val emissionA = lifecycleA.startSos(
            messageId = msgIdA,
            peopleCount = 2,
            batteryPercent = 75,
            location = GeoPoint(39.92, 32.85),
            accuracyMeters = 10,
            note = "TEST-SOS"
        )
        val msgIdHex = emissionA.packet.messageId.joinToString("") { "%02x".format(it) }

        // 2) B doğrudan yakalar (hop=0) ve B'nin SyncEngine + CarrierBeacon + GattServer hazırlanır
        val storeB = InMemoryMessageStore()
        val syncB = SyncEngine(
            localSigner = signerB,
            serverPublicKeyX509 = serverKey,
            store = storeB,
            config = SyncEngineConfig(multiHopEnabled = false, ttlHop = 1, maxTransferRecords = 5, maxTransferBytes = 4096)
        )
        syncB.ingestDirectFullPacketUnverified(
            sourcePayload = emissionA.encodedBytes,
            batteryPercent = 75,
            isTombstone = false,
            nowMs = nowMs
        )

        val peerCId = DeviceIdDeriver.derive(signerC.publicKeyX509())
        val gattHandlerB = RelayGattSessionHandler(
            clock = clock,
            onReadSummary = { syncB.buildSummaryVectorBytes(0) },
            onSummaryWrittenComputeTransfer = { peerSum ->
                syncB.buildTransferFrameBytes(peerDeviceId = peerCId, peerSummaryBytes = peerSum, nowEpochSec = clock.epochSecondsHint())
            },
            onAckFrameWritten = { ackBytes ->
                syncB.receiveTransferFrameBytes(ackBytes, nowMs = clock.monotonicMs(), resolveSourcePublicKey = { null }, resolveCarrierPublicKey = { null })
            }
        )
        val nodeB = FakeBleAirwayNode("B", "BB:BB:BB:00:00:02", gattHandlerB)
        val carrierTransportB = object : CarrierBeaconTransport {
            override fun isMultipleAdvertisementSupported() = true
            override fun startCarrierBeacon(serviceUuid: UUID, txPowerLevel: AdvertiseTxPowerLevel): Boolean {
                nodeB.carrierAdvertising = true; nodeB.carrierUuid = serviceUuid; return true
            }
            override fun stopCarrierBeacon() { nodeB.carrierAdvertising = false }
            override fun isCarrierBeaconActive() = nodeB.carrierAdvertising
        }
        val carrierCtrlB = CarrierBeaconController(carrierTransportB, clock)
        val stB = carrierCtrlB.evaluate(
            relayableRecordCount = syncB.relayableRecordCount(),
            batteryPercent = 80,
            relayEnabled = true,
            consentAccepted = true,
            bluetoothEnabled = true,
            activeSos = false
        )
        assertTrue("B tasiyici varlik yayinini acmalidir", stB.isActive)

        // 3) C (A menzili disinda, sadece B'yi goruyor)
        val storeC = object : LocalStore, com.canbagi.core.MessageStore by InMemoryMessageStore() {
            private val acks = LinkedHashMap<String, Long>()
            private val sightings = LinkedHashMap<String, ByteArray>()
            override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) { sightings[sightingId] = canonicalBytes }
            override fun pendingSightingIds(): List<String> = sightings.keys.toList()
            override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
            override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
        }
        val syncC = SyncEngine(
            localSigner = signerC,
            serverPublicKeyX509 = serverKey,
            store = storeC,
            config = SyncEngineConfig(multiHopEnabled = false, ttlHop = 1, maxTransferRecords = 5, maxTransferBytes = 4096)
        )
        val dummyHandlerC = RelayGattSessionHandler(clock, { ByteArray(10) }, { ByteArray(10) }, {})
        val nodeC = FakeBleAirwayNode("C", "CC:CC:CC:00:00:03", dummyHandlerC)
        nodeC.visiblePeers.add(nodeB) // A yok, yalniz B gorunur!

        val airwayClient = FakeRelayAirwayTransport(nodeC)
        val recorderC = SessionRecorder(tmp.newFile("relay_c.jsonl"), enabled = true)
        val schedulerC = RelayScheduler(
            syncEngine = syncC,
            observerSigner = signerC,
            store = storeC,
            clientTransport = airwayClient,
            clock = clock,
            isGattBusy = { false },
            isFollowScreenOpen = { false },
            isRawFlowDense = { true },
            resolveSourcePublicKey = { null },
            resolveCarrierPublicKey = { null },
            sessionRecorder = recorderC,
            allowUnverifiedSource = true
        )

        // 2 sn sonra C, B'nin taşıyıcı varlığını görür
        nowMs += 2_000L
        val tCaptureB = 10_000L
        val ok = schedulerC.onCarrierDiscovered(
            peerAddressHash = RelayGattSessionHandler.hash4Hex(nodeB.rawBleAddress),
            peerHandle = nodeB.rawBleAddress,
            captureRefMs = tCaptureB
        )
        assertTrue("Relay oturumu basarili olmalidir", ok)
        assertTrue("A->B->C aktarimi <= 15 sn icinde tamamlanmalidir", (clock.monotonicMs() - tCaptureB) <= 15_000L)

        val storedOnC = storeC.findByKey(InMemoryMessageStore.keyForMessageId(msgIdHex))
        assertNotNull("A'nin kaydi C'nin deposuna yazilmis olmalidir", storedOnC)
        assertEquals("C'deki kayit hop=1 olmalidir", 1, storedOnC!!.hopCount)
        assertEquals("C kendi sighting kaydini da olusturmalidir", 1, storeC.pendingSightingIds().size)

        // K4: hop=1 kayit C'de tekrar tasinabilir sayilmaz (hop>=maxHop -> 0) ve C kimseye aktarim cercevesinde gondermemeli
        assertEquals("hop=1 kayit C'de tekrar aktarilmamalidir (K4)", 0, syncC.relayableRecordCount())
        val transferFromC = syncC.buildTransferFrameBytes(
            peerDeviceId = ByteArray(8) { 0x77 },
            peerSummaryBytes = com.canbagi.core.sync.SyncCodec.encodeSummary(com.canbagi.core.sync.SummaryVectorFrame(0, 1, emptyList(), emptyList())),
            nowEpochSec = clock.epochSecondsHint()
        )
        assertEquals("C hop=1 kaydi baska ese hicbir sekilde aktarmamalidir", 0, com.canbagi.core.sync.SyncCodec.decodeTransfer(transferFromC, maxHopAllowed = 2).records.size)

        // Cooldown bittikten sonra (65 sn) bile C aynı (messageId, seq) kaydı tekrar çekmez
        nowMs += 65_000L
        schedulerC.onCarrierDiscovered(
            peerAddressHash = RelayGattSessionHandler.hash4Hex(nodeB.rawBleAddress),
            peerHandle = nodeB.rawBleAddress
        )
        val storedAfter = storeC.findByKey(InMemoryMessageStore.keyForMessageId(msgIdHex))
        assertEquals("Ayni kayit ikinci kez aktarilip sightingCount sisirilmemelidir", 1, storedAfter!!.sightingCount)
    }

    @Test
    fun g4_suspendsWhenFollowOpenOrRawFlowLowAndEnforcesCooldownAndSingleGattLock() {
        var nowMs = 5_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val signerC = JvmEcdsaP256Signer()
        val syncC = SyncEngine(signerC, signerC.publicKeyX509(), InMemoryMessageStore(), SyncEngineConfig(multiHopEnabled = false, ttlHop = 1))
        val storeC = object : LocalStore, com.canbagi.core.MessageStore by InMemoryMessageStore() {
            override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
            override fun pendingSightingIds() = emptyList<String>()
            override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
            override fun isAcked(itemKey: String) = false
        }
        var followOpen = true
        var rawDense = true
        var gattBusy = false
        var calls = 0
        var nextOk = true
        val transport = object : RelayGattClientTransport {
            override fun exchangeWithCarrier(peerHandle: String, clientSummaryBytes: ByteArray, pendingServerAcksFrameBytes: ByteArray?, timeoutMs: Long, onResult: (Result<RelayExchangeOutput>) -> Unit) {
                calls++
                if (nextOk) onResult(Result.success(RelayExchangeOutput(ByteArray(0), ackSent = false)))
                else onResult(Result.failure(IllegalStateException("FAIL")))
            }
        }
        val scheduler = RelayScheduler(
            syncEngine = syncC,
            observerSigner = signerC,
            store = storeC,
            clientTransport = transport,
            clock = clock,
            isGattBusy = { gattBusy },
            isFollowScreenOpen = { followOpen },
            isRawFlowDense = { rawDense }
        )

        // 1) Ara açıkken başlamaz
        assertFalse("Ara ekrani acikken relay oturumu baslamamalidir", scheduler.onCarrierDiscovered("a1b2", "peer1"))
        assertEquals("Ara acikken transport cagrilmamalidir", 0, calls)

        // 2) Ara kapali ama ham akış düşükken başlamaz
        followOpen = false; rawDense = false
        assertFalse("Ham paket akisi dusukken relay oturumu baslamamalidir", scheduler.onCarrierDiscovered("a1b2", "peer1"))

        // 3) GATT meşgulken başlamaz
        rawDense = true; gattBusy = true
        assertFalse("Baska GATT isi varken ikinci eszamanli oturum acilmamalidir", scheduler.onCarrierDiscovered("a1b2", "peer1"))

        // 4) Başarısızlık sonrası 30 sn üstel bekleme
        gattBusy = false; nextOk = false
        assertFalse("Basarisiz oturum false donmelidir", scheduler.onCarrierDiscovered("a1b2", "peer1"))
        nowMs += 10_000L
        assertFalse("30 sn bekleme dolmadan ayni es tekrar denenmemelidir", scheduler.onCarrierDiscovered("a1b2", "peer1"))
        assertEquals("Bekleme icinde transport cagrilmamalidir", 1, calls)
    }
}
