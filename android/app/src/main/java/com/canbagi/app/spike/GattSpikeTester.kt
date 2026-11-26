package com.canbagi.app.spike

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
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode

data class GattSpikeStatus(
    val isServerRunning: Boolean = false,
    val isClientRunning: Boolean = false,
    val stats: GattStatsSnapshot = GattStatsSnapshot(0, 0, 0, 0, 0, 0, 0),
    val lastEvent: String = "GATT testi hazır"
)

/**
 * Modül 6: GATT Sunucu (sentetik <=160B Tam Paket servisi) ve İstemci (N deneme,
 * autoConnect=false, üstel geri çekilme, hata 133 / status 8 sayacı).
 * ADR-003 gereği doğrudan yerel Android BluetoothGatt / BluetoothGattServer kullanır.
 */
class GattSpikeTester(
    private val context: Context,
    private val onStatusChanged: (GattSpikeStatus) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val statsTracker = GattStatsTracker()
    private var status = GattSpikeStatus()

    private var gattServer: BluetoothGattServer? = null
    private var activeGatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null

    private var targetDevice: BluetoothDevice? = null
    private var remainingTrials = 0
    private var currentAttempt = 0
    private var consecutiveFailures = 0
    private var attemptStartElapsedMs = 0L
    private var attemptTimeoutRunnable: Runnable? = null

    private val syntheticTestKey = ByteArray(32) { (0xC0 + it).toByte() }
    private val syntheticMessageId = ByteArray(16) { (0x30 + it).toByte() }
    private val syntheticSigner = JvmEcdsaP256Signer()

    private fun buildSyntheticFullPacketBytes(): ByteArray {
        val kisaId = KisaIdDeriver.derive(syntheticTestKey, syntheticMessageId)
        val packet = FullPacket(
            isTest = true,
            deviceId = DeviceIdDeriver.derive(syntheticSigner.publicKeyX509()),
            messageId = syntheticMessageId,
            kisaId = kisaId,
            seq = 1,
            ageMinutes = 0,
            createdEpochSecHint = System.currentTimeMillis() / 1000L,
            batteryPercent = 80,
            plainLocation = null, // Faz 0 spike: koordinat yok
            isCoarsePlain = false,
            accuracyMeters = null,
            peopleCount = null,
            note = "TEST-GATT-PKT"
        )
        return FullPacketCodec.encode(packet, syntheticTestKey, syntheticSigner, LocationPrivacyMode.PRECISE_PLAIN)
    }

    @SuppressLint("MissingPermission")
    fun startGattServer() {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            updateStatus { copy(lastEvent = "Hata: BLE izinleri eksik") }
            return
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        if (btManager == null) {
            updateStatus { copy(lastEvent = "Hata: BluetoothManager yok") }
            return
        }

        stopGattServer()

        val payload = buildSyntheticFullPacketBytes()
        val serverCallback = object : BluetoothGattServerCallback() {
            override fun onCharacteristicReadRequest(
                device: BluetoothDevice,
                requestId: Int,
                offset: Int,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid == SpikeConfig.TEST_FULL_PACKET_CHAR_UUID) {
                    val slice = if (offset >= payload.size) ByteArray(0) else payload.copyOfRange(offset, payload.size)
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
                    Log.i(SpikeConfig.LOG_TAG, "MODULE6_SERVER_READ offset=$offset sent=${slice.size}B")
                } else {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                }
            }
        }

        val server = runCatching { btManager.openGattServer(context, serverCallback) }.getOrNull()
        if (server == null) {
            updateStatus { copy(isServerRunning = false, lastEvent = "Hata: GATT sunucusu açılamadı") }
            return
        }

        val service = BluetoothGattService(SpikeConfig.TEST_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val characteristic = BluetoothGattCharacteristic(
            SpikeConfig.TEST_FULL_PACKET_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        service.addCharacteristic(characteristic)
        server.addService(service)
        gattServer = server

        Log.i(SpikeConfig.LOG_TAG, "MODULE6_SERVER_STARTED payload=${payload.size}B")
        updateStatus {
            copy(
                isServerRunning = true,
                lastEvent = "GATT sunucusu aktif (${payload.size}B tam paket hazır; Modül 2 Legacy yayını da açın)"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun stopGattServer() {
        val server = gattServer ?: return
        gattServer = null
        runCatching { server.close() }
        updateStatus { copy(isServerRunning = false, lastEvent = "GATT sunucusu kapatıldı") }
    }

    @SuppressLint("MissingPermission")
    fun startClientBenchmark(trials: Int = 10) {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            updateStatus { copy(lastEvent = "Hata: BLE izinleri eksik") }
            return
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            updateStatus { copy(lastEvent = "Hata: BluetoothLeScanner yok") }
            return
        }

        stopClientBenchmark()
        statsTracker.reset()
        remainingTrials = trials
        currentAttempt = 0
        consecutiveFailures = 0
        targetDevice = null

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(SpikeConfig.TEST_SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (targetDevice != null) return
                targetDevice = result.device
                stopDiscoveryScan()
                Log.i(SpikeConfig.LOG_TAG, "MODULE6_TARGET_FOUND rssi=${result.rssi}")
                runNextTrial()
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(SpikeConfig.LOG_TAG, "MODULE6_DISCOVERY_FAIL code=$errorCode")
                updateStatus { copy(isClientRunning = false, lastEvent = "Hedef tarama hatası: $errorCode") }
            }
        }
        scanCallback = cb

        runCatching {
            scanner.startScan(listOf(filter), settings, cb)
            updateStatus {
                copy(
                    isClientRunning = true,
                    stats = statsTracker.snapshot(),
                    lastEvent = "GATT hedefi aranıyor ($trials deneme)..."
                )
            }
        }.onFailure { err ->
            updateStatus { copy(isClientRunning = false, lastEvent = "Tarama istisnası: ${err.javaClass.simpleName}") }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopClientBenchmark() {
        remainingTrials = 0
        stopDiscoveryScan()
        clearAttemptTimeout()
        closeActiveGatt()
        updateStatus { copy(isClientRunning = false, stats = statsTracker.snapshot(), lastEvent = "GATT istemci testi durduruldu") }
    }

    @SuppressLint("MissingPermission")
    private fun runNextTrial() {
        val device = targetDevice
        if (device == null || remainingTrials <= 0) {
            val snap = statsTracker.snapshot()
            Log.i(
                SpikeConfig.LOG_TAG,
                "MODULE6_DONE total=${snap.totalAttempts} ok=${snap.successCount} (${snap.successPercent}%) " +
                    "err133=${snap.err133Count} status8=${snap.status8Count} avgMs=${snap.avgSuccessMs}"
            )
            updateStatus {
                copy(
                    isClientRunning = false,
                    stats = snap,
                    lastEvent = "Tamamlandı: %${snap.successPercent} başarı, 133=${snap.err133Count}, st8=${snap.status8Count}, ort=${snap.avgSuccessMs}ms"
                )
            }
            return
        }

        currentAttempt++
        remainingTrials--
        attemptStartElapsedMs = SystemClock.elapsedRealtime()
        closeActiveGatt()

        val timeoutTask = Runnable {
            finishAttempt(success = false, statusCode = GattStatsTracker.STATUS_APP_TIMEOUT, payloadBytes = 0)
        }
        attemptTimeoutRunnable = timeoutTask
        handler.postDelayed(timeoutTask, ATTEMPT_TIMEOUT_MS)

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finishAttempt(success = false, statusCode = status, payloadBytes = 0)
                    return
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gatt.requestMtu(247)
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                gatt.discoverServices()
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finishAttempt(success = false, statusCode = status, payloadBytes = 0)
                    return
                }
                val ch = gatt.getService(SpikeConfig.TEST_SERVICE_UUID)
                    ?.getCharacteristic(SpikeConfig.TEST_FULL_PACKET_CHAR_UUID)
                if (ch == null) {
                    finishAttempt(success = false, statusCode = BluetoothGatt.GATT_FAILURE, payloadBytes = 0)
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
                handleReadBytes(value, status)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    handleReadBytes(characteristic.value ?: ByteArray(0), status)
                }
            }
        }

        // R-01: autoConnect=false ve TRANSPORT_LE zorunlu
        activeGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        updateStatus { copy(lastEvent = "Deneme #$currentAttempt bağlanıyor...") }
    }

    private fun handleReadBytes(bytes: ByteArray, statusCode: Int) {
        if (statusCode != BluetoothGatt.GATT_SUCCESS) {
            finishAttempt(success = false, statusCode = statusCode, payloadBytes = 0)
            return
        }
        val decoded = runCatching { FullPacketCodec.decode(bytes) }.getOrNull()
        val ok = decoded != null && decoded.isTest
        finishAttempt(success = ok, statusCode = if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, payloadBytes = bytes.size)
    }

    private fun finishAttempt(success: Boolean, statusCode: Int, payloadBytes: Int) {
        if (attemptTimeoutRunnable == null) return // zaten sonlandırıldı
        clearAttemptTimeout()
        closeActiveGatt()

        val durationMs = (SystemClock.elapsedRealtime() - attemptStartElapsedMs).coerceAtLeast(0L)
        statsTracker.record(
            GattTrialOutcome(
                attemptIndex = currentAttempt,
                success = success,
                gattStatus = statusCode,
                durationMs = durationMs,
                payloadBytes = payloadBytes
            )
        )
        consecutiveFailures = if (success) 0 else consecutiveFailures + 1
        val snap = statsTracker.snapshot()
        Log.i(
            SpikeConfig.LOG_TAG,
            "MODULE6_TRIAL #$currentAttempt ok=$success status=$statusCode ms=$durationMs bytes=$payloadBytes"
        )
        updateStatus {
            copy(
                stats = snap,
                lastEvent = "Deneme #$currentAttempt: ${if (success) "OK (${durationMs}ms, ${payloadBytes}B)" else "HATA ($statusCode)"}"
            )
        }

        val delayMs = GattStatsTracker.backoffDelayMs(consecutiveFailures)
        handler.postDelayed({ runNextTrial() }, delayMs)
    }

    @SuppressLint("MissingPermission")
    private fun stopDiscoveryScan() {
        val cb = scanCallback ?: return
        scanCallback = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
    }

    @SuppressLint("MissingPermission")
    private fun closeActiveGatt() {
        val gatt = activeGatt ?: return
        activeGatt = null
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
    }

    private fun clearAttemptTimeout() {
        attemptTimeoutRunnable?.let { handler.removeCallbacks(it) }
        attemptTimeoutRunnable = null
    }

    fun release() {
        stopClientBenchmark()
        stopGattServer()
    }

    private fun updateStatus(transform: GattSpikeStatus.() -> GattSpikeStatus) {
        status = status.transform()
        onStatusChanged(status)
    }

    companion object {
        private const val ATTEMPT_TIMEOUT_MS = 10_000L
    }
}
