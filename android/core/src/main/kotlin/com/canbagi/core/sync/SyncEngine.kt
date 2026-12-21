package com.canbagi.core.sync

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.UpsertResult
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.JvmEcdsaP256Verifier
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.PacketVerifier
import com.canbagi.protocol.ProtocolConstants
import com.canbagi.protocol.SeqWrapHelper
import java.security.MessageDigest

data class SyncEngineConfig(
    val multiHopEnabled: Boolean = true,
    val ttlHop: Int = SyncConstants.DEFAULT_TTL_HOP,
    val maxSummaryBytes: Int = SyncConstants.DEFAULT_MAX_SUMMARY_BYTES,
    val maxTransferBytes: Int = SyncConstants.DEFAULT_MAX_TRANSFER_BYTES,
    val maxTransferRecords: Int = SyncConstants.MAX_TRANSFER_RECORDS,
    val maxTransferAcks: Int = SyncConstants.MAX_TRANSFER_ACKS
) {
    init {
        require(ttlHop in 1..15) { "ttlHop 1..15 olmalidir" }
        require(maxSummaryBytes in 64..SyncConstants.HARD_MAX_SUMMARY_BYTES) { "maxSummaryBytes aralik disi" }
        require(maxTransferBytes >= 256) { "maxTransferBytes en az 256 B olmalidir" }
    }

    fun effectiveMaxHop(): Int = if (multiHopEnabled) ttlHop else 1
}

data class SyncReceiveReport(
    val acceptedRecords: Int,
    val rejectedRecords: Int,
    val duplicateOrStaleRecords: Int,
    val acceptedAcks: Int,
    val rejectedAcks: Int,
    val rejectionReasons: List<String>
)

internal data class SyncRecordMeta(
    val messageId: ByteArray,
    val sourceDeviceId: ByteArray,
    val lastCarrierDeviceId: ByteArray,
    val hopCount: Int,
    val seenCarriers: MutableSet<String> = LinkedHashSet()
)

/**
 * Faz 5 B1.1 — Saf Kotlin Store-and-Forward Senkronizasyon Motoru (`:core`).
 *
 * - Kaynak FullPacket v1.1 imzasina ASLA dokunmaz.
 * - Tasiyici kendi hop/sighting ustverisini kaynak imzasinin disinda imzalar.
 * - Sunucu ACK'li kayitlari artik yuk olarak gondermez; yalnizca 84 B imzali ACK yayar.
 * - Oncelik sirasi: Tombstone > Yeni ID > Guncelleme > Dusuk pil > En az gozlem > messageId.
 * - MessageStore ile uyumlu saklama/cikarma politikasi.
 */
