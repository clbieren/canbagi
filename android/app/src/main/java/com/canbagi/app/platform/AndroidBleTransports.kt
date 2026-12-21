package com.canbagi.app.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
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
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.canbagi.app.domain.AdvertiseRequest
import com.canbagi.app.domain.AdvertiseRuntimeInfo
import com.canbagi.app.domain.AdvertiseTxPowerLevel
import com.canbagi.app.domain.AdvertiserApiStrategy
import com.canbagi.app.domain.AdvertiserStrategy
import com.canbagi.app.domain.AdvertisingSetCallbackStateTracker
import com.canbagi.app.domain.AdvertisingTransportMode
import com.canbagi.app.domain.BleAdvertiser
import com.canbagi.app.domain.BleErrorTracker
import com.canbagi.app.domain.BleScanner
import com.canbagi.app.domain.DelegatingBleAdvertiser
import com.canbagi.app.domain.GattAttemptOutcome
import com.canbagi.app.domain.GattClientTransport
import com.canbagi.app.domain.GattRetryCoordinator
import com.canbagi.app.domain.GattServerTransport
import com.canbagi.app.domain.ScanRestartGuard
import com.canbagi.app.domain.ScanStartDecision
import com.canbagi.app.domain.ScannedBleFrame
import com.canbagi.app.domain.SessionEventType
import com.canbagi.app.domain.SessionRecorder
import com.canbagi.app.spike.BlePermissions
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.protocol.BlePhyType
import java.security.MessageDigest

/**
 * Faz 2 B3 — Android yerel BLE taşıyıcı uygulamaları (CİHAZ TESTİ BEKLİYOR).
 * ADR-003 gereği Nordic kütüphanesine geçilmez; arayüzler sayesinde Faz 0 sonrası değiştirilebilir.
 */
/**
 * Faz 2 B3 + Faz 13 G3 — M1 (Legacy startAdvertising) stratejisi (CİHAZ TESTİ BEKLİYOR).
 */
class AndroidLegacyAdvertiserStrategy(
    private val context: Context,
    private val sessionRecorder: SessionRecorder? = null
) : AdvertiserStrategy {
    override val strategyKind = AdvertiserApiStrategy.LEGACY_START_ADVERTISING
    private var advCallback: AdvertiseCallback? = null
    private var active = false
    private var lastReqIntervalMs = 100L

    @Volatile
    private var lastSuccessMs: Long? = null

    @Volatile
    private var lastFailureCodeVal: Int? = null

    @Volatile
    private var stoppedByCallbackVal: Boolean = false

    @SuppressLint("MissingPermission")
    override fun start(request: AdvertiseRequest): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val advertiser = btManager?.adapter?.bluetoothLeAdvertiser ?: return false
        stop()
        lastFailureCodeVal = null
        stoppedByCallbackVal = false
        lastReqIntervalMs = request.intervalMs

        val settings = buildLegacyAdvertiseSettings(request)
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addManufacturerData(SpikeConfig.TEST_COMPANY_ID, request.miniBeaconBytes)
            .build()
        val scanResp = if (request.includeScanResponse) {
            AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(SpikeConfig.TEST_SERVICE_UUID))
                .build()
        } else null

        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                active = true
                lastFailureCodeVal = null
                stoppedByCallbackVal = false
                lastSuccessMs = android.os.SystemClock.elapsedRealtime()
            }
            override fun onStartFailure(errorCode: Int) {
                active = false
                lastFailureCodeVal = errorCode
                stoppedByCallbackVal = true
                BleErrorTracker.recordAdvertiseFailure(errorCode)
                sessionRecorder?.record(
                    android.os.SystemClock.elapsedRealtime(),
                    SessionEventType.ADV_FAILURE,
                    "api" to "LEGACY",
                    "code" to errorCode,
                    "desc" to com.canbagi.app.domain.AdvertiseFailureCodes.describe(errorCode)
                )
                android.util.Log.w(
                    SpikeConfig.LOG_TAG,
                    "ADV_START_FAILURE code=$errorCode ${com.canbagi.app.domain.AdvertiseFailureCodes.describe(errorCode)}"
                )
            }
        }
        advCallback = cb
        return runCatching {
            if (scanResp != null) {
                advertiser.startAdvertising(settings, data, scanResp, cb)
            } else {
                advertiser.startAdvertising(settings, data, cb)
            }
            active = true
            lastSuccessMs = android.os.SystemClock.elapsedRealtime()
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    override fun stop() {
        val cb = advCallback ?: return
        advCallback = null
        active = false
        lastSuccessMs = null
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) }
    }

    override fun isAdvertising(): Boolean = active
    override fun lastSuccessMonotonicMs(): Long? = lastSuccessMs
    override fun lastFailureCode(): Int? = lastFailureCodeVal
    override fun isStoppedByCallback(): Boolean = stoppedByCallbackVal
    override fun runtimeInfo(): AdvertiseRuntimeInfo = AdvertiseRuntimeInfo(
        apiUsed = strategyKind.name,
        requestedIntervalMs = lastReqIntervalMs,
        failureCode = lastFailureCodeVal
    )
}

/**
 * Faz 13 G3 — M2/M3/M5 (API 26+ startAdvertisingSet) stratejisi (CİHAZ TESTİ BEKLİYOR).
 * Tüm 6 AdvertisingSetCallback olayını AdvertisingSetCallbackStateTracker'a bağlar.
 */
