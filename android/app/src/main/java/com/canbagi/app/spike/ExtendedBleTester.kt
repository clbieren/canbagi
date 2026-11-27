package com.canbagi.app.spike

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.util.Log
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.PacketSigner

enum class ExtendedPhyMode(val label: String) {
    LE_1M_EXTENDED("Extended LE 1M"),
    LE_CODED_LONG_RANGE("Extended Coded PHY (Long Range)")
}

data class ExtendedBleStatus(
    val isAdvertising: Boolean = false,
    val isScanning: Boolean = false,
    val activeMode: ExtendedPhyMode? = null,
    val lastAdvEvent: String = "Hazır",
    val lastScanEvent: String = "Henüz tarama yok",
    val receivedFullPacketCount: Int = 0,
    val lastPayloadBytes: Int? = null,
    val lastPrimaryPhy: String? = null,
    val lastSecondaryPhy: String? = null,
    val lastRssiDbm: Int? = null
)

object ExtendedBleHelper {
    fun phyLabel(phy: Int): String = when (phy) {
        BluetoothDevice.PHY_LE_1M -> "LE_1M"
        BluetoothDevice.PHY_LE_2M -> "LE_2M"
        BluetoothDevice.PHY_LE_CODED -> "LE_CODED"
        ScanResult.PHY_UNUSED -> "UNUSED"
        else -> "PHY_$phy"
    }

    fun canUseMode(
        mode: ExtendedPhyMode,
        extAdvSupported: Boolean,
        codedPhySupported: Boolean,
        maxAdvDataLen: Int,
        payloadBytes: Int
    ): Pair<Boolean, String> {
        if (!extAdvSupported) return false to "Cihaz Extended Advertising desteklemiyor"
        if (mode == ExtendedPhyMode.LE_CODED_LONG_RANGE && !codedPhySupported) {
            return false to "Cihaz Coded PHY (Long Range) desteklemiyor"
        }
        // AD başlığı (2B) + Company ID (2B) + payload
        val requiredLen = 4 + payloadBytes
        if (requiredLen > maxAdvDataLen) {
            return false to "Yük ($requiredLen B) cihaz maxAdvDataLen ($maxAdvDataLen B) sınırını aşıyor"
        }
        return true to "Destekleniyor"
    }
}

/**
 * Modül 3: BLE 5.0 Extended Advertising ve Coded PHY (LE Long Range) testi.
 * Faz 1 FullPacketCodec ile üretilen <= 160 B sentetik TEST paketini (koordinatsız) yayınlar/tarar.
 */
