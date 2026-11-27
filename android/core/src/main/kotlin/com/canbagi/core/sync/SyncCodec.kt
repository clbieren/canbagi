package com.canbagi.core.sync

import com.canbagi.protocol.ProtocolConstants
import com.canbagi.protocol.ProtocolException
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object SyncConstants {
    const val MAGIC_0: Byte = 0x43 // 'C'
    const val MAGIC_1: Byte = 0x42 // 'B'
    const val SYNC_VERSION: Int = 1

    const val FRAME_SUMMARY_VECTOR: Int = 0x01
    const val FRAME_TRANSFER: Int = 0x02

    const val SUMMARY_FLAG_TOMBSTONE: Int = 0x01
    const val SUMMARY_FLAG_HAS_SERVER_ACK: Int = 0x02
    const val SUMMARY_FLAGS_ALLOWED_MASK: Int = SUMMARY_FLAG_TOMBSTONE or SUMMARY_FLAG_HAS_SERVER_ACK

    const val TRANSFER_FLAG_MULTI_HOP: Int = 0x01
    const val TRANSFER_FLAGS_ALLOWED_MASK: Int = TRANSFER_FLAG_MULTI_HOP

    const val DEFAULT_MAX_SUMMARY_BYTES: Int = 1024
    const val HARD_MAX_SUMMARY_BYTES: Int = 4096
    const val MAX_SUMMARY_ENTRIES: Int = 64
    const val MAX_SUMMARY_ACKS: Int = 64

    const val DEFAULT_MAX_TRANSFER_BYTES: Int = 4096
    const val MAX_TRANSFER_RECORDS: Int = 16
    const val MAX_TRANSFER_ACKS: Int = 16

    const val DEFAULT_TTL_HOP: Int = 3
    const val BATTERY_UNKNOWN: Int = 0xFF

    const val SUMMARY_HEADER_BYTES: Int = 10
    const val SUMMARY_ENTRY_BYTES: Int = 19
    const val TRANSFER_HEADER_BYTES: Int = 7
    const val SERVER_ACK_BYTES: Int = 84
    const val RECORD_FIXED_OVERHEAD_BYTES: Int = 1 + 1 + 2 + 1 + 2 + 8 + 4 + 64 // 83 B + sourcePayloadLen

    val HOP_SIG_DOMAIN: ByteArray = "CB_SYNC_HOP_V1".toByteArray(Charsets.US_ASCII)
    val ACK_SIG_DOMAIN: ByteArray = "CB_SERVER_ACK_V1".toByteArray(Charsets.US_ASCII)
}

class SyncProtocolException(message: String) : IllegalArgumentException(message)

data class SummaryEntry(
    val messageId: ByteArray,
    val seq: Int,
    val hopCount: Int,
    val isTombstone: Boolean,
    val hasServerAck: Boolean
) {
    init {
        if (messageId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
            throw SyncProtocolException("messageId 16 bayt olmalidir")
        }
        if (seq !in 0..255) throw SyncProtocolException("seq 0..255 olmalidir")
        if (hopCount !in 0..255) throw SyncProtocolException("hopCount 0..255 olmalidir")
    }

    fun messageIdHex(): String = messageId.toHex()

    override fun equals(other: Any?): Boolean =
        this === other || (other is SummaryEntry && messageId.contentEquals(other.messageId) &&
            seq == other.seq && hopCount == other.hopCount &&
            isTombstone == other.isTombstone && hasServerAck == other.hasServerAck)

    override fun hashCode(): Int = 31 * messageId.contentHashCode() + seq
}

data class SummaryVectorFrame(
    val pageIndex: Int,
    val totalPages: Int,
    val entries: List<SummaryEntry>,
    val ackedMessageIds: List<ByteArray>
) {
    init {
        if (totalPages < 1 || totalPages > 0xFFFF) throw SyncProtocolException("totalPages gecersiz: $totalPages")
        if (pageIndex < 0 || pageIndex >= totalPages) throw SyncProtocolException("pageIndex gecersiz: $pageIndex/$totalPages")
        if (entries.size > SyncConstants.MAX_SUMMARY_ENTRIES) throw SyncProtocolException("entry sayisi siniri asildi")
        if (ackedMessageIds.size > SyncConstants.MAX_SUMMARY_ACKS) throw SyncProtocolException("ack sayisi siniri asildi")
        for (ackId in ackedMessageIds) {
            if (ackId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
                throw SyncProtocolException("ack messageId 16 bayt olmalidir")
            }
        }
    }
}

