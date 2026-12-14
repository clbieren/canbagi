package com.canbagi.app.domain

import com.canbagi.core.PowerPolicyConfig
import com.canbagi.core.PowerProfile
import com.canbagi.core.PowerStateMachine
import com.canbagi.core.PowerTier

data class PowerRuntimeStep(
    val powerProfile: PowerProfile,
    val advDecision: AdvertiseModeDecision,
    val effectiveAdvIntervalMs: Long,
    val tierChanged: Boolean,
    val advModeChanged: Boolean
)

/**
 * Faz 12 G6(c) — Pil logu YALNIZCA değişimde ve en fazla [minIntervalMs] (30 sn) aralıkla yazılır.
 */
class BatteryLogThrottle(
    val minIntervalMs: Long = 30_000L
) {
    private var lastLoggedPercent: Int? = null
    private var lastLoggedCharging: Boolean? = null
    private var lastLoggedMs: Long? = null

    @Synchronized
    fun shouldLog(percent: Int?, isCharging: Boolean, nowMs: Long): Boolean {
        if (percent == null) return false
        val prevPct = lastLoggedPercent
        val prevChg = lastLoggedCharging
        val prevMs = lastLoggedMs
        if (prevPct == null || prevMs == null) {
            lastLoggedPercent = percent
            lastLoggedCharging = isCharging
            lastLoggedMs = nowMs
            return true
        }
        val changed = (percent != prevPct) || (isCharging != prevChg)
        if (!changed) return false
        if ((nowMs - prevMs) < minIntervalMs) return false
        lastLoggedPercent = percent
        lastLoggedCharging = isCharging
        lastLoggedMs = nowMs
        return true
    }
}

/**
 * Faz 12 G6 — PowerStateMachine kademe çıktısını gerçekten yayın moduna/aralığına ve tarama görev döngüsüne uygular;
 * 60 sn hızlı keşif bitişini, POWER_TIER_CHANGE / ADV_MODE_CHANGE olaylarını ve kademe başına süreyi kaydeder.
 */
class PowerRuntimeController(
    private val clock: Clock,
    private val sessionRecorder: SessionRecorder? = null,
    private val powerPolicyConfig: PowerPolicyConfig = PowerPolicyConfig(),
    private val advModeConfig: AdvertiseModePolicyConfig = AdvertiseModePolicyConfig()
) {
    private val powerMachine = PowerStateMachine(powerPolicyConfig)
    private val tierAccumulatedMs = LinkedHashMap<PowerTier, Long>()
    private var sosStartedMs: Long? = null
    private var lastTierCheckMs: Long? = null
    private var activeTier: PowerTier? = null
    private var lastAdvDecision: AdvertiseModeDecision? = null
    private var sosRunning: Boolean = false

    @Synchronized
    fun onSosStarted(batteryPercent: Int?, isCharging: Boolean, nowMs: Long = clock.monotonicMs()): PowerRuntimeStep {
        sosRunning = true
        sosStartedMs = nowMs
        lastTierCheckMs = nowMs
        activeTier = null
        lastAdvDecision = null
        return evaluateStep(batteryPercent, isCharging, sosActive = true, nowMs = nowMs)
    }

    /**
     * Faz 12.1 G3: Aynı SOS içinde yayın yeniden başlatıldığında 60 sn hızlı keşif sayacını SIFIRLAMAZ.
     */
    @Synchronized
    fun onSosBroadcastRestarted() {
        // Kasıtlı olarak sosStartedMs ve lastAdvDecision korunur.
    }

    @Synchronized
    fun evaluateStep(
        batteryPercent: Int?,
        isCharging: Boolean,
        sosActive: Boolean,
        nowMs: Long = clock.monotonicMs()
    ): PowerRuntimeStep {
        val pct = (batteryPercent ?: 50).coerceIn(0, 100)
        val profile = powerMachine.updateBattery(pct, isCharging = isCharging)

        val effectiveSos = sosActive && sosRunning
        val prevTier = activeTier
        val prevCheck = lastTierCheckMs
        if (effectiveSos && prevTier != null && prevCheck != null && nowMs >= prevCheck) {
            tierAccumulatedMs[prevTier] = (tierAccumulatedMs[prevTier] ?: 0L) + (nowMs - prevCheck)
        }
        if (effectiveSos) {
            lastTierCheckMs = nowMs
        }

        val tierChanged = (prevTier != profile.tier)
        if (effectiveSos) {
            activeTier = profile.tier
        }
        if (effectiveSos && tierChanged) {
            sessionRecorder?.record(
                nowMs,
                SessionEventType.POWER_TIER,
                "tier" to profile.tier.name,
                "from" to (prevTier?.name ?: "START"),
                "to" to profile.tier.name,
                "duty_cycle" to profile.scanDutyCyclePercent,
                "charging" to isCharging
            )
            sessionRecorder?.record(
                nowMs,
                SessionEventType.POWER_TIER_CHANGE,
                "from" to (prevTier?.name ?: "START"),
                "to" to profile.tier.name,
                "battery_pct" to pct,
                "charging" to isCharging
            )
        }

        val startMs = sosStartedMs ?: nowMs
        val elapsedMs = (nowMs - startMs).coerceAtLeast(0L)
        val decision = AdvertiseModePolicy.decide(
            elapsedSinceSosStartMs = elapsedMs,
            tier = profile.tier,
            isCharging = isCharging,
            config = advModeConfig
        )
        val effectiveIntervalMs = when {
            elapsedMs < advModeConfig.fastDiscoveryDurationMs -> decision.mode.approxIntervalMs
            isCharging -> powerPolicyConfig.chargingProfile.advIntervalMs
            profile.tier == PowerTier.TIER_HIGH_50_PLUS && elapsedMs < advModeConfig.initialHighPowerWindowMs ->
                decision.mode.approxIntervalMs
            else -> profile.advIntervalMs
        }

        val advChanged = (lastAdvDecision != null && lastAdvDecision != decision)
        if (effectiveSos && advChanged) {
            sessionRecorder?.record(
                nowMs,
                SessionEventType.ADV_MODE_CHANGE,
                "from" to (lastAdvDecision?.phase ?: "start"),
                "adv_mode" to decision.mode.phaseLabel,
                "interval_ms" to effectiveIntervalMs,
                "phase" to decision.phase,
                "tier" to profile.tier.name
            )
        }
        if (effectiveSos) {
            lastAdvDecision = decision
        }

        return PowerRuntimeStep(
            powerProfile = profile,
            advDecision = decision,
            effectiveAdvIntervalMs = effectiveIntervalMs,
            tierChanged = tierChanged,
            advModeChanged = advChanged
        )
    }

    @Synchronized
    fun onSosStopped(nowMs: Long = clock.monotonicMs()) {
        sosRunning = false
        val prevTier = activeTier
        val prevCheck = lastTierCheckMs
        if (prevTier != null && prevCheck != null && nowMs >= prevCheck) {
            tierAccumulatedMs[prevTier] = (tierAccumulatedMs[prevTier] ?: 0L) + (nowMs - prevCheck)
        }
        sosStartedMs = null
        lastTierCheckMs = null
        activeTier = null
        lastAdvDecision = null
    }

    @Synchronized
    fun tierDurationsMs(nowMs: Long = clock.monotonicMs()): Map<PowerTier, Long> {
        val out = LinkedHashMap(tierAccumulatedMs)
        val cur = activeTier
        val last = lastTierCheckMs
        if (cur != null && last != null && sosStartedMs != null && nowMs >= last) {
            out[cur] = (out[cur] ?: 0L) + (nowMs - last)
        }
        return out
    }
}
