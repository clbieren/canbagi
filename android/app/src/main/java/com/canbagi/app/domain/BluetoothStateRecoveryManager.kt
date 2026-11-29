package com.canbagi.app.domain

enum class BluetoothAdapterState {
    OFF,
    TURNING_OFF,
    ON,
    TURNING_ON
}

/**
 * Faz 9.5 G2 — Android'den bağımsız Bluetooth durum izleme ve otomatik yeniden başlatma yöneticisi.
 * Koruma Modu aktifken STATE_ON'da yayın ve taramayı üstel bekleme (en fazla 5 deneme) ile yeniden başlatır.
 * STATE_OFF'ta (uçak modu dahil) uyarı bayrağını açar ve bekleyen yeniden denemeleri iptal eder.
 */
class BluetoothStateRecoveryManager(
    private val isProtectionActive: () -> Boolean,
    private val restartAdvertising: () -> Boolean,
    private val restartScanning: () -> Boolean,
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit,
    private val onStateTransition: (BluetoothAdapterState) -> Unit = {},
    val maxAttempts: Int = 5,
    val baseBackoffMs: Long = 1_000L,
    val maxBackoffMs: Long = 30_000L
) {
    var isBluetoothOn: Boolean = true
        private set
    var showBluetoothOffWarning: Boolean = false
        private set
    var offEventCount: Int = 0
        private set
    var onEventCount: Int = 0
        private set
    var currentCycleAttempts: Int = 0
        private set
    var totalRestartCalls: Int = 0
        private set
    var retriesExhausted: Boolean = false
        private set

    private var generation: Int = 0

    fun onBluetoothStateChanged(state: BluetoothAdapterState) {
        onStateTransition(state)
        when (state) {
            BluetoothAdapterState.OFF -> {
                generation++
                if (isBluetoothOn) {
                    offEventCount++
                }
                isBluetoothOn = false
                showBluetoothOffWarning = true
                retriesExhausted = false
            }
            BluetoothAdapterState.ON -> {
                val gen = ++generation
                if (!isBluetoothOn) {
                    onEventCount++
                }
                isBluetoothOn = true
                showBluetoothOffWarning = false
                retriesExhausted = false
                currentCycleAttempts = 0
                if (isProtectionActive()) {
                    attemptRestart(gen)
                }
            }
            BluetoothAdapterState.TURNING_OFF -> {
                generation++
            }
            BluetoothAdapterState.TURNING_ON -> Unit
        }
    }

    /** Uçak modu açılınca Bluetooth kapandıysa aynı akışı tetikler. */
    fun onAirplaneModeChanged(airplaneModeOn: Boolean, bluetoothCurrentlyEnabled: Boolean) {
        if (airplaneModeOn && !bluetoothCurrentlyEnabled) {
            onBluetoothStateChanged(BluetoothAdapterState.OFF)
        } else if (bluetoothCurrentlyEnabled && !isBluetoothOn) {
            onBluetoothStateChanged(BluetoothAdapterState.ON)
        }
    }

    private fun attemptRestart(expectedGen: Int) {
        if (expectedGen != generation || !isBluetoothOn || !isProtectionActive()) return
        if (currentCycleAttempts >= maxAttempts) {
            retriesExhausted = true
            return
        }
        currentCycleAttempts++
        totalRestartCalls++
        val advOk = runCatching { restartAdvertising() }.getOrDefault(false)
        val scanOk = runCatching { restartScanning() }.getOrDefault(false)
        if (advOk && scanOk) {
            retriesExhausted = false
            return
        }
        if (currentCycleAttempts >= maxAttempts) {
            retriesExhausted = true
            return
        }
        val backoff = (baseBackoffMs * (1L shl (currentCycleAttempts - 1))).coerceAtMost(maxBackoffMs)
        scheduleDelayed(backoff) {
            attemptRestart(expectedGen)
        }
    }
}
