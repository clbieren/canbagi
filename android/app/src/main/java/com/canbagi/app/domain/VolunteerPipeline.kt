package com.canbagi.app.domain

import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.JvmEcdsaP256Verifier
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.PacketVerifier
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTarget
import java.util.Base64

data class ServerAckEnvelope(
    val ackId: String,
    val targetId: String,
    val issuedAtEpochSec: Long,
    val signatureB64: String,
    val serverPublicKeyB64: String
)

sealed class VerifiedUploadOutcome {
    data class Accepted(val ack: ServerAckEnvelope?) : VerifiedUploadOutcome()
    data object Duplicate : VerifiedUploadOutcome()
    data class PermanentRejected(val reasonCode: String) : VerifiedUploadOutcome()
    data class TransientError(val detail: String, val abortBatch: Boolean = false) : VerifiedUploadOutcome()
}

interface VerifiedUploadApi {
    fun uploadWithAck(itemKey: String, payloadBytes: ByteArray): VerifiedUploadOutcome
}

object ServerAckSignatureVerifier {
    fun verify(ack: ServerAckEnvelope, verifier: PacketVerifier = JvmEcdsaP256Verifier): Boolean {
        val sig = runCatching { Base64.getDecoder().decode(ack.signatureB64) }.getOrNull() ?: return false
        val pub = runCatching { Base64.getDecoder().decode(ack.serverPublicKeyB64) }.getOrNull() ?: return false
        val canonical = "CANBAGI_ACK_V1|${ack.ackId}|${ack.targetId}|${ack.issuedAtEpochSec}".toByteArray(Charsets.UTF_8)
        return verifier.verify(canonical, sig, pub)
    }
}

data class OutboxSyncSummary(
    val uploadedCount: Int,
    val permanentRejectedCount: Int,
    val transientFailedCount: Int,
    val pendingRemaining: Int
)

/**
 * Faz 8 A3 — İmzalı ACK doğrulamalı ve kalıcı ret korumalı Outbox senkronizatörü.
 * - Sunucu ACK imzası doğrulanmadan outbox kaydı temizlenmez / "Sunucuya İletildi" işaretlenmez.
 * - Kalıcı ret kodlarında (PermanentRejected) tekrar gönderme döngüsü yapılmaz.
 */
class VerifiedOutboxSyncer(
    private val store: LocalStore,
    private val uploadApi: VerifiedUploadApi,
    private val connectivity: ConnectivityMonitor,
    private val clock: Clock,
    private val verifier: PacketVerifier = JvmEcdsaP256Verifier
) {
    private val permanentlyRejectedKeys = LinkedHashSet<String>()
    var lastSuccessfulUploadEpochSec: Long? = null
        private set
    var lastErrorNote: String? = null
        private set

    fun isPermanentlyRejected(key: String): Boolean = permanentlyRejectedKeys.contains(key)

    fun pendingCount(): Int = store.allRecords().count {
        !it.uploadedToServer && !store.isAcked(it.key) && !permanentlyRejectedKeys.contains(it.key)
    }

    fun syncOnce(): OutboxSyncSummary {
        if (!connectivity.isInternetAvailable()) {
            return OutboxSyncSummary(0, 0, 0, pendingCount())
        }
        var uploaded = 0
        var permRejected = 0
        var transientErr = 0

        val pending = store.allRecords().filter {
            !it.uploadedToServer && !store.isAcked(it.key) && !permanentlyRejectedKeys.contains(it.key)
        }

        for (rec in pending) {
            when (val res = uploadApi.uploadWithAck(rec.key, rec.payloadBytes)) {
                is VerifiedUploadOutcome.Accepted -> {
                    val ack = res.ack
                    if (ack != null && !ackMatchesRecord(ack, rec)) {
                        lastErrorNote = "Sunucu ACK hedef kaydı eşleşmedi"
                        transientErr++
                    } else if (ack != null && ServerAckSignatureVerifier.verify(ack, verifier)) {
                        store.markUploaded(rec.key)
                        store.recordServerAck(rec.key, clock.monotonicMs())
                        lastSuccessfulUploadEpochSec = clock.epochSecondsHint()
                        lastErrorNote = null
                        uploaded++
                    } else {
                        // İmzalı geçerli ACK yoksa outbox ASLA temizlenmez!
                        lastErrorNote = "Sunucu ACK imzası doğrulanamadı"
                        transientErr++
                    }
                }
                is VerifiedUploadOutcome.Duplicate -> {
                    store.markUploaded(rec.key)
                    store.recordServerAck(rec.key, clock.monotonicMs())
                    lastSuccessfulUploadEpochSec = clock.epochSecondsHint()
                    lastErrorNote = null
                    uploaded++
                }
                is VerifiedUploadOutcome.PermanentRejected -> {
                    permanentlyRejectedKeys.add(rec.key)
                    lastErrorNote = "Kalıcı ret: ${res.reasonCode}"
                    permRejected++
                }
                is VerifiedUploadOutcome.TransientError -> {
                    lastErrorNote = res.detail
                    transientErr++
                    if (res.abortBatch) break
                }
            }
        }
        return OutboxSyncSummary(uploaded, permRejected, transientErr, pendingCount())
    }

    private fun ackMatchesRecord(ack: ServerAckEnvelope, rec: StoredMessageRecord): Boolean {
        if (ack.targetId.isBlank()) return false
        return ack.targetId.equals(rec.key, ignoreCase = true) ||
            rec.key.contains(ack.targetId, ignoreCase = true) ||
            (rec.messageIdHex != null && ack.targetId.contains(rec.messageIdHex!!, ignoreCase = true))
    }
}

