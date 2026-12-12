package com.canbagi.app.domain

import java.io.ByteArrayOutputStream

class RelayTransportException(message: String) : IllegalArgumentException(message)

data class RelayChunkHeader(
    val sessionId: Int,
    val chunkIndex: Int,
    val totalChunks: Int
)

/**
 * Faz 14 G1/G2 — SYNC_V1 cercevelerini GATT ATT MTU (247 B hedefi / maks 244 B parca) altinda
 * tasiyan saf Kotlin parcalama/birlestirme katmani. SYNC_V1 baytlarina ASLA dokunmaz.
 *
 * 8 B Big-Endian baslik:
 * [0..1] magic = 0x43, 0x52 ("CR")
 * [2]    version = 0x01
 * [3]    flags = 0x00 (ayrilmis)
 * [4..5] session_id (uint16, 1..65535)
 * [6]    chunk_index (uint8, 0..total_chunks-1)
 * [7]    total_chunks (uint8, 1..64)
 * [8..]  payload_slice (>= 1 B)
 */
object RelayTransportChunker {
    const val MAGIC_0: Byte = 0x43 // 'C'
    const val MAGIC_1: Byte = 0x52 // 'R'
    const val VERSION: Byte = 0x01
    const val FLAGS_ZERO: Byte = 0x00
    const val HEADER_BYTES: Int = 8
    const val DEFAULT_MAX_CHUNK_BYTES: Int = 244 // MTU 247 - 3 B ATT overhead
    const val MIN_CHUNK_BYTES: Int = HEADER_BYTES + 1
    const val MAX_TOTAL_CHUNKS: Int = 64
    const val MAX_REASSEMBLED_BYTES: Int = 4096

    fun split(
        payload: ByteArray,
        sessionId: Int,
        maxChunkBytes: Int = DEFAULT_MAX_CHUNK_BYTES
    ): List<ByteArray> {
        if (payload.isEmpty() || payload.size > MAX_REASSEMBLED_BYTES) {
            throw RelayTransportException("Yuk boyutu 1..$MAX_REASSEMBLED_BYTES B olmalidir: ${payload.size}")
        }
        if (sessionId !in 1..0xFFFF) {
            throw RelayTransportException("session_id 1..65535 olmalidir: $sessionId")
        }
        if (maxChunkBytes !in MIN_CHUNK_BYTES..DEFAULT_MAX_CHUNK_BYTES) {
            throw RelayTransportException("maxChunkBytes $MIN_CHUNK_BYTES..$DEFAULT_MAX_CHUNK_BYTES olmalidir: $maxChunkBytes")
        }
        val sliceCap = maxChunkBytes - HEADER_BYTES
        val totalChunks = (payload.size + sliceCap - 1) / sliceCap
        if (totalChunks !in 1..MAX_TOTAL_CHUNKS) {
            throw RelayTransportException("Parca sayisi 1..$MAX_TOTAL_CHUNKS sinirini asti: $totalChunks")
        }

        val out = ArrayList<ByteArray>(totalChunks)
        var offset = 0
        for (idx in 0 until totalChunks) {
            val len = minOf(sliceCap, payload.size - offset)
            val chunk = ByteArray(HEADER_BYTES + len)
            chunk[0] = MAGIC_0
            chunk[1] = MAGIC_1
            chunk[2] = VERSION
            chunk[3] = FLAGS_ZERO
            chunk[4] = ((sessionId ushr 8) and 0xFF).toByte()
            chunk[5] = (sessionId and 0xFF).toByte()
            chunk[6] = (idx and 0xFF).toByte()
            chunk[7] = (totalChunks and 0xFF).toByte()
            System.arraycopy(payload, offset, chunk, HEADER_BYTES, len)
            out += chunk
            offset += len
        }
        return out
    }

