package com.canbagi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerStateMachineTest {

    @Test
    fun monotonicDrop_traversesAllSixTiersFromReport104() {
        val sm = PowerStateMachine(initialBatteryPercent = 80)
        assertEquals(PowerTier.TIER_HIGH_50_PLUS, sm.currentTier)
        assertTrue(sm.currentProfile().gattServerEnabled)
        assertFalse(sm.currentProfile().screenDimRecommended)

        assertEquals(PowerTier.TIER_MEDIUM_30_50, sm.updateBattery(49).tier)
        assertEquals(PowerTier.TIER_LOW_15_30, sm.updateBattery(29).tier)
        assertTrue(sm.currentProfile().screenDimRecommended)
        assertEquals(PowerTier.TIER_VERY_LOW_5_15, sm.updateBattery(14).tier)
        assertFalse(sm.currentProfile().gattServerEnabled)
        assertEquals(PowerTier.TIER_CRITICAL_3_5, sm.updateBattery(4).tier)
        assertEquals(0, sm.currentProfile().scanDutyCyclePercent)
        assertEquals(PowerTier.TIER_EMERGENCY_UNDER_3, sm.updateBattery(2).tier)
        assertEquals(PowerTier.TIER_EMERGENCY_UNDER_3, sm.updateBattery(-5).tier)
    }

    @Test
    fun hysteresis_preventsOscillationAround50PercentAndRecoversAboveThresholdPlusHysteresis() {
        val sm = PowerStateMachine(PowerPolicyConfig(hysteresisPercent = 3), initialBatteryPercent = 50)
        assertEquals(PowerTier.TIER_HIGH_50_PLUS, sm.currentTier)

        // %49 -> düşer
        assertEquals(PowerTier.TIER_MEDIUM_30_50, sm.updateBattery(49).tier)
        // %50, %51, %52 -> histerezis (+3 -> %53) nedeniyle yükselmez (titreme önlenir)
        assertEquals(PowerTier.TIER_MEDIUM_30_50, sm.updateBattery(50).tier)
        assertEquals(PowerTier.TIER_MEDIUM_30_50, sm.updateBattery(52).tier)
        // %53 -> yükselir
        assertEquals(PowerTier.TIER_HIGH_50_PLUS, sm.updateBattery(53).tier)

        // Düşükten tam şarja sıçrama (%1 -> %100)
        assertEquals(PowerTier.TIER_EMERGENCY_UNDER_3, sm.updateBattery(1).tier)
        assertEquals(PowerTier.TIER_HIGH_50_PLUS, sm.updateBattery(100).tier)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidConfig_nonDescendingThresholdsRejected() {
        PowerPolicyConfig(highThreshold = 30, mediumThreshold = 40)
    }
}
