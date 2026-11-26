package com.canbagi.protocol

import kotlin.math.floor

/**
 * ADR-005: Konum gizliliği politikası.
 * Test/geliştirme varsayılanı PRECISE_PLAIN; üretim varsayılanı KVKK değerlendirmesi sonrası kesinleşir.
 */
enum class LocationPrivacyMode {
    PRECISE_PLAIN,
    COARSE_PLAIN_PRECISE_SEALED
}

enum class TlvType(val code: Int) {
    BARO_DELTA(ProtocolConstants.TLV_TYPE_BARO_DELTA),
    STEP_COUNT(ProtocolConstants.TLV_TYPE_STEP_COUNT),
    WIFI_FINGERPRINT(ProtocolConstants.TLV_TYPE_WIFI_FINGERPRINT),
    CELL_ID(ProtocolConstants.TLV_TYPE_CELL_ID),
    UNREGISTERED_PUBKEY(ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY);

    companion object {
        fun fromCodeOrNull(code: Int): TlvType? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Tam Paket isteğe bağlı TLV genişleme kaydı ([type: 1B][len: 1B][value: len B]).
 */
data class TlvEntry(
    val type: Int,
    val value: ByteArray
) {
    init {
        if (type !in 0..255) {
            throw ProtocolException("TLV tipi 0..255 aralığında olmalıdır: $type")
        }
        if (value.size > 255) {
            throw ProtocolException("TLV değer uzunluğu 255 baytı aşamaz: ${value.size}")
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TlvEntry) return false
        return type == other.type && value.contentEquals(other.value)
    }

    override fun hashCode(): Int = 31 * type + value.contentHashCode()
}

data class GeoPoint(
    val latitude: Double,
    val longitude: Double
) {
    init {
        if (!latitude.isFinite() || latitude < -90.0 || latitude > 90.0) {
            throw ProtocolException("Geçersiz enlem (latitude): $latitude")
        }
        if (!longitude.isFinite() || longitude < -180.0 || longitude > 180.0) {
            throw ProtocolException("Geçersiz boylam (longitude): $longitude")
        }
    }

    /**
     * Kaba konum ızgarasına (~110 m, 0.001 derece — v1.1) taban (floor) ile yuvarlar.
     * Negatif koordinatlarda sıfıra kesme (truncate) yerine aşağı ızgaraya yuvarlar.
     */
    fun toCoarse(): GeoPoint {
        val factor = 1.0 / ProtocolConstants.COARSE_GRID_DEGREES
        val coarseLat = (floor(latitude * factor) / factor).coerceIn(-90.0, 90.0)
        val coarseLon = (floor(longitude * factor) / factor).coerceIn(-180.0, 180.0)
        return GeoPoint(coarseLat, coarseLon)
    }
}

/**
 * ADR-004: Tam paket çekilemediğinde sighting kaydının geçici anahtarı (kisa_id, seq).
 */
class SightingTempKey(
    kisaId: ByteArray,
    val seq: Int
) {
    val kisaId: ByteArray = kisaId.copyOf()

    init {
        if (this.kisaId.size != ProtocolConstants.KISA_ID_BYTES) {
            throw ProtocolException("kisa_id ${ProtocolConstants.KISA_ID_BYTES} bayt olmalıdır, gelen: ${this.kisaId.size}")
        }
        if (seq !in ProtocolConstants.SEQ_MIN..ProtocolConstants.SEQ_MAX) {
            throw ProtocolException("seq 0..255 aralığında olmalıdır, gelen: $seq")
        }
    }

    fun kisaIdHex(): String = kisaId.joinToString("") { "%02x".format(it) }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SightingTempKey) return false
        return seq == other.seq && kisaId.contentEquals(other.kisaId)
    }

    override fun hashCode(): Int {
        var result = kisaId.contentHashCode()
        result = 31 * result + seq
        return result
    }

    override fun toString(): String = "SightingTempKey(kisaId=${kisaIdHex()}, seq=$seq)"
}

