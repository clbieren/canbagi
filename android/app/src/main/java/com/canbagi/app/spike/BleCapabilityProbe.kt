package com.canbagi.app.spike

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Modül 1: Gerçek Android cihazın donanım ve BLE yetenek özeti.
 * Kişisel veri, seri numarası, MAC adresi veya konum koordinatı İÇERMEZ.
 */
data class DeviceCapabilities(
    val deviceTag: String,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val apiLevel: Int,
    val hasBleFeature: Boolean,
    val bluetoothAdapterPresent: Boolean,
    val bluetoothEnabled: Boolean,
    val scanPolicyVariant: String,
    val isMultipleAdvertisementSupported: Boolean?,
    val isLeExtendedAdvertisingSupported: Boolean?,
    val leMaximumAdvertisingDataLength: Int?,
    val isLeCodedPhySupported: Boolean?,
    val isLe2MPhySupported: Boolean?,
    val isOffloadedFilteringSupported: Boolean?,
    val isOffloadedScanBatchingSupported: Boolean?,
    val probeWarning: String? = null
)

object BleCapabilityProbe {

    fun probe(
        context: Context,
        deviceTag: String = "${Build.MANUFACTURER}_${Build.MODEL}".replace(" ", "_"),
        isNeverForLocationVariant: Boolean = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT
    ): DeviceCapabilities {
        val hasBleFeature = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = btManager?.adapter
        val variantLabel = if (isNeverForLocationVariant) "nflTest" else "standard"

        if (adapter == null) {
            return DeviceCapabilities(
                deviceTag = deviceTag,
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                androidVersion = Build.VERSION.RELEASE,
                apiLevel = Build.VERSION.SDK_INT,
                hasBleFeature = hasBleFeature,
                bluetoothAdapterPresent = false,
                bluetoothEnabled = false,
                scanPolicyVariant = variantLabel,
                isMultipleAdvertisementSupported = null,
                isLeExtendedAdvertisingSupported = null,
                leMaximumAdvertisingDataLength = null,
                isLeCodedPhySupported = null,
                isLe2MPhySupported = null,
                isOffloadedFilteringSupported = null,
                isOffloadedScanBatchingSupported = null,
                probeWarning = "BluetoothAdapter null"
            )
        }

        val btEnabled = runCatching { adapter.isEnabled }.getOrDefault(false)
        var warning: String? = if (!btEnabled) "Bluetooth kapali; bazi yetenekler yanlis/eksik donebilir" else null

        val multiAdv = runCatching { adapter.isMultipleAdvertisementSupported }.onFailure {
            warning = "Adapter sorgu hatasi: ${it.javaClass.simpleName}"
        }.getOrNull()
        val extAdv = runCatching { adapter.isLeExtendedAdvertisingSupported }.getOrNull()
        val maxAdvLen = runCatching { adapter.leMaximumAdvertisingDataLength }.getOrNull()
        val codedPhy = runCatching { adapter.isLeCodedPhySupported }.getOrNull()
        val phy2m = runCatching { adapter.isLe2MPhySupported }.getOrNull()
        val offloadFilter = runCatching { adapter.isOffloadedFilteringSupported }.getOrNull()
        val offloadBatch = runCatching { adapter.isOffloadedScanBatchingSupported }.getOrNull()

        return DeviceCapabilities(
            deviceTag = deviceTag,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            hasBleFeature = hasBleFeature,
            bluetoothAdapterPresent = true,
            bluetoothEnabled = btEnabled,
            scanPolicyVariant = variantLabel,
            isMultipleAdvertisementSupported = multiAdv,
            isLeExtendedAdvertisingSupported = extAdv,
            leMaximumAdvertisingDataLength = maxAdvLen,
            isLeCodedPhySupported = codedPhy,
            isLe2MPhySupported = phy2m,
            isOffloadedFilteringSupported = offloadFilter,
            isOffloadedScanBatchingSupported = offloadBatch,
            probeWarning = warning
        )
    }
}

/**
 * Faz 14.5 — BT geçici kapalıyken alınan donanım yetenek sorgularında (ör. Xiaomi multi_adv=false)
 * canlı BT kapalı bilgisini korurken son bilinen BT-açık donanım yeteneklerini saklar.
 */
class BleCapabilityCache {
    @Volatile
    private var lastKnownWhenBtOn: DeviceCapabilities? = null