    fun parseHeader(chunk: ByteArray): RelayChunkHeader {
        if (chunk.size < MIN_CHUNK_BYTES || chunk.size > DEFAULT_MAX_CHUNK_BYTES) {
            throw RelayTransportException("Parca boyutu $MIN_CHUNK_BYTES..$DEFAULT_MAX_CHUNK_BYTES B olmalidir: ${chunk.size}")
        }
        if (chunk[0] != MAGIC_0 || chunk[1] != MAGIC_1) {
            throw RelayTransportException("Gecersiz parca magic bayti")
        }
        if (chunk[2] != VERSION) {
            throw RelayTransportException("Desteklenmeyen parca surumu: ${chunk[2].toInt() and 0xFF}")
        }
        if (chunk[3] != FLAGS_ZERO) {
            throw RelayTransportException("Ayrilmis parca flags biti sifir olmalidir: ${chunk[3].toInt() and 0xFF}")
        }
        val sessionId = ((chunk[4].toInt() and 0xFF) shl 8) or (chunk[5].toInt() and 0xFF)
        if (sessionId == 0) {
            throw RelayTransportException("session_id sifir olamaz")
        }
        val chunkIndex = chunk[6].toInt() and 0xFF
        val totalChunks = chunk[7].toInt() and 0xFF
        if (totalChunks !in 1..MAX_TOTAL_CHUNKS) {
            throw RelayTransportException("total_chunks 1..$MAX_TOTAL_CHUNKS olmalidir: $totalChunks")
        }
        if (chunkIndex >= totalChunks) {
            throw RelayTransportException("chunk_index ($chunkIndex) < total_chunks ($totalChunks) olmalidir")
        }
        return RelayChunkHeader(sessionId = sessionId, chunkIndex = chunkIndex, totalChunks = totalChunks)
    }
}

class RelayChunkReassembler(
    private val maxReassembledBytes: Int = RelayTransportChunker.MAX_REASSEMBLED_BYTES
) {
    private var activeSessionId: Int? = null
    private var expectedTotalChunks: Int = 0
    private var expectedChunkIndex: Int = 0
    private val buffer = ByteArrayOutputStream()

    fun reset() {
        activeSessionId = null
        expectedTotalChunks = 0
        expectedChunkIndex = 0
        buffer.reset()
    }

    fun acceptChunk(chunk: ByteArray): ByteArray? {
        val hdr = RelayTransportChunker.parseHeader(chunk)
        val payloadLen = chunk.size - RelayTransportChunker.HEADER_BYTES
        if (activeSessionId == null) {
            if (hdr.chunkIndex != 0) {
                throw RelayTransportException("Ilk parca indeksi 0 olmalidir, gelen=${hdr.chunkIndex}")
            }
            if (payloadLen > maxReassembledBytes) {
                throw RelayTransportException("Toplam yuk $maxReassembledBytes B sinirini asti")
            }
            activeSessionId = hdr.sessionId
            expectedTotalChunks = hdr.totalChunks
            expectedChunkIndex = 1
            buffer.reset()
            buffer.write(chunk, RelayTransportChunker.HEADER_BYTES, payloadLen)
        } else {
            if (hdr.sessionId != activeSessionId || hdr.totalChunks != expectedTotalChunks) {
                reset()
                throw RelayTransportException("Oturum veya toplam parca uyumsuzlugu (sid=${hdr.sessionId}, total=${hdr.totalChunks})")
            }
            if (hdr.chunkIndex != expectedChunkIndex) {
                reset()
                throw RelayTransportException("Parca sirasi hatali: beklenen=$expectedChunkIndex gelen=${hdr.chunkIndex}")
            }
            if (buffer.size() + payloadLen > maxReassembledBytes) {
                reset()
                throw RelayTransportException("Birlesen toplam yuk $maxReassembledBytes B sinirini asti")
            }
            buffer.write(chunk, RelayTransportChunker.HEADER_BYTES, payloadLen)
            expectedChunkIndex++
        }

        return if (expectedChunkIndex == expectedTotalChunks) {
            val complete = buffer.toByteArray()
            reset()
            complete
        } else {
            null
        }
    }
}
