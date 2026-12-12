package com.canbagi.app.spike

import com.canbagi.app.BuildConfig
import java.util.UUID

/**
 * Faz 0 CanBağı Spike yapılandırma sabitleri.
 * Geçici test Company ID ve servis UUID değerleri BuildConfig'ten okunur (ADR-007).
 */
object SpikeConfig {
    const val LOG_TAG: String = "CANBAGI"
    const val TEST_COMPANY_ID: Int = BuildConfig.TEST_COMPANY_ID
    val TEST_SERVICE_UUID: UUID = UUID.fromString(BuildConfig.TEST_SERVICE_UUID)
    // Modül 6 GATT tam paket okuma test karakteristiği (TEST_SERVICE_UUID türevi)
    val TEST_FULL_PACKET_CHAR_UUID: UUID = UUID.fromString("0000cb02-0000-1000-8000-00805f9b34fb")
    // Faz 14 A->B->C SYNC_V1 GATT servisi ve karakteristikleri (tek BluetoothGattServer uzerinde)
    val SYNC_SERVICE_UUID: UUID = UUID.fromString("0000cb10-0000-1000-8000-00805f9b34fb")
    val SYNC_SUMMARY_CHAR_UUID: UUID = UUID.fromString("0000cb11-0000-1000-8000-00805f9b34fb")
    val SYNC_TRANSFER_CHAR_UUID: UUID = UUID.fromString("0000cb12-0000-1000-8000-00805f9b34fb")
    val SYNC_ACK_CHAR_UUID: UUID = UUID.fromString("0000cb13-0000-1000-8000-00805f9b34fb")
    val IS_NEVER_FOR_LOCATION_VARIANT: Boolean = BuildConfig.NEVER_FOR_LOCATION_VARIANT
}
