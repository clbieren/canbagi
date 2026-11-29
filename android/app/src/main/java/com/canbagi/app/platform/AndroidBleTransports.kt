package com.canbagi.app.platform

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.canbagi.app.domain.AdvertisingTransportMode
import com.canbagi.app.domain.BleAdvertiser
import com.canbagi.app.domain.BleScanner
import com.canbagi.app.domain.GattClientTransport
import com.canbagi.app.domain.GattServerTransport
import com.canbagi.app.domain.ScannedBleFrame
import com.canbagi.app.spike.BlePermissions
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.protocol.BlePhyType
import java.security.MessageDigest

/**
 * Faz 2 B3 — Android yerel BLE taşıyıcı uygulamaları (CİHAZ TESTİ BEKLİYOR).
 * ADR-003 gereği Nordic kütüphanesine geçilmez; arayüzler sayesinde Faz 0 sonrası değiştirilebilir.
 */
class AndroidBleAdvertiser(private val context: Context) : BleAdvertiser {
    private var advCallback: AdvertiseCallback? = null
    private var active = false

    @Volatile
    private var lastSuccessMs: Long? = null

    /** Son onStartFailure kodu (yoksa null). Sorun giderme için; CİHAZ TESTİ BEKLİYOR. */
    @Volatile
    var lastFailureCode: Int? = null
        private set

    @SuppressLint("MissingPermission")
    override fun startAdvertising(
        miniBeaconBytes: ByteArray,
        fullPacketBytes: ByteArray?,
        intervalMs: Long,
        mode: AdvertisingTransportMode
    ): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val advertiser = btManager?.adapter?.bluetoothLeAdvertiser ?: return false
        stopAdvertising()

        val advMode = when {
            intervalMs <= 1_500L -> AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
            intervalMs <= 5_000L -> AdvertiseSettings.ADVERTISE_MODE_BALANCED
            else -> AdvertiseSettings.ADVERTISE_MODE_LOW_POWER
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(advMode)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addManufacturerData(SpikeConfig.TEST_COMPANY_ID, miniBeaconBytes)
            .build()
        val scanResp = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(SpikeConfig.TEST_SERVICE_UUID))
            .build()

        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                active = true
                lastSuccessMs = android.os.SystemClock.elapsedRealtime()
            }
            override fun onStartFailure(errorCode: Int) {
                active = false
                lastFailureCode = errorCode
                android.util.Log.w(
                    SpikeConfig.LOG_TAG,
                    "ADV_START_FAILURE code=$errorCode ${com.canbagi.app.domain.AdvertiseFailureCodes.describe(errorCode)}"
                )
            }
        }
        advCallback = cb
        return runCatching {
            advertiser.startAdvertising(settings, data, scanResp, cb)
            active = true
            lastSuccessMs = android.os.SystemClock.elapsedRealtime()
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    override fun stopAdvertising() {
        val cb = advCallback ?: return
        advCallback = null
        active = false
        lastSuccessMs = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) }
    }

    override fun isAdvertising(): Boolean = active
    override fun lastSuccessMonotonicMs(): Long? = lastSuccessMs
}

class AndroidBleScanner(private val context: Context) : BleScanner {
    private var callback: ScanCallback? = null
    private var scanning = false

    @SuppressLint("MissingPermission")
    override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner ?: return false
        stopScanning()

        // B3: ScanFilter zorunlu
        val filter = ScanFilter.Builder()
            .setManufacturerData(SpikeConfig.TEST_COMPANY_ID, byteArrayOf())
            .build()
        val mode = when {
            dutyCyclePercent >= 40 -> ScanSettings.SCAN_MODE_LOW_LATENCY
            dutyCyclePercent >= 15 -> ScanSettings.SCAN_MODE_BALANCED
            else -> ScanSettings.SCAN_MODE_LOW_POWER
        }
        val settings = ScanSettings.Builder().setScanMode(mode).build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val mfg = result.scanRecord?.getManufacturerSpecificData(SpikeConfig.TEST_COMPANY_ID) ?: return
                val hash = sha256ShortHex(result.device.address)
                val phy = when (result.primaryPhy) {
                    BluetoothDevice.PHY_LE_1M -> BlePhyType.LE_1M
                    BluetoothDevice.PHY_LE_2M -> BlePhyType.LE_2M
                    BluetoothDevice.PHY_LE_CODED -> BlePhyType.LE_CODED
                    else -> BlePhyType.UNKNOWN
                }
                val hasService = result.scanRecord?.serviceUuids?.any { it.uuid == SpikeConfig.TEST_SERVICE_UUID } == true
                onFrame(ScannedBleFrame(hash, result.rssi, phy, mfg, hasService, gattAddress = result.device.address))
            }
        }
        callback = cb
        return runCatching {
            scanner.startScan(listOf(filter), settings, cb)
            scanning = true
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    override fun stopScanning() {
        val cb = callback ?: return
        callback = null
        scanning = false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    override fun isScanning(): Boolean = scanning

    private fun sha256ShortHex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.copyOfRange(0, 6).joinToString("") { "%02x".format(it) }
    }
}