/**
 * Mini-Beacon v1.1 modeli (urgency kaldırıldı; peopleCount 4-bit, battery 4-bit %6 adım, accuracyMeters 1B log).
 */
data class MiniBeacon(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val isTest: Boolean,
    val peopleCount: Int?, // 0..14 veya null (15=bilinmiyor)
    val batteryPercent: Int?, // 0..100 (6%'lık adıma nicemlenir) veya null (15=bilinmiyor)
    val accuracyMeters: Int?, // 1..10000 m (log ölçek) veya null (0xFF=bilinmiyor)
    val kisaId: ByteArray,
    val seq: Int,
    val ageMinutes: Int,
    val location: GeoPoint?,
    val isCoarseLocation: Boolean = false,
    val fullPacketAvailable: Boolean = false
) {
    init {
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Desteklenmeyen protokol sürümü: $version")
        }
        if (peopleCount != null && peopleCount !in 0..ProtocolConstants.MINI_PEOPLE_MAX) {
            throw ProtocolException("Mini-Beacon peopleCount 0..14 aralığında olmalıdır: $peopleCount")
        }
        if (batteryPercent != null && batteryPercent !in 0..100) {
            throw ProtocolException("batteryPercent 0..100 aralığında olmalıdır: $batteryPercent")
        }
        if (accuracyMeters != null && accuracyMeters < 0) {
            throw ProtocolException("accuracyMeters negatif olamaz: $accuracyMeters")
        }
        if (kisaId.size != ProtocolConstants.KISA_ID_BYTES) {
            throw ProtocolException("kisa_id ${ProtocolConstants.KISA_ID_BYTES} bayt olmalıdır")
        }
        if (seq !in ProtocolConstants.SEQ_MIN..ProtocolConstants.SEQ_MAX) {
            throw ProtocolException("seq 0..255 aralığında olmalıdır: $seq")
        }
        if (ageMinutes !in ProtocolConstants.AGE_MIN_LOWER..ProtocolConstants.AGE_MIN_UPPER) {
            throw ProtocolException("ageMinutes 0..65535 aralığında olmalıdır: $ageMinutes")
        }
    }

    fun toSightingTempKey(): SightingTempKey = SightingTempKey(kisaId, seq)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MiniBeacon) return false
        return version == other.version &&
            isTest == other.isTest &&
            peopleCount == other.peopleCount &&
            batteryPercent == other.batteryPercent &&
            accuracyMeters == other.accuracyMeters &&
            kisaId.contentEquals(other.kisaId) &&
            seq == other.seq &&
            ageMinutes == other.ageMinutes &&
            location == other.location &&
            isCoarseLocation == other.isCoarseLocation &&
            fullPacketAvailable == other.fullPacketAvailable
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + isTest.hashCode()
        result = 31 * result + (peopleCount ?: -1)
        result = 31 * result + (batteryPercent ?: -1)
        result = 31 * result + (accuracyMeters ?: -1)
        result = 31 * result + kisaId.contentHashCode()
        result = 31 * result + seq
        result = 31 * result + ageMinutes
        result = 31 * result + (location?.hashCode() ?: 0)
        result = 31 * result + isCoarseLocation.hashCode()
        result = 31 * result + fullPacketAvailable.hashCode()
        return result
    }
}

/**
 * Tam Paket v1.1 modeli (device_id 8B, sealedKeyId 1B, TLV genişleme bölümü, <= 200 B).
 *
 * NOT: [createdEpochSecHint] yalnızca İPUCU (HINT) alanıdır; sunucu mutlak zamanı
 * alım zamanından ve [ageMinutes] alanından yeniden kurar.
 */
