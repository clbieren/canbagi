package com.canbagi.core.trigger

import kotlin.math.abs
import kotlin.math.sqrt

enum class AutoTriggerState {
    IDLE,
    SHOCK_DETECTED,
    COUNTDOWN,
    AUTO_SOS
}

/**
 * Rapor 5.5 — Otomatik Tetikleme Esikleri.
 * ONEMLI: Tum esik ve sureler "BASLANGIC HIPOTEZI — CIHAZDA KALIBRE EDILECEK"tir;
 * gercek deprem / ivmeolcer verisi ile dogrulanmamistir.
 */
data class AutoTriggerConfig(
    val shockNetThresholdMs2: Double = 4.5,       // |mag - 9.81| >= 4.5 m/s^2
    val sustainedShockDurationMs: Long = 3_000L,  // En az 3 sn surekli sarsinti (tek darbe/dusme elenir)
    val minShockSamples: Int = 5,                 // En az 5 yuksek ivme ornegi
    val stillnessDurationMs: Long = 10_000L,      // Sarsinti sonrasi 10 sn hareketsizlik
    val stillnessMaxNetMs2: Double = 0.8,         // Hareketsizlikte |mag - 9.81| <= 0.8 m/s^2
    val countdownSeconds: Int = 45,               // 30..60 sn arasi yapilandirilabilir
    val shockTimeoutWithoutStillnessMs: Long = 20_000L
) {
    init {
        require(countdownSeconds in 30..60) { "countdownSeconds 30..60 sn olmalidir: $countdownSeconds" }
        require(shockNetThresholdMs2 > 0.0) { "shockNetThresholdMs2 pozitif olmalidir" }
        require(sustainedShockDurationMs >= 1_000L) { "sustainedShockDurationMs >= 1000 ms olmalidir" }
        require(stillnessDurationMs >= 3_000L) { "stillnessDurationMs >= 3000 ms olmalidir" }
    }
}

data class AccelSample(
    val timestampMs: Long,
    val ax: Double,
    val ay: Double,
    val az: Double
) {
    fun netDynamicMs2(): Double = abs(sqrt(ax * ax + ay * ay + az * az) - 9.81)
}

data class AutoSosEvent(
    val triggeredAtMs: Long,
    val triggerFlag: String = "auto", // Rapor 5.5: otomatik SOS daima trigger=auto tasir
    val networkLostAtTrigger: Boolean,
    val shockPeakMs2: Double,
    val shockDurationMs: Long
)

/**
 * Saf Kotlin Otomatik Tetikleme Durum Makinesi (`:core`).
 * IDLE -> SHOCK_DETECTED -> COUNTDOWN -> AUTO_SOS (+ her an iptal edilebilir).
 * Yalnizca geri sayim baslatir; dogrudan 112 aramaz, her zaman kullanici tarafindan iptal edilebilir.
 */