class AndroidAdvertisingSetStrategy(
    private val context: Context,
    private val sessionRecorder: SessionRecorder? = null
) : AdvertiserStrategy {
    override val strategyKind = AdvertiserApiStrategy.ADVERTISING_SET_API26
    private var advSetCallback: AdvertisingSetCallback? = null
    private var lastReqIntervalMs = 100L
    private val tracker = AdvertisingSetCallbackStateTracker(
        monotonicNow = { android.os.SystemClock.elapsedRealtime() },
        onEventLogged = { evName, details ->
            android.util.Log.i(SpikeConfig.LOG_TAG, "ADV_SET_CB $evName $details")
            if (details["status"] != null && details["status"] != "0") {
                sessionRecorder?.record(
                    android.os.SystemClock.elapsedRealtime(),
                    SessionEventType.ADV_FAILURE,
                    "cb" to evName,
                    "status" to details["status"]
                )
            }
        }
    )

    @SuppressLint("MissingPermission")
    override fun start(request: AdvertiseRequest): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val advertiser = btManager?.adapter?.bluetoothLeAdvertiser ?: return false
        stop()
        lastReqIntervalMs = request.intervalMs

        val intervalUnits = when {
            request.intervalMs <= 150L -> AdvertisingSetParameters.INTERVAL_LOW
            request.intervalMs <= 500L -> AdvertisingSetParameters.INTERVAL_MEDIUM
            else -> AdvertisingSetParameters.INTERVAL_HIGH
        }
        tracker.resetBeforeStart(requestedIntervalUnits = intervalUnits)

        val advSetTxPower = when (request.txPowerLevel) {
            AdvertiseTxPowerLevel.ULTRA_LOW -> AdvertisingSetParameters.TX_POWER_ULTRA_LOW
            AdvertiseTxPowerLevel.LOW -> AdvertisingSetParameters.TX_POWER_LOW
            AdvertiseTxPowerLevel.MEDIUM -> AdvertisingSetParameters.TX_POWER_MEDIUM
            AdvertiseTxPowerLevel.HIGH -> AdvertisingSetParameters.TX_POWER_HIGH
        }
        val params = AdvertisingSetParameters.Builder()
            .setLegacyMode(true)
            .setConnectable(request.connectable)
            .setScannable(request.scannable)
            .setInterval(intervalUnits)
            .setTxPowerLevel(advSetTxPower)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addManufacturerData(SpikeConfig.TEST_COMPANY_ID, request.miniBeaconBytes)
            .build()
        val scanResp = if (request.includeScanResponse) {
            AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(SpikeConfig.TEST_SERVICE_UUID))
                .build()
        } else null

        val cb = object : AdvertisingSetCallback() {
            override fun onAdvertisingSetStarted(advertisingSet: AdvertisingSet?, txPower: Int, status: Int) {
                tracker.onAdvertisingSetStarted(status, txPower)
            }
            override fun onAdvertisingSetStopped(advertisingSet: AdvertisingSet?) {
                tracker.onAdvertisingSetStopped()
            }
            override fun onAdvertisingDataSet(advertisingSet: AdvertisingSet?, status: Int) {
                tracker.onAdvertisingDataSet(status)
            }
            override fun onScanResponseDataSet(advertisingSet: AdvertisingSet?, status: Int) {
                tracker.onScanResponseDataSet(status)
            }
            override fun onAdvertisingEnabled(advertisingSet: AdvertisingSet?, enabled: Boolean, status: Int) {
                tracker.onAdvertisingEnabled(enabled, status)
            }
            override fun onAdvertisingParametersUpdated(advertisingSet: AdvertisingSet?, txPower: Int, status: Int) {
                tracker.onAdvertisingParametersUpdated(status, txPower, intervalUnits)
            }
        }
        advSetCallback = cb
        return runCatching {
            advertiser.startAdvertisingSet(params, data, scanResp, null, null, cb)
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    override fun stop() {
        val cb = advSetCallback ?: return
        advSetCallback = null
        tracker.markStoppedLocally()
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeAdvertiser?.stopAdvertisingSet(cb) }
    }

    override fun isAdvertising(): Boolean = tracker.isActive
    override fun lastSuccessMonotonicMs(): Long? = tracker.lastSuccessMs
    override fun lastFailureCode(): Int? = tracker.lastFailureCode
    override fun isStoppedByCallback(): Boolean = tracker.isStoppedByCallback
    override fun runtimeInfo(): AdvertiseRuntimeInfo = AdvertiseRuntimeInfo(
        apiUsed = strategyKind.name,
        requestedIntervalMs = lastReqIntervalMs,
        grantedTxPowerDbm = tracker.grantedTxPowerDbm,
        grantedIntervalUnits = tracker.grantedIntervalUnits,
        callbackEvents = tracker.callbackEvents,
        failureCode = tracker.lastFailureCode
    )
}

/**
 * Faz 2 B3 + Faz 13 G3 — Tek aktif set garantili Android BLE yayıncısı (CİHAZ TESTİ BEKLİYOR).
 */
class AndroidBleAdvertiser(
    context: Context,
    sessionRecorder: SessionRecorder? = null,
    defaultStrategy: AdvertiserApiStrategy = AdvertiserApiStrategy.LEGACY_START_ADVERTISING
) : BleAdvertiser {
    private val delegate = DelegatingBleAdvertiser(
        configuredStrategy = defaultStrategy,
        legacyStrategy = AndroidLegacyAdvertiserStrategy(context, sessionRecorder),
        advSetStrategy = AndroidAdvertisingSetStrategy(context, sessionRecorder)
    )

    var configuredStrategy: AdvertiserApiStrategy
        get() = delegate.configuredStrategy
        set(value) { delegate.configuredStrategy = value }

    var configuredTxPower: AdvertiseTxPowerLevel
        get() = delegate.configuredTxPower
        set(value) { delegate.configuredTxPower = value }

    val delegatingAdvertiser: DelegatingBleAdvertiser get() = delegate

    val lastFailureCode: Int? get() = delegate.lastFailureCode()

    override fun startAdvertising(
        miniBeaconBytes: ByteArray,
        fullPacketBytes: ByteArray?,
        intervalMs: Long,
        mode: AdvertisingTransportMode
    ): Boolean = delegate.startAdvertising(miniBeaconBytes, fullPacketBytes, intervalMs, mode)

    override fun stopAdvertising() = delegate.stopAdvertising()
    override fun isAdvertising(): Boolean = delegate.isAdvertising()
    override fun lastSuccessMonotonicMs(): Long? = delegate.lastSuccessMonotonicMs()
    override fun lastFailureCode(): Int? = delegate.lastFailureCode()
    override fun isStoppedByCallback(): Boolean = delegate.isStoppedByCallback()
    fun runtimeInfo(): AdvertiseRuntimeInfo? = delegate.runtimeInfo()
}

