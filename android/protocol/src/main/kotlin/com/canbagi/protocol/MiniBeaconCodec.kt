package com.canbagi.protocol

import kotlin.math.roundToInt

/**
 * Mini-Beacon ikili kodlayıcı / çözücü (19 bayt üretici verisi, 3B Flags ile toplam 26 B <= 31 B).
 *
 * Bayt düzeni (19 bayt, Big-Endian):
 *  0      : version_flags (üst 4 bit: sürüm=1; alt 4 bit: bit0=TEST, bit1=HAS_LOC, bit2=COARSE, bit3=FULL_AVAIL)
 *  1      : urgency_battery (üst 3 bit: urgency 0..7; alt 5 bit: pil %5 adımları 0..20, 31=bilinmiyor)
 *  2..5   : kisa_id (4 B) = HMAC-SHA256(k_cihaz, message_id)[0..3]
 *  6      : seq (1 B, uint8 0..255)
 *  7..8   : age_min (2 B, uint16 BE, 0..65535 dakika)
 *  9..11  : lat_e4 (3 B, signed int24 BE, 1e-4 derece; 0x7FFFFF = konum yok)
 *  12..14 : lon_e4 (3 B, signed int24 BE, 1e-4 derece; 0x7FFFFF = konum yok)
 *  15..18 : hmac_tag (4 B) = HMAC-SHA256(k_cihaz, bytes[0..14])[0..3]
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

        val batteryStep = beacon.batteryPercent?.let { (it / 5).coerceIn(0, 20) }
            ?: ProtocolConstants.BATTERY_STEP_UNKNOWN
        out[1] = (((beacon.urgency.code and 0x07) shl 5) or (batteryStep and 0x1F)).toByte()

        System.arraycopy(beacon.kisaId, 0, out, 2, ProtocolConstants.KISA_ID_BYTES)
        out[6] = (beacon.seq and 0xFF).toByte()
        out[7] = ((beacon.ageMinutes ushr 8) and 0xFF).toByte()
        out[8] = (beacon.ageMinutes and 0xFF).toByte()

        val latInt24 = effectiveLocation?.let {
            (it.latitude * ProtocolConstants.MINI_COORD_SCALE).roundToInt()
        } ?: ProtocolConstants.MINI_COORD_SENTINEL
        val lonInt24 = effectiveLocation?.let {
            (it.longitude * ProtocolConstants.MINI_COORD_SCALE).roundToInt()
        } ?: ProtocolConstants.MINI_COORD_SENTINEL
        writeInt24BE(out, 9, latInt24)
        writeInt24BE(out, 12, lonInt24)

        val bodyToMac = out.copyOfRange(0, 15)
        val tag = HmacSha256.computeTruncated(deviceKey, bodyToMac, ProtocolConstants.MINI_HMAC_TAG_BYTES)
        System.arraycopy(tag, 0, out, 15, ProtocolConstants.MINI_HMAC_TAG_BYTES)

        return out
    }

    /**
     * Ham 19 baytlık mini-beacon'ı çözer.
     * [deviceKey] verilirse 4 baytlık HMAC etiketi doğrulanır; eşleşmezse [ProtocolException] fırlatır.
     * Gönüllü cihaz (anahtara sahip olmadan) sighting çıkarmak için [deviceKey] = null geçebilir.
     */
    fun decode(bytes: ByteArray, deviceKey: ByteArray? = null): MiniBeacon {
        if (bytes.size != ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES) {
            throw ProtocolException(
                "Mini-Beacon tam olarak ${ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES} bayt olmalıdır, gelen: ${bytes.size}"
            )
        }

        if (deviceKey != null) {
            val body = bytes.copyOfRange(0, 15)
            val tag = bytes.copyOfRange(15, 19)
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

        val ub = bytes[1].toInt() and 0xFF
        val urgency = UrgencyLevel.fromCode((ub ushr 5) and 0x07)
        val batteryStep = ub and 0x1F
        val batteryPercent = when {
            batteryStep == ProtocolConstants.BATTERY_STEP_UNKNOWN -> null
            batteryStep in 0..20 -> batteryStep * 5
            else -> throw ProtocolException("Geçersiz pil adımı değeri: $batteryStep")
        }

        val kisaId = bytes.copyOfRange(2, 6)
        val seq = bytes[6].toInt() and 0xFF
        val ageMinutes = ((bytes[7].toInt() and 0xFF) shl 8) or (bytes[8].toInt() and 0xFF)

        val latInt24 = readInt24BE(bytes, 9)
        val lonInt24 = readInt24BE(bytes, 12)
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
            urgency = urgency,
            batteryPercent = batteryPercent,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = ageMinutes,
            location = location,
            isCoarseLocation = isCoarse,
            fullPacketAvailable = fullAvailable
        )
    }

    /**
     * BLE Legacy Advertising toplam çerçeve uzunluğunu hesaplar ve 31 B sınırını doğrular.
     */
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
