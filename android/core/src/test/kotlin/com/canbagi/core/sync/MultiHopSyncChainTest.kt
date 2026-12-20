package com.canbagi.core.sync

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStoreConfig
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiHopSyncChainTest {

    private val serverSigner = JvmEcdsaP256Signer()
    private val victimSigner = JvmEcdsaP256Signer()
    private val aSigner = JvmEcdsaP256Signer()
    private val bSigner = JvmEcdsaP256Signer()
    private val cSigner = JvmEcdsaP256Signer()
    private val dSigner = JvmEcdsaP256Signer()
    private val eSigner = JvmEcdsaP256Signer()
    private val xSigner = JvmEcdsaP256Signer()
    private val victimKey = ByteArray(32) { (it + 23).toByte() }

    private fun makeSignedPacket(
        seed: Int,
        seq: Int = 0,
        signer: JvmEcdsaP256Signer = victimSigner,
        note: String = "SOS"
    ): Pair<ByteArray, ByteArray> {
        val msgId = ByteArray(16) { (seed + it).toByte() }
        val devId = DeviceIdDeriver.derive(signer.publicKeyX509())
        val kisaId = KisaIdDeriver.derive(victimKey, msgId)
        val pkt = FullPacket(
            messageId = msgId,
            deviceId = devId,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = 2,
            createdEpochSecHint = 1_764_200_000L,
            plainLocation = GeoPoint(38.5000, 35.5000),
            isCoarsePlain = false,
            accuracyMeters = 20,
            peopleCount = 1,
            batteryPercent = 55,
            isTest = true,
            note = note
        )
        return msgId to FullPacketCodec.encode(pkt, victimKey, signer)
    }

    private fun resolver(vararg signers: JvmEcdsaP256Signer): (String) -> ByteArray? {
        val map = signers.associate { DeviceIdDeriver.derive(it.publicKeyX509()).toHex() to it.publicKeyX509() }
        return { hex -> map[hex] }
    }

    @Test
    fun chain_A_to_B_to_C_to_D_delivers_with_hop_1_2_3_and_stops_at_ttl_3() {
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        val dropsD = mutableListOf<String>()
        val forwards = mutableListOf<Pair<Int, String>>()
        val nodeA = SyncEngine(aSigner, serverSigner.publicKeyX509(), config = cfg, onHopForward = { _, h, p -> forwards += h to p })
        val nodeB = SyncEngine(bSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeC = SyncEngine(cSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeD = SyncEngine(dSigner, serverSigner.publicKeyX509(), config = cfg, onHopDrop = { _, _, _, r -> dropsD += r })
        val nodeE = SyncEngine(eSigner, serverSigner.publicKeyX509(), config = cfg)
        val keys = resolver(victimSigner, aSigner, bSigner, cSigner, dSigner, eSigner)
        val t0 = 1_000_000L

        val (msgId, pkt) = makeSignedPacket(1)
        nodeA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 55, false, t0)

        // A -> B (hop=1)
        val tAB = nodeA.buildTransferFrameBytes(nodeB.localDeviceId, nodeB.buildSummaryVectorBytes(), 1_764_200_100L)
        assertEquals(1, SyncCodec.decodeTransfer(tAB, maxHopAllowed = 3).records.single().hopCount)
        assertEquals(1, forwards.first().first)
        assertEquals(1, nodeB.receiveTransferFrameBytes(tAB, t0 + 1000, keys, keys).acceptedRecords)
        assertEquals(1, nodeB.findRecord(msgId.toHex())!!.hopCount)

        // B -> C (hop=2)
        val tBC = nodeB.buildTransferFrameBytes(nodeC.localDeviceId, nodeC.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(2, SyncCodec.decodeTransfer(tBC, maxHopAllowed = 3).records.single().hopCount)
        assertEquals(1, nodeC.receiveTransferFrameBytes(tBC, t0 + 2000, keys, keys).acceptedRecords)
        assertEquals(2, nodeC.findRecord(msgId.toHex())!!.hopCount)

        // C -> D (hop=3 == TTL_HOP)
        val tCD = nodeC.buildTransferFrameBytes(nodeD.localDeviceId, nodeD.buildSummaryVectorBytes(), 1_764_200_300L)
        assertEquals(3, SyncCodec.decodeTransfer(tCD, maxHopAllowed = 3).records.single().hopCount)
        assertEquals(1, nodeD.receiveTransferFrameBytes(tCD, t0 + 3000, keys, keys).acceptedRecords)
        assertEquals(3, nodeD.findRecord(msgId.toHex())!!.hopCount)

        // D -> E durmalı (TTL=3 doldu)
        assertEquals(0, nodeD.relayableRecordCount())
        val tDE = nodeD.buildTransferFrameBytes(nodeE.localDeviceId, nodeE.buildSummaryVectorBytes(), 1_764_200_400L)
        assertEquals(0, SyncCodec.decodeTransfer(tDE, maxHopAllowed = 3).records.size)
        assertTrue("TTL düşürme nedeni kaydedilmeli", dropsD.contains("ttl"))
    }

    @Test
    fun loop_A_to_B_to_C_to_B_and_own_packet_reflection_are_blocked() {
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        val dropsB = mutableListOf<String>()
        val dropsVictim = mutableListOf<String>()
        val nodeVictim = SyncEngine(victimSigner, serverSigner.publicKeyX509(), config = cfg, onHopDrop = { _, _, _, r -> dropsVictim += r })
        val nodeA = SyncEngine(aSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeB = SyncEngine(bSigner, serverSigner.publicKeyX509(), config = cfg, onHopDrop = { _, _, _, r -> dropsB += r })
        val nodeC = SyncEngine(cSigner, serverSigner.publicKeyX509(), config = cfg)
        val keys = resolver(victimSigner, aSigner, bSigner, cSigner)
        val t0 = 2_000_000L

        val (msgId, pkt) = makeSignedPacket(2)
        nodeA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 40, false, t0)

        // A -> B (hop=1) -> C (hop=2)
        val tAB = nodeA.buildTransferFrameBytes(nodeB.localDeviceId, nodeB.buildSummaryVectorBytes(), 1_764_200_100L)
        assertEquals(1, nodeB.receiveTransferFrameBytes(tAB, t0 + 1000, keys, keys).acceptedRecords)
        val tBC = nodeB.buildTransferFrameBytes(nodeC.localDeviceId, nodeC.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(1, nodeC.receiveTransferFrameBytes(tBC, t0 + 2000, keys, keys).acceptedRecords)

        // C'den B'ye geri gönderim: (1) buildTransferFrameBytes B'yi seenCarriers/lastCarrier'da engellemeli
        val tCB = nodeC.buildTransferFrameBytes(nodeB.localDeviceId, nodeB.buildSummaryVectorBytes(), 1_764_200_300L)
        assertEquals(0, SyncCodec.decodeTransfer(tCB, maxHopAllowed = 3).records.size)

        // (2) Zorla (empty summary ile) C -> B çerçevesi oluşturulup B'ye verilse bile B reddetmeli
        val emptySummary = SyncCodec.encodeSummary(SummaryVectorFrame(0, 1, emptyList(), emptyList()))
        val forcedCarrierId = DeviceIdDeriver.derive(cSigner.publicKeyX509())
        val forcedSig = cSigner.sign(SyncCodec.hopSigningInput(msgId, 3, forcedCarrierId, 1_764_200_310L))
        val forcedFrame = SyncCodec.encodeTransfer(
            TransferFrame(
                multiHopEnabled = true,
                records = listOf(SyncTransferRecord(3, 40, 1, false, pkt, forcedCarrierId, 1_764_200_310L, forcedSig)),
                serverAcks = emptyList()
            )
        )
        val loopRep = nodeB.receiveTransferFrameBytes(forcedFrame, t0 + 3000, keys, keys)
        assertEquals(0, loopRep.acceptedRecords)
        assertEquals(1, loopRep.duplicateOrStaleRecords)
        assertTrue("Döngü/tekrar düşürme nedeni kaydedilmeli", dropsB.contains("dup") || dropsB.contains("loop"))

        // (3) Kaynağın kendi ürettiği paketi geri alması engellenmeli ("loop"):
        // (3a) Gönderici (nodeA) zaten kaynağı hedefleyip paket göndermez
        val ownBack = nodeA.buildTransferFrameBytes(nodeVictim.localDeviceId, emptySummary, 1_764_200_320L)
        assertEquals(0, SyncCodec.decodeTransfer(ownBack, maxHopAllowed = 3).records.size)
        // (3b) Zorla geri gönderilse bile alıcı (nodeVictim) kendi ürettiği paketi "loop" ile reddeder
        val aCarrierId = DeviceIdDeriver.derive(aSigner.publicKeyX509())
        val aSig = aSigner.sign(SyncCodec.hopSigningInput(msgId, 1, aCarrierId, 1_764_200_330L))
        val forcedOwnFrame = SyncCodec.encodeTransfer(
            TransferFrame(
                multiHopEnabled = true,
                records = listOf(SyncTransferRecord(1, 40, 1, false, pkt, aCarrierId, 1_764_200_330L, aSig)),
                serverAcks = emptyList()
            )
        )
        val ownRep = nodeVictim.receiveTransferFrameBytes(forcedOwnFrame, t0 + 4000, keys, keys)
        assertEquals(0, ownRep.acceptedRecords)
        assertEquals(1, ownRep.duplicateOrStaleRecords)
        assertTrue("Kendi paket yansıması loop olarak düşmeli", dropsVictim.contains("loop"))
    }

    @Test
    fun multipath_A_B_D_and_A_C_D_deduplicates_and_preserves_shortest_hop() {
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        val nodeA = SyncEngine(aSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeX = SyncEngine(xSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeC = SyncEngine(cSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeB = SyncEngine(bSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeD = SyncEngine(dSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeE = SyncEngine(eSigner, serverSigner.publicKeyX509(), config = cfg)
        val keys = resolver(victimSigner, aSigner, xSigner, cSigner, bSigner, dSigner, eSigner)
        val t0 = 3_000_000L

        val (_, pkt) = makeSignedPacket(3)
        nodeA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 30, false, t0)

        // Uzun yol: A -> X(1) -> C(2) -> D(3)
        val tAX = nodeA.buildTransferFrameBytes(nodeX.localDeviceId, nodeX.buildSummaryVectorBytes(), 1_764_200_100L)
        nodeX.receiveTransferFrameBytes(tAX, t0 + 100, keys, keys)
        val tXC = nodeX.buildTransferFrameBytes(nodeC.localDeviceId, nodeC.buildSummaryVectorBytes(), 1_764_200_200L)
        nodeC.receiveTransferFrameBytes(tXC, t0 + 200, keys, keys)
        val tCD = nodeC.buildTransferFrameBytes(nodeD.localDeviceId, nodeD.buildSummaryVectorBytes(), 1_764_200_300L)
        assertEquals(1, nodeD.receiveTransferFrameBytes(tCD, t0 + 300, keys, keys).acceptedRecords)
        // hop=3 olduğu için D -> E gidemez
        assertEquals(0, nodeD.relayableRecordCount())

        // Kısa yol: A -> B(1) -> D(2) (boş özetle D'ye sunulur)
        val tAB = nodeA.buildTransferFrameBytes(nodeB.localDeviceId, nodeB.buildSummaryVectorBytes(), 1_764_200_400L)
        nodeB.receiveTransferFrameBytes(tAB, t0 + 400, keys, keys)
        val emptySum = SyncCodec.encodeSummary(SummaryVectorFrame(0, 1, emptyList(), emptyList()))
        val tBD = nodeB.buildTransferFrameBytes(nodeD.localDeviceId, emptySum, 1_764_200_500L)
        val dupRep = nodeD.receiveTransferFrameBytes(tBD, t0 + 500, keys, keys)
        assertEquals("Aynı (msgId, seq) çift kayıt olmamalı", 0, dupRep.acceptedRecords)
        assertEquals(1, dupRep.duplicateOrStaleRecords)
        assertEquals(1, nodeD.recordCount())

        // En kısa hop (2) korunduğu için artık D -> E (hop=3) mümkün olmalı
        assertEquals(1, nodeD.relayableRecordCount())
        val tDE = nodeD.buildTransferFrameBytes(nodeE.localDeviceId, nodeE.buildSummaryVectorBytes(), 1_764_200_600L)
        assertEquals(3, SyncCodec.decodeTransfer(tDE, maxHopAllowed = 3).records.single().hopCount)
    }

    @Test
    fun network_partition_and_healing_plus_expired_ttl_pruning() {
        val shortTtlMs = 10_000L
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        val storeA = InMemoryMessageStore(MessageStoreConfig(ttlMs = shortTtlMs))
        val nodeA = SyncEngine(aSigner, serverSigner.publicKeyX509(), store = storeA, config = cfg, seenTtlMs = shortTtlMs)
        val nodeB = SyncEngine(bSigner, serverSigner.publicKeyX509(), store = InMemoryMessageStore(MessageStoreConfig(ttlMs = shortTtlMs)), config = cfg, seenTtlMs = shortTtlMs)
        val nodeC = SyncEngine(cSigner, serverSigner.publicKeyX509(), store = InMemoryMessageStore(MessageStoreConfig(ttlMs = shortTtlMs)), config = cfg, seenTtlMs = shortTtlMs)
        val nodeD = SyncEngine(dSigner, serverSigner.publicKeyX509(), store = InMemoryMessageStore(MessageStoreConfig(ttlMs = shortTtlMs)), config = cfg, seenTtlMs = shortTtlMs)
        val keys = resolver(victimSigner, aSigner, bSigner, cSigner, dSigner)
        val t0 = 4_000_000L

        val (msgId, pkt) = makeSignedPacket(4)
        nodeA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 50, false, t0)

        // Bölüm 1: {A, B} konuşur, {C, D} ayrıdır
        val tAB = nodeA.buildTransferFrameBytes(nodeB.localDeviceId, nodeB.buildSummaryVectorBytes(), 1_764_200_100L)
        nodeB.receiveTransferFrameBytes(tAB, t0 + 1000, keys, keys)
        assertEquals(0, nodeD.recordCount())

        // Bölüm birleşmesi: B -> C -> D
        val tBC = nodeB.buildTransferFrameBytes(nodeC.localDeviceId, nodeC.buildSummaryVectorBytes(), 1_764_200_200L)
        nodeC.receiveTransferFrameBytes(tBC, t0 + 2000, keys, keys)
        val tCD = nodeC.buildTransferFrameBytes(nodeD.localDeviceId, nodeD.buildSummaryVectorBytes(), 1_764_200_300L)
        assertEquals(1, nodeD.receiveTransferFrameBytes(tCD, t0 + 3000, keys, keys).acceptedRecords)
        assertTrue(nodeD.findRecord(msgId.toHex()) != null)

        // TTL süresi dolan mesaj prune edilir ve aktarılmaz
        storeA.pruneExpired(t0 + shortTtlMs + 500)
        assertEquals(0, nodeA.recordCount())
        val tExpired = nodeA.buildTransferFrameBytes(nodeE(), nodeE().let { SyncCodec.encodeSummary(SummaryVectorFrame(0, 1, emptyList(), emptyList())) }, 1_764_200_900L)
        assertEquals(0, SyncCodec.decodeTransfer(tExpired, maxHopAllowed = 3).records.size)
    }

    private fun nodeE(): ByteArray = DeviceIdDeriver.derive(eSigner.publicKeyX509())

    @Test
    fun battery_gate_blocks_hop_gt_1_when_not_charging_and_le_20_percent() {
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        var allowMultiHop = true
        val dropsB = mutableListOf<String>()
        val nodeA = SyncEngine(aSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeB = SyncEngine(
            bSigner,
            serverSigner.publicKeyX509(),
            config = cfg,
            canForwardMultiHop = { allowMultiHop },
            onHopDrop = { _, _, _, r -> dropsB += r }
        )
        val nodeC = SyncEngine(cSigner, serverSigner.publicKeyX509(), config = cfg)
        val keys = resolver(victimSigner, aSigner, bSigner, cSigner)
        val t0 = 5_000_000L

        val (_, pkt) = makeSignedPacket(5)
        nodeA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 45, false, t0)
        val tAB = nodeA.buildTransferFrameBytes(nodeB.localDeviceId, nodeB.buildSummaryVectorBytes(), 1_764_200_100L)
        nodeB.receiveTransferFrameBytes(tAB, t0 + 1000, keys, keys)

        // Pil <= %20 ve şarjda değil: hop > 1 kapalı
        allowMultiHop = false
        assertEquals(0, nodeB.relayableRecordCount())
        val blocked = nodeB.buildTransferFrameBytes(nodeC.localDeviceId, nodeC.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(0, SyncCodec.decodeTransfer(blocked, maxHopAllowed = 3).records.size)
        assertTrue("Pil düşürme nedeni kaydedilmeli", dropsB.contains("pil"))

        // Doğrudan yakalanan hop=0 paket ise düşük pilde bile 1. atlama için sayılır
        val (_, ownDirectPkt) = makeSignedPacket(6)
        nodeB.ingestDirectFullPacket(ownDirectPkt, victimSigner.publicKeyX509(), 40, false, t0 + 1500)
        assertEquals(1, nodeB.relayableRecordCount())

        // Şarja takıldığında veya pil > %20 olduğunda hop > 1 açılır
        allowMultiHop = true
        assertEquals(2, nodeB.relayableRecordCount())
    }

    @Test
    fun flag_disabled_is_bit_for_bit_identical_to_legacy_single_hop() {
        val offCfg = SyncEngineConfig(multiHopEnabled = false, ttlHop = 3)
        val nodeA = SyncEngine(aSigner, serverSigner.publicKeyX509(), config = offCfg)
        val nodeB = SyncEngine(bSigner, serverSigner.publicKeyX509(), config = offCfg)
        val nodeC = SyncEngine(cSigner, serverSigner.publicKeyX509(), config = offCfg)
        val keys = resolver(victimSigner, aSigner, bSigner, cSigner)
        val t0 = 6_000_000L

        val (msgId, pkt) = makeSignedPacket(7)
        nodeA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 50, false, t0)

        // A -> B (hop=1) çalışır
        val tAB = nodeA.buildTransferFrameBytes(nodeB.localDeviceId, nodeB.buildSummaryVectorBytes(), 1_764_200_100L)
        val decAB = SyncCodec.decodeTransfer(tAB, maxHopAllowed = 1)
        assertEquals(false, decAB.multiHopEnabled)
        assertEquals(1, decAB.records.single().hopCount)
        assertEquals(1, nodeB.receiveTransferFrameBytes(tAB, t0 + 1000, keys, keys).acceptedRecords)

        // B'de bayrak kapalıyken hop > 1 gönderilmez
        assertEquals(0, nodeB.relayableRecordCount())
        val tBC = nodeB.buildTransferFrameBytes(nodeC.localDeviceId, nodeC.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(0, SyncCodec.decodeTransfer(tBC, maxHopAllowed = 1).records.size)

        // Dışarıdan hop=2 enjekte edilirse reddedilir
        val cId = DeviceIdDeriver.derive(cSigner.publicKeyX509())
        val sig2 = cSigner.sign(SyncCodec.hopSigningInput(msgId, 2, cId, 1_764_200_300L))
        val hop2Frame = SyncCodec.encodeTransfer(
            TransferFrame(
                multiHopEnabled = true,
                records = listOf(SyncTransferRecord(2, 50, 1, false, pkt, cId, 1_764_200_300L, sig2)),
                serverAcks = emptyList()
            )
        )
        assertThrows(SyncProtocolException::class.java) {
            nodeB.receiveTransferFrameBytes(hop2Frame, t0 + 3000, keys, keys)
        }
    }

    @Test
    fun rehydrateFromStore_restores_hop_count_and_meta_after_restart() {
        val sharedStore = InMemoryMessageStore()
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 3)
        val nodeA = SyncEngine(aSigner, serverSigner.publicKeyX509(), config = cfg)
        val nodeB1 = SyncEngine(bSigner, serverSigner.publicKeyX509(), store = sharedStore, config = cfg)
        val nodeC = SyncEngine(cSigner, serverSigner.publicKeyX509(), config = cfg)
        val keys = resolver(victimSigner, aSigner, bSigner, cSigner)
        val t0 = 7_000_000L

        val (msgId, pkt) = makeSignedPacket(8)
        nodeA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 60, false, t0)
        val tAB = nodeA.buildTransferFrameBytes(nodeB1.localDeviceId, nodeB1.buildSummaryVectorBytes(), 1_764_200_100L)
        nodeB1.receiveTransferFrameBytes(tAB, t0 + 1000, keys, keys)

        // Süreç yeniden başlatıldı simülasyonu: aynı store ile yeni SyncEngine örneği
        val nodeB2 = SyncEngine(bSigner, serverSigner.publicKeyX509(), store = sharedStore, config = cfg)
        assertEquals(0, nodeB2.relayableRecordCount())
        nodeB2.rehydrateFromStore()
        assertEquals(1, nodeB2.relayableRecordCount())

        val tBC = nodeB2.buildTransferFrameBytes(nodeC.localDeviceId, nodeC.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(2, SyncCodec.decodeTransfer(tBC, maxHopAllowed = 3).records.single().hopCount)
        assertEquals(1, nodeC.receiveTransferFrameBytes(tBC, t0 + 2000, keys, keys).acceptedRecords)
        assertEquals(2, nodeC.findRecord(msgId.toHex())!!.hopCount)
    }
}
