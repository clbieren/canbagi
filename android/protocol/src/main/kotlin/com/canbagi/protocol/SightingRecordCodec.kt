package com.canbagi.protocol

import java.nio.ByteBuffer
import kotlin.math.roundToLong

enum class BlePhyType(val code: Int) {
    LE_1M(0),
    LE_2M(1),
    LE_CODED(2),
    UNKNOWN(3);

    companion object {
        fun fromCode(code: Int): BlePhyType = entries.firstOrNull { it.code == code }
            ?: throw ProtocolException("Geçersiz PHY kodu: $code")
    }
}

sealed class SightingTarget {
    data class ByTempKey(val tempKey: SightingTempKey) : SightingTarget()
    data class ByMessageId(val messageId: ByteArray) : SightingTarget() {
        init {
            if (messageId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
                throw ProtocolException("message_id ${ProtocolConstants.MESSAGE_ID_BYTES} bayt olmalıdır")
            }
        }

        override fun equals(other: Any?): Boolean =
            this === other || (other is ByMessageId && messageId.contentEquals(other.messageId))

        override fun hashCode(): Int = messageId.contentHashCode()
    }
}

data class ObserverLocationFix(
    val location: GeoPoint,
    val accuracyMeters: Int?,
    val fixAgeSeconds: Int?
) {
    init {
        if (accuracyMeters != null && accuracyMeters !in 0..65_534) {
            throw ProtocolException("observer accuracyMeters 0..65534 aralığında olmalıdır: $accuracyMeters")
        }
        if (fixAgeSeconds != null && fixAgeSeconds !in 0..65_534) {
            throw ProtocolException("observer fixAgeSeconds 0..65534 aralığında olmalıdır: $fixAgeSeconds")
        }
    }
}

/**
 * SightingRecord v1 kanonik gözlem kaydı (bkz. docs/PROTOCOL_V1_1.md Bölüm 4).
 * Mutlak saat YOKTUR; RSSI'dan mesafe hesaplanmaz; [carrierHopCount] imza DIŞINDADIR.
 */
data class SightingRecord(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val isTest: Boolean,
    val observerDeviceId: ByteArray,
    val target: SightingTarget,
    val rssiAvgDbm: Int,
    val rssiMaxDbm: Int,
    val rssiSampleCount: Int,
    val phy: BlePhyType,
    val observerLocation: ObserverLocationFix?,
    val observationAgeMinutes: Int,
    val carrierHopCount: Int = 0
) {
    init {
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Desteklenmeyen SightingRecord sürümü: $version")
        }
        if (observerDeviceId.size != ProtocolConstants.DEVICE_ID_BYTES) {
            throw ProtocolException("observerDeviceId ${ProtocolConstants.DEVICE_ID_BYTES} bayt olmalıdır")
        }
        if (rssiAvgDbm !in -127..0 || rssiMaxDbm !in -127..0) {
            throw ProtocolException("RSSI değerleri -127..0 dBm aralığında olmalıdır: avg=$rssiAvgDbm max=$rssiMaxDbm")
        }
        if (rssiAvgDbm > rssiMaxDbm) {
            throw ProtocolException("rssiAvgDbm ($rssiAvgDbm) > rssiMaxDbm ($rssiMaxDbm) olamaz")
        }
        if (rssiSampleCount !in 1..65_535) {
            throw ProtocolException("rssiSampleCount 1..65535 aralığında olmalıdır: $rssiSampleCount")
        }
        if (observationAgeMinutes !in ProtocolConstants.AGE_MIN_LOWER..ProtocolConstants.AGE_MIN_UPPER) {
            throw ProtocolException("observationAgeMinutes 0..65535 aralığında olmalıdır: $observationAgeMinutes")
        }
        if (carrierHopCount !in 0..255) {
            throw ProtocolException("carrierHopCount 0..255 aralığında olmalıdır: $carrierHopCount")
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SightingRecord) return false
        return version == other.version &&
            isTest == other.isTest &&
            observerDeviceId.contentEquals(other.observerDeviceId) &&
            target == other.target &&
            rssiAvgDbm == other.rssiAvgDbm &&
            rssiMaxDbm == other.rssiMaxDbm &&
            rssiSampleCount == other.rssiSampleCount &&
            phy == other.phy &&
            observerLocation == other.observerLocation &&
            observationAgeMinutes == other.observationAgeMinutes &&
            carrierHopCount == other.carrierHopCount
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + isTest.hashCode()
        result = 31 * result + observerDeviceId.contentHashCode()
        result = 31 * result + target.hashCode()
        result = 31 * result + rssiAvgDbm
        result = 31 * result + rssiMaxDbm
        result = 31 * result + rssiSampleCount
        result = 31 * result + phy.hashCode()
        result = 31 * result + (observerLocation?.hashCode() ?: 0)
        result = 31 * result + observationAgeMinutes
        result = 31 * result + carrierHopCount
        return result
    }
}

