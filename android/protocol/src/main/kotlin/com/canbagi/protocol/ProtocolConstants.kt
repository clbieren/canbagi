package com.canbagi.protocol

/**
 * CanBağı Faz 1 ikili protokol sabitleri.
 *
 * BLE Legacy Advertising 31 bayt sınırı (R-03) ve Tam Paket 160 bayt sınırı
 * burada tek kaynak olarak tanımlanır ve birim testlerle kanıtlanır.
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

    // Mini-Beacon sabit boyutları (Flags dahil 26 B <= 26 B hedefi, 31 B sınırının 5 B altında)
    const val MINI_BEACON_PAYLOAD_BYTES: Int = 19
    const val MINI_BEACON_AD_STRUCT_BYTES: Int =
        LEGACY_AD_HEADER_BYTES + COMPANY_ID_BYTES + MINI_BEACON_PAYLOAD_BYTES // 23B
    const val MINI_BEACON_ON_AIR_WITH_FLAGS_BYTES: Int =
        LEGACY_OVERHEAD_WITH_FLAGS_BYTES + MINI_BEACON_PAYLOAD_BYTES // 26B
    const val MINI_BEACON_TARGET_MAX_WITH_FLAGS_BYTES: Int = 26

    // Kriptografik ve kimlik boyutları
    const val MESSAGE_ID_BYTES: Int = 16
    const val KISA_ID_BYTES: Int = 4
    const val MINI_HMAC_TAG_BYTES: Int = 4
    const val FULL_HMAC_TAG_BYTES: Int = 8
    const val ECDSA_RAW_SIG_BYTES: Int = 64
    const val MIN_DEVICE_KEY_BYTES: Int = 16

    // Tam Paket boyut sınırları (Extended Adv / GATT)
    const val FULL_PACKET_FIXED_HEADER_BYTES: Int = 47
    const val FULL_PACKET_TRAILER_BYTES: Int = FULL_HMAC_TAG_BYTES + ECDSA_RAW_SIG_BYTES // 72B
    const val FULL_PACKET_MIN_BYTES: Int = FULL_PACKET_FIXED_HEADER_BYTES + FULL_PACKET_TRAILER_BYTES // 119B
    const val FULL_PACKET_MAX_BYTES: Int = 160
    const val FULL_PACKET_MAX_VARIABLE_BYTES: Int = FULL_PACKET_MAX_BYTES - FULL_PACKET_MIN_BYTES // 41B

    // Alan sınırları ve sentinel değerler
    const val SEQ_MIN: Int = 0
    const val SEQ_MAX: Int = 255
    const val AGE_MIN_LOWER: Int = 0
    const val AGE_MIN_UPPER: Int = 65_535 // uint16 (~45.5 gün)
    const val BATTERY_UNKNOWN: Int = 0xFF
    const val BATTERY_STEP_UNKNOWN: Int = 31 // 5-bit sentinel
    const val ACCURACY_UNKNOWN: Int = 0xFFFF
    const val PEOPLE_COUNT_UNKNOWN: Int = 0xFF

    // Koordinat ölçekleri ve sentinel değerler
    const val MINI_COORD_SCALE: Double = 10_000.0 // 1e-4 derece (~11 m)
    const val MINI_COORD_SENTINEL: Int = 0x7F_FFFF // signed int24 max
    const val FULL_COORD_SCALE: Double = 10_000_000.0 // 1e-7 derece (~1.1 cm)
    const val FULL_COORD_SENTINEL: Int = Int.MAX_VALUE // 0x7FFF_FFFF
    const val COARSE_GRID_DEGREES: Double = 0.01 // ~1.1 km kaba ızgara

    // Bayrak bitleri (Mini-Beacon alt 4 bit ve Tam Paket bayrak baytı)
    const val FLAG_IS_TEST: Int = 1 shl 0
    const val FLAG_HAS_LOCATION: Int = 1 shl 1
    const val FLAG_IS_COARSE_LOCATION: Int = 1 shl 2
    const val FLAG_FULL_PKT_AVAILABLE: Int = 1 shl 3 // Mini-Beacon: ExtAdv/GATT mevcut; Tam Paket: sealed konum mevcut
}
