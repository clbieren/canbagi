package com.canbagi.app.domain

import com.canbagi.app.spike.SpikeConfig
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class RelayGattServerConfig(
    val sessionTimeoutMs: Long = 15_000L,
    val maxReadsPerPeerWindow: Int = 64,
    val maxWritesPerPeerWindow: Int = 64,
    val rateWindowMs: Long = 60_000L,
    val maxTransferResponseBytes: Int = 4096
)

data class RelayGattReadResult(
    val success: Boolean,
    val payload: ByteArray = ByteArray(0),
    val errorCode: String? = null
)

data class RelayGattWriteResult(
    val success: Boolean,
    val transferReady: Boolean = false,
    val ackProcessed: Boolean = false,
    val errorCode: String? = null
)

/**
 * Faz 14 G2 — Tek BluetoothGattServer icindeki SYNC servisinin protokol & butce oturum yoneticisi.
 * - Es zamanli en fazla 1 istemci oturumu; zaman asimi (<=6 sn) dolunca kilit serbest kalir.
 * - Ham peer MAC adresi ASLA loglanmaz, yalnizca SHA-256 ilk 4 hex hash kullanilir.
 */
class RelayGattSessionHandler(
    private val clock: Clock,
    private val onReadSummary: () -> ByteArray,
    private val onSummaryWrittenComputeTransfer: (ByteArray) -> ByteArray,
    private val onAckFrameWritten: (ByteArray) -> Unit,
    private val onLogPeerEvent: (event: String, peerHash4Hex: String, detail: String) -> Unit = { _, _, _ -> },
    private val config: RelayGattServerConfig = RelayGattServerConfig(),
    private val onSummaryWrittenComputeTransferForPeer: ((ByteArray, String) -> ByteArray)? = null
) {
    private val lock = Any()
    private val sessionSeq = AtomicInteger(1)

    private data class PeerRateBucket(
        var windowStartMs: Long,
        var reads: Int = 0,
        var writes: Int = 0
    )

    private var activePeerHash: String? = null
    private var activeSessionStartMs: Long = 0L
    private var activeMaxChunkBytes: Int = 20 // requestMtu öncesi guvenli varsayilan (requestMtu 247 gelirse 244 olur)
    private var summaryReadQueue: List<ByteArray> = emptyList()
    private var summaryReadIdx: Int = 0
    private var preparedTransferQueue: List<ByteArray> = emptyList()
    private var preparedTransferIdx: Int = 0
    private val reassembler = RelayChunkReassembler(maxReassembledBytes = config.maxTransferResponseBytes)
    private val peerRates = HashMap<String, PeerRateBucket>()
    private val mtuByPeer = HashMap<String, Int>()

    fun onConnectionStateChanged(rawPeerAddress: String, connected: Boolean) {
        val hash = hash4Hex(rawPeerAddress)
        synchronized(lock) {
            expireSessionIfTimedOutLocked(clock.monotonicMs())
            if (connected) {
                // Salt ACL bağlantısı (örn. giden client bağlantısının kapanma kuyruğu) oturum kilidini tutmaz;
                // gerçek SYNC oturumu ilk okuma/yazma isteğinde alınır.
                onLogPeerEvent("SYNC_GATT_CONNECT", hash, "connected")
            } else {
                mtuByPeer.remove(hash)
                if (activePeerHash == hash) {
                    clearActiveSessionLocked()
                    onLogPeerEvent("SYNC_GATT_DISCONNECT", hash, "disconnected")
                }
            }
        }
    }

    fun onMtuChanged(rawPeerAddress: String, mtu: Int) {
        val hash = hash4Hex(rawPeerAddress)
        val chunkBytes = (mtu - 3).coerceIn(
            RelayTransportChunker.MIN_CHUNK_BYTES,
            RelayTransportChunker.DEFAULT_MAX_CHUNK_BYTES
        )
        synchronized(lock) {
            mtuByPeer[hash] = chunkBytes
            if (activePeerHash == hash) {
                activeMaxChunkBytes = chunkBytes
            }
        }
    }

    fun hasActiveSession(): Boolean = synchronized(lock) {
        expireSessionIfTimedOutLocked(clock.monotonicMs())
        activePeerHash != null
    }

    fun onCharacteristicRead(rawPeerAddress: String, charUuid: UUID): RelayGattReadResult {
        val nowMs = clock.monotonicMs()
        val hash = hash4Hex(rawPeerAddress)
        synchronized(lock) {
            expireSessionIfTimedOutLocked(nowMs)
            if (activePeerHash != null && activePeerHash != hash) {
                onLogPeerEvent("SYNC_GATT_READ_BUSY", hash, "busy")
                return RelayGattReadResult(success = false, errorCode = "BUSY")
            }
            if (activePeerHash == null) {
                beginSessionLocked(hash, nowMs)
            }
            val bucket = rateBucketLocked(hash, nowMs)
            if (bucket.reads >= config.maxReadsPerPeerWindow) {
                onLogPeerEvent("SYNC_GATT_RATE_LIMIT", hash, "read_limit")
                return RelayGattReadResult(success = false, errorCode = "RATE_LIMITED")
            }
            bucket.reads++

            return when (charUuid) {
                SpikeConfig.SYNC_SUMMARY_CHAR_UUID -> {
                    if (summaryReadIdx >= summaryReadQueue.size) {
                        val rawSum = runCatching { onReadSummary() }.getOrElse {
                            return RelayGattReadResult(success = false, errorCode = "SUMMARY_ERROR")
                        }
                        if (rawSum.isEmpty() || rawSum.size > config.maxTransferResponseBytes) {
                            return RelayGattReadResult(success = false, errorCode = "BUDGET_EXCEEDED")
                        }
                        summaryReadQueue = RelayTransportChunker.split(
                            payload = rawSum,
                            sessionId = nextSessionId(),
                            maxChunkBytes = activeMaxChunkBytes
                        )
                        summaryReadIdx = 0
                    }
                    val chunk = summaryReadQueue[summaryReadIdx++]
                    onLogPeerEvent("SYNC_GATT_READ_SUMMARY", hash, "chunk=${summaryReadIdx}/${summaryReadQueue.size}")
                    RelayGattReadResult(success = true, payload = chunk)
                }
                SpikeConfig.SYNC_TRANSFER_CHAR_UUID -> {
                    if (preparedTransferIdx >= preparedTransferQueue.size) {
                        return RelayGattReadResult(success = false, errorCode = "NO_TRANSFER_READY")
                    }
                    val chunk = preparedTransferQueue[preparedTransferIdx++]
                    onLogPeerEvent("SYNC_GATT_READ_TRANSFER", hash, "chunk=${preparedTransferIdx}/${preparedTransferQueue.size}")
                    RelayGattReadResult(success = true, payload = chunk)
                }
                else -> RelayGattReadResult(success = false, errorCode = "UNKNOWN_CHAR")
            }
        }
    }

    fun onCharacteristicWrite(rawPeerAddress: String, charUuid: UUID, value: ByteArray): RelayGattWriteResult {
        val nowMs = clock.monotonicMs()
        val hash = hash4Hex(rawPeerAddress)
        synchronized(lock) {
            expireSessionIfTimedOutLocked(nowMs)
            if (activePeerHash != null && activePeerHash != hash) {
                onLogPeerEvent("SYNC_GATT_WRITE_BUSY", hash, "busy")
                return RelayGattWriteResult(success = false, errorCode = "BUSY")
            }
            if (activePeerHash == null) {
                beginSessionLocked(hash, nowMs)
            }
            val bucket = rateBucketLocked(hash, nowMs)
            if (bucket.writes >= config.maxWritesPerPeerWindow) {
                onLogPeerEvent("SYNC_GATT_RATE_LIMIT", hash, "write_limit")
                return RelayGattWriteResult(success = false, errorCode = "RATE_LIMITED")
            }
            bucket.writes++

            val assembled = try {
                reassembler.acceptChunk(value)
            } catch (_: RelayTransportException) {
                onLogPeerEvent("SYNC_GATT_BAD_CHUNK", hash, "invalid_chunk")
                return RelayGattWriteResult(success = false, errorCode = "INVALID_CHUNK")
            }

            if (assembled == null) {
                return RelayGattWriteResult(success = true)
            }

            return when (charUuid) {
                SpikeConfig.SYNC_TRANSFER_CHAR_UUID -> {
                    val responseBytes = runCatching {
                        onSummaryWrittenComputeTransferForPeer?.invoke(assembled, hash)
                            ?: onSummaryWrittenComputeTransfer(assembled)
                    }.getOrElse {
                        onLogPeerEvent("SYNC_GATT_TRANSFER_ERR", hash, "summary_reject")
                        return RelayGattWriteResult(success = false, errorCode = "INVALID_FRAME")
                    }
                    if (responseBytes.isEmpty() || responseBytes.size > config.maxTransferResponseBytes) {
                        onLogPeerEvent("SYNC_GATT_BUDGET_ERR", hash, "bytes=${responseBytes.size}")
                        return RelayGattWriteResult(success = false, errorCode = "BUDGET_EXCEEDED")
                    }
                    preparedTransferQueue = RelayTransportChunker.split(
                        payload = responseBytes,
                        sessionId = nextSessionId(),
                        maxChunkBytes = activeMaxChunkBytes
                    )
                    preparedTransferIdx = 0
                    onLogPeerEvent("SYNC_GATT_TRANSFER_READY", hash, "bytes=${responseBytes.size}")
                    RelayGattWriteResult(success = true, transferReady = true)
                }
                SpikeConfig.SYNC_ACK_CHAR_UUID -> {
                    val ok = runCatching { onAckFrameWritten(assembled) }.isSuccess
                    if (!ok) {
                        onLogPeerEvent("SYNC_GATT_ACK_ERR", hash, "invalid_ack")
                        return RelayGattWriteResult(success = false, errorCode = "INVALID_ACK")
                    }
                    onLogPeerEvent("SYNC_GATT_ACK_OK", hash, "bytes=${assembled.size}")
                    RelayGattWriteResult(success = true, ackProcessed = true)
                }
                else -> RelayGattWriteResult(success = false, errorCode = "UNKNOWN_CHAR")
            }
        }
    }

    private fun beginSessionLocked(hash: String, nowMs: Long) {
        activePeerHash = hash
        activeSessionStartMs = nowMs
        activeMaxChunkBytes = mtuByPeer[hash] ?: RelayTransportChunker.DEFAULT_MAX_CHUNK_BYTES
        summaryReadQueue = emptyList()
        summaryReadIdx = 0
        preparedTransferQueue = emptyList()
        preparedTransferIdx = 0
        reassembler.reset()
    }

    private fun expireSessionIfTimedOutLocked(nowMs: Long) {
        val current = activePeerHash ?: return
        if ((nowMs - activeSessionStartMs) >= config.sessionTimeoutMs) {
            onLogPeerEvent("SYNC_GATT_TIMEOUT", current, "timeout")
            clearActiveSessionLocked()
        }
    }

    private fun clearActiveSessionLocked() {
        activePeerHash = null
        activeSessionStartMs = 0L
        summaryReadQueue = emptyList()
        summaryReadIdx = 0
        preparedTransferQueue = emptyList()
        preparedTransferIdx = 0
        reassembler.reset()
    }

    private fun rateBucketLocked(hash: String, nowMs: Long): PeerRateBucket {
        val existing = peerRates[hash]
        if (existing == null || (nowMs - existing.windowStartMs) >= config.rateWindowMs) {
            val fresh = PeerRateBucket(windowStartMs = nowMs)
            peerRates[hash] = fresh
            return fresh
        }
        return existing
    }

    private fun nextSessionId(): Int {
        val raw = sessionSeq.getAndIncrement() and 0xFFFF
        return if (raw == 0) 1 else raw
    }

    companion object {
        fun hash4Hex(rawPeerAddress: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(rawPeerAddress.toByteArray(Charsets.UTF_8))
            return digest.copyOfRange(0, 2).joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Faz 14.3 B2 — Android BluetoothGattServer.addService() asenkron çalışır;
 * bir sonraki servis (`SYNC_SERVICE_UUID`) mutlaka önceki servisin `onServiceAdded` geri çağrısından sonra eklenir.
 */
class GattServerServiceQueue<T>(
    private val addServiceAction: (T) -> Boolean,
    private val onAllServicesAdded: () -> Unit = {}
) {
    private val lock = Any()
    private val pending = ArrayDeque<T>()
    private var inFlight = false
    private var cleared = false

    fun enqueueAll(services: List<T>) {
        var doneNow = false
        synchronized(lock) {
            cleared = false
            pending.clear()
            pending.addAll(services)
            inFlight = false
            doneNow = dispatchNextLocked()
        }
        if (doneNow) onAllServicesAdded()
    }

    fun onServiceAdded(status: Int) {
        var doneNow = false
        synchronized(lock) {
            inFlight = false
            if (!cleared) {
                doneNow = dispatchNextLocked()
            }
        }
        if (doneNow) onAllServicesAdded()
    }

    fun clear() {
        synchronized(lock) {
            cleared = true
            pending.clear()
            inFlight = false
        }
    }

    private fun dispatchNextLocked(): Boolean {
        while (!inFlight && pending.isNotEmpty()) {
            val next = pending.removeFirst()
            inFlight = true
            val started = runCatching { addServiceAction(next) }.getOrDefault(false)
            if (!started) {
                inFlight = false
            }
        }
        return !inFlight && pending.isEmpty() && !cleared
    }
}