object SightingRecordCodec {
    private const val FLAG_IS_TEST = 1 shl 0
    private const val FLAG_HAS_MESSAGE_ID = 1 shl 1
    private const val FLAG_HAS_OBSERVER_LOC = 1 shl 2
    private const val RESERVED_MASK = 0xE0
    private const val MICRODEGREE_SCALE = 1_000_000.0
    private const val OBSERVER_LOC_BYTES = 12
    private const val TARGET_TEMP_KEY_BYTES = 5
    private const val TARGET_MSG_ID_BYTES = 16
    private const val BASE_CANONICAL_BYTES = 1 + 1 + 8 + 4 + 2 // ver + flags + devId + rssi(4) + age(2) = 16
    private const val TRAILER_BYTES = ProtocolConstants.ECDSA_RAW_SIG_BYTES + 1 // 64B sig + 1B hop

    fun encode(record: SightingRecord, observerSigner: PacketSigner): ByteArray {
        val expectedObserverId = DeviceIdDeriver.derive(observerSigner.publicKeyX509())
        if (!expectedObserverId.contentEquals(record.observerDeviceId)) {
            throw ProtocolException("observerDeviceId değeri SHA-256(observerPublicKey)[0..7] ile uyuşmuyor")
        }

        val targetLen = when (record.target) {
            is SightingTarget.ByTempKey -> TARGET_TEMP_KEY_BYTES
            is SightingTarget.ByMessageId -> TARGET_MSG_ID_BYTES
        }
        val locLen = if (record.observerLocation != null) OBSERVER_LOC_BYTES else 0
        val canonicalLen = BASE_CANONICAL_BYTES + targetLen + locLen
        val totalLen = canonicalLen + TRAILER_BYTES

        val buf = ByteBuffer.allocate(totalLen)
        buf.put(record.version.toByte())

        var flags = (record.phy.code and 0x03) shl 3
        if (record.isTest) flags = flags or FLAG_IS_TEST
        if (record.target is SightingTarget.ByMessageId) flags = flags or FLAG_HAS_MESSAGE_ID
        if (record.observerLocation != null) flags = flags or FLAG_HAS_OBSERVER_LOC
        buf.put(flags.toByte())

        buf.put(record.observerDeviceId)
        when (val t = record.target) {
            is SightingTarget.ByTempKey -> {
                buf.put(t.tempKey.kisaId)
                buf.put((t.tempKey.seq and 0xFF).toByte())
            }
            is SightingTarget.ByMessageId -> buf.put(t.messageId)
        }

        buf.put(record.rssiAvgDbm.toByte())
        buf.put(record.rssiMaxDbm.toByte())
        buf.putShort((record.rssiSampleCount and 0xFFFF).toShort())
        buf.putShort((record.observationAgeMinutes and 0xFFFF).toShort())

        record.observerLocation?.let { obs ->
            buf.putInt((obs.location.latitude * MICRODEGREE_SCALE).roundToLong().toInt())
            buf.putInt((obs.location.longitude * MICRODEGREE_SCALE).roundToLong().toInt())
            buf.putShort((obs.accuracyMeters ?: ProtocolConstants.ACCURACY_UNKNOWN).toShort())
            buf.putShort((obs.fixAgeSeconds ?: ProtocolConstants.ACCURACY_UNKNOWN).toShort())
        }

        val raw = buf.array()
        val canonicalBytes = raw.copyOfRange(0, canonicalLen)
        val rawSig = observerSigner.sign(canonicalBytes)
        if (rawSig.size != ProtocolConstants.ECDSA_RAW_SIG_BYTES) {
            throw ProtocolException("ECDSA imzası 64 bayt olmalıdır")
        }
        buf.put(rawSig)
        // Taşıyıcı hop sayısı İMZA DIŞINDA eklenir
        buf.put((record.carrierHopCount and 0xFF).toByte())
        return raw
    }