class AndroidBleScanner(
    private val context: Context,
    private val restartGuard: ScanRestartGuard = ScanRestartGuard(SystemClockImpl()),
    private val useInternalGuard: Boolean = true,
    private val onGuardRateLimited: (Long) -> Unit = {},
    private val rawMetricsTracker: com.canbagi.app.domain.RawRadioMetricsTracker? = null,
    private val onRawScanObserved: (Int?) -> Unit = {},
    private val onCompanyMatchedRawObserved: (Int?) -> Unit = {},
    private val captureDispatcher: (Runnable) -> Unit = { r -> Handler(Looper.getMainLooper()).post(r) },
    private val onSyncCarrierDiscovered: (peerAddressHash4: String, peerHandle: String) -> Unit = { _, _ -> }
) : BleScanner {
    private var callback: ScanCallback? = null
    private var pendingScanIntent: PendingIntent? = null
    private var scanning = false
    private var consecutiveFailures = 0
    private val mainHandler = Handler(Looper.getMainLooper())

    internal fun observeDispatchDecisionForTest(mfgData: ByteArray?, rssiDbm: Int) {
        rawMetricsTracker?.onCompanyIdDecision(matched = mfgData != null)
        if (mfgData != null) {
            onCompanyMatchedRawObserved(rssiDbm)
        }
    }

    @SuppressLint("MissingPermission")
    override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
        val profile = if (dutyCyclePercent >= 40) {
            com.canbagi.app.domain.ScanProfile.FOREGROUND_REALTIME
        } else {
            com.canbagi.app.domain.ScanProfile.BACKGROUND_LOW_POWER
        }
        return startScanningWithProfile(
            com.canbagi.app.domain.ScanStartParams(
                profile = profile,
                dutyCyclePercent = dutyCyclePercent,
                reportDelayMs = if (profile == com.canbagi.app.domain.ScanProfile.FOREGROUND_REALTIME) 0L else 5_000L,
                filterKind = "COMPANY_ID"
            ),
            onFrame
        )
    }

    @SuppressLint("MissingPermission")
    override fun startScanningWithProfile(
        params: com.canbagi.app.domain.ScanStartParams,
        onFrame: (ScannedBleFrame) -> Unit
    ): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter ?: return false
        if (!adapter.isEnabled) return false
        val scanner = adapter.bluetoothLeScanner ?: return false
        if (useInternalGuard) {
            when (val decision = restartGuard.tryAcquireStart()) {
                is ScanStartDecision.RateLimited -> {
                    BleErrorTracker.recordScanGuardRejection()
                    onGuardRateLimited(decision.retryAfterMs)
                    android.util.Log.w(SpikeConfig.LOG_TAG, "SCAN_RATE_LIMITED_30S_GUARD retryAfterMs=${decision.retryAfterMs}")
                    mainHandler.postDelayed({ startScanningWithProfile(params, onFrame) }, decision.retryAfterMs + 50L)
                    return false
                }
                ScanStartDecision.Allowed -> Unit
            }
        }
        stopScanning()

        val expectedVf = if (com.canbagi.app.BuildConfig.DEBUG) 0x11.toByte() else 0x10.toByte()
        val vfMask = 0xF1.toByte()
        val filter = ScanFilter.Builder()
            .setManufacturerData(SpikeConfig.TEST_COMPANY_ID, byteArrayOf(expectedVf), byteArrayOf(vfMask))
            .build()
        val syncFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(SpikeConfig.SYNC_SERVICE_UUID))
            .build()
        val isRealtime = params.profile == com.canbagi.app.domain.ScanProfile.FOREGROUND_REALTIME
        val mode = if (isRealtime) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_LOW_POWER
        val reportDelay = if (isRealtime) 0L else params.reportDelayMs.coerceIn(0L, 5_000L)
        val useMaxMatches = isRealtime || params.filterStrategy == com.canbagi.app.domain.ScanFilterStrategy.HARDWARE_COMPANY_ID_MAX_MATCHES
        val supportsExtScan = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        val settingsBuilder = ScanSettings.Builder()
            .setScanMode(mode)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setReportDelay(reportDelay)
        if (useMaxMatches) {
            settingsBuilder.setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
        }
        if (supportsExtScan) {
            settingsBuilder.setLegacy(false)
            settingsBuilder.setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
        }
        rawMetricsTracker?.recordScanSettingsSnapshot(
            com.canbagi.app.domain.ScanSettingsSnapshot(
                mode = if (isRealtime) "LOW_LATENCY" else "LOW_POWER",
                reportDelayMs = reportDelay,
                filterKind = params.filterStrategy.name,
                callbackType = "ALL_MATCHES",
                matchMode = "AGGRESSIVE",
                numOfMatches = if (useMaxMatches) "MAX_ADVERTISEMENT" else "DEFAULT",
                legacyOnly = !supportsExtScan,
                phy = if (supportsExtScan) "ALL_SUPPORTED" else "LE_1M"
            )
        )
        val settings = settingsBuilder.build()
        val filters = when (params.filterStrategy) {
            com.canbagi.app.domain.ScanFilterStrategy.UNFILTERED_SW_COMPANY_ID -> emptyList()
            else -> listOf(filter, syncFilter)
        }

        fun dispatchResult(result: ScanResult) {
            val mfg = result.scanRecord?.getManufacturerSpecificData(SpikeConfig.TEST_COMPANY_ID)
            val hasSyncCarrier = result.scanRecord?.serviceUuids?.any { it.uuid == SpikeConfig.SYNC_SERVICE_UUID } == true
            val hash = sha256ShortHex(result.device.address)
            if (mfg == null && hasSyncCarrier) {
                rawMetricsTracker?.onSyncServiceCallback(hash, countSourceHash = false)
                captureDispatcher(Runnable { onSyncCarrierDiscovered(hash.take(4), result.device.address) })
                return
            }
            observeDispatchDecisionForTest(mfg, result.rssi)
            if (mfg == null) return
            val phy = when (result.primaryPhy) {
                BluetoothDevice.PHY_LE_1M -> BlePhyType.LE_1M
                BluetoothDevice.PHY_LE_2M -> BlePhyType.LE_2M
                BluetoothDevice.PHY_LE_CODED -> BlePhyType.LE_CODED
                else -> BlePhyType.UNKNOWN
            }
            val hasService = result.scanRecord?.serviceUuids?.any { it.uuid == SpikeConfig.TEST_SERVICE_UUID } == true
            val isConnectableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) result.isConnectable else null
            val frame = ScannedBleFrame(
                deviceAddressHash = hash,
                rssiDbm = result.rssi,
                phy = phy,
                manufacturerData = mfg,
                hasGattServiceHint = hasService,
                gattAddress = result.device.address,
                companyIdMatched = true,
                isConnectable = isConnectableFlag
            )
            captureDispatcher(Runnable { onFrame(frame) })
        }

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (!scanning || callback !== this) return
                val srcHash = sha256ShortHex(result.device.address)
                rawMetricsTracker?.onRawScanCallback(
                    com.canbagi.app.domain.ScanCallbackKind.SINGLE,
                    packetCountInCallback = 1,
                    sourceHash = srcHash
                )
                onRawScanObserved(result.rssi)
                consecutiveFailures = 0
                dispatchResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                if (!scanning || callback !== this || results.isEmpty()) return
                val srcHash = results.firstOrNull()?.device?.address?.let { sha256ShortHex(it) }
                rawMetricsTracker?.onRawScanCallback(
                    com.canbagi.app.domain.ScanCallbackKind.BATCH,
                    packetCountInCallback = results.size,
                    sourceHash = srcHash
                )
                onRawScanObserved(results.firstOrNull()?.rssi)
                consecutiveFailures = 0
                for (r in results) dispatchResult(r)
            }

            override fun onScanFailed(errorCode: Int) {
                scanning = false
                consecutiveFailures++
                BleErrorTracker.recordScanFailure(errorCode)
                android.util.Log.w(SpikeConfig.LOG_TAG, "SCAN_FAILED code=$errorCode failures=$consecutiveFailures")
                if (consecutiveFailures <= 5) {
                    val backoff = restartGuard.failureBackoffMs(consecutiveFailures)
                    mainHandler.postDelayed({ startScanningWithProfile(params, onFrame) }, backoff)
                }
            }
        }
        callback = cb
        return runCatching {
            scanner.startScan(filters, settings, cb)
            scanning = true
            true
        }.getOrDefault(false)
    }

    /**
     * Faz 9.5 G6(b): İkinci katman PendingIntent taraması (API 26+).
     * Çift sayımı SightingAggregator (kisaId, seq) anahtarıyla engeller.
     */
    @SuppressLint("MissingPermission")
    fun startPendingIntentLayer(pendingIntent: PendingIntent): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter ?: return false
        if (!adapter.isEnabled) return false
        val scanner = adapter.bluetoothLeScanner ?: return false
        val filter = ScanFilter.Builder()
            .setManufacturerData(SpikeConfig.TEST_COMPANY_ID, byteArrayOf())
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        return runCatching {
            val status = scanner.startScan(listOf(filter), settings, pendingIntent)
            if (status == 0) {
                pendingScanIntent = pendingIntent
                true
            } else {
                BleErrorTracker.recordScanFailure(status)
                false
            }
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    override fun stopScanning() {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
        val cb = callback
        callback = null
        scanning = false
        if (cb != null) {
            runCatching { scanner?.stopScan(cb) }
        }
        val pi = pendingScanIntent
        pendingScanIntent = null
        if (pi != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { scanner?.stopScan(pi) }
        }
    }

    /**
     * Faz 10 G4: Hedef çağrının kısa_id'sine filtreli, yüksek görev döngülü ön plan taraması (Ara ekranı).
     * Donanım maske filtresi desteklenmezse yazılım katmanında kısa_id süzülerek geri düşer.
     */
    @SuppressLint("MissingPermission")
    fun startTargetedScan(targetKisaIdHex: String, onFrame: (ScannedBleFrame) -> Unit): Boolean {
        val normTarget = targetKisaIdHex.trim().lowercase()
        return startScanning(dutyCyclePercent = 80) { frame ->
            val rawHex = frame.manufacturerData.joinToString("") { "%02x".format(it) }
            if (normTarget.isBlank() || rawHex.contains(normTarget)) {
                onFrame(frame)
            }
        }
    }

    override fun isScanning(): Boolean = scanning

    private fun sha256ShortHex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.copyOfRange(0, 6).joinToString("") { "%02x".format(it) }
    }
}

