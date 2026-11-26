package com.canbagi.protocol

import kotlin.math.roundToInt

/**
 * Mini-Beacon v1.1 ikili kodlayıcı / çözücü (20 B üretici verisi, 3 B Flags ile toplam 27 B <= 31 B).
 *
 * Bayt düzeni (20 B, Big-Endian):
 *  0      : version_flags (üst 4 bit: sürüm=1; alt 4 bit: bit0=TEST, bit1=HAS_LOC, bit2=COARSE, bit3=FULL_AVAIL)
 *  1      : people_battery (üst 4 bit: people 0..14, 15=yok; alt 4 bit: pil %6 adım 0..14, 15=yok)
 *  2      : accuracy_log (1 B, log ölçek 1m..10km, 0xFF=yok)
 *  3..6   : kisa_id (4 B) = HMAC-SHA256(k_cihaz, message_id)[0..3]
 *  7      : seq (1 B, uint8 0..255)
 *  8..9   : age_min (2 B, uint16 BE, 0..65535 dk)
 *  10..12 : lat_e4 (3 B, signed int24 BE, 1e-4 derece ~11m, ADR-009; 0x7FFFFF=yok)
 *  13..15 : lon_e4 (3 B, signed int24 BE, 1e-4 derece ~11m, ADR-009; 0x7FFFFF=yok)
 *  16..19 : hmac_tag (4 B) = HMAC-SHA256(k_cihaz, bytes[0..15])[0..3]
 */
object MiniBeaconCodec {

    fun encode(
        beacon: MiniBeacon,
        deviceKey: ByteArray,
        privacyMode: LocationPrivacyMode = LocationPrivacyMode.PRECISE_PLAIN
    ): ByteArray {
        val effectiveLocation = when {
            beacon.location == null -> null
            privacyMode == LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED -> beacon.location.toCoarse()
            else -> beacon.location
        }
        val effectiveCoarse = when {
            effectiveLocation == null -> false
            privacyMode == LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED -> true
            else -> beacon.isCoarseLocation
        }

        val out = ByteArray(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES)

        var flags = 0
        if (beacon.isTest) flags = flags or ProtocolConstants.FLAG_IS_TEST
        if (effectiveLocation != null) flags = flags or ProtocolConstants.FLAG_HAS_LOCATION
        if (effectiveCoarse) flags = flags or ProtocolConstants.FLAG_IS_COARSE_LOCATION
        if (beacon.fullPacketAvailable) flags = flags or ProtocolConstants.FLAG_FULL_PKT_AVAILABLE
        out[0] = (((beacon.version and 0x0F) shl 4) or (flags and 0x0F)).toByte()

        val peopleNibble = beacon.peopleCount?.coerceIn(0, ProtocolConstants.MINI_PEOPLE_MAX)
            ?: ProtocolConstants.MINI_PEOPLE_UNKNOWN
        val batteryNibble = beacon.batteryPercent?.let {
            (it.toDouble() / ProtocolConstants.MINI_BATTERY_STEP_PERCENT).roundToInt()
                .coerceIn(0, ProtocolConstants.MINI_BATTERY_STEP_MAX)
        } ?: ProtocolConstants.MINI_BATTERY_UNKNOWN
        out[1] = (((peopleNibble and 0x0F) shl 4) or (batteryNibble and 0x0F)).toByte()

        out[2] = AccuracyLogCodec.encode(beacon.accuracyMeters).toByte()

        System.arraycopy(beacon.kisaId, 0, out, 3, ProtocolConstants.KISA_ID_BYTES)
        out[7] = (beacon.seq and 0xFF).toByte()
        out[8] = ((beacon.ageMinutes ushr 8) and 0xFF).toByte()
        out[9] = (beacon.ageMinutes and 0xFF).toByte()

        val latInt24 = effectiveLocation?.let {
            (it.latitude * ProtocolConstants.MINI_COORD_SCALE).roundToInt()
        } ?: ProtocolConstants.MINI_COORD_SENTINEL
        val lonInt24 = effectiveLocation?.let {
            (it.longitude * ProtocolConstants.MINI_COORD_SCALE).roundToInt()
        } ?: ProtocolConstants.MINI_COORD_SENTINEL
        writeInt24BE(out, 10, latInt24)
        writeInt24BE(out, 13, lonInt24)

        val bodyToMac = out.copyOfRange(0, 16)
        val tag = HmacSha256.computeTruncated(deviceKey, bodyToMac, ProtocolConstants.MINI_HMAC_TAG_BYTES)
        System.arraycopy(tag, 0, out, 16, ProtocolConstants.MINI_HMAC_TAG_BYTES)

        return out
    }

