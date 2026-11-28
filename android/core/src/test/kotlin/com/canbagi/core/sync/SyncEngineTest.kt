package com.canbagi.core.sync

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStoreConfig
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SyncEngineTest {

    private val serverSigner = JvmEcdsaP256Signer()
    private val victimSigner = JvmEcdsaP256Signer()
    private val carrierASigner = JvmEcdsaP256Signer()
    private val carrierBSigner = JvmEcdsaP256Signer()
    private val carrierCSigner = JvmEcdsaP256Signer()
    private val victimKey = ByteArray(32) { (it + 11).toByte() }

    private fun makeSignedFullPacket(
        msgSeed: Int,
        seq: Int = 0,
        ageMin: Int = 5,
        signer: JvmEcdsaP256Signer = victimSigner,
        note: String = "SOS"
    ): Pair<ByteArray, ByteArray> {
        val msgId = ByteArray(16) { (msgSeed + it).toByte() }
        val devId = DeviceIdDeriver.derive(signer.publicKeyX509())
        val kisaId = KisaIdDeriver.derive(victimKey, msgId)
        val pkt = FullPacket(
            messageId = msgId,
            deviceId = devId,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = ageMin,
            createdEpochSecHint = 1_764_200_000L,
            plainLocation = GeoPoint(38.4237, 27.1428),
            isCoarsePlain = false,
            accuracyMeters = 25,
            peopleCount = 1,
            batteryPercent = 50,
            isTest = true,
            note = note
        )
        return msgId to FullPacketCodec.encode(pkt, victimKey, signer)
    }

    private fun keyResolver(vararg signers: JvmEcdsaP256Signer): (String) -> ByteArray? {
        val map = signers.associate { DeviceIdDeriver.derive(it.publicKeyX509()).toHex() to it.publicKeyX509() }
        return { hex -> map[hex] }
    }

    @Test
    fun syncCodec_summaryAndTransferRoundTrip_andStrictValidation() {
        val msgId = ByteArray(16) { it.toByte() }
        val summary = SummaryVectorFrame(
            pageIndex = 0,
            totalPages = 1,
            entries = listOf(SummaryEntry(msgId, seq = 3, hopCount = 1, isTombstone = true, hasServerAck = false)),
            ackedMessageIds = listOf(ByteArray(16) { (it + 50).toByte() })
        )
        val encodedSummary = SyncCodec.encodeSummary(summary)
        val decodedSummary = SyncCodec.decodeSummary(encodedSummary)
        assertEquals(summary.pageIndex, decodedSummary.pageIndex)
        assertEquals(summary.entries, decodedSummary.entries)
        assertEquals(1, decodedSummary.ackedMessageIds.size)

        // Trailing byte, bad magic, bad version, reserved flag bits, oversized summary rejected
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(encodedSummary + byteArrayOf(0x00)) }
        val badMagic = encodedSummary.copyOf().apply { this[0] = 0x00 }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(badMagic) }
        val badVer = encodedSummary.copyOf().apply { this[2] = 0x02 }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(badVer) }
        val badSummaryFlag = encodedSummary.copyOf().apply { this[10 + 18] = 0x80.toByte() }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(badSummaryFlag) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(encodedSummary, maxSummaryBytes = 20) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(ByteArray(5)) }

        // Transfer validation: bad reserved flag, trailing byte, hop > 1 when single-hop
        val (_, payload) = makeSignedFullPacket(1)
        val carrierId = DeviceIdDeriver.derive(carrierASigner.publicKeyX509())
        val sig = carrierASigner.sign(SyncCodec.hopSigningInput(payload.copyOfRange(10, 26), 2, carrierId, 1_764_200_100L))
        val rec = SyncTransferRecord(2, 40, 1, false, payload, carrierId, 1_764_200_100L, sig)
        val singleHopBytes = SyncCodec.encodeTransfer(TransferFrame(false, listOf(rec), emptyList()))
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(singleHopBytes) }
        val multiHopBytes = SyncCodec.encodeTransfer(TransferFrame(true, listOf(rec), emptyList()))
        assertEquals(1, SyncCodec.decodeTransfer(multiHopBytes).records.size)
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(multiHopBytes + byteArrayOf(1)) }
        val badTransferFlag = multiHopBytes.copyOf().apply { this[4] = 0x40 }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(badTransferFlag) }
    }

    @Test
    fun syncEngine_priorityOrder_tombstoneThenNewThenUpdateThenLowBatteryThenFewestSightings() {
        val engineA = SyncEngine(carrierASigner, serverSigner.publicKeyX509())
        val engineB = SyncEngine(carrierBSigner, serverSigner.publicKeyX509())
        val now = 1_764_200_000_000L

        val (idHighBatt, pktHighBatt) = makeSignedFullPacket(10)
        val (idLowBatt, pktLowBatt) = makeSignedFullPacket(20)
        val (idTombstone, pktTombstone) = makeSignedFullPacket(30, seq = 1)
        val (idUpdate, pktUpdateOld) = makeSignedFullPacket(40, seq = 0)
        val (_, pktUpdateNew) = makeSignedFullPacket(40, seq = 1)

        // B already has idUpdate seq=0
        engineB.ingestDirectFullPacket(pktUpdateOld, victimSigner.publicKeyX509(), 80, false, now)

        // A has all 4
        engineA.ingestDirectFullPacket(pktHighBatt, victimSigner.publicKeyX509(), 90, false, now)
        engineA.ingestDirectFullPacket(pktLowBatt, victimSigner.publicKeyX509(), 12, false, now)
        engineA.ingestDirectFullPacket(pktTombstone, victimSigner.publicKeyX509(), 70, true, now)
        engineA.ingestDirectFullPacket(pktUpdateNew, victimSigner.publicKeyX509(), 5, false, now)

        val summaryB = engineB.buildSummaryVectorBytes()
        val transferBytes = engineA.buildTransferFrameBytes(engineB.localDeviceId, summaryB, 1_764_200_100L)
        val decoded = SyncCodec.decodeTransfer(transferBytes)
        assertEquals(4, decoded.records.size)
        // Order: 1) Tombstone, 2) New + Low battery (12%), 3) New + High battery (90%), 4) Update (seq 1)
        assertArrayEquals("1st must be tombstone", idTombstone, decoded.records[0].sourceMessageId())
        assertArrayEquals("2nd must be new low-battery", idLowBatt, decoded.records[1].sourceMessageId())
        assertArrayEquals("3rd must be new high-battery", idHighBatt, decoded.records[2].sourceMessageId())
        assertArrayEquals("4th must be update", idUpdate, decoded.records[3].sourceMessageId())
    }

    @Test
    fun syncEngine_ackedRecordNotSentAsPayload_onlySignedAckPropagated() {
        val engineA = SyncEngine(carrierASigner, serverSigner.publicKeyX509())
        val engineB = SyncEngine(carrierBSigner, serverSigner.publicKeyX509())
        val now = 1_764_200_000_000L

        val (msgId, pkt) = makeSignedFullPacket(50)
        engineA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 45, false, now)
        // engineB does NOT have pkt yet -> only the server ACK check prevents sending pkt as payload

        // Server signs ACK for msgId
        val ackTs = 1_764_200_200L
        val ackSig = serverSigner.sign(SyncCodec.ackSigningInput(msgId, ackTs))
        assertTrue(engineA.ingestServerAck(SignedServerAck(msgId, ackTs, ackSig)))
        assertEquals(1, engineA.ackCount())

        // Bad ACK sig must be rejected
        val badAckSig = ackSig.copyOf().apply { this[0] = (this[0].toInt() xor 0xFF).toByte() }
        assertFalse(engineB.ingestServerAck(SignedServerAck(msgId, ackTs, badAckSig)))

        val transfer = engineA.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), ackTs + 10)
        val decoded = SyncCodec.decodeTransfer(transfer)
        assertEquals("ACKed record must NOT be sent as payload", 0, decoded.records.size)
        assertEquals("Signed server ACK must be propagated", 1, decoded.serverAcks.size)

        val report = engineB.receiveTransferFrameBytes(
            transfer, now + 10_000,
            keyResolver(victimSigner),
            keyResolver(carrierASigner)
        )
        assertEquals(1, report.acceptedAcks)
        assertTrue(engineB.hasServerAck(msgId.toHex()))
    }

    @Test
    fun syncEngine_hopLimitEnforced_singleHopAndMultiHop_andLoopGuard() {
        // Multi-hop TTL=2: victim(0) -> A(ingest 0) -> B(hop 1) -> C(hop 2) -> stops!
        val cfg = SyncEngineConfig(multiHopEnabled = true, ttlHop = 2)
        val engineA = SyncEngine(carrierASigner, serverSigner.publicKeyX509(), config = cfg)
        val engineB = SyncEngine(carrierBSigner, serverSigner.publicKeyX509(), config = cfg)
        val engineC = SyncEngine(carrierCSigner, serverSigner.publicKeyX509(), config = cfg)
        val resolver = keyResolver(victimSigner, carrierASigner, carrierBSigner, carrierCSigner)
        val now = 1_764_200_000_000L

        val (_, pkt) = makeSignedFullPacket(60)
        engineA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), 35, false, now)

        // A -> B (hop=1)
        val tAB = engineA.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_100L)
        assertEquals(1, SyncCodec.decodeTransfer(tAB).records.single().hopCount)
        assertEquals(1, engineB.receiveTransferFrameBytes(tAB, now + 1000, resolver, resolver).acceptedRecords)

        // Loop guard: B must NOT send back to A
        val tBA = engineB.buildTransferFrameBytes(engineA.localDeviceId, engineA.buildSummaryVectorBytes(), 1_764_200_110L)
        assertEquals(0, SyncCodec.decodeTransfer(tBA).records.size)

        // B -> C (hop=2 == ttlHop)
        val tBC = engineB.buildTransferFrameBytes(engineC.localDeviceId, engineC.buildSummaryVectorBytes(), 1_764_200_120L)
        assertEquals(2, SyncCodec.decodeTransfer(tBC).records.single().hopCount)
        assertEquals(1, engineC.receiveTransferFrameBytes(tBC, now + 2000, resolver, resolver).acceptedRecords)

        // C has hop=2 == ttlHop -> must NOT forward further even to a fresh peer D
        val carrierDSigner = JvmEcdsaP256Signer()
        val engineD = SyncEngine(carrierDSigner, serverSigner.publicKeyX509(), config = cfg)
        val tCD = engineC.buildTransferFrameBytes(engineD.localDeviceId, engineD.buildSummaryVectorBytes(), 1_764_200_130L)
        assertEquals("TTL_HOP=2 reached, must stop forwarding", 0, SyncCodec.decodeTransfer(tCD).records.size)
    }

    @Test
    fun syncEngine_rejectsTamperedSourcePayload_badCarrierSig_andRespectsTransferBudget_andNoDoubleCount() {
        val budgetCfg = SyncEngineConfig(maxTransferBytes = 400) // fits 1 record (~230B), NOT 2 (~460B)
        val engineA = SyncEngine(carrierASigner, serverSigner.publicKeyX509(), config = budgetCfg)
        val engineB = SyncEngine(carrierBSigner, serverSigner.publicKeyX509(), config = budgetCfg)
        val resolver = keyResolver(victimSigner, carrierASigner, carrierBSigner)
        val now = 1_764_200_000_000L

        val (_, pkt1) = makeSignedFullPacket(70)
        val (_, pkt2) = makeSignedFullPacket(80)
        engineA.ingestDirectFullPacket(pkt1, victimSigner.publicKeyX509(), 20, false, now)
        engineA.ingestDirectFullPacket(pkt2, victimSigner.publicKeyX509(), 80, false, now)

        val transfer = engineA.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_100L)
        assertTrue("Transfer must stay within 400B budget", transfer.size <= 400)
        assertEquals("Only 1 record fits in 400B budget", 1, SyncCodec.decodeTransfer(transfer, maxTransferBytes = 400).records.size)

        // First receive accepts 1, replay of same transfer from same carrier does NOT double count
        val r1 = engineB.receiveTransferFrameBytes(transfer, now + 1000, resolver, resolver)
        assertEquals(1, r1.acceptedRecords)
        val r2 = engineB.receiveTransferFrameBytes(transfer, now + 2000, resolver, resolver)
        assertEquals(0, r2.acceptedRecords)
        assertEquals(1, r2.duplicateOrStaleRecords)
        assertEquals(1, engineB.findRecord(pkt1.copyOfRange(10, 26).toHex())!!.sightingCount)

        // Malicious carrier: tamper 1 byte of sourcePayload -> rejected
        val decoded = SyncCodec.decodeTransfer(transfer, maxTransferBytes = 400)
        val orig = decoded.records.single()
        val tamperedPayload = orig.sourcePayload.copyOf().apply { this[this.size - 1] = (this[this.size - 1].toInt() xor 0x01).toByte() }
        val tamperedFrame = SyncCodec.encodeTransfer(TransferFrame(true, listOf(orig.copy(sourcePayload = tamperedPayload)), emptyList()), 400)
        val badReport1 = engineB.receiveTransferFrameBytes(tamperedFrame, now + 3000, resolver, resolver)
        assertEquals(0, badReport1.acceptedRecords)
        assertEquals(1, badReport1.rejectedRecords)

        // Malicious carrier: bad carrier signature -> rejected
        val badCarrierSig = orig.carrierSig.copyOf().apply { this[0] = (this[0].toInt() xor 0xFF).toByte() }
        val badSigFrame = SyncCodec.encodeTransfer(TransferFrame(true, listOf(orig.copy(carrierSig = badCarrierSig)), emptyList()), 400)
        val badReport2 = engineB.receiveTransferFrameBytes(badSigFrame, now + 4000, resolver, resolver)
        assertEquals(0, badReport2.acceptedRecords)
        assertEquals(1, badReport2.rejectedRecords)
    }

    @Test
    fun syncEngine_summaryPaginationAndStoreEvictionCompatibility() {
        val smallStore = InMemoryMessageStore(MessageStoreConfig(maxRecords = 2))
        val engineA = SyncEngine(carrierASigner, serverSigner.publicKeyX509(), store = smallStore, config = SyncEngineConfig(maxSummaryBytes = 64))
        val now = 1_764_200_000_000L
        val (_, pkt1) = makeSignedFullPacket(91)
        val (_, pkt2) = makeSignedFullPacket(92)
        val (_, pkt3) = makeSignedFullPacket(93)
        engineA.ingestDirectFullPacket(pkt1, victimSigner.publicKeyX509(), 50, false, now)
        engineA.ingestDirectFullPacket(pkt2, victimSigner.publicKeyX509(), 50, true, now + 1000) // tombstone protected
        engineA.ingestDirectFullPacket(pkt3, victimSigner.publicKeyX509(), 50, false, now + 2000) // evicts pkt1, keeps tombstone pkt2
        assertEquals(2, engineA.recordCount())
        assertTrue(engineA.findRecord(pkt2.copyOfRange(10, 26).toHex()) != null)

        val p0 = SyncCodec.decodeSummary(engineA.buildSummaryVectorBytes(0), maxSummaryBytes = 64)
        assertEquals(0, p0.pageIndex)
        assertTrue(p0.entries.size <= 2)
    }

    @Test
    fun generateSyncGoldenVectorsJson() {
        val outFile = File("../../docs/golden/sync_vectors.json")
        outFile.parentFile?.mkdirs()

        val engineA = SyncEngine(carrierASigner, serverSigner.publicKeyX509())
        val engineB = SyncEngine(carrierBSigner, serverSigner.publicKeyX509())
        val now = 1_764_200_000_000L
        val (msgId1, pkt1) = makeSignedFullPacket(101, seq = 0, note = "SYNC_GOLDEN_1")
        val (msgId2, pkt2) = makeSignedFullPacket(102, seq = 1, note = "SYNC_GOLDEN_ACK")
        val (msgId3, pkt3) = makeSignedFullPacket(103, seq = 2, note = "SYNC_GOLDEN_TOMB")
        engineA.ingestDirectFullPacket(pkt1, victimSigner.publicKeyX509(), 28, false, now)
        engineA.ingestDirectFullPacket(pkt2, victimSigner.publicKeyX509(), 64, false, now)
        val ackTs = 1_764_200_500L
        val ackSig = serverSigner.sign(SyncCodec.ackSigningInput(msgId2, ackTs))
        engineA.ingestServerAck(SignedServerAck(msgId2, ackTs, ackSig))

        val emptySummary = engineB.buildSummaryVectorBytes(0)
        val summaryBytes = engineA.buildSummaryVectorBytes(0)
        val transferBytes = engineA.buildTransferFrameBytes(engineB.localDeviceId, emptySummary, 1_764_200_600L)

        val engineSingle = SyncEngine(carrierASigner, serverSigner.publicKeyX509(), config = SyncEngineConfig(multiHopEnabled = false))
        engineSingle.ingestDirectFullPacket(pkt1, victimSigner.publicKeyX509(), 15, false, now)
        val singleHopTransfer = engineSingle.buildTransferFrameBytes(engineB.localDeviceId, emptySummary, 1_764_200_610L)

        val engineTomb = SyncEngine(carrierASigner, serverSigner.publicKeyX509())
        engineTomb.ingestDirectFullPacket(pkt3, victimSigner.publicKeyX509(), null, true, now)
        val tombTransfer = engineTomb.buildTransferFrameBytes(engineB.localDeviceId, emptySummary, 1_764_200_620L)

        val vectors = ArrayList<String>()
        // 15 GEÇERLİ vektör (özet + aktarım, tek/çok atlama, tombstone, bilinmeyen pil, ACK, boş özet)
        vectors += "    {\"id\": \"SYNC_V01_SUMMARY_2E_1A\", \"kind\": \"summary\", \"valid\": true, \"hex\": \"${summaryBytes.toHex()}\", \"expected_entries\": 2, \"expected_acks\": 1}"
        vectors += "    {\"id\": \"SYNC_V02_SUMMARY_EMPTY\", \"kind\": \"summary\", \"valid\": true, \"hex\": \"${emptySummary.toHex()}\", \"expected_entries\": 0, \"expected_acks\": 0}"
        vectors += "    {\"id\": \"SYNC_V03_TRANSFER_1R_1A\", \"kind\": \"transfer\", \"valid\": true, \"hex\": \"${transferBytes.toHex()}\", \"expected_records\": 1, \"expected_acks\": 1, \"expected_record_msg_id\": \"${msgId1.toHex()}\", \"expected_ack_msg_id\": \"${msgId2.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_V04_TRANSFER_SINGLE_HOP\", \"kind\": \"transfer\", \"valid\": true, \"hex\": \"${singleHopTransfer.toHex()}\", \"expected_records\": 1, \"expected_acks\": 0}"
        vectors += "    {\"id\": \"SYNC_V05_TRANSFER_TOMBSTONE_NULL_BATT\", \"kind\": \"transfer\", \"valid\": true, \"hex\": \"${tombTransfer.toHex()}\", \"expected_records\": 1, \"expected_acks\": 0}"
        for (idx in 6..15) {
            val eng = SyncEngine(carrierASigner, serverSigner.publicKeyX509())
            val (_, pk) = makeSignedFullPacket(150 + idx, seq = idx % 5, note = "SYNC_V$idx")
            eng.ingestDirectFullPacket(pk, victimSigner.publicKeyX509(), (idx * 7) % 100, idx % 3 == 0, now)
            if (idx % 2 == 0) {
                val sum = eng.buildSummaryVectorBytes(0)
                vectors += "    {\"id\": \"SYNC_V${"%02d".format(idx)}_SUMMARY\", \"kind\": \"summary\", \"valid\": true, \"hex\": \"${sum.toHex()}\", \"expected_entries\": 1, \"expected_acks\": 0}"
            } else {
                val tr = eng.buildTransferFrameBytes(engineB.localDeviceId, emptySummary, 1_764_200_700L + idx)
                vectors += "    {\"id\": \"SYNC_V${"%02d".format(idx)}_TRANSFER\", \"kind\": \"transfer\", \"valid\": true, \"hex\": \"${tr.toHex()}\", \"expected_records\": 1, \"expected_acks\": 0}"
            }
        }

        // 15 GEÇERSİZ / SALDIRI vektörü
        val badTransferMagic = transferBytes.copyOf().apply { this[0] = 0x00 }
        val badTransferVer = transferBytes.copyOf().apply { this[2] = 0x02 }
        val badTransferType = transferBytes.copyOf().apply { this[3] = 0x09 }
        val badTransferFlags = transferBytes.copyOf().apply { this[4] = 0x40 }
        val badTransferTrailing = transferBytes + byteArrayOf(0xFF.toByte())
        val badTransferHopGtTtl = transferBytes.copyOf().apply { this[7] = 0x04 }
        val badTransferBatt150 = transferBytes.copyOf().apply { this[8] = 150.toByte() }
        val badTransferTomb2 = transferBytes.copyOf().apply { this[11] = 2.toByte() }
        val badTransferTrunc = transferBytes.copyOfRange(0, transferBytes.size - 10)
        val badTransferCarrierSig = transferBytes.copyOf().apply { this[transferBytes.size - 85] = (this[transferBytes.size - 85].toInt() xor 0xFF).toByte() }
        val badTransferAckSig = transferBytes.copyOf().apply { this[transferBytes.size - 1] = (this[transferBytes.size - 1].toInt() xor 0xFF).toByte() }
        val badSummaryMagic = summaryBytes.copyOf().apply { this[1] = 0x00 }
        val badSummaryReserved = summaryBytes.copyOf().apply { this[10 + 18] = 0x80.toByte() }
        val badSummaryTrailing = summaryBytes + byteArrayOf(0x01)
        val badSummaryOversized = summaryBytes

        vectors += "    {\"id\": \"SYNC_INV01_BAD_TRANSFER_MAGIC\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferMagic.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV02_BAD_TRANSFER_VERSION\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferVer.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV03_BAD_TRANSFER_TYPE\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferType.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV04_RESERVED_TRANSFER_FLAG\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferFlags.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV05_TRANSFER_TRAILING_BYTES\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferTrailing.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV06_HOP_EXCEEDS_TTL\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferHopGtTtl.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV07_BAD_BATTERY_150\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferBatt150.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV08_BAD_TOMBSTONE_2\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferTomb2.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV09_TRUNCATED_TRANSFER\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferTrunc.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV10_BAD_CARRIER_SIG\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferCarrierSig.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV11_BAD_SERVER_ACK_SIG\", \"kind\": \"transfer\", \"valid\": false, \"hex\": \"${badTransferAckSig.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV12_BAD_SUMMARY_MAGIC\", \"kind\": \"summary\", \"valid\": false, \"hex\": \"${badSummaryMagic.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV13_RESERVED_SUMMARY_FLAG\", \"kind\": \"summary\", \"valid\": false, \"hex\": \"${badSummaryReserved.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV14_SUMMARY_TRAILING_BYTE\", \"kind\": \"summary\", \"valid\": false, \"hex\": \"${badSummaryTrailing.toHex()}\"}"
        vectors += "    {\"id\": \"SYNC_INV15_OVERSIZED_SUMMARY\", \"kind\": \"summary\", \"valid\": false, \"max_bytes\": 20, \"hex\": \"${badSummaryOversized.toHex()}\"}"

        assertEquals(30, vectors.size)
        val json = buildString {
            appendLine("{")
            appendLine("  \"spec\": \"SYNC_V1\",")
            appendLine("  \"warning\": \"TEST_ONLY_FIXED_KEYS_NEVER_USE_IN_PROD\",")
            appendLine("  \"keys\": {")
            appendLine("    \"server_pub_x509_hex\": \"${serverSigner.publicKeyX509().toHex()}\",")
            appendLine("    \"carrier_a_pub_x509_hex\": \"${carrierASigner.publicKeyX509().toHex()}\",")
            appendLine("    \"carrier_a_device_id_hex\": \"${engineA.localDeviceId.toHex()}\",")
            appendLine("    \"victim_pub_x509_hex\": \"${victimSigner.publicKeyX509().toHex()}\"")
            appendLine("  },")
            appendLine("  \"vectors\": [")
            appendLine(vectors.joinToString(",\n"))
            appendLine("  ]")
            appendLine("}")
        }
        outFile.writeText(json, Charsets.UTF_8)
        assertTrue(outFile.exists() && outFile.length() > 500)
    }

    @Test
    fun syncCodecAndModels_allBoundaryAndMalformedFrameRejections() {
        val id16 = ByteArray(16) { 1 }
        val id8 = ByteArray(8) { 2 }
        val sig64 = ByteArray(64) { 3 }
        val (_, pkt) = makeSignedFullPacket(111)

        // SummaryEntry bounds + equals/hashCode
        val se1 = SummaryEntry(id16, 1, 0, true, false)
        val se2 = SummaryEntry(id16.copyOf(), 1, 0, true, false)
        assertEquals(se1, se2)
        assertEquals(se1.hashCode(), se2.hashCode())
        assertFalse(se1 == SummaryEntry(id16, 2, 0, true, false))
        assertFalse(se1 == SummaryEntry(id16, 1, 1, true, false))
        assertFalse(se1 == SummaryEntry(id16, 1, 0, false, false))
        assertFalse(se1 == SummaryEntry(id16, 1, 0, true, true))
        assertFalse(se1.equals("other"))
        assertThrows(SyncProtocolException::class.java) { SummaryEntry(ByteArray(15), 0, 0, false, false) }
        assertThrows(SyncProtocolException::class.java) { SummaryEntry(id16, -1, 0, false, false) }
        assertThrows(SyncProtocolException::class.java) { SummaryEntry(id16, 256, 0, false, false) }
        assertThrows(SyncProtocolException::class.java) { SummaryEntry(id16, 0, -1, false, false) }
        assertThrows(SyncProtocolException::class.java) { SummaryEntry(id16, 0, 256, false, false) }

        // SummaryVectorFrame bounds
        assertThrows(SyncProtocolException::class.java) { SummaryVectorFrame(0, 0, emptyList(), emptyList()) }
        assertThrows(SyncProtocolException::class.java) { SummaryVectorFrame(1, 1, emptyList(), emptyList()) }
        assertThrows(SyncProtocolException::class.java) { SummaryVectorFrame(-1, 1, emptyList(), emptyList()) }
        assertThrows(SyncProtocolException::class.java) { SummaryVectorFrame(0, 1, emptyList(), listOf(ByteArray(10))) }
        assertThrows(SyncProtocolException::class.java) { SummaryVectorFrame(0, 1, List(65) { se1 }, emptyList()) }
        assertThrows(SyncProtocolException::class.java) { SummaryVectorFrame(0, 1, emptyList(), List(65) { id16 }) }

        // SignedServerAck bounds + equals/hashCode
        val a1 = SignedServerAck(id16, 100L, sig64)
        val a2 = SignedServerAck(id16.copyOf(), 100L, sig64.copyOf())
        assertEquals(a1, a2)
        assertEquals(a1.hashCode(), a2.hashCode())
        assertFalse(a1 == SignedServerAck(id16, 101L, sig64))
        assertFalse(a1 == SignedServerAck(id16, 100L, ByteArray(64) { 4 }))
        assertFalse(a1.equals("x"))
        assertThrows(SyncProtocolException::class.java) { SignedServerAck(ByteArray(12), 100L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SignedServerAck(id16, -1L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SignedServerAck(id16, 100L, ByteArray(63)) }

        // SyncTransferRecord bounds + equals/hashCode
        val r1 = SyncTransferRecord(1, 50, 2, false, pkt, id8, 100L, sig64)
        val r2 = SyncTransferRecord(1, 50, 2, false, pkt.copyOf(), id8.copyOf(), 100L, sig64.copyOf())
        assertEquals(r1, r2)
        assertEquals(r1.hashCode(), r2.hashCode())
        assertEquals(83 + pkt.size, r1.encodedSize())
        assertFalse(r1 == r1.copy(hopCount = 2))
        assertFalse(r1 == r1.copy(batteryPercent = null))
        assertFalse(r1 == r1.copy(sightingCount = 3))
        assertFalse(r1 == r1.copy(isTombstone = true))
        assertFalse(r1 == r1.copy(carrierHopTimestampSec = 200L))
        assertFalse(r1 == r1.copy(carrierSig = ByteArray(64) { 9 }))
        assertFalse(r1.equals("x"))
        assertThrows(SyncProtocolException::class.java) { SyncTransferRecord(-1, 50, 1, false, pkt, id8, 1L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SyncTransferRecord(1, 101, 1, false, pkt, id8, 1L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SyncTransferRecord(1, 50, 0, false, pkt, id8, 1L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SyncTransferRecord(1, 50, 1, false, ByteArray(10), id8, 1L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SyncTransferRecord(1, 50, 1, false, pkt, ByteArray(4), 1L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SyncTransferRecord(1, 50, 1, false, pkt, id8, -1L, sig64) }
        assertThrows(SyncProtocolException::class.java) { SyncTransferRecord(1, 50, 1, false, pkt, id8, 1L, ByteArray(63)) }

        // TransferFrame & SyncEngineConfig bounds
        assertThrows(SyncProtocolException::class.java) { TransferFrame(true, List(17) { r1 }, emptyList()) }
        assertThrows(SyncProtocolException::class.java) { TransferFrame(true, emptyList(), List(17) { a1 }) }
        assertThrows(IllegalArgumentException::class.java) { SyncEngineConfig(ttlHop = 0) }
        assertThrows(IllegalArgumentException::class.java) { SyncEngineConfig(maxSummaryBytes = 10) }
        assertThrows(IllegalArgumentException::class.java) { SyncEngineConfig(maxTransferBytes = 100) }

        // SyncCodec signing input & encode/decode error paths
        assertThrows(SyncProtocolException::class.java) { SyncCodec.hopSigningInput(ByteArray(4), 1, id8, 1L) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.hopSigningInput(id16, 1, ByteArray(4), 1L) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.ackSigningInput(ByteArray(4), 1L) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.encodeSummary(SummaryVectorFrame(0, 1, listOf(se1), emptyList()), maxSummaryBytes = 20) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.encodeTransfer(TransferFrame(true, listOf(r1), emptyList()), maxTransferBytes = 50) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(ByteArray(3)) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(ByteArray(5000), maxTransferBytes = 4096) }

        // Wrong frame type, bad battery (150), bad tombstone (2), bad payloadLen (50), truncated record, truncated ack
        val goodSummary = SyncCodec.encodeSummary(SummaryVectorFrame(0, 1, listOf(se1), emptyList()))
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(goodSummary) }
        val goodTransfer = SyncCodec.encodeTransfer(TransferFrame(true, listOf(r1.copy(batteryPercent = null)), listOf(a1)))
        assertEquals(null, SyncCodec.decodeTransfer(goodTransfer).records.single().batteryPercent)
        val badBatt = goodTransfer.copyOf().apply { this[7 + 1] = 150.toByte() }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(badBatt) }
        val badTomb = goodTransfer.copyOf().apply { this[7 + 4] = 2.toByte() }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(badTomb) }
        val badPlen = goodTransfer.copyOf().apply { this[7 + 5] = 0; this[7 + 6] = 50 }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(badPlen) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(goodTransfer.copyOfRange(0, 10)) }
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(goodTransfer.copyOfRange(0, goodTransfer.size - 10)) }
    }

    @Test
    fun syncEngine_rejectsAllMaliciousCarrierAndUnknownKeyAndBadAckCases() {
        val engineA = SyncEngine(carrierASigner, serverSigner.publicKeyX509())
        val engineB = SyncEngine(carrierBSigner, serverSigner.publicKeyX509())
        val now = 1_764_200_000_000L
        val (msgId, pkt) = makeSignedFullPacket(120)
        engineA.ingestDirectFullPacket(pkt, victimSigner.publicKeyX509(), null, false, now)

        assertThrows(SyncProtocolException::class.java) {
            engineA.buildTransferFrameBytes(ByteArray(4), engineB.buildSummaryVectorBytes(), 1_764_200_100L)
        }

        val transfer = engineA.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_100L)
        val decoded = SyncCodec.decodeTransfer(transfer)
        val rec = decoded.records.single()

        // 1) Zero carrier sig
        val zeroSigFrame = SyncCodec.encodeTransfer(TransferFrame(true, listOf(rec.copy(carrierSig = ByteArray(64))), emptyList()))
        val repZero = engineB.receiveTransferFrameBytes(zeroSigFrame, now, keyResolver(victimSigner), keyResolver(carrierASigner))
        assertEquals(1, repZero.rejectedRecords)
        assertTrue(repZero.rejectionReasons.single().startsWith("ZERO_CARRIER_SIG"))

        // 2) Unknown carrier key
        val repNoCarrier = engineB.receiveTransferFrameBytes(transfer, now, keyResolver(victimSigner), { null })
        assertEquals(1, repNoCarrier.rejectedRecords)
        assertTrue(repNoCarrier.rejectionReasons.single().startsWith("UNKNOWN_CARRIER_KEY"))

        // 3) Unknown source key
        val repNoSource = engineB.receiveTransferFrameBytes(transfer, now, { null }, keyResolver(carrierASigner))
        assertEquals(1, repNoSource.rejectedRecords)
        assertTrue(repNoSource.rejectionReasons.single().startsWith("UNKNOWN_SOURCE_KEY"))

        // 4) Malformed source payload (valid carrier sig over corrupted version byte)
        val badVerPayload = pkt.copyOf().apply { this[0] = 0x7F }
        val carrierId = engineA.localDeviceId
        val validCarrierSig = carrierASigner.sign(SyncCodec.hopSigningInput(msgId, 1, carrierId, 1_764_200_100L))
        val malformedRec = rec.copy(sourcePayload = badVerPayload, carrierSig = validCarrierSig)
        val malformedFrame = SyncCodec.encodeTransfer(TransferFrame(true, listOf(malformedRec), emptyList()))
        val repMalformed = engineB.receiveTransferFrameBytes(malformedFrame, now, keyResolver(victimSigner), keyResolver(carrierASigner))
        assertEquals(1, repMalformed.rejectedRecords)
        assertTrue(repMalformed.rejectionReasons.single().startsWith("MALFORMED_SOURCE_PACKET"))

        // 5) Bad server ACK inside transfer frame
        val badAck = SignedServerAck(msgId, 1_764_200_200L, ByteArray(64) { 7 })
        val badAckFrame = SyncCodec.encodeTransfer(TransferFrame(true, emptyList(), listOf(badAck)))
        val repBadAck = engineB.receiveTransferFrameBytes(badAckFrame, now, keyResolver(victimSigner), keyResolver(carrierASigner))
        assertEquals(1, repBadAck.rejectedAcks)
        assertTrue(repBadAck.rejectionReasons.single().startsWith("BAD_SERVER_ACK_SIG"))

        // 6) Additional equals/hashCode & store-full & single-hop & stale-seq branches for >=85% branch coverage
        val otherId16 = ByteArray(16) { 9 }
        assertFalse(SummaryEntry(ByteArray(16) { 1 }, 0, 0, false, false) == SummaryEntry(otherId16, 0, 0, false, false))
        assertFalse(SignedServerAck(ByteArray(16) { 1 }, 1L, ByteArray(64)) == SignedServerAck(otherId16, 1L, ByteArray(64)))
        val (_, pkt2) = makeSignedFullPacket(121)
        assertFalse(rec == rec.copy(sourcePayload = pkt2))
        assertFalse(rec == rec.copy(carrierDeviceId = ByteArray(8) { 9 }))
        val singleHopCfg = SyncEngineConfig(multiHopEnabled = false, ttlHop = 3)
        assertEquals(1, singleHopCfg.effectiveMaxHop())
        val tinyStore = InMemoryMessageStore(MessageStoreConfig(maxRecords = 1))
        val engineTiny = SyncEngine(carrierCSigner, serverSigner.publicKeyX509(), store = tinyStore)
        engineTiny.ingestDirectFullPacket(pkt2, victimSigner.publicKeyX509(), 50, true, now + 5000) // tombstone fills 1-slot store
        val repFull = engineTiny.receiveTransferFrameBytes(transfer, now + 6000, keyResolver(victimSigner), keyResolver(carrierASigner))
        assertEquals(1, repFull.rejectedRecords)
        assertTrue(repFull.rejectionReasons.single().startsWith("STORE_FULL_REJECTED"))

        // 7) Pagination page 1, peer-already-has-ack, loop-guard to sourceDeviceId, stale-seq from other carrier, header count limits
        val enginePage = SyncEngine(carrierASigner, serverSigner.publicKeyX509(), config = SyncEngineConfig(maxSummaryBytes = 64, maxTransferRecords = 1, maxTransferAcks = 1))
        val (mA, pA) = makeSignedFullPacket(130, seq = 1)
        val (mB, pB) = makeSignedFullPacket(131, seq = 1)
        val (mC, pC) = makeSignedFullPacket(132, seq = 1)
        enginePage.ingestDirectFullPacket(pA, victimSigner.publicKeyX509(), 30, false, now)
        enginePage.ingestDirectFullPacket(pA, victimSigner.publicKeyX509(), 30, false, now + 100) // duplicate ingest
        enginePage.ingestDirectFullPacket(pB, victimSigner.publicKeyX509(), 30, false, now + 200)
        enginePage.ingestDirectFullPacket(pC, victimSigner.publicKeyX509(), 30, false, now + 300)
        val p1 = SyncCodec.decodeSummary(enginePage.buildSummaryVectorBytes(1), maxSummaryBytes = 64)
        assertEquals(1, p1.pageIndex)
        assertEquals(0, p1.ackedMessageIds.size)
        // Loop guard: do not send back to source device
        val toSource = enginePage.buildTransferFrameBytes(DeviceIdDeriver.derive(victimSigner.publicKeyX509()), engineB.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(0, SyncCodec.decodeTransfer(toSource).records.size)
        // maxTransferRecords=1 cap
        val capped = enginePage.buildTransferFrameBytes(engineB.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_200L)
        assertEquals(1, SyncCodec.decodeTransfer(capped).records.size)
        // Stale seq from another carrier -> IGNORED_STALE_OR_DUPLICATE
        val (_, pAOld) = makeSignedFullPacket(130, seq = 0)
        val engC = SyncEngine(carrierCSigner, serverSigner.publicKeyX509())
        engC.ingestDirectFullPacket(pAOld, victimSigner.publicKeyX509(), 30, false, now)
        val staleFrame = engC.buildTransferFrameBytes(enginePage.localDeviceId, engineB.buildSummaryVectorBytes(), 1_764_200_300L)
        val repStale = enginePage.receiveTransferFrameBytes(staleFrame, now + 10_000, keyResolver(victimSigner), keyResolver(carrierCSigner))
        assertEquals(1, repStale.duplicateOrStaleRecords)
        // Header count limits
        val badSumEntryCnt = byteArrayOf(0x43, 0x42, 0x01, 0x01, 0, 0, 0, 1, 65, 0)
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(badSumEntryCnt) }
        val badSumAckCnt = byteArrayOf(0x43, 0x42, 0x01, 0x01, 0, 0, 0, 1, 0, 65)
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeSummary(badSumAckCnt) }
        val badTrRecCnt = byteArrayOf(0x43, 0x42, 0x01, 0x02, 0x01, 17, 0)
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(badTrRecCnt) }
        val badTrAckCnt = byteArrayOf(0x43, 0x42, 0x01, 0x02, 0x01, 0, 17)
        assertThrows(SyncProtocolException::class.java) { SyncCodec.decodeTransfer(badTrAckCnt) }
    }
}
