package com.canbagi.app.spike

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import android.util.Log
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.UrgencyLevel

data class LegacyBleStatus(
    val isAdvertising: Boolean = false,
    val isScanning: Boolean = false,
    val lastAdvEvent: String = "Hazır",
    val lastScanEvent: String = "Henüz tarama yok",
    val seenBeaconCount: Int = 0,
    val lastActiveRecordBytes: Int? = null,
    val lastAuto3ByteFlagsDetected: Boolean? = null,
    val lastDecodedSeq: Int? = null,
    val lastRssiDbm: Int? = null
)

/**
 * Modül 2: Legacy Advertising (<=31 B), Scan Response ve neverForLocation tarama karşılaştırması.
 * ADR-003 gereği doğrudan yerel Android BLE API kullanır.
 * Hiçbir gerçek konum koordinatı veya kişisel veri üretmez/loglamaz.
 */
class LegacyBleTester(
    private val context: Context,
    private val onStatusChanged: (LegacyBleStatus) -> Unit
) {
    private var status = LegacyBleStatus()
    private var advCallback: AdvertiseCallback? = null
    private var scanCallback: ScanCallback? = null
    private var seqCounter: Int = 0

    // Sentetik Faz 0 test anahtarı ve oturum kimliği (gerçek cihaz kimliği değil)
    private val syntheticTestKey = ByteArray(32) { (0xA0 + it).toByte() }
    private val syntheticMessageId = ByteArray(16) { (0x10 + it).toByte() }

    @SuppressLint("MissingPermission")
    fun startLegacyAdvertising(includeScanResponse: Boolean = true) {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            updateStatus { copy(lastAdvEvent = "Hata: BLE izinleri eksik") }
            return
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val advertiser = btManager?.adapter?.bluetoothLeAdvertiser
        if (advertiser == null) {
            updateStatus { copy(isAdvertising = false, lastAdvEvent = "Hata: BluetoothLeAdvertiser kullanılamıyor") }
            return
        }

        stopLegacyAdvertising()

        val seq = seqCounter
        seqCounter = (seqCounter + 1) and 0xFF
        val kisaId = KisaIdDeriver.derive(syntheticTestKey, syntheticMessageId)
        val miniBeacon = MiniBeacon(
            isTest = true,
            urgency = UrgencyLevel.SOS_GENERAL,
            batteryPercent = 80,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = 0,
            location = null, // Faz 0 spike: gerçek veya sahte koordinat yayınlanmaz
            fullPacketAvailable = includeScanResponse
        )
        val payload = MiniBeaconCodec.encode(miniBeacon, syntheticTestKey, LocationPrivacyMode.PRECISE_PLAIN)

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        val advData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(SpikeConfig.TEST_COMPANY_ID, payload)
            .build()

        val scanResponse = if (includeScanResponse) {
            AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(SpikeConfig.TEST_SERVICE_UUID))
                .build()
        } else {
            null
        }

        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                Log.i(
                    SpikeConfig.LOG_TAG,
                    "MODULE2_ADV_START_OK payload=${payload.size}B seq=$seq scanResp=$includeScanResponse"
                )
                updateStatus {
                    copy(
                        isAdvertising = true,
                        lastAdvEvent = "Yayın aktif (${payload.size}B yük, seq=$seq, scanResp=$includeScanResponse)"
                    )
                }
            }

            override fun onStartFailure(errorCode: Int) {
                val label = advertiseErrorLabel(errorCode)
                Log.w(SpikeConfig.LOG_TAG, "MODULE2_ADV_FAIL code=$errorCode ($label)")
                updateStatus {
                    copy(
                        isAdvertising = false,
                        lastAdvEvent = "Yayın hatası: $label ($errorCode)"
                    )
                }
            }
        }
        advCallback = callback

        runCatching {
            if (scanResponse != null) {
                advertiser.startAdvertising(settings, advData, scanResponse, callback)
            } else {
                advertiser.startAdvertising(settings, advData, callback)
            }
        }.onFailure { err ->
            Log.e(SpikeConfig.LOG_TAG, "MODULE2_ADV_EXCEPTION: ${err.javaClass.simpleName}")
            updateStatus { copy(isAdvertising = false, lastAdvEvent = "İstisna: ${err.javaClass.simpleName}") }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopLegacyAdvertising() {
        val cb = advCallback ?: return
        advCallback = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) }
        updateStatus { copy(isAdvertising = false, lastAdvEvent = "Yayın durduruldu") }
    }

    @SuppressLint("MissingPermission")
    fun startLegacyScan() {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            updateStatus { copy(lastScanEvent = "Hata: BLE izinleri eksik") }
            return
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            updateStatus { copy(isScanning = false, lastScanEvent = "Hata: BluetoothLeScanner kullanılamıyor") }
            return
        }

        stopLegacyScan()

        val filter = ScanFilter.Builder()
            .setManufacturerData(SpikeConfig.TEST_COMPANY_ID, byteArrayOf())
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val raw = result.scanRecord?.bytes ?: return
                val parsed = ScanRecordParser.parse(raw)
                val payload = parsed.manufacturerPayload ?: return
                val decoded = runCatching { MiniBeaconCodec.decode(payload, deviceKey = null) }.getOrNull()
                val variant = if (SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT) "nflTest" else "standard"

                Log.i(
                    SpikeConfig.LOG_TAG,
                    "MODULE2_SCAN_RX variant=$variant rssi=${result.rssi} " +
                        "activeBytes=${parsed.activeBytesLength} flags3B=${parsed.hasAuto3ByteFlags} " +
                        "payloadBytes=${payload.size} seq=${decoded?.seq} testFlag=${decoded?.isTest}"
                )

                updateStatus {
                    copy(
                        seenBeaconCount = seenBeaconCount + 1,
                        lastActiveRecordBytes = parsed.activeBytesLength,
                        lastAuto3ByteFlagsDetected = parsed.hasAuto3ByteFlags,
                        lastDecodedSeq = decoded?.seq,
                        lastRssiDbm = result.rssi,
                        lastScanEvent = "Alındı ($variant): ${parsed.activeBytesLength}B, " +
                            "Flags3B=${parsed.hasAuto3ByteFlags}, RSSI=${result.rssi} dBm, seq=${decoded?.seq}"
                    )
                }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(SpikeConfig.LOG_TAG, "MODULE2_SCAN_FAIL code=$errorCode")
                updateStatus { copy(isScanning = false, lastScanEvent = "Tarama hatası: $errorCode") }
            }
        }
        scanCallback = callback

        runCatching {
            scanner.startScan(listOf(filter), settings, callback)
            updateStatus { copy(isScanning = true, lastScanEvent = "Tarama aktif (CompanyID=0x%04X)".format(SpikeConfig.TEST_COMPANY_ID)) }
        }.onFailure { err ->
            Log.e(SpikeConfig.LOG_TAG, "MODULE2_SCAN_EXCEPTION: ${err.javaClass.simpleName}")
            updateStatus { copy(isScanning = false, lastScanEvent = "Tarama istisnası: ${err.javaClass.simpleName}") }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopLegacyScan() {
        val cb = scanCallback ?: return
        scanCallback = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
        updateStatus { copy(isScanning = false, lastScanEvent = "Tarama durduruldu") }
    }

    fun release() {
        stopLegacyAdvertising()
        stopLegacyScan()
    }

    private fun updateStatus(transform: LegacyBleStatus.() -> LegacyBleStatus) {
        status = status.transform()
        onStatusChanged(status)
    }

    companion object {
        fun advertiseErrorLabel(errorCode: Int): String = when (errorCode) {
            AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "DATA_TOO_LARGE"
            AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "TOO_MANY_ADVERTISERS"
            AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "ALREADY_STARTED"
            AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "INTERNAL_ERROR"
            AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "FEATURE_UNSUPPORTED"
            else -> "UNKNOWN"
        }
    }
}