    /**
     * Ham 20 baytlık Mini-Beacon v1.1'i çözer.
     * [deviceKey] verilirse 4 baytlık HMAC etiketi doğrulanır; eşleşmezse [ProtocolException] fırlatır.
     */
    fun decode(bytes: ByteArray, deviceKey: ByteArray? = null): MiniBeacon {
        if (bytes.size != ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES) {
            throw ProtocolException(
                "Mini-Beacon tam olarak ${ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES} bayt olmalıdır, gelen: ${bytes.size}"
            )
        }

        if (deviceKey != null) {
            val body = bytes.copyOfRange(0, 16)
            val tag = bytes.copyOfRange(16, 20)
            if (!HmacSha256.verifyTruncated(deviceKey, body, tag)) {
                throw ProtocolException("Mini-Beacon HMAC etiketi doğrulanamadı")
            }
        }

        val vf = bytes[0].toInt() and 0xFF
        val version = (vf ushr 4) and 0x0F
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Desteklenmeyen Mini-Beacon sürümü: $version")
        }
        val flags = vf and 0x0F
        val isTest = (flags and ProtocolConstants.FLAG_IS_TEST) != 0
        val hasLocation = (flags and ProtocolConstants.FLAG_HAS_LOCATION) != 0
        val isCoarse = (flags and ProtocolConstants.FLAG_IS_COARSE_LOCATION) != 0
        val fullAvailable = (flags and ProtocolConstants.FLAG_FULL_PKT_AVAILABLE) != 0

        val pb = bytes[1].toInt() and 0xFF
        val peopleNibble = (pb ushr 4) and 0x0F
        val peopleCount = if (peopleNibble == ProtocolConstants.MINI_PEOPLE_UNKNOWN) null else peopleNibble
        val batteryNibble = pb and 0x0F
        val batteryPercent = if (batteryNibble == ProtocolConstants.MINI_BATTERY_UNKNOWN) {
            null
        } else {
            batteryNibble * ProtocolConstants.MINI_BATTERY_STEP_PERCENT
        }

        val accuracyMeters = AccuracyLogCodec.decode(bytes[2].toInt() and 0xFF)
        val kisaId = bytes.copyOfRange(3, 7)
        val seq = bytes[7].toInt() and 0xFF
        val ageMinutes = ((bytes[8].toInt() and 0xFF) shl 8) or (bytes[9].toInt() and 0xFF)

        val latInt24 = readInt24BE(bytes, 10)
        val lonInt24 = readInt24BE(bytes, 13)
        val location = if (!hasLocation) {
            if (latInt24 != ProtocolConstants.MINI_COORD_SENTINEL || lonInt24 != ProtocolConstants.MINI_COORD_SENTINEL) {
                throw ProtocolException("HAS_LOCATION=0 iken koordinat sentinel değil")
            }
            null
        } else {
            if (latInt24 == ProtocolConstants.MINI_COORD_SENTINEL || lonInt24 == ProtocolConstants.MINI_COORD_SENTINEL) {
                throw ProtocolException("HAS_LOCATION=1 iken koordinat sentinel olamaz")
            }
            GeoPoint(
                latitude = latInt24 / ProtocolConstants.MINI_COORD_SCALE,
                longitude = lonInt24 / ProtocolConstants.MINI_COORD_SCALE
            )
        }

        return MiniBeacon(
            version = version,
            isTest = isTest,
            peopleCount = peopleCount,
            batteryPercent = batteryPercent,
            accuracyMeters = accuracyMeters,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = ageMinutes,
            location = location,
            isCoarseLocation = isCoarse,
            fullPacketAvailable = fullAvailable
        )
    }

    fun calculateLegacyAdvTotalBytes(manufacturerPayloadBytes: Int, includeAutoFlags3B: Boolean): Int {
        if (manufacturerPayloadBytes < 0) {
            throw ProtocolException("Üretici veri uzunluğu negatif olamaz: $manufacturerPayloadBytes")
        }
        val flagsBytes = if (includeAutoFlags3B) ProtocolConstants.LEGACY_AUTO_FLAGS_AD_BYTES else 0
        return flagsBytes +
            ProtocolConstants.LEGACY_AD_HEADER_BYTES +
            ProtocolConstants.COMPANY_ID_BYTES +
            manufacturerPayloadBytes
    }

    fun fitsLegacyAdvLimit(manufacturerPayloadBytes: Int, includeAutoFlags3B: Boolean = true): Boolean {
        return calculateLegacyAdvTotalBytes(manufacturerPayloadBytes, includeAutoFlags3B) <=
            ProtocolConstants.LEGACY_ADV_MAX_BYTES
    }

    private fun writeInt24BE(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = ((value shr 16) and 0xFF).toByte()
        dst[offset + 1] = ((value shr 8) and 0xFF).toByte()
        dst[offset + 2] = (value and 0xFF).toByte()
    }

    private fun readInt24BE(src: ByteArray, offset: Int): Int {
        val raw = ((src[offset].toInt() and 0xFF) shl 16) or
            ((src[offset + 1].toInt() and 0xFF) shl 8) or
            (src[offset + 2].toInt() and 0xFF)
        return if ((raw and 0x80_0000) != 0) raw or -0x100_0000 else raw
    }
}