/**
 * Faz 8 A3 — Gönüllü yakalama -> imzalı SightingRecord üretimi -> LocalStore -> Outbox yükleme koordinatörü.
 */
class VolunteerRelayCoordinator(
    private val observerSigner: PacketSigner,
    private val store: LocalStore,
    private val clock: Clock,
    private val isTestBuild: Boolean = true
) {
    private val observerDeviceId = DeviceIdDeriver.derive(observerSigner.publicKeyX509())

    fun onFullPacketCaptured(
        fullPacketBytes: ByteArray,
        rssiAvgDbm: Int = -70,
        rssiMaxDbm: Int = -65,
        sampleCount: Int = 3
    ): Pair<StoredMessageRecord, StoredMessageRecord> {
        val decoded = FullPacketCodec.decode(fullPacketBytes)
        val nowMs = clock.monotonicMs()
        val msgIdHex = decoded.messageId.joinToString("") { "%02x".format(it) }
        val kisaIdHex = decoded.kisaId.joinToString("") { "%02x".format(it) }

        val pktRecord = StoredMessageRecord(
            key = com.canbagi.core.InMemoryMessageStore.keyForMessageId(msgIdHex),
            messageIdHex = msgIdHex,
            kisaIdHex = kisaIdHex,
            seq = decoded.seq,
            ageMinutes = decoded.ageMinutes,
            batteryPercent = decoded.batteryPercent,
            payloadBytes = fullPacketBytes.copyOf(),
            trustLevel = TrustLevel.HIGH_REGISTERED,
            isTombstone = decoded.note.startsWith("TOMBSTONE:"),
            firstSeenMs = nowMs,
            lastUpdatedMs = nowMs
        )
        store.upsert(pktRecord, nowMs)

        val sighting = SightingRecord(
            isTest = isTestBuild,
            observerDeviceId = observerDeviceId,
            target = SightingTarget.ByMessageId(decoded.messageId),
            rssiAvgDbm = rssiAvgDbm,
            rssiMaxDbm = rssiMaxDbm,
            rssiSampleCount = sampleCount,
            phy = com.canbagi.protocol.BlePhyType.LE_1M,
            observationAgeMinutes = 0,
            observerLocation = null,
            carrierHopCount = 0
        )
        val sightingBytes = SightingRecordCodec.encode(sighting, observerSigner = observerSigner)
        val sightingRecord = StoredMessageRecord(
            key = "sight:$msgIdHex:${decoded.seq}",
            messageIdHex = null,
            kisaIdHex = kisaIdHex,
            seq = decoded.seq,
            ageMinutes = 0,
            batteryPercent = null,
            payloadBytes = sightingBytes,
            trustLevel = TrustLevel.HIGH_REGISTERED,
            isTombstone = false,
            firstSeenMs = nowMs,
            lastUpdatedMs = nowMs
        )
        store.upsert(sightingRecord, nowMs)
        return pktRecord to sightingRecord
    }
}