class AndroidGattServerTransport(
    private val context: Context,
    private var syncHandler: com.canbagi.app.domain.RelayGattSessionHandler? = null,
    private val sessionRecorder: SessionRecorder? = null
) : GattServerTransport {
    private var server: BluetoothGattServer? = null
    @Volatile
    private var servicesReady: Boolean = false
    private val activeDevices = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val peerMtuByAddr = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private var serviceQueue: com.canbagi.app.domain.GattServerServiceQueue<BluetoothGattService>? = null

    fun areServicesReady(): Boolean = server != null && servicesReady

    fun attachSyncHandler(handler: com.canbagi.app.domain.RelayGattSessionHandler?) {
        syncHandler = handler
    }

    override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean =
        startServer(fullPacketProvider, onServicesReady = null)

    @SuppressLint("MissingPermission")
    fun startServer(
        fullPacketProvider: () -> ByteArray?,
        onServicesReady: (() -> Unit)?
    ): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        stopServer()
        servicesReady = false

        val cb = object : BluetoothGattServerCallback() {
            override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
                val addr = device.address ?: return
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    activeDevices.add(addr)
                    sessionRecorder?.record(
                        android.os.SystemClock.elapsedRealtime(),
                        com.canbagi.app.domain.SessionEventType.GATT_SERVER_EVENT,
                        "op" to "connected",
                        "peer" to com.canbagi.app.domain.RelayGattSessionHandler.hash4Hex(addr)
                    )
                    syncHandler?.onConnectionStateChanged(addr, connected = true)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    activeDevices.remove(addr)
                    peerMtuByAddr.remove(addr)
                    sessionRecorder?.record(
                        android.os.SystemClock.elapsedRealtime(),
                        com.canbagi.app.domain.SessionEventType.GATT_SERVER_EVENT,
                        "op" to "disconnected",
                        "peer" to com.canbagi.app.domain.RelayGattSessionHandler.hash4Hex(addr),
                        "status" to status
                    )
                    syncHandler?.onConnectionStateChanged(addr, connected = false)
                }
            }

            override fun onServiceAdded(status: Int, service: BluetoothGattService) {
                sessionRecorder?.record(
                    android.os.SystemClock.elapsedRealtime(),
                    com.canbagi.app.domain.SessionEventType.GATT_SERVER_EVENT,
                    "op" to "service_added",
                    "uuid" to service.uuid.toString().take(8),
                    "status" to status
                )
                serviceQueue?.onServiceAdded(status)
            }

            override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
                val addr = device.address ?: return
                peerMtuByAddr[addr] = mtu
                sessionRecorder?.record(
                    android.os.SystemClock.elapsedRealtime(),
                    com.canbagi.app.domain.SessionEventType.GATT_SERVER_EVENT,
                    "op" to "mtu",
                    "peer" to com.canbagi.app.domain.RelayGattSessionHandler.hash4Hex(addr),
                    "mtu" to mtu
                )
                syncHandler?.onMtuChanged(addr, mtu)
            }

            override fun onCharacteristicReadRequest(
                device: BluetoothDevice,
                requestId: Int,
                offset: Int,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid == SpikeConfig.TEST_FULL_PACKET_CHAR_UUID) {
                    val payload = fullPacketProvider()
                    if (payload != null) {
                        val maxChunk = ((peerMtuByAddr[device.address] ?: 23) - 1).coerceAtLeast(22)
                        val slice = if (offset >= payload.size) {
                            ByteArray(0)
                        } else {
                            payload.copyOfRange(offset, minOf(payload.size, offset + maxChunk))
                        }
                        sessionRecorder?.record(
                            android.os.SystemClock.elapsedRealtime(),
                            com.canbagi.app.domain.SessionEventType.GATT_SERVER_EVENT,
                            "op" to "read",
                            "peer" to com.canbagi.app.domain.RelayGattSessionHandler.hash4Hex(device.address ?: ""),
                            "offset" to offset,
                            "len" to slice.size
                        )
                        server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
                    } else {
                        server?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                    }
                    return
                }
                val handler = syncHandler
                val addr = device.address
                if (handler != null && addr != null && (
                        characteristic.uuid == SpikeConfig.SYNC_SUMMARY_CHAR_UUID ||
                        characteristic.uuid == SpikeConfig.SYNC_TRANSFER_CHAR_UUID ||
                        characteristic.uuid == SpikeConfig.SYNC_ACK_CHAR_UUID
                    )
                ) {
                    val res = handler.onCharacteristicRead(addr, characteristic.uuid)
                    sessionRecorder?.record(
                        android.os.SystemClock.elapsedRealtime(),
                        com.canbagi.app.domain.SessionEventType.GATT_SERVER_EVENT,
                        "op" to "sync_read",
                        "peer" to com.canbagi.app.domain.RelayGattSessionHandler.hash4Hex(addr),
                        "char" to characteristic.uuid.toString().take(8),
                        "ok" to res.success,
                        "len" to res.payload.size
                    )
                    if (res.success) {
                        server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, res.payload)
                    } else {
                        server?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                    }
                } else {
                    server?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                }
            }

            override fun onCharacteristicWriteRequest(
                device: BluetoothDevice,
                requestId: Int,
                characteristic: BluetoothGattCharacteristic,
                preparedWrite: Boolean,
                responseNeeded: Boolean,
                offset: Int,
                value: ByteArray?
            ) {
                val handler = syncHandler
                val addr = device.address
                val ok = if (handler != null && addr != null && value != null && (
                        characteristic.uuid == SpikeConfig.SYNC_SUMMARY_CHAR_UUID ||
                        characteristic.uuid == SpikeConfig.SYNC_TRANSFER_CHAR_UUID ||
                        characteristic.uuid == SpikeConfig.SYNC_ACK_CHAR_UUID
                    )
                ) {
                    val wr = handler.onCharacteristicWrite(addr, characteristic.uuid, value).success
                    sessionRecorder?.record(
                        android.os.SystemClock.elapsedRealtime(),
                        com.canbagi.app.domain.SessionEventType.GATT_SERVER_EVENT,
                        "op" to "sync_write",
                        "peer" to com.canbagi.app.domain.RelayGattSessionHandler.hash4Hex(addr),
                        "char" to characteristic.uuid.toString().take(8),
                        "ok" to wr,
                        "len" to value.size
                    )
                    wr
                } else {
                    false
                }
                if (responseNeeded) {
                    val status = if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE
                    server?.sendResponse(device, requestId, status, offset, if (ok) value else null)
                }
            }
        }

        val opened = runCatching { btManager.openGattServer(context, cb) }.getOrNull() ?: return false
        val primaryFullService = BluetoothGattService(SpikeConfig.TEST_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        primaryFullService.addCharacteristic(
            BluetoothGattCharacteristic(
                SpikeConfig.TEST_FULL_PACKET_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
        )
        val syncService = BluetoothGattService(SpikeConfig.SYNC_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        syncService.addCharacteristic(
            BluetoothGattCharacteristic(
                SpikeConfig.SYNC_SUMMARY_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_READ or BluetoothGattCharacteristic.PERMISSION_WRITE
            )
        )
        syncService.addCharacteristic(
            BluetoothGattCharacteristic(
                SpikeConfig.SYNC_TRANSFER_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ or BluetoothGattCharacteristic.PERMISSION_WRITE
            )
        )
        syncService.addCharacteristic(
            BluetoothGattCharacteristic(
                SpikeConfig.SYNC_ACK_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_READ or BluetoothGattCharacteristic.PERMISSION_WRITE
            )
        )

        val q = com.canbagi.app.domain.GattServerServiceQueue<BluetoothGattService>(
            addServiceAction = { svc ->
                runCatching { opened.addService(svc) }.getOrDefault(false)
            },
            onAllServicesAdded = {
                if (server === opened) {
                    servicesReady = true
                    onServicesReady?.invoke()
                }
            }
        )
        serviceQueue = q
        server = opened
        q.enqueueAll(listOf(primaryFullService, syncService))
        return true
    }

    @SuppressLint("MissingPermission")
    override fun stopServer() {
        val s = server ?: return
        server = null
        servicesReady = false
        serviceQueue?.clear()
        serviceQueue = null
        peerMtuByAddr.clear()
        activeDevices.clear()
        runCatching { s.close() }
    }

    override fun isRunning(): Boolean = server != null
    override fun hasActiveConnections(): Boolean = activeDevices.isNotEmpty()
}

/**
 * Faz 14 G3 — Taşıyıcı varlık yayını Android BLE transport (CİHAZ TESTİ BEKLİYOR).
 * Yalnızca 128-bit SYNC_SERVICE_UUID yayınlar; üretici verisi YOK, LOW_POWER + TX_MEDIUM.
 */
class AndroidCarrierBeaconTransport(
    private val context: Context,
    private val sessionRecorder: SessionRecorder? = null
) : com.canbagi.app.domain.CarrierBeaconTransport {
    private var advCallback: AdvertiseCallback? = null

    @Volatile
    private var active = false

    @SuppressLint("MissingPermission")
    override fun isMultipleAdvertisementSupported(): Boolean {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btManager?.adapter?.isMultipleAdvertisementSupported == true
    }

    @SuppressLint("MissingPermission")
    override fun startCarrierBeacon(
        serviceUuid: java.util.UUID,
        txPowerLevel: AdvertiseTxPowerLevel
    ): Boolean {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) return false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val advertiser = btManager?.adapter?.bluetoothLeAdvertiser ?: return false
        stopCarrierBeacon()

        val settings = buildCarrierAdvertiseSettings(txPowerLevel)
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(serviceUuid))
            .build()

        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                active = true
            }

            override fun onStartFailure(errorCode: Int) {
                active = false
                BleErrorTracker.recordAdvertiseFailure(errorCode)
                sessionRecorder?.record(
                    android.os.SystemClock.elapsedRealtime(),
                    SessionEventType.ADV_FAILURE,
                    "api" to "CARRIER",
                    "code" to errorCode,
                    "desc" to com.canbagi.app.domain.AdvertiseFailureCodes.describe(errorCode)
                )
            }
        }
        advCallback = cb
        return runCatching {
            advertiser.startAdvertising(settings, data, cb)
            active = true
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    override fun stopCarrierBeacon() {
        val cb = advCallback ?: return
        advCallback = null
        active = false
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        runCatching { btManager?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) }
    }

    override fun isCarrierBeaconActive(): Boolean = active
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
        val totalCapMs = timeoutMs.coerceIn(1_000L, 15_000L)
        val perAttemptCapMs = (totalCapMs / 2L).coerceIn(1_500L, 5_800L)
        val overallDeadlineMs = android.os.SystemClock.elapsedRealtime() + totalCapMs
        val retryCoordinator = GattRetryCoordinator(
            connectAndRead = { handle, _, onOutcome ->
                val remaining = (overallDeadlineMs - android.os.SystemClock.elapsedRealtime())
                if (remaining < 700L) {
                    onOutcome(GattAttemptOutcome.Failure(8, "GATT toplam ${totalCapMs / 1000} sn siniri asildi"))
                } else {
                    connectOnce(handle, remaining.coerceAtMost(perAttemptCapMs).coerceAtLeast(700L), onOutcome)
                }
            },
            closeGatt = { cancelAllInternal() },
            scheduleDelayed = { delayMs, action ->
                val remaining = (overallDeadlineMs - android.os.SystemClock.elapsedRealtime())
                if (remaining > 700L) {
                    mainHandler.postDelayed(action, delayMs.coerceAtMost(remaining - 700L))
                } else {
                    action()
                }
            },
            maxAttempts = 3
        )
        mainHandler.post {
            cancelAllInternal()
            retryCoordinator.fetchWithRetry(deviceHandle, onResult)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectOnce(
        deviceHandle: String,
        timeoutMs: Long,
        onOutcome: (GattAttemptOutcome) -> Unit
    ) {
        mainHandler.post {
            cancelAllInternal()
            val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val device = runCatching { btManager?.adapter?.getRemoteDevice(deviceHandle) }.getOrNull()
            if (device == null) {
                onOutcome(GattAttemptOutcome.Failure(-1, "Cihaz bulunamadı"))
                return@post
            }

            val token = ++activeToken
            var completed = false
            val opGuard = com.canbagi.app.domain.GattClientOperationGuard()

            fun finishOnce(outcome: GattAttemptOutcome) {
                mainHandler.post {
                    if (completed || token != activeToken) return@post
                    completed = true
                    cancelAllInternal()
                    onOutcome(outcome)
                }
            }

            val timeoutTask = Runnable { finishOnce(GattAttemptOutcome.Failure(8, "GATT timeout")) }
            activeTimeout = timeoutTask
            mainHandler.postDelayed(timeoutTask, timeoutMs)

            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finishOnce(GattAttemptOutcome.Failure(status, "GATT status=$status"))
                    } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                        if (!gatt.requestMtu(247) && opGuard.tryBeginDiscoverServices()) {
                            gatt.discoverServices()
                        }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finishOnce(GattAttemptOutcome.Failure(8, "GATT disconnected"))
                    }
                }

                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                    if (opGuard.tryBeginDiscoverServices()) {
                        gatt.discoverServices()
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finishOnce(GattAttemptOutcome.Failure(status, "discoverServices status=$status"))
                        return
                    }
                    if (!opGuard.tryBeginRead()) return
                    val ch = gatt.getService(SpikeConfig.TEST_SERVICE_UUID)
                        ?.getCharacteristic(SpikeConfig.TEST_FULL_PACKET_CHAR_UUID)
                    if (ch == null) {
                        finishOnce(GattAttemptOutcome.Failure(-2, "Packet karakteristiği bulunamadı"))
                        return
                    }
                    if (!gatt.readCharacteristic(ch)) {
                        finishOnce(GattAttemptOutcome.Failure(-3, "readCharacteristic baslatilamadi"))
                    }
                }

                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                    status: Int
                ) {
                    if (status == BluetoothGatt.GATT_SUCCESS) finishOnce(GattAttemptOutcome.Success(value))
                    else finishOnce(GattAttemptOutcome.Failure(status, "read status=$status"))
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
                        if (status == BluetoothGatt.GATT_SUCCESS) finishOnce(GattAttemptOutcome.Success(v))
                        else finishOnce(GattAttemptOutcome.Failure(status, "read status=$status"))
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

/**
 * Faz 14 G4 — Gerçek Android BLE SYNC GATT istemcisi (CİHAZ TESTİ BEKLİYOR).
 * MTU 247 + parça başlığı üzerinden SUMMARY yazma, TRANSFER okuma ve opsiyonel ACK yazma.
 */
class AndroidRelayGattClientTransport(
    private val context: Context
) : com.canbagi.app.domain.RelayGattClientTransport {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionSeq = java.util.concurrent.atomic.AtomicInteger(1)

    @SuppressLint("MissingPermission")
    override fun exchangeWithCarrier(
        peerHandle: String,
        clientSummaryBytes: ByteArray,
        pendingServerAcksFrameBytes: ByteArray?,
        timeoutMs: Long,
        onResult: (Result<com.canbagi.app.domain.RelayExchangeOutput>) -> Unit
    ) {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            onResult(Result.failure(IllegalStateException("MISSING_PERMISSIONS")))
            return
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val device = runCatching { btManager?.adapter?.getRemoteDevice(peerHandle) }.getOrNull()
        if (device == null) {
            onResult(Result.failure(IllegalStateException("PEER_NOT_FOUND")))
            return
        }

        mainHandler.post {
            val cappedMs = timeoutMs.coerceIn(1_000L, 15_000L)
            var finished = false
            var gattRef: BluetoothGatt? = null
            var effectiveMaxChunk = 20
            val opGuard = com.canbagi.app.domain.GattClientOperationGuard()
            val startAtMs = android.os.SystemClock.elapsedRealtime()
            var connectedAtMs: Long? = null
            var mtuAtMs: Long? = null
            var discoveredAtMs: Long? = null

            fun stageSuffix(): String {
                val c = connectedAtMs?.let { it - startAtMs }
                val m = if (connectedAtMs != null && mtuAtMs != null) mtuAtMs!! - connectedAtMs!! else null
                val d = if (mtuAtMs != null && discoveredAtMs != null) discoveredAtMs!! - mtuAtMs!! else null
                return "(c=${c ?: -1},m=${m ?: -1},d=${d ?: -1})"
            }

            val timeoutRunnable = Runnable {
                if (!finished) {
                    finished = true
                    runCatching { gattRef?.disconnect(); gattRef?.close() }
                    onResult(Result.failure(IllegalStateException("RELAY_GATT_TIMEOUT${stageSuffix()}")))
                }
            }
            mainHandler.postDelayed(timeoutRunnable, cappedMs)

            fun finish(res: Result<com.canbagi.app.domain.RelayExchangeOutput>) {
                mainHandler.post {
                    if (finished) return@post
                    finished = true
                    mainHandler.removeCallbacks(timeoutRunnable)
                    runCatching { gattRef?.disconnect(); gattRef?.close() }
                    onResult(res)
                }
            }

            var writeQueue: MutableList<ByteArray> = mutableListOf()
            var ackQueue: MutableList<ByteArray> = mutableListOf()
            val reassembler = com.canbagi.app.domain.RelayChunkReassembler()
            var readTransferChar: BluetoothGattCharacteristic? = null
            var ackChar: BluetoothGattCharacteristic? = null
            var capturedTransfer: ByteArray? = null
            var writingSummary = true

            @Suppress("DEPRECATION")
            fun writeNextChunk(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, chunk: ByteArray) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeCharacteristic(ch, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                } else {
                    ch.value = chunk
                    gatt.writeCharacteristic(ch)
                }
            }

            val cb = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finish(Result.failure(IllegalStateException("CONN_STATUS_${status}${stageSuffix()}")))
                    } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                        connectedAtMs = android.os.SystemClock.elapsedRealtime()
                        if (!gatt.requestMtu(247) && opGuard.tryBeginDiscoverServices()) {
                            mtuAtMs = android.os.SystemClock.elapsedRealtime()
                            gatt.discoverServices()
                        }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finish(Result.failure(IllegalStateException("DISCONNECTED${stageSuffix()}")))
                    }
                }

                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                    mtuAtMs = android.os.SystemClock.elapsedRealtime()
                    effectiveMaxChunk = (mtu - 3).coerceIn(
                        com.canbagi.app.domain.RelayTransportChunker.MIN_CHUNK_BYTES,
                        com.canbagi.app.domain.RelayTransportChunker.DEFAULT_MAX_CHUNK_BYTES
                    )
                    if (opGuard.tryBeginDiscoverServices()) {
                        gatt.discoverServices()
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    discoveredAtMs = android.os.SystemClock.elapsedRealtime()
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finish(Result.failure(IllegalStateException("DISCOVER_${status}${stageSuffix()}")))
                        return
                    }
                    if (!opGuard.tryBeginRead()) return
                    val svc = gatt.getService(SpikeConfig.SYNC_SERVICE_UUID)
                    val xfer = svc?.getCharacteristic(SpikeConfig.SYNC_TRANSFER_CHAR_UUID)
                    if (xfer == null) {
                        finish(Result.failure(IllegalStateException("NO_SYNC_SERVICE")))
                        return
                    }
                    readTransferChar = xfer
                    ackChar = svc.getCharacteristic(SpikeConfig.SYNC_ACK_CHAR_UUID)
                    val sid1 = (sessionSeq.getAndIncrement() and 0xFFFF).coerceAtLeast(1)
                    writeQueue = com.canbagi.app.domain.RelayTransportChunker.split(
                        clientSummaryBytes, sid1, effectiveMaxChunk
                    ).toMutableList()
                    if (pendingServerAcksFrameBytes != null && pendingServerAcksFrameBytes.isNotEmpty() && ackChar != null) {
                        val sid2 = (sessionSeq.getAndIncrement() and 0xFFFF).coerceAtLeast(1)
                        ackQueue = com.canbagi.app.domain.RelayTransportChunker.split(
                            pendingServerAcksFrameBytes, sid2, effectiveMaxChunk
                        ).toMutableList()
                    }
                    writingSummary = true
                    writeNextChunk(gatt, xfer, writeQueue.removeAt(0))
                }

                override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finish(Result.failure(IllegalStateException("WRITE_ERR_$status")))
                        return
                    }
                    if (writingSummary) {
                        if (writeQueue.isNotEmpty()) {
                            writeNextChunk(gatt, characteristic, writeQueue.removeAt(0))
                        } else {
                            writingSummary = false
                            readTransferChar?.let { gatt.readCharacteristic(it) }
                                ?: finish(Result.failure(IllegalStateException("NO_XFER_CHAR")))
                        }
                    } else {
                        if (ackQueue.isNotEmpty()) {
                            writeNextChunk(gatt, characteristic, ackQueue.removeAt(0))
                        } else {
                            val now = android.os.SystemClock.elapsedRealtime()
                            val cMs = connectedAtMs?.let { (it - startAtMs).coerceAtLeast(0L) }
                            val mMs = if (connectedAtMs != null && mtuAtMs != null) (mtuAtMs!! - connectedAtMs!!).coerceAtLeast(0L) else null
                            val dMs = if (mtuAtMs != null && discoveredAtMs != null) (discoveredAtMs!! - mtuAtMs!!).coerceAtLeast(0L) else null
                            val xMs = discoveredAtMs?.let { (now - it).coerceAtLeast(0L) }
                            finish(
                                Result.success(
                                    com.canbagi.app.domain.RelayExchangeOutput(
                                        transferFrameBytes = capturedTransfer ?: ByteArray(0),
                                        ackSent = true,
                                        connectMs = cMs,
                                        mtuMs = mMs,
                                        discoverMs = dMs,
                                        transferMs = xMs
                                    )
                                )
                            )
                        }
                    }
                }

                override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                    handleRead(gatt, value, status)
                }

                @Deprecated("Deprecated in API 33")
                override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        @Suppress("DEPRECATION")
                        handleRead(gatt, characteristic.value ?: ByteArray(0), status)
                    }
                }

                private fun handleRead(gatt: BluetoothGatt, value: ByteArray, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finish(Result.failure(IllegalStateException("READ_ERR_$status")))
                        return
                    }
                    val assembled = runCatching { reassembler.acceptChunk(value) }.getOrElse {
                        finish(Result.failure(it))
                        return
                    }
                    if (assembled == null) {
                        readTransferChar?.let { gatt.readCharacteristic(it) }
                        return
                    }
                    capturedTransfer = assembled
                    if (ackQueue.isNotEmpty() && ackChar != null) {
                        writeNextChunk(gatt, ackChar!!, ackQueue.removeAt(0))
                    } else {
                        val now = android.os.SystemClock.elapsedRealtime()
                        val cMs = connectedAtMs?.let { (it - startAtMs).coerceAtLeast(0L) }
                        val mMs = if (connectedAtMs != null && mtuAtMs != null) (mtuAtMs!! - connectedAtMs!!).coerceAtLeast(0L) else null
                        val dMs = if (mtuAtMs != null && discoveredAtMs != null) (discoveredAtMs!! - mtuAtMs!!).coerceAtLeast(0L) else null
                        val xMs = discoveredAtMs?.let { (now - it).coerceAtLeast(0L) }
                        finish(
                            Result.success(
                                com.canbagi.app.domain.RelayExchangeOutput(
                                    transferFrameBytes = assembled,
                                    ackSent = false,
                                    connectMs = cMs,
                                    mtuMs = mMs,
                                    discoverMs = dMs,
                                    transferMs = xMs
                                )
                            )
                        )
                    }
                }
            }
            gattRef = device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
        }
    }
}

