package com.canbagi.protocol

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * CanBağı Protokol Sözleşmesi v1.1 sabitleri (bkz. docs/PROTOCOL_V1_1.md).
 */
object ProtocolConstants {
    const val PROTOCOL_VERSION: Int = 1

    // BLE Legacy Advertising çerçeve sabitleri
    const val LEGACY_ADV_MAX_BYTES: Int = 31
    const val LEGACY_AUTO_FLAGS_AD_BYTES: Int = 3
    const val LEGACY_AD_HEADER_BYTES: Int = 2 // 1B Length + 1B Type (0xFF)
    const val COMPANY_ID_BYTES: Int = 2
    const val LEGACY_OVERHEAD_WITH_FLAGS_BYTES: Int =
        LEGACY_AUTO_FLAGS_AD_BYTES + LEGACY_AD_HEADER_BYTES + COMPANY_ID_BYTES // 7B

    // Mini-Beacon v1.1: 20 B üretici yükü -> 3 B Flags ile toplam 27 B <= 31 B (4 B pay)
    const val MINI_BEACON_PAYLOAD_BYTES: Int = 20
    const val MINI_BEACON_AD_STRUCT_BYTES: Int =
        LEGACY_AD_HEADER_BYTES + COMPANY_ID_BYTES + MINI_BEACON_PAYLOAD_BYTES // 24B
    const val MINI_BEACON_ON_AIR_WITH_FLAGS_BYTES: Int =
        LEGACY_OVERHEAD_WITH_FLAGS_BYTES + MINI_BEACON_PAYLOAD_BYTES // 27B

    // Kriptografik ve kimlik boyutları
    const val DEVICE_ID_BYTES: Int = 8 // SHA-256(publicKeyX509)[0..7]
    const val MESSAGE_ID_BYTES: Int = 16
    const val KISA_ID_BYTES: Int = 4
    const val MINI_HMAC_TAG_BYTES: Int = 4
    const val FULL_HMAC_TAG_BYTES: Int = 8
    const val ECDSA_RAW_SIG_BYTES: Int = 64
    const val MIN_DEVICE_KEY_BYTES: Int = 16

    // Tam Paket v1.1 boyut sınırları (Extended Adv / GATT)
    const val FULL_PACKET_FIXED_HEADER_BYTES: Int = 57
    const val FULL_PACKET_TRAILER_BYTES: Int = FULL_HMAC_TAG_BYTES + ECDSA_RAW_SIG_BYTES // 72B
    const val FULL_PACKET_MIN_BYTES: Int = FULL_PACKET_FIXED_HEADER_BYTES + FULL_PACKET_TRAILER_BYTES // 129B
    const val FULL_PACKET_MAX_BYTES: Int = 200
    const val FULL_PACKET_MAX_VARIABLE_BYTES: Int = FULL_PACKET_MAX_BYTES - FULL_PACKET_MIN_BYTES // 71B

    // Alan sınırları ve sentinel değerler
    const val SEQ_MIN: Int = 0
    const val SEQ_MAX: Int = 255
    const val AGE_MIN_LOWER: Int = 0
    const val AGE_MIN_UPPER: Int = 65_535 // uint16 (~45.5 gün)
    const val MINI_PEOPLE_MAX: Int = 14
    const val MINI_PEOPLE_UNKNOWN: Int = 15 // 4-bit sentinel
    const val MINI_BATTERY_STEP_PERCENT: Int = 7 // %7 adımlar (ADR-011): 0..14 -> %0..%98 (±3.5 puan)
    const val MINI_BATTERY_STEP_MAX: Int = 14
    const val MINI_BATTERY_UNKNOWN: Int = 15 // 4-bit sentinel
    const val MINI_ACCURACY_MIN_METERS: Int = 1
    const val MINI_ACCURACY_MAX_METERS: Int = 10_000
    const val MINI_ACCURACY_UNKNOWN: Int = 0xFF
    const val BATTERY_UNKNOWN: Int = 0xFF
    const val ACCURACY_UNKNOWN: Int = 0xFFFF
    const val PEOPLE_COUNT_UNKNOWN: Int = 0xFF
    const val SEALED_KEY_ID_NONE: Int = 0

    // Koordinat ölçekleri ve sentinel değerler
    const val MINI_COORD_SCALE: Double = 10_000.0 // 1e-4 derece (~11 m, ADR-009)
    const val MINI_COORD_SENTINEL: Int = 0x7F_FFFF // signed int24 max
    const val FULL_COORD_SCALE: Double = 10_000_000.0 // 1e-7 derece (~1.1 cm)
    const val FULL_COORD_SENTINEL: Int = Int.MAX_VALUE // 0x7FFF_FFFF
    const val COARSE_GRID_DEGREES: Double = 0.001 // ~110 m kaba ızgara (v1.1)

    // Bayrak bitleri
    const val FLAG_IS_TEST: Int = 1 shl 0
    const val FLAG_HAS_LOCATION: Int = 1 shl 1
    const val FLAG_IS_COARSE_LOCATION: Int = 1 shl 2
    const val FLAG_FULL_PKT_AVAILABLE: Int = 1 shl 3 // Mini-Beacon: ExtAdv/GATT mevcut; Tam Paket: sealed konum mevcut
    const val FLAG_HAS_TLV: Int = 1 shl 4 // Tam Paket: isteğe bağlı TLV bölümü mevcut
    const val FULL_PACKET_RESERVED_FLAGS_MASK: Int = 0xE0 // bit 5..7 = 0 olmalıdır

    // Tanımlı TLV tipleri (v1.1)
    const val TLV_TYPE_BARO_DELTA: Int = 0x01
    const val TLV_TYPE_STEP_COUNT: Int = 0x02
    const val TLV_TYPE_WIFI_FINGERPRINT: Int = 0x03
    const val TLV_TYPE_CELL_ID: Int = 0x04
    const val TLV_TYPE_UNREGISTERED_PUBKEY: Int = 0x05 // 33 B sıkıştırılmış P-256 açık anahtar (ADR-010)
    const val COMPRESSED_P256_PUBKEY_BYTES: Int = 33
}

/**
 * Mini-Beacon 1 baytlık logaritmik doğruluk kodlayıcısı (1 m .. 10.000 m, 0xFF = bilinmiyor).
 */
object AccuracyLogCodec {
    fun encode(meters: Int?): Int {
        if (meters == null) return ProtocolConstants.MINI_ACCURACY_UNKNOWN
        if (meters < 0) {
            throw ProtocolException("Doğruluk (accuracyMeters) negatif olamaz: $meters")
        }
        val clamped = meters.coerceIn(
            ProtocolConstants.MINI_ACCURACY_MIN_METERS,
            ProtocolConstants.MINI_ACCURACY_MAX_METERS
        )
        return ((254.0 * log10(clamped.toDouble())) / 4.0).roundToInt().coerceIn(0, 254)
    }

    fun decode(code: Int): Int? {
        if (code !in 0..255) {
            throw ProtocolException("Geçersiz log doğruluk kodu: $code")
        }
        if (code == ProtocolConstants.MINI_ACCURACY_UNKNOWN) return null
        return 10.0.pow((4.0 * code) / 254.0).roundToInt().coerceIn(
            ProtocolConstants.MINI_ACCURACY_MIN_METERS,
            ProtocolConstants.MINI_ACCURACY_MAX_METERS
        )
    }
}
