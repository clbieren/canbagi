package com.canbagi.protocol

import kotlin.math.roundToInt

/**
 * ADR-005: Konum gizliliği politikası.
 * Test/geliştirme varsayılanı PRECISE_PLAIN; üretim varsayılanı KVKK değerlendirmesi sonrası kesinleşir.
 */
enum class LocationPrivacyMode {
    PRECISE_PLAIN,
    COARSE_PLAIN_PRECISE_SEALED
}

enum class UrgencyLevel(val code: Int) {
    SOS_GENERAL(0),
    TRAPPED(1),
    INJURED(2),
    MEDICAL(3),
    WATER_FOOD(4),
    OK_CHECKIN(5),
    RESERVED_6(6),
    RESERVED_7(7);

    companion object {
        fun fromCode(code: Int): UrgencyLevel {
            return entries.firstOrNull { it.code == code }
                ?: throw ProtocolException("Geçersiz aciliyet kodu: $code")
        }
    }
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
     * Kaba konum ızgarasına (~1.1 km, 0.01 derece) yuvarlar.
     * COARSE_PLAIN_PRECISE_SEALED modunda açık alana yazılacak koordinat buradan geçer.
     */
    fun toCoarse(): GeoPoint {
        val factor = 1.0 / ProtocolConstants.COARSE_GRID_DEGREES
        val coarseLat = ((latitude * factor).roundToInt() / factor).coerceIn(-90.0, 90.0)
        val coarseLon = ((longitude * factor).roundToInt() / factor).coerceIn(-180.0, 180.0)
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

data class MiniBeacon(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val isTest: Boolean,
    val urgency: UrgencyLevel,
    val batteryPercent: Int?, // 0..100 veya null (bilinmiyor)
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
        if (kisaId.size != ProtocolConstants.KISA_ID_BYTES) {
            throw ProtocolException("kisa_id ${ProtocolConstants.KISA_ID_BYTES} bayt olmalıdır")
        }
        if (seq !in ProtocolConstants.SEQ_MIN..ProtocolConstants.SEQ_MAX) {
            throw ProtocolException("seq 0..255 aralığında olmalıdır: $seq")
        }
        if (ageMinutes !in ProtocolConstants.AGE_MIN_LOWER..ProtocolConstants.AGE_MIN_UPPER) {
            throw ProtocolException("ageMinutes 0..65535 aralığında olmalıdır: $ageMinutes")
        }
        if (batteryPercent != null && batteryPercent !in 0..100) {
            throw ProtocolException("batteryPercent 0..100 aralığında olmalıdır: $batteryPercent")
        }
    }

    fun toSightingTempKey(): SightingTempKey = SightingTempKey(kisaId, seq)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MiniBeacon) return false
        return version == other.version &&
            isTest == other.isTest &&
            urgency == other.urgency &&
            batteryPercent == other.batteryPercent &&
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
        result = 31 * result + urgency.hashCode()
        result = 31 * result + (batteryPercent ?: -1)
        result = 31 * result + kisaId.contentHashCode()
        result = 31 * result + seq
        result = 31 * result + ageMinutes
        result = 31 * result + (location?.hashCode() ?: 0)
        result = 31 * result + isCoarseLocation.hashCode()
        result = 31 * result + fullPacketAvailable.hashCode()
        return result
    }
}

data class FullPacket(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val isTest: Boolean,
    val urgency: UrgencyLevel,
    val messageId: ByteArray,
    val kisaId: ByteArray,
    val seq: Int,
    val ageMinutes: Int,
    val createdEpochSec: Long,
    val batteryPercent: Int?,
    val plainLocation: GeoPoint?,
    val isCoarsePlain: Boolean,
    val accuracyMeters: Int?,
    val peopleCount: Int?,
    val sealedPreciseLocation: ByteArray = ByteArray(0),
    val note: String = ""
) {
    init {
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Desteklenmeyen protokol sürümü: $version")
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
        if (createdEpochSec < 0L) {
            throw ProtocolException("createdEpochSec negatif olamaz: $createdEpochSec")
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
    }

    fun toSightingTempKey(): SightingTempKey = SightingTempKey(kisaId, seq)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FullPacket) return false
        return version == other.version &&
            isTest == other.isTest &&
            urgency == other.urgency &&
            messageId.contentEquals(other.messageId) &&
            kisaId.contentEquals(other.kisaId) &&
            seq == other.seq &&
            ageMinutes == other.ageMinutes &&
            createdEpochSec == other.createdEpochSec &&
            batteryPercent == other.batteryPercent &&
            plainLocation == other.plainLocation &&
            isCoarsePlain == other.isCoarsePlain &&
            accuracyMeters == other.accuracyMeters &&
            peopleCount == other.peopleCount &&
            sealedPreciseLocation.contentEquals(other.sealedPreciseLocation) &&
            note == other.note
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + isTest.hashCode()
        result = 31 * result + urgency.hashCode()
        result = 31 * result + messageId.contentHashCode()
        result = 31 * result + kisaId.contentHashCode()
        result = 31 * result + seq
        result = 31 * result + ageMinutes
        result = 31 * result + createdEpochSec.hashCode()
        result = 31 * result + (batteryPercent ?: -1)
        result = 31 * result + (plainLocation?.hashCode() ?: 0)
        result = 31 * result + isCoarsePlain.hashCode()
        result = 31 * result + (accuracyMeters ?: -1)
        result = 31 * result + (peopleCount ?: -1)
        result = 31 * result + sealedPreciseLocation.contentHashCode()
        result = 31 * result + note.hashCode()
        return result
    }
}

class ProtocolException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