data class SyncTransferRecord(
    val hopCount: Int,
    val batteryPercent: Int?,
    val sightingCount: Int,
    val isTombstone: Boolean,
    val sourcePayload: ByteArray,
    val carrierDeviceId: ByteArray,
    val carrierHopTimestampSec: Long,
    val carrierSig: ByteArray
) {
    init {
        if (hopCount !in 0..255) throw SyncProtocolException("hopCount gecersiz: $hopCount")
        if (batteryPercent != null && batteryPercent !in 0..100) {
            throw SyncProtocolException("batteryPercent 0..100 veya null olmalidir: $batteryPercent")
        }
        if (sightingCount !in 1..0xFFFF) throw SyncProtocolException("sightingCount 1..65535 olmalidir: $sightingCount")
        if (sourcePayload.size !in 129..ProtocolConstants.FULL_PACKET_MAX_BYTES) {
            throw SyncProtocolException("sourcePayload boyutu gecersiz: ${sourcePayload.size}")
        }
        if (carrierDeviceId.size != ProtocolConstants.DEVICE_ID_BYTES) {
            throw SyncProtocolException("carrierDeviceId 8 bayt olmalidir")
        }
        if (carrierHopTimestampSec !in 0L..0xFFFFFFFFL) {
            throw SyncProtocolException("carrierHopTimestampSec uint32 sinir disi")
        }
        if (carrierSig.size != ProtocolConstants.ECDSA_RAW_SIG_BYTES) {
            throw SyncProtocolException("carrierSig 64 bayt olmalidir")
        }
    }

    fun sourceMessageId(): ByteArray = sourcePayload.copyOfRange(10, 26)
    fun sourceMessageIdHex(): String = sourceMessageId().toHex()
    fun encodedSize(): Int = SyncConstants.RECORD_FIXED_OVERHEAD_BYTES + sourcePayload.size

    override fun equals(other: Any?): Boolean =
        this === other || (other is SyncTransferRecord &&
            hopCount == other.hopCount && batteryPercent == other.batteryPercent &&
            sightingCount == other.sightingCount && isTombstone == other.isTombstone &&
            sourcePayload.contentEquals(other.sourcePayload) &&
            carrierDeviceId.contentEquals(other.carrierDeviceId) &&
            carrierHopTimestampSec == other.carrierHopTimestampSec &&
            carrierSig.contentEquals(other.carrierSig))

    override fun hashCode(): Int = 31 * sourcePayload.contentHashCode() + hopCount
}

data class SignedServerAck(
    val messageId: ByteArray,
    val ackedAtEpochSec: Long,
    val serverSig: ByteArray
) {
    init {
        if (messageId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
            throw SyncProtocolException("ACK messageId 16 bayt olmalidir")
        }
        if (ackedAtEpochSec !in 0L..0xFFFFFFFFL) {
            throw SyncProtocolException("ackedAtEpochSec uint32 sinir disi")
        }
        if (serverSig.size != ProtocolConstants.ECDSA_RAW_SIG_BYTES) {
            throw SyncProtocolException("serverSig 64 bayt olmalidir")
        }
    }

    fun messageIdHex(): String = messageId.toHex()

    override fun equals(other: Any?): Boolean =
        this === other || (other is SignedServerAck &&
            messageId.contentEquals(other.messageId) &&
            ackedAtEpochSec == other.ackedAtEpochSec &&
            serverSig.contentEquals(other.serverSig))

    override fun hashCode(): Int = 31 * messageId.contentHashCode() + ackedAtEpochSec.hashCode()
}

data class TransferFrame(
    val multiHopEnabled: Boolean,
    val records: List<SyncTransferRecord>,
    val serverAcks: List<SignedServerAck>
) {
    init {
        if (records.size > SyncConstants.MAX_TRANSFER_RECORDS) {
            throw SyncProtocolException("record sayisi siniri asildi: ${records.size}")
        }
        if (serverAcks.size > SyncConstants.MAX_TRANSFER_ACKS) {
            throw SyncProtocolException("serverAck sayisi siniri asildi: ${serverAcks.size}")
        }
    }
}

object SyncCodec {