class AutoTriggerMachine(
    val config: AutoTriggerConfig = AutoTriggerConfig()
) {
    var state: AutoTriggerState = AutoTriggerState.IDLE
        private set

    var hasNetwork: Boolean = true
        private set

    var lastAutoSosEvent: AutoSosEvent? = null
        private set

    private var shockStartMs: Long = -1L
    private var lastShockMs: Long = -1L
    private var shockSampleCount: Int = 0
    private var shockPeakMs2: Double = 0.0
    private var stillnessStartMs: Long = -1L
    private var countdownStartMs: Long = -1L

    fun onConnectivityChanged(hasNetwork: Boolean) {
        this.hasNetwork = hasNetwork
    }

    fun onUserInteraction(timestampMs: Long) {
        if (state == AutoTriggerState.SHOCK_DETECTED || state == AutoTriggerState.COUNTDOWN) {
            resetToIdle()
        }
    }

    fun onStepDetected(timestampMs: Long) {
        if (state == AutoTriggerState.SHOCK_DETECTED || state == AutoTriggerState.COUNTDOWN) {
            resetToIdle()
        }
    }

    fun cancel(): Boolean {
        if (state == AutoTriggerState.IDLE) return false
        resetToIdle()
        return true
    }

    fun onAccelSample(sample: AccelSample): AutoTriggerState {
        val net = sample.netDynamicMs2()
        val ts = sample.timestampMs

        when (state) {
            AutoTriggerState.IDLE -> {
                if (net >= config.shockNetThresholdMs2) {
                    if (shockStartMs < 0L || (ts - lastShockMs) > 2_500L) {
                        shockStartMs = ts
                        shockSampleCount = 1
                        shockPeakMs2 = net
                    } else {
                        shockSampleCount++
                        if (net > shockPeakMs2) shockPeakMs2 = net
                    }
                    lastShockMs = ts
                    if (shockSampleCount >= config.minShockSamples &&
                        (ts - shockStartMs) >= config.sustainedShockDurationMs
                    ) {
                        state = AutoTriggerState.SHOCK_DETECTED
                        stillnessStartMs = -1L
                    }
                } else if (shockStartMs >= 0L && (ts - lastShockMs) > 2_500L) {
                    // Tekil kisa darbe (masa dusmesi, cukur) -> sifirla
                    shockStartMs = -1L
                    shockSampleCount = 0
                    shockPeakMs2 = 0.0
                }
            }

            AutoTriggerState.SHOCK_DETECTED -> {
                if (net >= config.shockNetThresholdMs2) {
                    lastShockMs = ts
                    if (net > shockPeakMs2) shockPeakMs2 = net
                    stillnessStartMs = -1L
                } else if (net <= config.stillnessMaxNetMs2) {
                    if (stillnessStartMs < 0L) stillnessStartMs = ts
                    if ((ts - stillnessStartMs) >= config.stillnessDurationMs) {
                        state = AutoTriggerState.COUNTDOWN
                        countdownStartMs = ts
                    }
                } else {
                    // Orta duzey hareket (telefona uzanma/yurume) hareketsizligi bozar
                    stillnessStartMs = -1L
                    if ((ts - lastShockMs) > config.shockTimeoutWithoutStillnessMs) {
                        resetToIdle()
                    }
                }
            }

            AutoTriggerState.COUNTDOWN -> {
                // Geri sayim sirasinda belirgin hareket (telefona uzanma/yurume) geri sayimi iptal eder
                if (net > 2.0) {
                    resetToIdle()
                    return state
                }
                if ((ts - countdownStartMs) >= config.countdownSeconds * 1_000L) {
                    state = AutoTriggerState.AUTO_SOS
                    lastAutoSosEvent = AutoSosEvent(
                        triggeredAtMs = ts,
                        triggerFlag = "auto",
                        networkLostAtTrigger = !hasNetwork,
                        shockPeakMs2 = shockPeakMs2,
                        shockDurationMs = (lastShockMs - shockStartMs).coerceAtLeast(0L)
                    )
                }
            }

            AutoTriggerState.AUTO_SOS -> {
                // Zaten tetiklendi; yalnizca cancel() ile sifirlanir
            }
        }
        return state
    }

    fun tick(nowMs: Long): AutoTriggerState {
        if (state == AutoTriggerState.COUNTDOWN && countdownStartMs >= 0L) {
            if ((nowMs - countdownStartMs) >= config.countdownSeconds * 1_000L) {
                state = AutoTriggerState.AUTO_SOS
                lastAutoSosEvent = AutoSosEvent(
                    triggeredAtMs = nowMs,
                    triggerFlag = "auto",
                    networkLostAtTrigger = !hasNetwork,
                    shockPeakMs2 = shockPeakMs2,
                    shockDurationMs = (lastShockMs - shockStartMs).coerceAtLeast(0L)
                )
            }
        }
        return state
    }

    private fun resetToIdle() {
        state = AutoTriggerState.IDLE
        shockStartMs = -1L
        lastShockMs = -1L
        shockSampleCount = 0
        shockPeakMs2 = 0.0
        stillnessStartMs = -1L
        countdownStartMs = -1L
    }
}