class ExtendedBleTester(
    private val context: Context,
    private val onStatusChanged: (ExtendedBleStatus) -> Unit
) {
    private var status = ExtendedBleStatus()
    private var advSetCallback: AdvertisingSetCallback? = null
    private var scanCallback: ScanCallback? = null
    private var seqCounter = 0

    // Sentetik Faz 0 test anahtarları (gerçek cihaz/kullanıcı verisi değil)
    private val syntheticTestKey = ByteArray(32) { (0xB0 + it).toByte() }
    private val syntheticMessageId = ByteArray(16) { (0x20 + it).toByte() }
    private val syntheticSigner: PacketSigner by lazy {
        AppCryptoProvider.createSignerProvider(context).getSigner()
    }

    @SuppressLint("MissingPermission")
    fun startExtendedAdvertising(mode: ExtendedPhyMode) {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            updateStatus { copy(lastAdvEvent = "Hata: BLE izinleri eksik") }
            return
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        val advertiser = adapter?.bluetoothLeAdvertiser
        if (adapter == null || advertiser == null) {
            updateStatus { copy(isAdvertising = false, lastAdvEvent = "Hata: BluetoothLeAdvertiser yok") }
            return
        }

        val seq = seqCounter
        seqCounter = (seqCounter + 1) and 0xFF
        val kisaId = KisaIdDeriver.derive(syntheticTestKey, syntheticMessageId)
        val packet = FullPacket(
            isTest = true,
            deviceId = DeviceIdDeriver.derive(syntheticSigner.publicKeyX509()),
            messageId = syntheticMessageId,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = 0,
            createdEpochSecHint = System.currentTimeMillis() / 1000L,
            batteryPercent = 80,
            plainLocation = null, // Faz 0 spike: koordinat yayınlanmaz
            isCoarsePlain = false,
            accuracyMeters = null,
            peopleCount = null,
            note = "TEST-EXT-PHY"
        )
        val payload = FullPacketCodec.encode(packet, syntheticTestKey, syntheticSigner, LocationPrivacyMode.PRECISE_PLAIN)

        val (ok, reason) = ExtendedBleHelper.canUseMode(
            mode = mode,
            extAdvSupported = adapter.isLeExtendedAdvertisingSupported,
            codedPhySupported = adapter.isLeCodedPhySupported,
            maxAdvDataLen = adapter.leMaximumAdvertisingDataLength,
            payloadBytes = payload.size
        )
        if (!ok) {
            Log.w(SpikeConfig.LOG_TAG, "MODULE3_EXT_UNSUPPORTED mode=${mode.name} reason=$reason")
            updateStatus { copy(isAdvertising = false, lastAdvEvent = reason) }
            return
        }

        stopExtendedAdvertising()

        val phy = if (mode == ExtendedPhyMode.LE_CODED_LONG_RANGE) {
            BluetoothDevice.PHY_LE_CODED
        } else {
            BluetoothDevice.PHY_LE_1M
        }

        val params = AdvertisingSetParameters.Builder()
            .setLegacyMode(false)
            .setConnectable(false)
            .setScannable(false)
            .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
            .setPrimaryPhy(phy)
            .setSecondaryPhy(phy)
            .build()

        val advData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addManufacturerData(SpikeConfig.TEST_COMPANY_ID, payload)
            .build()

        val callback = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(advertisingSet: AdvertisingSet?, txPower: Int, statusCode: Int) {
                if (statusCode == ADVERTISE_SUCCESS) {
                    Log.i(
                        SpikeConfig.LOG_TAG,
                        "MODULE3_EXT_ADV_OK mode=${mode.name} payload=${payload.size}B txPower=$txPower seq=$seq"
                    )
                    updateStatus {
                        copy(
                            isAdvertising = true,
                            activeMode = mode,
                            lastPayloadBytes = payload.size,
                            lastAdvEvent = "${mode.label} aktif (${payload.size}B, txPower=$txPower)"
                        )
                    }
                } else {
                    Log.w(SpikeConfig.LOG_TAG, "MODULE3_EXT_ADV_FAIL mode=${mode.name} status=$statusCode")
                    updateStatus {
                        copy(
                            isAdvertising = false,
                            activeMode = null,
                            lastAdvEvent = "Extended yayın hatası: status=$statusCode"
                        )
                    }
                }
            }

            override fun onAdvertisingSetStopped(advertisingSet: AdvertisingSet?) {
                updateStatus { copy(isAdvertising = false, activeMode = null, lastAdvEvent = "Extended yayın durduruldu") }
            }
        }
        advSetCallback = callback

        runCatching {
            advertiser.startAdvertisingSet(params, advData, null, null, null, callback)
        }.onFailure { err ->
            Log.e(SpikeConfig.LOG_TAG, "MODULE3_EXT_ADV_EXC: ${err.javaClass.simpleName}")
            updateStatus { copy(isAdvertising = false, lastAdvEvent = "İstisna: ${err.javaClass.simpleName}") }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopExtendedAdvertising() {
        val cb = advSetCallback ?: return
        advSetCallback = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeAdvertiser?.stopAdvertisingSet(cb) }
        updateStatus { copy(isAdvertising = false, activeMode = null, lastAdvEvent = "Extended yayın durduruldu") }
    }

    @SuppressLint("MissingPermission")
    fun startExtendedScan() {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            updateStatus { copy(lastScanEvent = "Hata: BLE izinleri eksik") }
            return
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            updateStatus { copy(isScanning = false, lastScanEvent = "Hata: BluetoothLeScanner yok") }
            return
        }

        stopExtendedScan()

        val filter = ScanFilter.Builder()
            .setManufacturerData(SpikeConfig.TEST_COMPANY_ID, byteArrayOf())
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setLegacy(false)
            .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val mfgData = result.scanRecord?.getManufacturerSpecificData(SpikeConfig.TEST_COMPANY_ID) ?: return
                // Yalnızca tam paket boyut aralığındaki (> 19B) extended reklamları işle
                if (mfgData.size < com.canbagi.protocol.ProtocolConstants.FULL_PACKET_MIN_BYTES) return

                val decoded = runCatching { FullPacketCodec.decode(mfgData) }.getOrNull()
                val pPhy = ExtendedBleHelper.phyLabel(result.primaryPhy)
                val sPhy = ExtendedBleHelper.phyLabel(result.secondaryPhy)

                Log.i(
                    SpikeConfig.LOG_TAG,
                    "MODULE3_EXT_RX bytes=${mfgData.size} primary=$pPhy secondary=$sPhy " +
                        "rssi=${result.rssi} seq=${decoded?.seq} testFlag=${decoded?.isTest}"
                )

                updateStatus {
                    copy(
                        receivedFullPacketCount = receivedFullPacketCount + 1,
                        lastPayloadBytes = mfgData.size,
                        lastPrimaryPhy = pPhy,
                        lastSecondaryPhy = sPhy,
                        lastRssiDbm = result.rssi,
                        lastScanEvent = "Tam paket alındı: ${mfgData.size}B, PHY=$pPhy/$sPhy, RSSI=${result.rssi} dBm"
                    )
                }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(SpikeConfig.LOG_TAG, "MODULE3_EXT_SCAN_FAIL code=$errorCode")
                updateStatus { copy(isScanning = false, lastScanEvent = "Extended tarama hatası: $errorCode") }
            }
        }
        scanCallback = callback

        runCatching {
            scanner.startScan(listOf(filter), settings, callback)
            updateStatus { copy(isScanning = true, lastScanEvent = "Extended tarama aktif (PHY_LE_ALL_SUPPORTED)") }
        }.onFailure { err ->
            Log.e(SpikeConfig.LOG_TAG, "MODULE3_EXT_SCAN_EXC: ${err.javaClass.simpleName}")
            updateStatus { copy(isScanning = false, lastScanEvent = "İstisna: ${err.javaClass.simpleName}") }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopExtendedScan() {
        val cb = scanCallback ?: return
        scanCallback = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
        updateStatus { copy(isScanning = false, lastScanEvent = "Extended tarama durduruldu") }
    }

    fun release() {
        stopExtendedAdvertising()
        stopExtendedScan()
    }

    private fun updateStatus(transform: ExtendedBleStatus.() -> ExtendedBleStatus) {
        status = status.transform()
        onStatusChanged(status)
    }
}