    fun decode(
        bytes: ByteArray,
        verifier: PacketVerifier? = null,
        observerPublicKeyX509: ByteArray? = null
    ): SightingRecord {
        if (bytes.size < BASE_CANONICAL_BYTES + TARGET_TEMP_KEY_BYTES + TRAILER_BYTES) {
            throw ProtocolException("SightingRecord çok kısa: ${bytes.size} bayt")
        }
        val buf = ByteBuffer.wrap(bytes)
        val version = buf.get().toInt() and 0xFF
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Desteklenmeyen SightingRecord sürümü: $version")
        }
        val flags = buf.get().toInt() and 0xFF
        if ((flags and RESERVED_MASK) != 0) {
            throw ProtocolException("SightingRecord ayrılmış bayrak bitleri (5..7) 0 olmalıdır")
        }
        val isTest = (flags and FLAG_IS_TEST) != 0
        val hasMessageId = (flags and FLAG_HAS_MESSAGE_ID) != 0
        val hasObserverLoc = (flags and FLAG_HAS_OBSERVER_LOC) != 0
        val phy = BlePhyType.fromCode((flags ushr 3) and 0x03)

        val targetLen = if (hasMessageId) TARGET_MSG_ID_BYTES else TARGET_TEMP_KEY_BYTES
        val locLen = if (hasObserverLoc) OBSERVER_LOC_BYTES else 0
        val canonicalLen = BASE_CANONICAL_BYTES + targetLen + locLen
        val expectedLen = canonicalLen + TRAILER_BYTES
        if (bytes.size != expectedLen) {
            throw ProtocolException("SightingRecord uzunluk uyuşmazlığı: beklenen=$expectedLen, gelen=${bytes.size}")
        }

        val observerDeviceId = ByteArray(ProtocolConstants.DEVICE_ID_BYTES).also { buf.get(it) }
        val target: SightingTarget = if (hasMessageId) {
            SightingTarget.ByMessageId(ByteArray(ProtocolConstants.MESSAGE_ID_BYTES).also { buf.get(it) })
        } else {
            val kisaId = ByteArray(ProtocolConstants.KISA_ID_BYTES).also { buf.get(it) }
            val seq = buf.get().toInt() and 0xFF
            SightingTarget.ByTempKey(SightingTempKey(kisaId, seq))
        }

        val rssiAvg = buf.get().toInt() // signed int8
        val rssiMax = buf.get().toInt() // signed int8
        val sampleCount = buf.short.toInt() and 0xFFFF
        val ageMin = buf.short.toInt() and 0xFFFF

        val observerLocation = if (hasObserverLoc) {
            val lat = buf.int / MICRODEGREE_SCALE
            val lon = buf.int / MICRODEGREE_SCALE
            val accRaw = buf.short.toInt() and 0xFFFF
            val fixAgeRaw = buf.short.toInt() and 0xFFFF
            ObserverLocationFix(
                location = GeoPoint(lat, lon),
                accuracyMeters = if (accRaw == ProtocolConstants.ACCURACY_UNKNOWN) null else accRaw,
                fixAgeSeconds = if (fixAgeRaw == ProtocolConstants.ACCURACY_UNKNOWN) null else fixAgeRaw
            )
        } else {
            null
        }

        val rawSig = ByteArray(ProtocolConstants.ECDSA_RAW_SIG_BYTES).also { buf.get(it) }
        val hopCount = buf.get().toInt() and 0xFF

        if (verifier != null || observerPublicKeyX509 != null) {
            if (verifier == null || observerPublicKeyX509 == null) {
                throw ProtocolException("İmza doğrulaması için hem verifier hem observerPublicKeyX509 verilmelidir")
            }
            if (!DeviceIdDeriver.matches(observerPublicKeyX509, observerDeviceId)) {
                throw ProtocolException("observerDeviceId alanı SHA-256(observerPublicKey)[0..7] ile uyuşmuyor")
            }
            val canonicalBytes = bytes.copyOfRange(0, canonicalLen)
            if (!verifier.verify(canonicalBytes, rawSig, observerPublicKeyX509)) {
                throw ProtocolException("SightingRecord ECDSA imzası doğrulanamadı")
            }
        }

        return SightingRecord(
            version = version,
            isTest = isTest,
            observerDeviceId = observerDeviceId,
            target = target,
            rssiAvgDbm = rssiAvg,
            rssiMaxDbm = rssiMax,
            rssiSampleCount = sampleCount,
            phy = phy,
            observerLocation = observerLocation,
            observationAgeMinutes = ageMin,
            carrierHopCount = hopCount
        )
    }

    /**
     * Taşıyıcı hop sayısını ECDSA imzasını BOZMADAN artırır.
     */
    fun withIncrementedHopCount(rawBytes: ByteArray): ByteArray {
        if (rawBytes.isEmpty()) throw ProtocolException("Boş SightingRecord")
        val copy = rawBytes.copyOf()
        val current = copy[copy.lastIndex].toInt() and 0xFF
        if (current >= 255) throw ProtocolException("carrierHopCount taşması (>255)")
        copy[copy.lastIndex] = (current + 1).toByte()
        return copy
    }
}
