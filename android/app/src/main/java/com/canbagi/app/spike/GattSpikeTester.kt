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
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.PacketSigner

data class GattSpikeStatus(
    val isServerRunning: Boolean = false,
    val isClientRunning: Boolean = false,
    val stats: GattStatsSnapshot = GattStatsSnapshot(0, 0, 0, 0, 0, 0, 0),
    val lastEvent: String = "GATT testi hazır"
)

/**
 * Modül 6: GATT Sunucu (sentetik <=200B Tam Paket v1.1) ve İstemci (N deneme,
 * autoConnect=false, üstel geri çekilme, hata 133 / status 8 sayacı).
 *
 * Düzeltme Turu 1 (Madde 3): Tüm durum geçişleri ana thread Handler seri yürütücüsüne
 * bağlı [GattBenchmarkCoordinator] üzerinden tek-thread güvenliğiyle yönetilir.
 */
class GattSpikeTester(
    private val context: Context,
    private val onStatusChanged: (GattSpikeStatus) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var status = GattSpikeStatus()

    private var gattServer: BluetoothGattServer? = null
    private var activeGatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private var targetDevice: BluetoothDevice? = null

    private val syntheticTestKey = ByteArray(32) { (0xC0 + it).toByte() }
    private val syntheticMessageId = ByteArray(16) { (0x30 + it).toByte() }
    private val syntheticSigner: PacketSigner by lazy {
        AppCryptoProvider.createSignerProvider(context).getSigner()
    }

    private val scheduler = object : GattSerialScheduler {
        override fun post(task: Runnable) {
            mainHandler.post(task)
        }

        override fun postDelayed(delayMs: Long, task: Runnable): Cancellable {
            mainHandler.postDelayed(task, delayMs)
            return Cancellable { mainHandler.removeCallbacks(task) }
        }
    }

    private val connector = object : GattAttemptConnector {
        @SuppressLint("MissingPermission")
        override fun startAttempt(attemptToken: Int) {
            val device = targetDevice
            if (device == null) {
                coordinator.onAttemptFailed(attemptToken, BluetoothGatt.GATT_FAILURE)
                return
            }
            val gattCallback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        coordinator.onAttemptFailed(attemptToken, status)
                        return
                    }
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        gatt.requestMtu(247)
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        coordinator.onAttemptFailed(attemptToken, GattStatsTracker.STATUS_CONN_TIMEOUT_8)
                    }
                }

                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                    gatt.discoverServices()
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        coordinator.onAttemptFailed(attemptToken, status)
                        return
                    }
                    val ch = gatt.getService(SpikeConfig.TEST_SERVICE_UUID)
                        ?.getCharacteristic(SpikeConfig.TEST_FULL_PACKET_CHAR_UUID)
                    if (ch == null) {
                        coordinator.onAttemptFailed(attemptToken, BluetoothGatt.GATT_FAILURE)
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
                    handleReadBytes(attemptToken, value, status)
                }

                @Deprecated("Deprecated in API 33")
                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    status: Int
                ) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        @Suppress("DEPRECATION")
                        handleReadBytes(attemptToken, characteristic.value ?: ByteArray(0), status)
                    }
                }
            }

            // R-01: autoConnect=false ve TRANSPORT_LE zorunlu
            activeGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }

        @SuppressLint("MissingPermission")
        override fun closeCurrent() {
            val gatt = activeGatt ?: return
            activeGatt = null
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }

    private val coordinatorListener = object : GattBenchmarkListener {
        override fun onAttemptStarted(attemptIndex: Int) {
            updateStatus { copy(isClientRunning = true, lastEvent = "Deneme #$attemptIndex bağlanıyor...") }
        }

        override fun onAttemptFinished(outcome: GattTrialOutcome, snapshot: GattStatsSnapshot) {
            Log.i(
                SpikeConfig.LOG_TAG,
                "MODULE6_TRIAL #${outcome.attemptIndex} ok=${outcome.success} " +
                    "status=${outcome.gattStatus} ms=${outcome.durationMs} bytes=${outcome.payloadBytes}"
            )
            updateStatus {
                copy(
                    stats = snapshot,
                    lastEvent = "Deneme #${outcome.attemptIndex}: " +
                        if (outcome.success) "OK (${outcome.durationMs}ms, ${outcome.payloadBytes}B)"
                        else "HATA (${outcome.gattStatus})"
                )
            }
        }

        override fun onBenchmarkCompleted(snapshot: GattStatsSnapshot) {
            Log.i(
                SpikeConfig.LOG_TAG,
                "MODULE6_DONE total=${snapshot.totalAttempts} ok=${snapshot.successCount} (${snapshot.successPercent}%) " +
                    "err133=${snapshot.err133Count} status8=${snapshot.status8Count} avgMs=${snapshot.avgSuccessMs}"
            )
            updateStatus {
                copy(
                    isClientRunning = false,
                    stats = snapshot,
                    lastEvent = "Tamamlandı: %${snapshot.successPercent} başarı, 133=${snapshot.err133Count}, st8=${snapshot.status8Count}, ort=${snapshot.avgSuccessMs}ms"
                )
            }
        }

        override fun onBenchmarkStopped(snapshot: GattStatsSnapshot) {
            updateStatus { copy(isClientRunning = false, stats = snapshot, lastEvent = "GATT istemci testi durduruldu") }
        }
    }

    private val coordinator: GattBenchmarkCoordinator = GattBenchmarkCoordinator(
        scheduler = scheduler,
        connector = connector,
        listener = coordinatorListener,
        elapsedMsProvider = { SystemClock.elapsedRealtime() },
        attemptTimeoutMs = ATTEMPT_TIMEOUT_MS
    )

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
        targetDevice = null

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(SpikeConfig.TEST_SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                mainHandler.post {
                    if (targetDevice != null) return@post
                    targetDevice = result.device
                    stopDiscoveryScan()
                    Log.i(SpikeConfig.LOG_TAG, "MODULE6_TARGET_FOUND rssi=${result.rssi}")
                    coordinator.start(trials)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                mainHandler.post {
                    Log.w(SpikeConfig.LOG_TAG, "MODULE6_DISCOVERY_FAIL code=$errorCode")
                    updateStatus { copy(isClientRunning = false, lastEvent = "Hedef tarama hatası: $errorCode") }
                }
            }
        }
        scanCallback = cb

        runCatching {
            scanner.startScan(listOf(filter), settings, cb)
            updateStatus {
                copy(
                    isClientRunning = true,
                    stats = GattStatsSnapshot(0, 0, 0, 0, 0, 0, 0),
                    lastEvent = "GATT hedefi aranıyor ($trials deneme)..."
                )
            }
        }.onFailure { err ->
            updateStatus { copy(isClientRunning = false, lastEvent = "Tarama istisnası: ${err.javaClass.simpleName}") }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopClientBenchmark() {
        stopDiscoveryScan()
        coordinator.stop()
    }

    private fun handleReadBytes(attemptToken: Int, bytes: ByteArray, statusCode: Int) {
        if (statusCode != BluetoothGatt.GATT_SUCCESS) {
            coordinator.onAttemptFailed(attemptToken, statusCode)
            return
        }
        val decoded = runCatching { FullPacketCodec.decode(bytes) }.getOrNull()
        if (decoded != null && decoded.isTest) {
            coordinator.onAttemptSucceeded(attemptToken, bytes.size)
        } else {
            coordinator.onAttemptFailed(attemptToken, BluetoothGatt.GATT_FAILURE)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopDiscoveryScan() {
        val cb = scanCallback ?: return
        scanCallback = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeScanner?.stopScan(cb) }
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
