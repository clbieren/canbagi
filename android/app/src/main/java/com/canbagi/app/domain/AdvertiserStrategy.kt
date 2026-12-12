package com.canbagi.app.domain

/**
 * Faz 13 G3 — BLE Yayın API Stratejisi (M1: Legacy startAdvertising / M2: API 26+ startAdvertisingSet).
 * - Tek set kuralı: aynı anda iki yayın seti ASLA açılmaz.
 * - Varsayılan strateji M1 (LEGACY_START_ADVERTISING) korunur; yapılandırma veya G1 deneyiyle seçilebilir.
 */
enum class AdvertiseTxPowerLevel(
    val labelTr: String,
    val reportCode: String
) {
    ULTRA_LOW("Çok düşük", "ULTRA_LOW"),
    LOW("Düşük", "LOW"),
    MEDIUM("Orta", "MEDIUM"),
    HIGH("Yüksek", "HIGH")
}

/**
 * Faz 14.1 G1 — Yalnızca debug/test derlemelerinde yayın gücü seçimine izin verir;
 * release derlemesinde seçici gizlenir ve daima mevcut varsayılanlar (SOS=HIGH, Taşıyıcı=MEDIUM) zorlanır.
 */
class TxPowerOverridePolicy(
    val isDebugBuild: Boolean
) {
    companion object {
        val DEFAULT_SOS = AdvertiseTxPowerLevel.HIGH
        val DEFAULT_CARRIER = AdvertiseTxPowerLevel.MEDIUM
    }

    val isSelectorVisible: Boolean
        get() = isDebugBuild

    @Volatile
    private var sosSelection: AdvertiseTxPowerLevel = DEFAULT_SOS

    @Volatile
    private var carrierSelection: AdvertiseTxPowerLevel = DEFAULT_CARRIER

    fun selectSosTxPower(level: AdvertiseTxPowerLevel) {
        if (isDebugBuild) sosSelection = level
    }

    fun selectCarrierTxPower(level: AdvertiseTxPowerLevel) {
        if (isDebugBuild) carrierSelection = level
    }

    fun effectiveSosTxPower(): AdvertiseTxPowerLevel =
        if (isDebugBuild) sosSelection else DEFAULT_SOS

    fun effectiveCarrierTxPower(): AdvertiseTxPowerLevel =
        if (isDebugBuild) carrierSelection else DEFAULT_CARRIER
}

enum class AdvertiserApiStrategy {
    LEGACY_START_ADVERTISING,
    ADVERTISING_SET_API26
}

data class AdvertiseRequest(
    val miniBeaconBytes: ByteArray,
    val fullPacketBytes: ByteArray? = null,
    val intervalMs: Long = 100L,
    val mode: AdvertisingTransportMode = AdvertisingTransportMode.LEGACY_1M_ONLY,
    val connectable: Boolean = true,
    val scannable: Boolean = true,
    val includeScanResponse: Boolean = true,
    val strategyOverride: AdvertiserApiStrategy? = null,
    val txPowerLevel: AdvertiseTxPowerLevel = AdvertiseTxPowerLevel.HIGH
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AdvertiseRequest) return false
        return miniBeaconBytes.contentEquals(other.miniBeaconBytes) &&
            intervalMs == other.intervalMs &&
            mode == other.mode &&
            connectable == other.connectable &&
            scannable == other.scannable &&
            includeScanResponse == other.includeScanResponse &&
            strategyOverride == other.strategyOverride &&
            txPowerLevel == other.txPowerLevel
    }

    override fun hashCode(): Int {
        var r = miniBeaconBytes.contentHashCode()
        r = 31 * r + intervalMs.hashCode()
        r = 31 * r + connectable.hashCode()
        r = 31 * r + scannable.hashCode()
        r = 31 * r + includeScanResponse.hashCode()
        r = 31 * r + txPowerLevel.hashCode()
        return r
    }
}

data class AdvertiseRuntimeInfo(
    val apiUsed: String,
    val requestedIntervalMs: Long,
    val grantedTxPowerDbm: Int? = null,
    val grantedIntervalUnits: Int? = null,
    val callbackEvents: List<String> = emptyList(),
    val failureCode: Int? = null
)

interface AdvertiserStrategy {
    val strategyKind: AdvertiserApiStrategy
    fun start(request: AdvertiseRequest): Boolean
    fun stop()
    fun isAdvertising(): Boolean
    fun lastSuccessMonotonicMs(): Long? = null
    fun lastFailureCode(): Int? = null
    fun isStoppedByCallback(): Boolean = false
    fun runtimeInfo(): AdvertiseRuntimeInfo? = null
}

/**
 * Faz 13 G3 — AdvertisingSetCallback'ten gelen TÜM 6 geri çağrıyı ve hata kodlarını
 * saf Kotlin katmanında izler; doğrulanabilir yayın canlılığını (Faz 12.1) aynı kuralla sağlar.
 */