    fun hopSigningInput(
        messageId: ByteArray,
        hopCount: Int,
        carrierDeviceId: ByteArray,
        carrierHopTimestampSec: Long
    ): ByteArray {
        if (messageId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
            throw SyncProtocolException("messageId 16 bayt olmalidir")
        }
        if (carrierDeviceId.size != ProtocolConstants.DEVICE_ID_BYTES) {
            throw SyncProtocolException("carrierDeviceId 8 bayt olmalidir")
        }
        val buf = ByteBuffer.allocate(SyncConstants.HOP_SIG_DOMAIN.size + 16 + 1 + 8 + 4)
            .order(ByteOrder.BIG_ENDIAN)
        buf.put(SyncConstants.HOP_SIG_DOMAIN)
        buf.put(messageId)
        buf.put(hopCount.toByte())
        buf.put(carrierDeviceId)
        buf.putInt(carrierHopTimestampSec.toInt())
        return buf.array()
    }

    fun ackSigningInput(messageId: ByteArray, ackedAtEpochSec: Long): ByteArray {
        if (messageId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
            throw SyncProtocolException("messageId 16 bayt olmalidir")
        }
        val buf = ByteBuffer.allocate(SyncConstants.ACK_SIG_DOMAIN.size + 16 + 4)
            .order(ByteOrder.BIG_ENDIAN)
        buf.put(SyncConstants.ACK_SIG_DOMAIN)
        buf.put(messageId)
        buf.putInt(ackedAtEpochSec.toInt())
        return buf.array()
    }

    fun encodeSummary(
        frame: SummaryVectorFrame,
        maxSummaryBytes: Int = SyncConstants.DEFAULT_MAX_SUMMARY_BYTES
    ): ByteArray {
        val totalBytes = SyncConstants.SUMMARY_HEADER_BYTES +
            frame.entries.size * SyncConstants.SUMMARY_ENTRY_BYTES +
            frame.ackedMessageIds.size * ProtocolConstants.MESSAGE_ID_BYTES
        if (totalBytes > maxSummaryBytes || totalBytes > SyncConstants.HARD_MAX_SUMMARY_BYTES) {
            throw SyncProtocolException("Ozet vektor boyutu siniri asti: $totalBytes > $maxSummaryBytes")
        }
        val buf = ByteBuffer.allocate(totalBytes).order(ByteOrder.BIG_ENDIAN)
        buf.put(SyncConstants.MAGIC_0)
        buf.put(SyncConstants.MAGIC_1)
        buf.put(SyncConstants.SYNC_VERSION.toByte())
        buf.put(SyncConstants.FRAME_SUMMARY_VECTOR.toByte())
        buf.putShort(frame.pageIndex.toShort())
        buf.putShort(frame.totalPages.toShort())
        buf.put(frame.entries.size.toByte())
        buf.put(frame.ackedMessageIds.size.toByte())
        for (e in frame.entries) {
            buf.put(e.messageId)
            buf.put(e.seq.toByte())
            buf.put(e.hopCount.toByte())
            var flags = 0
            if (e.isTombstone) flags = flags or SyncConstants.SUMMARY_FLAG_TOMBSTONE
            if (e.hasServerAck) flags = flags or SyncConstants.SUMMARY_FLAG_HAS_SERVER_ACK
            buf.put(flags.toByte())
        }
        for (ackId in frame.ackedMessageIds) {
            buf.put(ackId)
        }
        return buf.array()
    }

