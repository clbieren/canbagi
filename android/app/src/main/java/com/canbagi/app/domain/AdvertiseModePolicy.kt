package com.canbagi.app.domain

import com.canbagi.core.PowerTier

/**
 * Faz 11 G2 — Yayın hızı politikası.
 * ÖNEMLİ: Eşikler ve aralıklar "BAŞLANGIÇ HİPOTEZİ, CİHAZDA ÖLÇÜLECEK" değerleridir.
 */
enum class BleAdvPowerMode(val approxIntervalMs: Long, val phaseLabel: String) {
    LOW_LATENCY(100L, "LOW_LATENCY"),
    BALANCED(250L, "BALANCED"),
    LOW_POWER(1_000L, "LOW_POWER")
}

data class AdvertiseModeDecision(
    val mode: BleAdvPowerMode,
    val phase: String
)

data class AdvertiseModePolicyConfig(
    /** BAŞLANGIÇ HİPOTEZİ, CİHAZDA ÖLÇÜLECEK: ilk 60 sn hızlı keşif. */
    val fastDiscoveryDurationMs: Long = 60_000L,
    /** BAŞLANGIÇ HİPOTEZİ, CİHAZDA ÖLÇÜLECEK: ilk 5 dk yüksek güç penceresi. */
    val initialHighPowerWindowMs: Long = 300_000L,
    val txPowerLabel: String = "HIGH"
)

object AdvertiseModePolicy {
    fun decide(
        elapsedSinceSosStartMs: Long,
        tier: PowerTier,
        isCharging: Boolean = false,
        config: AdvertiseModePolicyConfig = AdvertiseModePolicyConfig()
    ): AdvertiseModeDecision {
        val elapsed = elapsedSinceSosStartMs.coerceAtLeast(0L)
        if (elapsed < config.fastDiscoveryDurationMs) {
            return AdvertiseModeDecision(BleAdvPowerMode.LOW_LATENCY, "fast_discovery")
        }
        if (isCharging) {
            return AdvertiseModeDecision(BleAdvPowerMode.BALANCED, "charging_balanced")
        }
        if (elapsed < config.initialHighPowerWindowMs && tier == PowerTier.TIER_HIGH_50_PLUS) {
            return AdvertiseModeDecision(BleAdvPowerMode.BALANCED, "high_window")
        }
        return when (tier) {
            PowerTier.TIER_HIGH_50_PLUS -> AdvertiseModeDecision(BleAdvPowerMode.BALANCED, "tier_steady")
            else -> AdvertiseModeDecision(BleAdvPowerMode.LOW_POWER, "tier_steady")
        }
    }
}