class AdvertisingSetCallbackStateTracker(
    private val monotonicNow: () -> Long = { System.currentTimeMillis() },
    private val onEventLogged: (eventName: String, details: Map<String, String>) -> Unit = { _, _ -> }
) {
    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    var lastSuccessMs: Long? = null
        private set

    @Volatile
    var lastFailureCode: Int? = null
        private set

    @Volatile
    var isStoppedByCallback: Boolean = false
        private set

    @Volatile
    var grantedTxPowerDbm: Int? = null
        private set

    @Volatile
    var grantedIntervalUnits: Int? = null
        private set

    private val lock = Any()
    private val events = mutableListOf<String>()
    val callbackEvents: List<String> get() = synchronized(lock) { events.toList() }

    fun resetBeforeStart(requestedIntervalUnits: Int? = null) {
        synchronized(lock) {
            events.clear()
            grantedIntervalUnits = requestedIntervalUnits
            grantedTxPowerDbm = null
        }
        lastFailureCode = null
        isStoppedByCallback = false
    }

    fun onAdvertisingSetStarted(status: Int, txPowerDbm: Int) {
        recordEvent("onAdvertisingSetStarted", mapOf("status" to status.toString(), "txPower" to txPowerDbm.toString()))
        if (status == 0) {
            isActive = true
            lastFailureCode = null
            isStoppedByCallback = false
            grantedTxPowerDbm = txPowerDbm
            lastSuccessMs = monotonicNow()
        } else {
            isActive = false
            lastFailureCode = status
            isStoppedByCallback = true
            BleErrorTracker.recordAdvertiseFailure(status)
        }
    }

    fun onAdvertisingSetStopped() {
        recordEvent("onAdvertisingSetStopped", emptyMap())
        isActive = false
        isStoppedByCallback = true
    }

    fun onAdvertisingDataSet(status: Int) {
        recordEvent("onAdvertisingDataSet", mapOf("status" to status.toString()))
        if (status != 0) {
            lastFailureCode = status
            BleErrorTracker.recordAdvertiseFailure(status)
        }
    }

    fun onScanResponseDataSet(status: Int) {
        recordEvent("onScanResponseDataSet", mapOf("status" to status.toString()))
        if (status != 0) {
            lastFailureCode = status
            BleErrorTracker.recordAdvertiseFailure(status)
        }
    }

    fun onAdvertisingEnabled(enabled: Boolean, status: Int) {
        recordEvent("onAdvertisingEnabled", mapOf("enabled" to enabled.toString(), "status" to status.toString()))
        if (status != 0) {
            lastFailureCode = status
            isActive = false
            isStoppedByCallback = true
            BleErrorTracker.recordAdvertiseFailure(status)
        } else {
            isActive = enabled
            if (!enabled) isStoppedByCallback = true
        }
    }

    fun onAdvertisingParametersUpdated(status: Int, txPowerDbm: Int, intervalUnits: Int? = null) {
        recordEvent(
            "onAdvertisingParametersUpdated",
            buildMap {
                put("status", status.toString())
                put("txPower", txPowerDbm.toString())
                if (intervalUnits != null) put("intervalUnits", intervalUnits.toString())
            }
        )
        if (status == 0) {
            grantedTxPowerDbm = txPowerDbm
            if (intervalUnits != null) grantedIntervalUnits = intervalUnits
        } else {
            lastFailureCode = status
            BleErrorTracker.recordAdvertiseFailure(status)
        }
    }

    fun markStoppedLocally() {
        isActive = false
        lastSuccessMs = null
    }

    private fun recordEvent(name: String, details: Map<String, String>) {
        synchronized(lock) {
            if (events.size >= 32) events.removeAt(0)
            events.add("$name:${details.entries.joinToString(",") { "${it.key}=${it.value}" }}")
        }
        onEventLogged(name, details)
    }
}

/**
 * Tek aktif reklam setini garanti ederek yapılandırılan stratejiye (Legacy veya AdvertisingSet) devreden BleAdvertiser.
 */
class DelegatingBleAdvertiser(
    @Volatile var configuredStrategy: AdvertiserApiStrategy = AdvertiserApiStrategy.LEGACY_START_ADVERTISING,
    private val legacyStrategy: AdvertiserStrategy,
    private val advSetStrategy: AdvertiserStrategy,
    @Volatile var configuredTxPower: AdvertiseTxPowerLevel = AdvertiseTxPowerLevel.HIGH
) : BleAdvertiser {

    @Volatile
    private var activeStrategy: AdvertiserStrategy = legacyStrategy

    override fun startAdvertising(
        miniBeaconBytes: ByteArray,
        fullPacketBytes: ByteArray?,
        intervalMs: Long,
        mode: AdvertisingTransportMode
    ): Boolean = startWithRequest(
        AdvertiseRequest(
            miniBeaconBytes = miniBeaconBytes,
            fullPacketBytes = fullPacketBytes,
            intervalMs = intervalMs,
            mode = mode,
            connectable = true,
            scannable = true,
            includeScanResponse = true,
            strategyOverride = configuredStrategy,
            txPowerLevel = configuredTxPower
        )
    )

    fun startWithRequest(request: AdvertiseRequest): Boolean {
        val chosenKind = request.strategyOverride ?: configuredStrategy
        val target = when (chosenKind) {
            AdvertiserApiStrategy.LEGACY_START_ADVERTISING -> legacyStrategy
            AdvertiserApiStrategy.ADVERTISING_SET_API26 -> advSetStrategy
        }
        // Tek set kuralı: diğer strateji veya mevcut aktif set açıksa önce kesin durdur
        if (activeStrategy !== target) {
            activeStrategy.stop()
        } else if (target.isAdvertising()) {
            target.stop()
        }
        activeStrategy = target
        return target.start(request)
    }

    override fun stopAdvertising() {
        legacyStrategy.stop()
        advSetStrategy.stop()
    }

    override fun isAdvertising(): Boolean = activeStrategy.isAdvertising()
    override fun lastSuccessMonotonicMs(): Long? = activeStrategy.lastSuccessMonotonicMs()
    override fun lastFailureCode(): Int? = activeStrategy.lastFailureCode()
    override fun isStoppedByCallback(): Boolean = activeStrategy.isStoppedByCallback()
    fun runtimeInfo(): AdvertiseRuntimeInfo? = activeStrategy.runtimeInfo()
}