    fun decodeSummary(
        bytes: ByteArray,
        maxSummaryBytes: Int = SyncConstants.DEFAULT_MAX_SUMMARY_BYTES
    ): SummaryVectorFrame {
        if (bytes.size < SyncConstants.SUMMARY_HEADER_BYTES) {
            throw SyncProtocolException("Ozet cercevesi cok kisa: ${bytes.size}")
        }
        if (bytes.size > maxSummaryBytes || bytes.size > SyncConstants.HARD_MAX_SUMMARY_BYTES) {
            throw SyncProtocolException("Ozet cercevesi boyut sinirini asti: ${bytes.size} > $maxSummaryBytes")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        checkCommonHeader(buf, SyncConstants.FRAME_SUMMARY_VECTOR)
        val pageIndex = buf.short.toInt() and 0xFFFF
        val totalPages = buf.short.toInt() and 0xFFFF
        val entryCount = buf.get().toInt() and 0xFF
        val ackCount = buf.get().toInt() and 0xFF

        if (entryCount > SyncConstants.MAX_SUMMARY_ENTRIES) {
            throw SyncProtocolException("Ozet entryCount sinir disi: $entryCount")
        }
        if (ackCount > SyncConstants.MAX_SUMMARY_ACKS) {
            throw SyncProtocolException("Ozet ackCount sinir disi: $ackCount")
        }
        val expectedBytes = SyncConstants.SUMMARY_HEADER_BYTES +
            entryCount * SyncConstants.SUMMARY_ENTRY_BYTES +
            ackCount * ProtocolConstants.MESSAGE_ID_BYTES
        if (bytes.size != expectedBytes) {
            throw SyncProtocolException("Ozet boyut uyusmazligi: beklenen=$expectedBytes, gelen=${bytes.size}")
        }

        val entries = ArrayList<SummaryEntry>(entryCount)
        repeat(entryCount) {
            val msgId = ByteArray(16)
            buf.get(msgId)
            val seq = buf.get().toInt() and 0xFF
            val hop = buf.get().toInt() and 0xFF
            val flags = buf.get().toInt() and 0xFF
            if ((flags and SyncConstants.SUMMARY_FLAGS_ALLOWED_MASK.inv()) != 0) {
                throw SyncProtocolException("Ayrilmis ozet bayrak bitleri set: 0x${flags.toString(16)}")
            }
            entries += SummaryEntry(
                messageId = msgId,
                seq = seq,
                hopCount = hop,
                isTombstone = (flags and SyncConstants.SUMMARY_FLAG_TOMBSTONE) != 0,
                hasServerAck = (flags and SyncConstants.SUMMARY_FLAG_HAS_SERVER_ACK) != 0
            )
        }
        val acks = ArrayList<ByteArray>(ackCount)
        repeat(ackCount) {
            val ackId = ByteArray(16)
            buf.get(ackId)
            acks += ackId
        }
        return SummaryVectorFrame(pageIndex, totalPages, entries, acks)
    }

    fun encodeTransfer(
        frame: TransferFrame,
        maxTransferBytes: Int = SyncConstants.DEFAULT_MAX_TRANSFER_BYTES
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(SyncConstants.MAGIC_0.toInt())
        out.write(SyncConstants.MAGIC_1.toInt())
        out.write(SyncConstants.SYNC_VERSION)
        out.write(SyncConstants.FRAME_TRANSFER)
        out.write(if (frame.multiHopEnabled) SyncConstants.TRANSFER_FLAG_MULTI_HOP else 0)
        out.write(frame.records.size)
        out.write(frame.serverAcks.size)

        for (r in frame.records) {
            out.write(r.hopCount)
            out.write(r.batteryPercent ?: SyncConstants.BATTERY_UNKNOWN)
            out.write((r.sightingCount ushr 8) and 0xFF)
            out.write(r.sightingCount and 0xFF)
            out.write(if (r.isTombstone) 1 else 0)
            out.write((r.sourcePayload.size ushr 8) and 0xFF)
            out.write(r.sourcePayload.size and 0xFF)
            out.write(r.sourcePayload)
            out.write(r.carrierDeviceId)
            writeUint32(out, r.carrierHopTimestampSec)
            out.write(r.carrierSig)
        }
        for (ack in frame.serverAcks) {
            out.write(ack.messageId)
            writeUint32(out, ack.ackedAtEpochSec)
            out.write(ack.serverSig)
        }
        val bytes = out.toByteArray()
        if (bytes.size > maxTransferBytes) {
            throw SyncProtocolException("Aktarim cercevesi butceyi asti: ${bytes.size} > $maxTransferBytes")
        }
        return bytes
    }

    fun decodeTransfer(
        bytes: ByteArray,
        maxTransferBytes: Int = SyncConstants.DEFAULT_MAX_TRANSFER_BYTES,
        maxHopAllowed: Int = SyncConstants.DEFAULT_TTL_HOP
    ): TransferFrame {
        if (bytes.size < SyncConstants.TRANSFER_HEADER_BYTES) {
            throw SyncProtocolException("Aktarim cercevesi cok kisa: ${bytes.size}")
        }
        if (bytes.size > maxTransferBytes) {
            throw SyncProtocolException("Aktarim cercevesi boyut sinirini asti: ${bytes.size} > $maxTransferBytes")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        checkCommonHeader(buf, SyncConstants.FRAME_TRANSFER)
        val flags = buf.get().toInt() and 0xFF
        if ((flags and SyncConstants.TRANSFER_FLAGS_ALLOWED_MASK.inv()) != 0) {
            throw SyncProtocolException("Ayrilmis aktarim bayrak bitleri set: 0x${flags.toString(16)}")
        }
        val multiHopEnabled = (flags and SyncConstants.TRANSFER_FLAG_MULTI_HOP) != 0
        val effectiveMaxHop = if (multiHopEnabled) maxHopAllowed else 1
        val recordCount = buf.get().toInt() and 0xFF
        val ackCount = buf.get().toInt() and 0xFF
        if (recordCount > SyncConstants.MAX_TRANSFER_RECORDS) {
            throw SyncProtocolException("recordCount siniri asildi: $recordCount")
        }
        if (ackCount > SyncConstants.MAX_TRANSFER_ACKS) {
            throw SyncProtocolException("ackCount siniri asildi: $ackCount")
        }

        val records = ArrayList<SyncTransferRecord>(recordCount)
        repeat(recordCount) {
            if (buf.remaining() < 7) throw SyncProtocolException("Kayit ustbilgisi kesik")
            val hopCount = buf.get().toInt() and 0xFF
            if (hopCount > effectiveMaxHop) {
                throw SyncProtocolException("hopCount siniri asildi: $hopCount > $effectiveMaxHop")
            }
            val battRaw = buf.get().toInt() and 0xFF
            val batt = when {
                battRaw == SyncConstants.BATTERY_UNKNOWN -> null
                battRaw in 0..100 -> battRaw
                else -> throw SyncProtocolException("Gecersiz pil degeri: $battRaw")
            }
            val sightingCount = buf.short.toInt() and 0xFFFF
            val tombRaw = buf.get().toInt() and 0xFF
            if (tombRaw != 0 && tombRaw != 1) {
                throw SyncProtocolException("Gecersiz is_tombstone degeri: $tombRaw")
            }
            val payloadLen = buf.short.toInt() and 0xFFFF
            if (payloadLen !in 129..ProtocolConstants.FULL_PACKET_MAX_BYTES) {
                throw SyncProtocolException("Gecersiz source_payload_len: $payloadLen")
            }
            if (buf.remaining() < payloadLen + 8 + 4 + 64) {
                throw SyncProtocolException("Kayit govdesi kesik")
            }
            val payload = ByteArray(payloadLen)
            buf.get(payload)
            val carrierId = ByteArray(8)
            buf.get(carrierId)
            val hopTs = buf.int.toLong() and 0xFFFFFFFFL
            val carrierSig = ByteArray(64)
            buf.get(carrierSig)
            records += SyncTransferRecord(
                hopCount = hopCount,
                batteryPercent = batt,
                sightingCount = sightingCount,
                isTombstone = tombRaw == 1,
                sourcePayload = payload,
                carrierDeviceId = carrierId,
                carrierHopTimestampSec = hopTs,
                carrierSig = carrierSig
            )
        }

        val acks = ArrayList<SignedServerAck>(ackCount)
        repeat(ackCount) {
            if (buf.remaining() < SyncConstants.SERVER_ACK_BYTES) {
                throw SyncProtocolException("Server ACK kesik")
            }
            val msgId = ByteArray(16)
            buf.get(msgId)
            val ackTs = buf.int.toLong() and 0xFFFFFFFFL
            val sig = ByteArray(64)
            buf.get(sig)
            acks += SignedServerAck(msgId, ackTs, sig)
        }

        if (buf.hasRemaining()) {
            throw SyncProtocolException("Cerceve sonunda artakalan ${buf.remaining()} bayt reddedildi")
        }
        return TransferFrame(multiHopEnabled, records, acks)
    }

    private fun checkCommonHeader(buf: ByteBuffer, expectedType: Int) {
        val m0 = buf.get()
        val m1 = buf.get()
        if (m0 != SyncConstants.MAGIC_0 || m1 != SyncConstants.MAGIC_1) {
            throw SyncProtocolException("Gecersiz SYNC magic")
        }
        val ver = buf.get().toInt() and 0xFF
        if (ver != SyncConstants.SYNC_VERSION) {
            throw SyncProtocolException("Desteklenmeyen SYNC surumu: $ver")
        }
        val type = buf.get().toInt() and 0xFF
        if (type != expectedType) {
            throw SyncProtocolException("Beklenen cerceve tipi $expectedType, gelen $type")
        }
    }

    private fun writeUint32(out: ByteArrayOutputStream, value: Long) {
        out.write(((value ushr 24) and 0xFF).toInt())
        out.write(((value ushr 16) and 0xFF).toInt())
        out.write(((value ushr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