class SyncEngine(
    private val localSigner: PacketSigner,
    @Volatile private var serverPublicKeyX509: ByteArray,
    private val store: MessageStore = InMemoryMessageStore(),
    private val config: SyncEngineConfig = SyncEngineConfig(),
    private val verifier: PacketVerifier = JvmEcdsaP256Verifier,
    private val canForwardMultiHop: () -> Boolean = { true },
    private val seenTtlMs: Long = 72L * 3_600_000L,
    private val onHopForward: (msgIdHex: String, hop: Int, peerHex: String) -> Unit = { _, _, _ -> },
    private val onHopDrop: (msgIdHex: String, hop: Int, peerHex: String, reason: String) -> Unit = { _, _, _, _ -> }
) {
    val localDeviceId: ByteArray = DeviceIdDeriver.derive(localSigner.publicKeyX509())
    private val localDeviceIdHex: String = localDeviceId.toHex()

    private val recordMeta = LinkedHashMap<String, SyncRecordMeta>()
    private val verifiedServerAcks = LinkedHashMap<String, SignedServerAck>()
    private val seenMsgSeqAtMs = HashMap<String, Long>()

    fun isMultiHopEnabled(): Boolean = config.multiHopEnabled

    private fun peerShortHex(peerDeviceId: ByteArray?): String =
        peerDeviceId?.toHex()?.take(4) ?: "0000"

    private fun pruneExpiredSeen(nowMs: Long) {
        if (seenTtlMs <= 0L) return
        val it = seenMsgSeqAtMs.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (nowMs - e.value > seenTtlMs) {
                it.remove()
            }
        }
    }

    private fun isRecordFresher(candidate: StoredMessageRecord, incumbent: StoredMessageRecord): Boolean {
        if (candidate.isTombstone != incumbent.isTombstone) {
            return candidate.isTombstone
        }
        val cmp = SeqWrapHelper.compareFreshness(
            currentSeq = incumbent.seq,
            currentAgeMinutes = incumbent.ageMinutes,
            candidateSeq = candidate.seq,
            candidateAgeMinutes = candidate.ageMinutes
        )
        if (cmp != 0) return cmp > 0
        val candIsMsg = !candidate.key.startsWith("self:")
        val incIsMsg = !incumbent.key.startsWith("self:")
        if (candIsMsg != incIsMsg) return candIsMsg
        return candidate.lastUpdatedMs > incumbent.lastUpdatedMs
    }

    private fun freshestRecordsByMessageId(): List<StoredMessageRecord> {
        val bestByMsgId = LinkedHashMap<String, StoredMessageRecord>()
        for (rec in store.allRecords()) {
            val hex = rec.messageIdHex?.takeIf { it.isNotBlank() }?.lowercase() ?: continue
            val existing = bestByMsgId[hex]
            if (existing == null || isRecordFresher(rec, existing)) {
                bestByMsgId[hex] = rec
            }
        }
        return bestByMsgId.values.toList()
    }

    /**
     * Yerel cihazin kendi urettigi ve store'da `self:<msgId>:<seq>` olarak sakladigi
     * FullPacket / tombstone kaydinin SyncEngine ustverisini canli gunceller (`msg:` anahtari yazmaz).
     */
    fun registerLocalEmissionMeta(
        sourcePayload: ByteArray,
        isTombstone: Boolean,
        nowMs: Long
    ) {
        val decoded = runCatching { FullPacketCodec.decode(sourcePayload) }.getOrNull() ?: return
        val msgIdHex = decoded.messageId.toHex()
        recordMeta[msgIdHex] = SyncRecordMeta(
            messageId = decoded.messageId.copyOf(),
            sourceDeviceId = decoded.deviceId.copyOf(),
            lastCarrierDeviceId = localDeviceId.copyOf(),
            hopCount = 0,
            seenCarriers = linkedSetOf(localDeviceIdHex)
        )
        seenMsgSeqAtMs["$msgIdHex:${decoded.seq}:$isTombstone"] = nowMs
    }

    /**
     * Süreç yeniden başladığında kalıcı MessageStore içindeki msg: kayıtlarının
     * hop ve sourceDeviceId üstverisini geri yükler.
     */
    fun rehydrateFromStore() {
        for (rec in freshestRecordsByMessageId()) {
            val hex = rec.messageIdHex?.lowercase() ?: continue
            seenMsgSeqAtMs["$hex:${rec.seq}:${rec.isTombstone}"] = rec.lastUpdatedMs
            if (recordMeta.containsKey(hex)) continue
            val decoded = runCatching { FullPacketCodec.decode(rec.payloadBytes) }.getOrNull() ?: continue
            val seen = LinkedHashSet<String>()
            if (rec.hopCount == 0) {
                seen += localDeviceIdHex
            } else if (!rec.carrierIdHash.isNullOrBlank()) {
                seen += rec.carrierIdHash.lowercase()
            }
            recordMeta[hex] = SyncRecordMeta(
                messageId = decoded.messageId.copyOf(),
                sourceDeviceId = decoded.deviceId.copyOf(),
                lastCarrierDeviceId = localDeviceId.copyOf(),
                hopCount = rec.hopCount.coerceAtLeast(0),
                seenCarriers = seen
            )
        }
    }

    fun recordCount(): Int = store.count()
    fun ackCount(): Int = verifiedServerAcks.size
    fun hasServerAck(messageIdHex: String): Boolean = verifiedServerAcks.containsKey(messageIdHex.lowercase())
    fun findRecord(messageIdHex: String): StoredMessageRecord? =
        store.findByKey(InMemoryMessageStore.keyForMessageId(messageIdHex))

    fun relayableRecordCount(): Int {
        val maxHop = config.effectiveMaxHop()
        val multiHopAllowed = config.multiHopEnabled && canForwardMultiHop()
        return freshestRecordsByMessageId().count { rec ->
            val hex = rec.messageIdHex?.lowercase() ?: return@count false
            val meta = recordMeta[hex] ?: return@count false
            if (rec.uploadedToServer || verifiedServerAcks.containsKey(hex)) return@count false
            if (meta.hopCount == 0) {
                meta.hopCount < maxHop
            } else {
                multiHopAllowed && meta.hopCount < maxHop
            }
        }
    }

    fun exportServerAcks(): List<SignedServerAck> =
        verifiedServerAcks.values.sortedBy { it.messageIdHex() }

    fun ingestDirectFullPacketUnverified(
        sourcePayload: ByteArray,
        batteryPercent: Int?,
        isTombstone: Boolean,
        nowMs: Long,
        trustLevel: TrustLevel = TrustLevel.LOW_UNREGISTERED
    ): UpsertResult {
        val decoded = FullPacketCodec.decode(sourcePayload)
        val msgIdHex = decoded.messageId.toHex()
        val key = InMemoryMessageStore.keyForMessageId(msgIdHex)
        val stored = StoredMessageRecord(
            key = key,
            messageIdHex = msgIdHex,
            kisaIdHex = decoded.kisaId.toHex(),
            seq = decoded.seq,
            ageMinutes = decoded.ageMinutes,
            batteryPercent = batteryPercent,
            payloadBytes = sourcePayload.copyOf(),
            trustLevel = trustLevel,
            isTombstone = isTombstone,
            firstSeenMs = nowMs,
            lastUpdatedMs = nowMs,
            sightingCount = 1,
            uploadedToServer = verifiedServerAcks.containsKey(msgIdHex),
            hopCount = 0
        )
        val result = store.upsert(stored, nowMs)
        if (result == UpsertResult.INSERTED || result == UpsertResult.UPDATED_NEWER_SEQ || !recordMeta.containsKey(msgIdHex)) {
            recordMeta[msgIdHex] = SyncRecordMeta(
                messageId = decoded.messageId.copyOf(),
                sourceDeviceId = decoded.deviceId.copyOf(),
                lastCarrierDeviceId = localDeviceId.copyOf(),
                hopCount = 0,
                seenCarriers = linkedSetOf(localDeviceIdHex)
            )
            seenMsgSeqAtMs["$msgIdHex:${decoded.seq}:$isTombstone"] = nowMs
        }
        return result
    }

    /**
     * Yerel cihazda olusturulan veya dogrudan afetzededen (hop=0) alinan gecerli tam paketi depolar.
     */
    fun ingestDirectFullPacket(
        sourcePayload: ByteArray,
        sourcePublicKeyX509: ByteArray,
        batteryPercent: Int?,
        isTombstone: Boolean,
        nowMs: Long,
        trustLevel: TrustLevel = TrustLevel.HIGH_REGISTERED
    ): UpsertResult {
        val decoded = FullPacketCodec.decode(
            bytes = sourcePayload,
            publicKeyX509 = sourcePublicKeyX509,
            verifier = verifier
        )
        val msgIdHex = decoded.messageId.toHex()
        val key = InMemoryMessageStore.keyForMessageId(msgIdHex)
        val stored = StoredMessageRecord(
            key = key,
            messageIdHex = msgIdHex,
            kisaIdHex = decoded.kisaId.toHex(),
            seq = decoded.seq,
            ageMinutes = decoded.ageMinutes,
            batteryPercent = batteryPercent,
            payloadBytes = sourcePayload.copyOf(),
            trustLevel = trustLevel,
            isTombstone = isTombstone,
            firstSeenMs = nowMs,
            lastUpdatedMs = nowMs,
            sightingCount = 1,
            uploadedToServer = verifiedServerAcks.containsKey(msgIdHex)
        )
        val result = store.upsert(stored, nowMs)
        if (result == UpsertResult.INSERTED || result == UpsertResult.UPDATED_NEWER_SEQ || !recordMeta.containsKey(msgIdHex)) {
            recordMeta[msgIdHex] = SyncRecordMeta(
                messageId = decoded.messageId.copyOf(),
                sourceDeviceId = decoded.deviceId.copyOf(),
                lastCarrierDeviceId = localDeviceId.copyOf(),
                hopCount = 0,
                seenCarriers = linkedSetOf(localDeviceIdHex)
            )
            seenMsgSeqAtMs["$msgIdHex:${decoded.seq}:$isTombstone"] = nowMs
        }
        return result
    }

    /**
     * Imzali sunucu ACK'sini dogrular ve kaydeder; ilgili kaydi yuklendi olarak isaretler.
     */
    fun updateServerPublicKey(x509Bytes: ByteArray) {
        serverPublicKeyX509 = x509Bytes.copyOf()
    }

    fun ingestServerAck(ack: SignedServerAck): Boolean {
        val pubKey = serverPublicKeyX509
        if (pubKey.isEmpty()) return false
        val signingInput = SyncCodec.ackSigningInput(ack.messageId, ack.ackedAtEpochSec)
        if (!verifier.verify(signingInput, ack.serverSig, pubKey)) {
            return false
        }
        val hex = ack.messageIdHex()
        verifiedServerAcks[hex] = ack
        store.markUploaded(InMemoryMessageStore.keyForMessageId(hex))
        return true
    }

    /**
     * Sayfalanmis ozet vektoru uretir (`maxSummaryBytes` siniri icinde).
     */
    fun buildSummaryVectorBytes(pageIndex: Int = 0): ByteArray {
        val allEntries = freshestRecordsByMessageId()
            .mapNotNull { rec ->
                val hex = rec.messageIdHex?.lowercase() ?: return@mapNotNull null
                val meta = recordMeta[hex] ?: return@mapNotNull null
                SummaryEntry(
                    messageId = meta.messageId,
                    seq = rec.seq,
                    hopCount = meta.hopCount,
                    isTombstone = rec.isTombstone,
                    hasServerAck = rec.uploadedToServer || verifiedServerAcks.containsKey(hex)
                )
            }
            .sortedBy { it.messageIdHex() }

        val allAckIds = verifiedServerAcks.values
            .sortedBy { it.messageIdHex() }
            .map { it.messageId }

        val maxEntriesPerPage = minOf(
            SyncConstants.MAX_SUMMARY_ENTRIES,
            maxOf(1, (config.maxSummaryBytes - SyncConstants.SUMMARY_HEADER_BYTES) / SyncConstants.SUMMARY_ENTRY_BYTES)
        )
        val totalPages = maxOf(1, (allEntries.size + maxEntriesPerPage - 1) / maxEntriesPerPage)
        val safePage = pageIndex.coerceIn(0, totalPages - 1)
        val start = safePage * maxEntriesPerPage
        val pageEntries = if (start < allEntries.size) {
            allEntries.subList(start, minOf(allEntries.size, start + maxEntriesPerPage))
        } else {
            emptyList()
        }

        val usedBytes = SyncConstants.SUMMARY_HEADER_BYTES + pageEntries.size * SyncConstants.SUMMARY_ENTRY_BYTES
        val remainingForAcks = ((config.maxSummaryBytes - usedBytes) / ProtocolConstants.MESSAGE_ID_BYTES)
            .coerceIn(0, SyncConstants.MAX_SUMMARY_ACKS)
        val pageAcks = if (safePage == 0) allAckIds.take(remainingForAcks) else emptyList()

        return SyncCodec.encodeSummary(
            SummaryVectorFrame(safePage, totalPages, pageEntries, pageAcks),
            maxSummaryBytes = config.maxSummaryBytes
        )
    }

    /**
     * Es cihazin ozet vektorune gore oncelikli aktarim cercevesi olusturur.
     */
    fun buildTransferFrameBytes(
        peerDeviceId: ByteArray,
        peerSummaryBytes: ByteArray,
        nowEpochSec: Long
    ): ByteArray {
        if (peerDeviceId.size != ProtocolConstants.DEVICE_ID_BYTES) {
            throw SyncProtocolException("peerDeviceId 8 bayt olmalidir")
        }
        val peerSummary = SyncCodec.decodeSummary(peerSummaryBytes, maxSummaryBytes = config.maxSummaryBytes)
        val peerEntryMap = peerSummary.entries.associateBy { it.messageIdHex() }
        val peerAckSet = peerSummary.ackedMessageIds.map { it.toHex() }.toMutableSet()
        peerSummary.entries.filter { it.hasServerAck }.forEach { peerAckSet += it.messageIdHex() }

        val maxHop = config.effectiveMaxHop()
        val peerHex = peerDeviceId.toHex()
        val peerShort = peerShortHex(peerDeviceId)
        val multiHopAllowedNow = config.multiHopEnabled && canForwardMultiHop()

        // 1) Es cihazda olmayan imzali sunucu ACK'lari once sec (kucuk 84 B, yuk tasimayi keser)
        val selectedAcks = ArrayList<SignedServerAck>()
        var currentBytes = SyncConstants.TRANSFER_HEADER_BYTES
        for (ack in verifiedServerAcks.values.sortedBy { it.messageIdHex() }) {
            if (selectedAcks.size >= config.maxTransferAcks) break
            if (peerAckSet.contains(ack.messageIdHex())) continue
            if (currentBytes + SyncConstants.SERVER_ACK_BYTES > config.maxTransferBytes) break
            selectedAcks += ack
            currentBytes += SyncConstants.SERVER_ACK_BYTES
        }

        // 2) Aktarilabilir aday kayitlari filtrele ve onceliklendir
        data class Candidate(
            val record: StoredMessageRecord,
            val meta: SyncRecordMeta,
            val isNewToPeer: Boolean
        )

        val candidates = freshestRecordsByMessageId().mapNotNull { rec ->
            val hex = rec.messageIdHex?.lowercase() ?: return@mapNotNull null
            val meta = recordMeta[hex] ?: return@mapNotNull null
            // Sunucu ACK'li kayit artik yuk olarak gonderilmez
            if (rec.uploadedToServer || verifiedServerAcks.containsKey(hex) || peerAckSet.contains(hex)) {
                return@mapNotNull null
            }
            // Pil kapisi: sarjda degil ve <=%20'de hop>1 aktarim kapali
            if (meta.hopCount >= 1 && config.multiHopEnabled && !multiHopAllowedNow) {
                onHopDrop(hex.take(6), meta.hopCount + 1, peerShort, "pil")
                return@mapNotNull null
            }
            // Atlama siniri kontrolu (yeni hop = meta.hopCount + 1 <= maxHop)
            if (meta.hopCount >= maxHop) {
                if (config.multiHopEnabled) {
                    onHopDrop(hex.take(6), meta.hopCount + 1, peerShort, "ttl")
                }
                return@mapNotNull null
            }
            // Dongu korumasi: kaynaga veya son tasiyiciya geri gonderme
            if (MessageDigest.isEqual(meta.sourceDeviceId, peerDeviceId) ||
                MessageDigest.isEqual(meta.lastCarrierDeviceId, peerDeviceId) ||
                meta.seenCarriers.contains(peerHex)
            ) {
                if (config.multiHopEnabled) {
                    onHopDrop(hex.take(6), meta.hopCount + 1, peerShort, "loop")
                }
                return@mapNotNull null
            }
            val peerEntry = peerEntryMap[hex]
            val isNewToPeer = peerEntry == null
            if (peerEntry != null) {
                val peerNeedsUpdate = (rec.isTombstone && !peerEntry.isTombstone) ||
                    SeqWrapHelper.compareFreshness(peerEntry.seq, 0, rec.seq, 0) > 0
                if (!peerNeedsUpdate) return@mapNotNull null
            }
            Candidate(rec, meta, isNewToPeer)
        }.sortedWith(
            compareByDescending<Candidate> { it.record.isTombstone }
                .thenByDescending { it.isNewToPeer }
                .thenBy { it.record.batteryPercent ?: 101 }
                .thenBy { it.record.sightingCount }
                .thenBy { it.record.messageIdHex }
        )

        val selectedRecords = ArrayList<SyncTransferRecord>()
        for (cand in candidates) {
            if (selectedRecords.size >= config.maxTransferRecords) break
            val nextHop = cand.meta.hopCount + 1
            val encodedSize = SyncConstants.RECORD_FIXED_OVERHEAD_BYTES + cand.record.payloadBytes.size
            if (currentBytes + encodedSize > config.maxTransferBytes) continue
            val hopInput = SyncCodec.hopSigningInput(
                messageId = cand.meta.messageId,
                hopCount = nextHop,
                carrierDeviceId = localDeviceId,
                carrierHopTimestampSec = nowEpochSec
            )
            val carrierSig = localSigner.sign(hopInput)
            selectedRecords += SyncTransferRecord(
                hopCount = nextHop,
                batteryPercent = cand.record.batteryPercent,
                sightingCount = cand.record.sightingCount.coerceIn(1, 0xFFFF),
                isTombstone = cand.record.isTombstone,
                sourcePayload = cand.record.payloadBytes.copyOf(),
                carrierDeviceId = localDeviceId.copyOf(),
                carrierHopTimestampSec = nowEpochSec,
                carrierSig = carrierSig
            )
            onHopForward(
                (cand.record.messageIdHex ?: cand.meta.messageId.toHex()).take(6),
                nextHop,
                peerShort
            )
            currentBytes += encodedSize
        }

        return SyncCodec.encodeTransfer(
            TransferFrame(
                multiHopEnabled = config.multiHopEnabled,
                records = selectedRecords,
                serverAcks = selectedAcks
            ),
            maxTransferBytes = config.maxTransferBytes
        )
    }

    /**
     * Gelen aktarim cercevesini dogrular, kotu niyetli tasiyici / bozuk imza / hop asimini reddeder,
     * gecerli ACK ve kayitlari depolar.
     */
    fun receiveTransferFrameBytes(
        frameBytes: ByteArray,
        nowMs: Long,
        resolveSourcePublicKey: (deviceIdHex: String) -> ByteArray?,
        resolveCarrierPublicKey: (carrierDeviceIdHex: String) -> ByteArray?,
        allowUnverifiedSource: Boolean = false
    ): SyncReceiveReport {
        val frame = SyncCodec.decodeTransfer(
            bytes = frameBytes,
            maxTransferBytes = config.maxTransferBytes,
            maxHopAllowed = config.effectiveMaxHop()
        )
        var acceptedAcks = 0
        var rejectedAcks = 0
        var acceptedRecords = 0
        var rejectedRecords = 0
        var duplicateOrStale = 0
        val reasons = ArrayList<String>()

        for (ack in frame.serverAcks) {
            if (ingestServerAck(ack)) {
                acceptedAcks++
            } else {
                rejectedAcks++
                reasons += "BAD_SERVER_ACK_SIG:${ack.messageIdHex()}"
            }
        }

        pruneExpiredSeen(nowMs)
        val maxHop = config.effectiveMaxHop()
        for (rec in frame.records) {
            val msgId = rec.sourceMessageId()
            val msgHex = msgId.toHex()
            val msgShort = msgHex.take(6)
            val carrierHex = rec.carrierDeviceId.toHex()
            val carrierShort = carrierHex.take(4)

            if (rec.hopCount > maxHop) {
                onHopDrop(msgShort, rec.hopCount, carrierShort, "ttl")
                rejectedRecords++
                reasons += "HOP_EXCEEDED:$msgHex"
                continue
            }
            if (rec.carrierSig.all { it == 0.toByte() }) {
                rejectedRecords++
                reasons += "ZERO_CARRIER_SIG:$msgHex"
                continue
            }
            val carrierPub = resolveCarrierPublicKey(carrierHex)
            if (carrierPub != null) {
                if (!DeviceIdDeriver.matches(carrierPub, rec.carrierDeviceId)) {
                    rejectedRecords++
                    reasons += "UNKNOWN_CARRIER_KEY:$carrierHex"
                    continue
                }
                val hopInput = SyncCodec.hopSigningInput(
                    messageId = msgId,
                    hopCount = rec.hopCount,
                    carrierDeviceId = rec.carrierDeviceId,
                    carrierHopTimestampSec = rec.carrierHopTimestampSec
                )
                if (!verifier.verify(hopInput, rec.carrierSig, carrierPub)) {
                    rejectedRecords++
                    reasons += "BAD_CARRIER_SIG:$msgHex"
                    continue
                }
            } else if (!allowUnverifiedSource) {
                rejectedRecords++
                reasons += "UNKNOWN_CARRIER_KEY:$carrierHex"
                continue
            }

            // Kaynak FullPacket v1.1 imzasini dogrula (tasiyici kaynak yukunu degistiremez)
            val preDecoded = try {
                FullPacketCodec.decode(rec.sourcePayload)
            } catch (_: Exception) {
                rejectedRecords++
                reasons += "MALFORMED_SOURCE_PACKET:$msgHex"
                continue
            }
            val sourceDevHex = preDecoded.deviceId.toHex()
            val sourcePub = resolveSourcePublicKey(sourceDevHex)
            val verifiedSource = if (sourcePub != null) {
                try {
                    FullPacketCodec.decode(
                        bytes = rec.sourcePayload,
                        publicKeyX509 = sourcePub,
                        verifier = verifier
                    )
                } catch (_: Exception) {
                    rejectedRecords++
                    reasons += "BAD_SOURCE_SIG:$msgHex"
                    continue
                }
            } else if (allowUnverifiedSource) {
                preDecoded
            } else {
                rejectedRecords++
                reasons += "UNKNOWN_SOURCE_KEY:$sourceDevHex"
                continue
            }

            // Kendi urettigi paketi geri alma / dongu onleme
            if (MessageDigest.isEqual(preDecoded.deviceId, localDeviceId)) {
                onHopDrop(msgShort, rec.hopCount, carrierShort, "loop")
                duplicateOrStale++
                continue
            }

            // Ayni (messageId, seq, isTombstone) goruldu kumesi + en kisa hop koruma
            val seenKey = "$msgHex:${verifiedSource.seq}:${rec.isTombstone}"
            val seenTs = seenMsgSeqAtMs[seenKey]
            val isSeenFresh = seenTs != null && (seenTtlMs <= 0L || (nowMs - seenTs) <= seenTtlMs)
            val existingMeta = recordMeta[msgHex]
            val existingStored = store.findByKey(InMemoryMessageStore.keyForMessageId(msgHex))
            if (existingMeta != null && existingStored != null &&
                existingStored.seq == verifiedSource.seq &&
                existingStored.isTombstone == rec.isTombstone &&
                (existingMeta.seenCarriers.contains(carrierHex) || isSeenFresh)
            ) {
                existingMeta.seenCarriers.add(carrierHex)
                if (rec.hopCount < existingMeta.hopCount) {
                    recordMeta[msgHex] = existingMeta.copy(
                        hopCount = rec.hopCount,
                        lastCarrierDeviceId = rec.carrierDeviceId.copyOf()
                    )
                }
                val reason = if (existingMeta.hopCount == 0) "loop" else "dup"
                onHopDrop(msgShort, rec.hopCount, carrierShort, reason)
                duplicateOrStale++
                continue
            }

            val resolvedTrust = if (sourcePub != null && carrierPub != null) {
                TrustLevel.HIGH_REGISTERED
            } else {
                TrustLevel.LOW_UNREGISTERED
            }
            val stored = StoredMessageRecord(
                key = InMemoryMessageStore.keyForMessageId(msgHex),
                messageIdHex = msgHex,
                kisaIdHex = verifiedSource.kisaId.toHex(),
                seq = verifiedSource.seq,
                ageMinutes = verifiedSource.ageMinutes,
                batteryPercent = rec.batteryPercent,
                payloadBytes = rec.sourcePayload.copyOf(),
                trustLevel = resolvedTrust,
                isTombstone = rec.isTombstone,
                firstSeenMs = nowMs,
                lastUpdatedMs = nowMs,
                sightingCount = rec.sightingCount,
                uploadedToServer = verifiedServerAcks.containsKey(msgHex),
                hopCount = rec.hopCount,
                carrierIdHash = carrierHex.take(4),
                relayedReceivedMs = nowMs
            )
            when (store.upsert(stored, nowMs)) {
                UpsertResult.INSERTED, UpsertResult.UPDATED_NEWER_SEQ -> {
                    val seen = existingMeta?.seenCarriers?.toMutableSet() ?: LinkedHashSet()
                    seen += carrierHex
                    recordMeta[msgHex] = SyncRecordMeta(
                        messageId = verifiedSource.messageId.copyOf(),
                        sourceDeviceId = verifiedSource.deviceId.copyOf(),
                        lastCarrierDeviceId = rec.carrierDeviceId.copyOf(),
                        hopCount = rec.hopCount,
                        seenCarriers = seen
                    )
                    seenMsgSeqAtMs[seenKey] = nowMs
                    acceptedRecords++
                }
                UpsertResult.IGNORED_STALE_OR_DUPLICATE -> {
                    existingMeta?.seenCarriers?.add(carrierHex)
                    if (existingMeta != null && rec.hopCount < existingMeta.hopCount) {
                        recordMeta[msgHex] = existingMeta.copy(
                            hopCount = rec.hopCount,
                            lastCarrierDeviceId = rec.carrierDeviceId.copyOf()
                        )
                    }
                    onHopDrop(msgShort, rec.hopCount, carrierShort, "dup")
                    duplicateOrStale++
                }
                UpsertResult.REJECTED_LOW_PRIORITY_FULL -> {
                    rejectedRecords++
                    reasons += "STORE_FULL_REJECTED:$msgHex"
                }
            }
        }

        return SyncReceiveReport(
            acceptedRecords = acceptedRecords,
            rejectedRecords = rejectedRecords,
            duplicateOrStaleRecords = duplicateOrStale,
            acceptedAcks = acceptedAcks,
            rejectedAcks = rejectedAcks,
            rejectionReasons = reasons
        )
    }
}