internal fun buildLegacyAdvertiseSettings(request: AdvertiseRequest): AdvertiseSettings {
    val advMode = when {
        request.intervalMs <= 150L -> AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
        request.intervalMs <= 500L -> AdvertiseSettings.ADVERTISE_MODE_BALANCED
        else -> AdvertiseSettings.ADVERTISE_MODE_LOW_POWER
    }
    val txPower = when (request.txPowerLevel) {
        AdvertiseTxPowerLevel.ULTRA_LOW -> AdvertiseSettings.ADVERTISE_TX_POWER_ULTRA_LOW
        AdvertiseTxPowerLevel.LOW -> AdvertiseSettings.ADVERTISE_TX_POWER_LOW
        AdvertiseTxPowerLevel.MEDIUM -> AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM
        AdvertiseTxPowerLevel.HIGH -> AdvertiseSettings.ADVERTISE_TX_POWER_HIGH
    }
    return AdvertiseSettings.Builder()
        .setAdvertiseMode(advMode)
        .setTxPowerLevel(txPower)
        .setConnectable(request.connectable)
        .setTimeout(0)
        .build()
}

internal fun buildCarrierAdvertiseSettings(
    txPowerLevel: AdvertiseTxPowerLevel,
    fastMode: Boolean = true
): AdvertiseSettings {
    val txPower = when (txPowerLevel) {
        AdvertiseTxPowerLevel.ULTRA_LOW -> AdvertiseSettings.ADVERTISE_TX_POWER_ULTRA_LOW
        AdvertiseTxPowerLevel.LOW -> AdvertiseSettings.ADVERTISE_TX_POWER_LOW
        AdvertiseTxPowerLevel.MEDIUM -> AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM
        AdvertiseTxPowerLevel.HIGH -> AdvertiseSettings.ADVERTISE_TX_POWER_HIGH
    }
    val advMode = if (fastMode) {
        AdvertiseSettings.ADVERTISE_MODE_BALANCED
    } else {
        AdvertiseSettings.ADVERTISE_MODE_LOW_POWER
    }
    return AdvertiseSettings.Builder()
        .setAdvertiseMode(advMode)
        .setTxPowerLevel(txPower)
        .setConnectable(true)
        .setTimeout(0)
        .build()
}
