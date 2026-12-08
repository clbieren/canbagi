package com.canbagi.core

/**
 * Rapor 10.4 — 6 Kademeli Güç Durum Makinesi.
 *
 * ÖNEMLİ: Aşağıdaki tüm eşik ve görev döngüsü değerleri
 * "BAŞLANGIÇ HİPOTEZİ, CİHAZDA ÖLÇÜLECEK (T9)" olarak işaretlidir;
 * gerçek cihaz pil ölçümleri (Modül 7) sonrası kalibre edilecektir.
 */
enum class PowerTier(val rank: Int) {
    TIER_HIGH_50_PLUS(5),      // >= %50
    TIER_MEDIUM_30_50(4),      // %30 - %50
    TIER_LOW_15_30(3),         // %15 - %30
    TIER_VERY_LOW_5_15(2),     // %5 - %15
    TIER_CRITICAL_3_5(1),      // %3 - %5
    TIER_EMERGENCY_UNDER_3(0)  // < %3
}

data class PowerProfile(
    val tier: PowerTier,
    val advIntervalMs: Long,
    val scanDutyCyclePercent: Int,
    val gattServerEnabled: Boolean,
    val screenDimRecommended: Boolean
)

/**
 * BAŞLANGIÇ HİPOTEZİ — CİHAZDA ÖLÇÜLECEK (T9).
 * Eşikler ve histerezis yapılandırmadan okunur.
 */
data class PowerPolicyConfig(
    val highThreshold: Int = 50,
    val mediumThreshold: Int = 30,
    val lowThreshold: Int = 15,
    val veryLowThreshold: Int = 5,
    val criticalThreshold: Int = 3,
    val hysteresisPercent: Int = 3,
    val profiles: Map<PowerTier, PowerProfile> = defaultHypothesisProfiles(),
    val chargingProfile: PowerProfile = PowerProfile(PowerTier.TIER_HIGH_50_PLUS, 250L, 50, true, false)
) {
    init {
        require(highThreshold > mediumThreshold && mediumThreshold > lowThreshold &&
            lowThreshold > veryLowThreshold && veryLowThreshold > criticalThreshold && criticalThreshold > 0) {
            "Güç eşikleri kesin azalan ve pozitif olmalıdır"
        }
        require(hysteresisPercent in 0..15) { "hysteresisPercent 0..15 olmalıdır" }
    }

    companion object {
        fun defaultHypothesisProfiles(): Map<PowerTier, PowerProfile> = mapOf(
            PowerTier.TIER_HIGH_50_PLUS to PowerProfile(PowerTier.TIER_HIGH_50_PLUS, 1_000L, 50, true, false),
            PowerTier.TIER_MEDIUM_30_50 to PowerProfile(PowerTier.TIER_MEDIUM_30_50, 2_000L, 30, true, false),
            PowerTier.TIER_LOW_15_30 to PowerProfile(PowerTier.TIER_LOW_15_30, 5_000L, 15, true, true),
            PowerTier.TIER_VERY_LOW_5_15 to PowerProfile(PowerTier.TIER_VERY_LOW_5_15, 10_000L, 5, false, true),
            PowerTier.TIER_CRITICAL_3_5 to PowerProfile(PowerTier.TIER_CRITICAL_3_5, 20_000L, 0, false, true),
            PowerTier.TIER_EMERGENCY_UNDER_3 to PowerProfile(PowerTier.TIER_EMERGENCY_UNDER_3, 30_000L, 0, false, true)
        )
    }
}

class PowerStateMachine(
    private val config: PowerPolicyConfig = PowerPolicyConfig(),
    initialBatteryPercent: Int = 100
) {
    var currentTier: PowerTier = rawTierFor(initialBatteryPercent.coerceIn(0, 100))
        private set

    fun currentProfile(): PowerProfile = config.profiles.getValue(currentTier)

    /**
     * Pil yüzdesini günceller.
     * - Düşüşte hemen alt kademeye iner (güç koruması gecikmez).
     * - Yükselişte sınır çevresinde titremeyi önlemek için +[PowerPolicyConfig.hysteresisPercent] ister.
     */
    fun updateBattery(batteryPercent: Int, isCharging: Boolean = false): PowerProfile {
        if (isCharging) {
            currentTier = config.chargingProfile.tier
            return config.chargingProfile
        }
        val pct = batteryPercent.coerceIn(0, 100)
        val raw = rawTierFor(pct)
        if (raw.rank < currentTier.rank) {
            currentTier = raw
        } else if (raw.rank > currentTier.rank) {
            // Histerezis: yalnızca bir üst kademenin eşiği + histerezis aşıldığında yüksel
            while (currentTier.rank < raw.rank) {
                val nextUp = tierByRank(currentTier.rank + 1)
                val required = thresholdFor(nextUp) + config.hysteresisPercent
                if (pct >= required) {
                    currentTier = nextUp
                } else {
                    break
                }
            }
        }
        return currentProfile()
    }

    private fun rawTierFor(pct: Int): PowerTier = when {
        pct >= config.highThreshold -> PowerTier.TIER_HIGH_50_PLUS
        pct >= config.mediumThreshold -> PowerTier.TIER_MEDIUM_30_50
        pct >= config.lowThreshold -> PowerTier.TIER_LOW_15_30
        pct >= config.veryLowThreshold -> PowerTier.TIER_VERY_LOW_5_15
        pct >= config.criticalThreshold -> PowerTier.TIER_CRITICAL_3_5
        else -> PowerTier.TIER_EMERGENCY_UNDER_3
    }

    private fun thresholdFor(tier: PowerTier): Int = when (tier) {
        PowerTier.TIER_HIGH_50_PLUS -> config.highThreshold
        PowerTier.TIER_MEDIUM_30_50 -> config.mediumThreshold
        PowerTier.TIER_LOW_15_30 -> config.lowThreshold
        PowerTier.TIER_VERY_LOW_5_15 -> config.veryLowThreshold
        PowerTier.TIER_CRITICAL_3_5 -> config.criticalThreshold
        PowerTier.TIER_EMERGENCY_UNDER_3 -> 0
    }

    private fun tierByRank(rank: Int): PowerTier =
        PowerTier.entries.first { it.rank == rank }
}
