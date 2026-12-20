package com.canbagi.app.domain

import com.canbagi.app.BuildConfig
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SummaryVectorFrame
import com.canbagi.core.sync.SyncCodec
import com.canbagi.core.sync.SyncEngine
import com.canbagi.core.sync.SyncEngineConfig
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MultiHopRelayFlagAndTelemetryTest {

    private class FakeLocalStore(val backing: InMemoryMessageStore = InMemoryMessageStore()) :
        LocalStore, MessageStore by backing {
        private val acks = HashSet<String>()
        private val sightings = LinkedHashMap<String, ByteArray>()

        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {
            sightings[sightingId] = canonicalBytes
        }

        override fun pendingSightingIds(): List<String> = sightings.keys.toList()

        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {
            acks.add(itemKey)
        }

        override fun isAcked(itemKey: String): Boolean = acks.contains(itemKey)
    }

    private fun makePacket(seed: Int): Pair<ByteArray, ByteArray> {
        val victim = JvmEcdsaP256Signer()
        val key = ByteArray(32) { (it + 7).toByte() }
        val msgId = ByteArray(16) { (seed + it).toByte() }
        val devId = DeviceIdDeriver.derive(victim.publicKeyX509())
        val kisaId = KisaIdDeriver.derive(key, msgId)
        val pkt = FullPacket(
            messageId = msgId,
            deviceId = devId,
            kisaId = kisaId,
            seq = 0,
            ageMinutes = 1,
            createdEpochSecHint = 1_764_200_000L,
            plainLocation = GeoPoint(38.5012, 35.5023),
            isCoarsePlain = false,
            accuracyMeters = 20,
            peopleCount = 1,
            batteryPercent = 40,
            isTest = true,
            note = "SOS"
        )
        return msgId to FullPacketCodec.encode(pkt, key, victim)
    }

    @Test
    fun defaultBuildConfigMultiHopFlag_isFalse_and_singleHopEquivalent() {
        assertFalse("MULTI_HOP_ENABLED standardDebug/release için varsayılan false olmalı", BuildConfig.MULTI_HOP_ENABLED)

        val a = JvmEcdsaP256Signer()
        val b = JvmEcdsaP256Signer()
        val c = JvmEcdsaP256Signer()
        val server = JvmEcdsaP256Signer()
        val cfg = SyncEngineConfig(multiHopEnabled = BuildConfig.MULTI_HOP_ENABLED, ttlHop = 1)
        val engineA = SyncEngine(a, server.publicKeyX509(), config = cfg)
        val engineB = SyncEngine(b, server.publicKeyX509(), config = cfg)
        val engineC = SyncEngine(c, server.publicKeyX509(), config = cfg)

        val (_, pkt) = makePacket(10)
        engineA.ingestDirectFullPacketUnverified(pkt, 40, false, 1000L)
        val tAB = engineA.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_100L)
        val rep = engineB.receiveTransferFrameBytes(tAB, 2000L, { null }, { null }, allowUnverifiedSource = true)
        assertEquals(1, rep.acceptedRecords)
        assertEquals(0, engineB.relayableRecordCount())
        val tBC = engineB.buildTransferFrameBytes(engineC.localDeviceId, engineC.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(0, SyncCodec.decodeTransfer(tBC, maxHopAllowed = 1).records.size)
    }

    @Test
    fun batteryGate_and_sessionRecorder_log_hop_events_without_coords_or_mac() {
        val logFile = File.createTempFile("canbagi-multihop-test", ".jsonl")
        logFile.deleteOnExit()
        val recorder = SessionRecorder(logFile, enabled = true)

        var batteryPct = 18
        var charging = false
        val a = JvmEcdsaP256Signer()
        val b = JvmEcdsaP256Signer()
        val c = JvmEcdsaP256Signer()
        val server = JvmEcdsaP256Signer()
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        val engineA = SyncEngine(a, server.publicKeyX509(), config = cfg)
        val engineB = SyncEngine(
            b,
            server.publicKeyX509(),
            config = cfg,
            canForwardMultiHop = { charging || batteryPct > 20 },
            onHopForward = { msgShort, hop, peerShort ->
                recorder.record(3000L, SessionEventType.RELAY_HOP_FORWARD, "msg_id" to msgShort.take(6), "hop" to hop, "peer" to peerShort.take(4))
            },
            onHopDrop = { msgShort, hop, peerShort, reason ->
                recorder.record(2500L, SessionEventType.RELAY_HOP_DROP, "msg_id" to msgShort.take(6), "hop" to hop, "peer" to peerShort.take(4), "reason" to reason)
            }
        )
        val engineC = SyncEngine(c, server.publicKeyX509(), config = cfg)

        val (_, pkt) = makePacket(11)
        engineA.ingestDirectFullPacketUnverified(pkt, 40, false, 1000L)
        val tAB = engineA.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_100L)
        engineB.receiveTransferFrameBytes(tAB, 2000L, { null }, { null }, allowUnverifiedSource = true)

        // %18 ve şarjda değil -> pil düşürme
        engineB.buildTransferFrameBytes(engineC.localDeviceId, engineC.buildSummaryVectorBytes(), 1_764_200_200L)
        // Şarja tak -> hop=2 ileri aktarım
        charging = true
        val tBC = engineB.buildTransferFrameBytes(engineC.localDeviceId, engineC.buildSummaryVectorBytes(), 1_764_200_300L)
        assertEquals(2, SyncCodec.decodeTransfer(tBC, maxHopAllowed = 3).records.single().hopCount)

        val summary = recorder.computeSummary()
        assertEquals(1, summary.relayHopDropReasons["pil"])
        assertEquals(1, summary.relayHopForwardCounts["hop2"])
        val txt = summary.formatText()
        assertTrue(txt.contains("Coklu atlama tanilama:"))
        val raw = recorder.readRawLines().joinToString("\n")
        assertFalse("Koordinat loglanmamalı", raw.contains("38.5012") || raw.contains("35.5023"))
        assertFalse("Tam MAC adresi loglanmamalı", Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}").containsMatchIn(raw))
    }

    @Test
    fun sameRecordFromDifferentHops_uploadsOnceIdempotently_and_preservesBackoff() {
        val localStore = FakeLocalStore()
        val a = JvmEcdsaP256Signer()
        val b = JvmEcdsaP256Signer()
        val c = JvmEcdsaP256Signer()
        val server = JvmEcdsaP256Signer()
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        val engineA = SyncEngine(a, server.publicKeyX509(), config = cfg)
        val engineB = SyncEngine(b, server.publicKeyX509(), config = cfg)
        val engineC = SyncEngine(c, server.publicKeyX509(), store = localStore.backing, config = cfg)

        val (_, pkt) = makePacket(12)
        engineA.ingestDirectFullPacketUnverified(pkt, 40, false, 1000L)
        val tAB = engineA.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_100L)
        engineB.receiveTransferFrameBytes(tAB, 1500L, { null }, { null }, allowUnverifiedSource = true)

        val tAC = engineA.buildTransferFrameBytes(engineC.localDeviceId, engineC.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(1, engineC.receiveTransferFrameBytes(tAC, 2000L, { null }, { null }, allowUnverifiedSource = true).acceptedRecords)
        val emptySum = SyncCodec.encodeSummary(SummaryVectorFrame(0, 1, emptyList(), emptyList()))
        val tBC = engineB.buildTransferFrameBytes(engineC.localDeviceId, emptySum, 1_764_200_300L)
        assertEquals(0, engineC.receiveTransferFrameBytes(tBC, 2500L, { null }, { null }, allowUnverifiedSource = true).acceptedRecords)

        val backoff = DirectUploadBackoff(baseMs = 10_000L, capMs = 300_000L)
        assertTrue(backoff.shouldAllow(0L))
        backoff.onFailure(0L)
        assertFalse(backoff.shouldAllow(5_000L))
        assertTrue(backoff.shouldAllow(10_000L))
        backoff.onSuccess()

        var uploadCalls = 0
        val uploader = OutboxUploader(
            store = localStore,
            uploadApi = object : UploadApi {
                override fun uploadRecord(key: String, payloadBytes: ByteArray): Boolean {
                    uploadCalls++
                    return true
                }
            },
            connectivity = object : ConnectivityMonitor {
                override fun isInternetAvailable(): Boolean = true
                override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit = {}
            },
            clock = object : Clock {
                override fun monotonicMs(): Long = 10_000L
                override fun epochSecondsHint(): Long = 1_764_200_500L
            }
        )
        assertEquals(1, uploader.syncOnce())
        assertEquals(0, uploader.syncOnce())
        assertEquals(1, uploadCalls)
    }

    @Test
    fun nearbyCallsRepository_multiHopHop3_mergesWithDirectMiniBeacon_singleRow_f8() {
        val logFile = File.createTempFile("canbagi-f8-multihop", ".jsonl")
        logFile.deleteOnExit()
        val recorder = SessionRecorder(logFile, enabled = true)
        val store = FakeLocalStore()
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs(): Long = nowMs
            override fun epochSecondsHint(): Long = 1_764_200_500L
        }
        val repo = NearbyCallsRepository(
            store = store,
            rssiProvider = { -68 },
            clock = clock,
            sessionRecorder = recorder
        )

        val (msgId, pkt) = makePacket(13)
        val decoded = FullPacketCodec.decode(pkt)
        val msgHex = msgId.joinToString("") { "%02x".format(it) }
        val kisaHex = decoded.kisaId.joinToString("") { "%02x".format(it) }

        // D cihazına önce 3. atlamayla (hop=3) gelir
        store.upsert(
            StoredMessageRecord(
                key = InMemoryMessageStore.keyForMessageId(msgHex),
                messageIdHex = msgHex,
                kisaIdHex = kisaHex,
                seq = decoded.seq,
                ageMinutes = 2,
                batteryPercent = 40,
                payloadBytes = pkt,
                trustLevel = TrustLevel.LOW_UNREGISTERED,
                isTombstone = false,
                firstSeenMs = nowMs,
                lastUpdatedMs = nowMs,
                hopCount = 3,
                carrierIdHash = "ab12",
                relayedReceivedMs = nowMs
            ),
            nowMs
        )
        repo.onStoreChanged()
        assertEquals(1, repo.calls.value.size)
        assertTrue(repo.calls.value.single().isRelayed)
        assertNull(repo.calls.value.single().rssiDbm)

        // Daha sonra D doğrudan A'nın mini-beacon'ını duyar (hop=0, aynı kisa_id)
        nowMs = 20_000L
        store.upsert(
            StoredMessageRecord(
                key = "tmp:$kisaHex",
                messageIdHex = null,
                kisaIdHex = kisaHex,
                seq = decoded.seq,
                ageMinutes = 2,
                batteryPercent = 40,
                payloadBytes = ByteArray(14),
                trustLevel = TrustLevel.LOW_UNREGISTERED,
                isTombstone = false,
                firstSeenMs = nowMs,
                lastUpdatedMs = nowMs,
                hopCount = 0
            ),
            nowMs
        )
        repo.onStoreChanged()
        assertEquals("F8 birleşme sonrası listede tek satır olmalı", 1, repo.calls.value.size)
        assertFalse("Doğrudan duyulunca isRelayed=false olmalı", repo.calls.value.single().isRelayed)
        assertEquals(-68, repo.calls.value.single().rssiDbm)
        assertEquals(1, recorder.computeSummary().relayDirectMergeCount)
    }
}