    fun merge(fresh: DeviceCapabilities): DeviceCapabilities {
        if (fresh.bluetoothEnabled && fresh.bluetoothAdapterPresent) {
            lastKnownWhenBtOn = fresh
            return fresh
        }
        val cached = lastKnownWhenBtOn ?: return fresh
        return fresh.copy(
            isMultipleAdvertisementSupported = cached.isMultipleAdvertisementSupported ?: fresh.isMultipleAdvertisementSupported,
            isLeExtendedAdvertisingSupported = cached.isLeExtendedAdvertisingSupported ?: fresh.isLeExtendedAdvertisingSupported,
            leMaximumAdvertisingDataLength = cached.leMaximumAdvertisingDataLength ?: fresh.leMaximumAdvertisingDataLength,
            isLeCodedPhySupported = cached.isLeCodedPhySupported ?: fresh.isLeCodedPhySupported,
            isLe2MPhySupported = cached.isLe2MPhySupported ?: fresh.isLe2MPhySupported,
            isOffloadedFilteringSupported = cached.isOffloadedFilteringSupported ?: fresh.isOffloadedFilteringSupported,
            isOffloadedScanBatchingSupported = cached.isOffloadedScanBatchingSupported ?: fresh.isOffloadedScanBatchingSupported,
            probeWarning = listOfNotNull(fresh.probeWarning, "donanim yetenekleri son BT-acik oturumdan korundu").joinToString("; ")
        )
    }
}

/**
 * docs/phase0/device_matrix.csv ve ham loglar için deterministik biçimlendirici.
 */
object BleCapabilityFormatter {

    const val MATRIX_COLUMN_COUNT: Int = 26

    fun toMatrixCsvRow(cap: DeviceCapabilities): String {
        val notes = buildString {
            append("variant=")
            append(cap.scanPolicyVariant)
            append(";bt_enabled=")
            append(cap.bluetoothEnabled)
            if (!cap.probeWarning.isNullOrBlank()) {
                append(";warn=")
                append(cap.probeWarning)
            }
        }

        val columns = listOf(
            cap.deviceTag,
            cap.manufacturer,
            cap.model,
            cap.androidVersion,
            cap.apiLevel.toString(),
            formatNullableBool(cap.isMultipleAdvertisementSupported),
            formatNullableBool(cap.isLeExtendedAdvertisingSupported),
            cap.leMaximumAdvertisingDataLength?.toString() ?: "NA",
            formatNullableBool(cap.isLeCodedPhySupported),
            formatNullableBool(cap.isLe2MPhySupported),
            formatNullableBool(cap.isOffloadedFilteringSupported),
            formatNullableBool(cap.isOffloadedScanBatchingSupported),
            // Modül 2–7 sütunları (sonraki testlerde doldurulur)
            "", // legacy_adv_ok
            "", // flags_auto_3b
            "", // nfl_filtered_beacon
            "", // ext_adv_rx_ok
            "", // coded_phy_rx_ok
            "", // fgs_screen_off_min
            "", // pending_swipe_ok
            "", // pending_am_kill_ok
            "", // gatt_success_pct
            "", // gatt_err133_count
            "", // gatt_avg_ms
            "", // battery_pct_per_hr
            "", // battery_test_notes
            notes
        )

        return columns.joinToString(",") { escapeCsv(it) }
    }

    fun toJson(cap: DeviceCapabilities): String {
        return buildString {
            append("{\n")
            append("  \"device_id\": \"${escapeJson(cap.deviceTag)}\",\n")
            append("  \"manufacturer\": \"${escapeJson(cap.manufacturer)}\",\n")
            append("  \"model\": \"${escapeJson(cap.model)}\",\n")
            append("  \"android_version\": \"${escapeJson(cap.androidVersion)}\",\n")
            append("  \"api_level\": ${cap.apiLevel},\n")
            append("  \"has_ble_feature\": ${cap.hasBleFeature},\n")
            append("  \"bluetooth_adapter_present\": ${cap.bluetoothAdapterPresent},\n")
            append("  \"bluetooth_enabled\": ${cap.bluetoothEnabled},\n")
            append("  \"scan_policy_variant\": \"${escapeJson(cap.scanPolicyVariant)}\",\n")
            append("  \"multi_adv\": ${cap.isMultipleAdvertisementSupported},\n")
            append("  \"ext_adv\": ${cap.isLeExtendedAdvertisingSupported},\n")
            append("  \"max_adv_len\": ${cap.leMaximumAdvertisingDataLength},\n")
            append("  \"coded_phy\": ${cap.isLeCodedPhySupported},\n")
            append("  \"phy_2m\": ${cap.isLe2MPhySupported},\n")
            append("  \"offload_filter\": ${cap.isOffloadedFilteringSupported},\n")
            append("  \"offload_batch\": ${cap.isOffloadedScanBatchingSupported},\n")
            append("  \"probe_warning\": ${cap.probeWarning?.let { "\"${escapeJson(it)}\"" } ?: "null"}\n")
            append("}")
        }
    }

    private fun formatNullableBool(value: Boolean?): String = when (value) {
        true -> "YES"
        false -> "NO"
        null -> "NA"
    }

    private fun escapeCsv(raw: String): String {
        val needsQuoting = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        return if (needsQuoting) {
            "\"${raw.replace("\"", "\"\"")}\""
        } else {
            raw
        }
    }

    private fun escapeJson(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
    }
}
