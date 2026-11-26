package com.canbagi.app.spike

/**
 * Ham BLE ScanRecord.bytes (AD yapıları: `<len><type><data...>`) ayrıştırıcı.
 * R-03: Android'in otomatik 3 baytlık Flags (0x02, 0x01, <flags>) ekleyip eklemediğini
 * ve toplam aktif reklam uzunluğunu gerçek cihazda kanıtlamak için kullanılır.
 */
data class AdStructure(
    val type: Int,
    val data: ByteArray
) {
    val totalLengthBytes: Int get() = 2 + data.size // 1B length + 1B type + data

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AdStructure) return false
        return type == other.type && data.contentEquals(other.data)
    }

    override fun hashCode(): Int = 31 * type + data.contentHashCode()
}

data class ParsedScanRecord(
    val structures: List<AdStructure>,
    val activeBytesLength: Int,
    val hasFlagsAd: Boolean,
    val flagsAdByteLength: Int,
    val manufacturerCompanyId: Int?,
    val manufacturerPayload: ByteArray?,
    val malformedTruncated: Boolean
) {
    val hasAuto3ByteFlags: Boolean get() = hasFlagsAd && flagsAdByteLength == 3

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedScanRecord) return false
        return structures == other.structures &&
            activeBytesLength == other.activeBytesLength &&
            hasFlagsAd == other.hasFlagsAd &&
            flagsAdByteLength == other.flagsAdByteLength &&
            manufacturerCompanyId == other.manufacturerCompanyId &&
            (manufacturerPayload?.contentEquals(other.manufacturerPayload ?: ByteArray(0))
                ?: (other.manufacturerPayload == null)) &&
            malformedTruncated == other.malformedTruncated
    }

    override fun hashCode(): Int {
        var result = structures.hashCode()
        result = 31 * result + activeBytesLength
        result = 31 * result + hasFlagsAd.hashCode()
        result = 31 * result + flagsAdByteLength
        result = 31 * result + (manufacturerCompanyId ?: -1)
        result = 31 * result + (manufacturerPayload?.contentHashCode() ?: 0)
        result = 31 * result + malformedTruncated.hashCode()
        return result
    }
}

object ScanRecordParser {
    const val AD_TYPE_FLAGS: Int = 0x01
    const val AD_TYPE_MANUFACTURER_DATA: Int = 0xFF

    fun parse(rawBytes: ByteArray): ParsedScanRecord {
        val structures = mutableListOf<AdStructure>()
        var offset = 0
        var malformed = false
        var hasFlags = false
        var flagsLen = 0
        var mfgCompanyId: Int? = null
        var mfgPayload: ByteArray? = null

        while (offset < rawBytes.size) {
            val length = rawBytes[offset].toInt() and 0xFF
            if (length == 0) {
                // BLE AD padding sıfırı: aktif veri bitti
                break
            }
            val end = offset + 1 + length
            if (end > rawBytes.size) {
                malformed = true
                break
            }
            val type = rawBytes[offset + 1].toInt() and 0xFF
            val data = rawBytes.copyOfRange(offset + 2, end)
            structures.add(AdStructure(type = type, data = data))

            if (type == AD_TYPE_FLAGS) {
                hasFlags = true
                flagsLen = 1 + length
            } else if (type == AD_TYPE_MANUFACTURER_DATA && data.size >= 2 && mfgCompanyId == null) {
                // Bluetooth SIG little-endian 16-bit Company ID
                mfgCompanyId = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
                mfgPayload = data.copyOfRange(2, data.size)
            }

            offset = end
        }

        return ParsedScanRecord(
            structures = structures,
            activeBytesLength = offset,
            hasFlagsAd = hasFlags,
            flagsAdByteLength = flagsLen,
            manufacturerCompanyId = mfgCompanyId,
            manufacturerPayload = mfgPayload,
            malformedTruncated = malformed
        )
    }

    fun toHexPrefix(bytes: ByteArray, maxBytes: Int = 31): String {
        val count = minOf(bytes.size, maxBytes)
        return (0 until count).joinToString(" ") { "%02X".format(bytes[it]) }
    }
}