class AndroidGattServerTransport(private val context: Context) : GattServerTransport {
    private var server: BluetoothGattServer? = null

    @SuppressLint("MissingPermission")
    override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        stopServer()

        val cb = object : BluetoothGattServerCallback() {
            override fun onCharacteristicReadRequest(
                device: BluetoothDevice,
                requestId: Int,
                offset: Int,
                characteristic: BluetoothGattCharacteristic
            ) {
                val payload = fullPacketProvider()
                if (characteristic.uuid == SpikeConfig.TEST_FULL_PACKET_CHAR_UUID && payload != null) {
                    val slice = if (offset >= payload.size) ByteArray(0) else payload.copyOfRange(offset, payload.size)
                    server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
                } else {
                    server?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                }
            }
        }

        val opened = runCatching { btManager.openGattServer(context, cb) }.getOrNull() ?: return false
        val service = BluetoothGattService(SpikeConfig.TEST_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                SpikeConfig.TEST_FULL_PACKET_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
        )
        opened.addService(service)
        server = opened
        return true
    }

    @SuppressLint("MissingPermission")
    override fun stopServer() {
        val s = server ?: return
        server = null
        runCatching { s.close() }
    }

    override fun isRunning(): Boolean = server != null
}

/**
 * Faz 2 B3 — Üretim GATT İstemcisi (CİHAZ TESTİ BEKLİYOR).
 * Faz 0 GattBenchmarkCoordinator'daki tek-thread seri durum geçişi kuralını korur:
 * tüm Binder geri çağrıları ve zaman aşımları ana Handler üzerinde sırayla işlenir.
 */
class AndroidGattClientTransport(private val context: Context) : GattClientTransport {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeGatt: BluetoothGatt? = null
    private var activeTimeout: Runnable? = null
    private var activeToken = 0

    @SuppressLint("MissingPermission")
    override fun fetchFullPacket(
        deviceHandle: String,
        timeoutMs: Long,
        onResult: (Result<ByteArray>) -> Unit
    ) {
        mainHandler.post {
            cancelAllInternal()
            val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val device = runCatching { btManager?.adapter?.getRemoteDevice(deviceHandle) }.getOrNull()
            if (device == null) {
                onResult(Result.failure(IllegalArgumentException("Cihaz bulunamadı")))
                return@post
            }

            val token = ++activeToken
            var completed = false

            fun finishOnce(result: Result<ByteArray>) {
                mainHandler.post {
                    if (completed || token != activeToken) return@post
                    completed = true
                    cancelAllInternal()
                    onResult(result)
                }
            }

            val timeoutTask = Runnable { finishOnce(Result.failure(RuntimeException("GATT timeout"))) }
            activeTimeout = timeoutTask
            mainHandler.postDelayed(timeoutTask, timeoutMs)

            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finishOnce(Result.failure(RuntimeException("GATT status=$status")))
                    } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                        gatt.requestMtu(247)
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finishOnce(Result.failure(RuntimeException("GATT disconnected")))
                    }
                }

                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                    gatt.discoverServices()
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finishOnce(Result.failure(RuntimeException("discoverServices status=$status")))
                        return
                    }
                    val ch = gatt.getService(SpikeConfig.TEST_SERVICE_UUID)
                        ?.getCharacteristic(SpikeConfig.TEST_FULL_PACKET_CHAR_UUID)
                    if (ch == null) {
                        finishOnce(Result.failure(RuntimeException("Packet karakteristiği bulunamadı")))
                        return
                    }
                    gatt.readCharacteristic(ch)
                }

                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                    status: Int
                ) {
                    if (status == BluetoothGatt.GATT_SUCCESS) finishOnce(Result.success(value))
                    else finishOnce(Result.failure(RuntimeException("read status=$status")))
                }

                @Deprecated("Deprecated in API 33")
                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    status: Int
                ) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        @Suppress("DEPRECATION")
                        val v = characteristic.value ?: ByteArray(0)
                        if (status == BluetoothGatt.GATT_SUCCESS) finishOnce(Result.success(v))
                        else finishOnce(Result.failure(RuntimeException("read status=$status")))
                    }
                }
            }

            activeGatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        }
    }

    override fun cancelAll() {
        mainHandler.post { cancelAllInternal() }
    }

    @SuppressLint("MissingPermission")
    private fun cancelAllInternal() {
        activeTimeout?.let { mainHandler.removeCallbacks(it) }
        activeTimeout = null
        val g = activeGatt
        activeGatt = null
        runCatching { g?.disconnect() }
        runCatching { g?.close() }
    }
}