data class FullPacket(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val isTest: Boolean,
    val deviceId: ByteArray,
    val messageId: ByteArray,
    val kisaId: ByteArray,
    val seq: Int,
    val ageMinutes: Int,
    val createdEpochSecHint: Long,
    val batteryPercent: Int?,
    val plainLocation: GeoPoint?,
    val isCoarsePlain: Boolean,
    val accuracyMeters: Int?,
    val peopleCount: Int?,
    val sealedKeyId: Int = ProtocolConstants.SEALED_KEY_ID_NONE,
    val sealedPreciseLocation: ByteArray = ByteArray(0),
    val note: String = "",
    val tlvs: List<TlvEntry> = emptyList()
) {
    init {
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Desteklenmeyen protokol sürümü: $version")
        }
        if (deviceId.size != ProtocolConstants.DEVICE_ID_BYTES) {
            throw ProtocolException("device_id ${ProtocolConstants.DEVICE_ID_BYTES} bayt olmalıdır")
        }
        if (messageId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
            throw ProtocolException("message_id ${ProtocolConstants.MESSAGE_ID_BYTES} bayt olmalıdır")
        }
        if (kisaId.size != ProtocolConstants.KISA_ID_BYTES) {
            throw ProtocolException("kisa_id ${ProtocolConstants.KISA_ID_BYTES} bayt olmalıdır")
        }
        if (seq !in ProtocolConstants.SEQ_MIN..ProtocolConstants.SEQ_MAX) {
            throw ProtocolException("seq 0..255 aralığında olmalıdır: $seq")
        }
        if (ageMinutes !in ProtocolConstants.AGE_MIN_LOWER..ProtocolConstants.AGE_MIN_UPPER) {
            throw ProtocolException("ageMinutes 0..65535 aralığında olmalıdır: $ageMinutes")
        }
        if (createdEpochSecHint < 0L) {
            throw ProtocolException("createdEpochSecHint negatif olamaz: $createdEpochSecHint")
        }
        if (batteryPercent != null && batteryPercent !in 0..100) {
            throw ProtocolException("batteryPercent 0..100 aralığında olmalıdır: $batteryPercent")
        }
        if (accuracyMeters != null && accuracyMeters !in 0..65_534) {
            throw ProtocolException("accuracyMeters 0..65534 aralığında olmalıdır: $accuracyMeters")
        }
        if (peopleCount != null && peopleCount !in 0..254) {
            throw ProtocolException("peopleCount 0..254 aralığında olmalıdır: $peopleCount")
        }
        if (sealedKeyId !in 0..255) {
            throw ProtocolException("sealedKeyId 0..255 aralığında olmalıdır: $sealedKeyId")
        }
    }

    fun toSightingTempKey(): SightingTempKey = SightingTempKey(kisaId, seq)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FullPacket) return false
        return version == other.version &&
            isTest == other.isTest &&
            deviceId.contentEquals(other.deviceId) &&
            messageId.contentEquals(other.messageId) &&
            kisaId.contentEquals(other.kisaId) &&
            seq == other.seq &&
            ageMinutes == other.ageMinutes &&
            createdEpochSecHint == other.createdEpochSecHint &&
            batteryPercent == other.batteryPercent &&
            plainLocation == other.plainLocation &&
            isCoarsePlain == other.isCoarsePlain &&
            accuracyMeters == other.accuracyMeters &&
            peopleCount == other.peopleCount &&
            sealedKeyId == other.sealedKeyId &&
            sealedPreciseLocation.contentEquals(other.sealedPreciseLocation) &&
            note == other.note &&
            tlvs == other.tlvs
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + isTest.hashCode()
        result = 31 * result + deviceId.contentHashCode()
        result = 31 * result + messageId.contentHashCode()
        result = 31 * result + kisaId.contentHashCode()
        result = 31 * result + seq
        result = 31 * result + ageMinutes
        result = 31 * result + createdEpochSecHint.hashCode()
        result = 31 * result + (batteryPercent ?: -1)
        result = 31 * result + (plainLocation?.hashCode() ?: 0)
        result = 31 * result + isCoarsePlain.hashCode()
        result = 31 * result + (accuracyMeters ?: -1)
        result = 31 * result + (peopleCount ?: -1)
        result = 31 * result + sealedKeyId
        result = 31 * result + sealedPreciseLocation.contentHashCode()
        result = 31 * result + note.hashCode()
        result = 31 * result + tlvs.hashCode()
        return result
    }
}

class ProtocolException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
