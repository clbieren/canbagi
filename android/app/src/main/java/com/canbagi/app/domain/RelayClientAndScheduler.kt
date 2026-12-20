package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SyncCodec
import com.canbagi.core.sync.SyncEngine
import com.canbagi.core.sync.TransferFrame
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTarget
import java.util.concurrent.ConcurrentHashMap

data class RelayExchangeOutput(
    val transferFrameBytes: ByteArray,
    val ackSent: Boolean,
    val connectMs: Long? = null,
    val mtuMs: Long? = null,
    val discoverMs: Long? = null,
    val transferMs: Long? = null
)

interface RelayGattClientTransport {
    fun exchangeWithCarrier(
        peerHandle: String,
        clientSummaryBytes: ByteArray,
        pendingServerAcksFrameBytes: ByteArray?,
        timeoutMs: Long,
        onResult: (Result<RelayExchangeOutput>) -> Unit
    )
}

data class RelaySchedulerConfig(
    val sessionTimeoutMs: Long = 15_000L,
    val successCooldownMs: Long = 60_000L,
    val failBackoffBaseMs: Long = 30_000L,
    val failBackoffCapMs: Long = 600_000L,
    val maxRecordsPerPeerPerHour: Int = 25
)

/**
 * Faz 14 G4 & G5 — C tarafı SYNC_V1 relay istemci zamanlayıcısı.
 * - Tek eşzamanlı GATT kilidi (yakalamayla paylaşılır).
 * - Ara ekranı açıkken VEYA ham tarama akışı düşükken yeni relay başlatılmaz.
 * - Eş (addressHash) bazlı başarı/hata beklemesi ve saatlik hız sınırı uygulanır.
 * - SYNC_V1 hop/imza/döngü kuralları :core SyncEngine'den gelir (maxHop=1).
 * - K6/G5: Alınan kayıt hop=1 olarak LocalStore'a yazılır + C kendi SightingRecord'unu üretir.
 */
class RelayScheduler(
    private val syncEngine: SyncEngine,
    private val observerSigner: PacketSigner,
    private val store: LocalStore,
    private val clientTransport: RelayGattClientTransport,
    private val clock: Clock,
    private val isGattBusy: () -> Boolean = { false },
    private val isFollowScreenOpen: () -> Boolean = { false },
    private val isRawFlowDense: () -> Boolean = { true },
    private val resolveSourcePublicKey: (deviceIdHex: String) -> ByteArray? = { null },
    private val resolveCarrierPublicKey: (carrierDeviceIdHex: String) -> ByteArray? = { null },
    private val sessionRecorder: SessionRecorder? = null,
    private val dispatchRelay: (() -> Unit) -> Unit = { it() },
    private val onStoreUpdated: () -> Unit = {},
    private val allowUnverifiedSource: Boolean = true,
    private val isTestBuild: Boolean = true,
    private val config: RelaySchedulerConfig = RelaySchedulerConfig()
) {
    private val lock = Any()
    private val observerDeviceId = DeviceIdDeriver.derive(observerSigner.publicKeyX509())
    private val nextEligibleByPeerMs = ConcurrentHashMap<String, Long>()
    private val consecutiveFailsByPeer = ConcurrentHashMap<String, Int>()
    private val peerHourlyWindowStartMs = ConcurrentHashMap<String, Long>()
    private val peerHourlyAcceptedCount = ConcurrentHashMap<String, Int>()

    @Volatile
    private var sessionInFlight = false

    fun isSessionActive(): Boolean = sessionInFlight

    fun onCarrierDiscovered(
        peerAddressHash: String,
        peerHandle: String,
        captureRefMs: Long? = null
    ): Boolean {
        val shortHash = peerAddressHash.trim().lowercase().take(4).ifBlank { "0000" }
        val nowMs = clock.monotonicMs()
        sessionRecorder?.record(nowMs, SessionEventType.RELAY_CARRIER_SEEN, "carrier" to shortHash)

        if (isFollowScreenOpen() || !isRawFlowDense() || isGattBusy()) {
            return false
        }

        synchronized(lock) {
            if (sessionInFlight) return false
            val nextAllowed = nextEligibleByPeerMs[shortHash] ?: 0L
            if (nowMs < nextAllowed) return false

            val winStart = peerHourlyWindowStartMs[shortHash]
            if (winStart == null || (nowMs - winStart) >= 3_600_000L) {
                peerHourlyWindowStartMs[shortHash] = nowMs
                peerHourlyAcceptedCount[shortHash] = 0
            }
            if ((peerHourlyAcceptedCount[shortHash] ?: 0) >= config.maxRecordsPerPeerPerHour) {
                return false
            }

            sessionInFlight = true
        }

        val startMs = nowMs
        sessionRecorder?.record(startMs, SessionEventType.RELAY_SESSION_START, "carrier" to shortHash)

        val summaryBytes = syncEngine.buildSummaryVectorBytes(0)
        val pendingAcks = syncEngine.exportServerAcks()
        val ackFrameBytes = if (pendingAcks.isNotEmpty()) {
            SyncCodec.encodeTransfer(
                TransferFrame(
                    multiHopEnabled = syncEngine.isMultiHopEnabled(),
                    records = emptyList(),
                    serverAcks = pendingAcks
                ),
                maxTransferBytes = 4096
            )
        } else null

        var finalOk = false
        dispatchRelay {
            clientTransport.exchangeWithCarrier(
                peerHandle = peerHandle,
                clientSummaryBytes = summaryBytes,
                pendingServerAcksFrameBytes = ackFrameBytes,
                timeoutMs = config.sessionTimeoutMs
            ) { result ->
                val endMs = clock.monotonicMs()
                val durMs = (endMs - startMs).coerceAtLeast(0L)
                synchronized(lock) {
                    sessionInFlight = false
                    val transferBytes = result.getOrNull()?.transferFrameBytes
                    if (result.isSuccess && transferBytes != null) {
                        var acceptedCount = 0
                        if (transferBytes.isNotEmpty()) {
                            val beforeKeys = syncEngineKeysSnapshot()
                            val rep = runCatching {
                                syncEngine.receiveTransferFrameBytes(
                                    frameBytes = transferBytes,
                                    nowMs = endMs,
                                    resolveSourcePublicKey = resolveSourcePublicKey,
                                    resolveCarrierPublicKey = resolveCarrierPublicKey,
                                    allowUnverifiedSource = allowUnverifiedSource
                                )
                            }.getOrNull()

                            if (rep != null && rep.acceptedRecords > 0) {
                                acceptedCount = rep.acceptedRecords
                                peerHourlyAcceptedCount[shortHash] = (peerHourlyAcceptedCount[shortHash] ?: 0) + acceptedCount
                                commitNewlyAcceptedToLocalStore(beforeKeys, shortHash, endMs, captureRefMs)
                                onStoreUpdated()
                            }
                        }
                        consecutiveFailsByPeer.remove(shortHash)
                        nextEligibleByPeerMs[shortHash] = endMs + config.successCooldownMs
                        val output = result.getOrNull()
                        sessionRecorder?.record(
                            endMs,
                            SessionEventType.RELAY_SESSION_END,
                            "carrier" to shortHash,
                            "ok" to true,
                            "accepted" to acceptedCount,
                            "duration_ms" to durMs,
                            "connect_ms" to output?.connectMs,
                            "mtu_ms" to output?.mtuMs,
                            "discover_ms" to output?.discoverMs,
                            "transfer_ms" to output?.transferMs
                        )
                        finalOk = true
                    } else {
                        val failIdx = (consecutiveFailsByPeer[shortHash] ?: 0) + 1
                        consecutiveFailsByPeer[shortHash] = failIdx
                        val shift = (failIdx - 1).coerceAtMost(5)
                        val backoff = (config.failBackoffBaseMs * (1L shl shift)).coerceAtMost(config.failBackoffCapMs)
                        nextEligibleByPeerMs[shortHash] = endMs + backoff
                        val reason = result.exceptionOrNull()?.message ?: "ERR"
                        sessionRecorder?.record(
                            endMs,
                            SessionEventType.RELAY_SESSION_END,
                            "carrier" to shortHash,
                            "ok" to false,
                            "err" to reason,
                            "duration_ms" to durMs
                        )
                        finalOk = false
                    }
                }
            }
        }
        return finalOk
    }

    private fun syncEngineKeysSnapshot(): Map<String, Int> {
        val map = HashMap<String, Int>()
        for (r in store.allRecords()) {
            val mId = r.messageIdHex ?: continue
            map[mId] = r.seq
        }
        return map
    }

    private fun commitNewlyAcceptedToLocalStore(
        beforeSeqByMsgId: Map<String, Int>,
        carrierShortHash: String,
        nowMs: Long,
        captureRefMs: Long?
    ) {
        // SyncEngine kendi alt store'una (ayni LocalStore veya ayri store) yazar; eger ayri store kullaniyorsa kopyala ve her zaman C sighting uret
        for (rec in store.allRecords()) {
            val msgIdHex = rec.messageIdHex ?: continue
            if (rec.hopCount <= 0) continue
            val prevSeq = beforeSeqByMsgId[msgIdHex]
            if (prevSeq != null && prevSeq == rec.seq) continue

            val decoded = runCatching { FullPacketCodec.decode(rec.payloadBytes) }.getOrNull() ?: continue
            val sighting = SightingRecord(
                isTest = isTestBuild,
                observerDeviceId = observerDeviceId,
                target = SightingTarget.ByMessageId(decoded.messageId),
                rssiAvgDbm = -75,
                rssiMaxDbm = -75,
                rssiSampleCount = 1,
                phy = BlePhyType.LE_1M,
                observationAgeMinutes = 0,
                observerLocation = null,
                carrierHopCount = rec.hopCount
            )
            val sightingBytes = SightingRecordCodec.encode(sighting, observerSigner = observerSigner)
            val sKey = "sight:$msgIdHex:${decoded.seq}:hop${rec.hopCount}"
            store.saveSighting(sKey, sightingBytes, nowMs)
            store.upsert(
                StoredMessageRecord(
                    key = sKey,
                    messageIdHex = null,
                    kisaIdHex = rec.kisaIdHex,
                    seq = decoded.seq,
                    ageMinutes = 0,
                    batteryPercent = null,
                    payloadBytes = sightingBytes,
                    trustLevel = rec.trustLevel,
                    isTombstone = false,
                    firstSeenMs = nowMs,
                    lastUpdatedMs = nowMs,
                    hopCount = rec.hopCount,
                    carrierIdHash = carrierShortHash
                ),
                nowMs
            )

            val transferLatencyMs = captureRefMs?.let { (nowMs - it).coerceAtLeast(0L) }
            sessionRecorder?.record(
                nowMs,
                SessionEventType.RELAY_RECORD_RECEIVED,
                "msg_id" to msgIdHex.take(6),
                "carrier" to carrierShortHash,
                "hop" to rec.hopCount,
                "latency_ms" to transferLatencyMs
            )
        }
    }
}
