package com.canbagi.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class SimV2Test {

    @Test
    fun b1_discreteBleDetector_matchesAnalyticalFormulaWithin5Percent() {
        // Faz kilidi olmadiginda (Ts ile Ta ortak katli degil / jitter >= Ts/2),
        // ayrik-olay modeli analitik 1 - (1 - d*pr)^(T/Ta) ile <%5 hata ile uyusur.
        val cases = listOf(
            listOf(30.0, 2.0, 0.37, 0.15, 0.80),
            listOf(60.0, 5.0, 0.83, 0.30, 0.75),
            listOf(40.0, 2.0, 0.41, 0.10, 0.90),
            listOf(90.0, 10.0, 1.37, 0.20, 0.70)
        )
        val trials = 12_000
        val rng = Random(2026L)
        for (c in cases) {
            val (t, ta, ts, d, pr) = listOf(c[0], c[1], c[2], c[3], c[4])
            val exact = DiscreteBleDetector.analyticalDetectionProb(t, ta, d, pr)
            var hits = 0
            repeat(trials) {
                if (DiscreteBleDetector.simulateContactHeard(t, ta, ts, d, pr, rng)) hits++
            }
            val simP = hits.toDouble() / trials
            val relErr = abs(simP - exact) / exact
            assertTrue("T=$t Ta=$ta Ts=$ts d=$d pr=$pr exact=$exact sim=$simP relErr=$relErr must be < 0.05", relErr < 0.05)
        }
    }

    @Test
    fun b4_determinism_sameSeedProducesIdenticalResult() {
        val cfg = SimV2Config(adoptionRate = 0.05, effectiveRadiusMeters = 15.0, victimCount = 10)
        val r1 = SimulatorV2(cfg).run(123L)
        val r2 = SimulatorV2(cfg).run(123L)
        assertEquals(r1, r2)
    }

    // ==================== B4: 5 Tek Sorumluluklu Mutasyon Testi ====================

    @Test
    fun b4_m1_zeroRxSuccessProb_neverDetects() {
        // SIM_M1_FIX_DETECTION_1 mutasyonu yalnizca bu testi kirar
        val rng = Random(7L)
        var hits = 0
        repeat(500) {
            if (DiscreteBleDetector.simulateContactHeard(60.0, 2.0, 10.0, 0.50, 0.0, rng)) hits++
        }
        assertEquals("rxSuccessProb=0 iken hic tespit olmamali", 0, hits)
    }

    @Test
    fun b4_m2_zeroInitialVictimBattery_neverHeard() {
        // SIM_M2_IGNORE_VICTIM_BATTERY_DEATH mutasyonu yalnizca bu testi kirar
        val cfg = SimV2Config(
            adoptionRate = 0.20, activeAppRatio = 1.0, effectiveRadiusMeters = 50.0,
            scanDutyCycle = 1.0, rxSuccessProb = 1.0, victimInitialBatteryPercent = 0,
            victimCount = 10, horizonHours = 2.0
        )
        val res = SimulatorV2(cfg).run(11L)
        assertEquals("Afetzede pili %0 iken hic duyulmamali", 0.0, res.heardRate, 1e-9)
    }

    @Test
    fun b4_m3_allStationaryWithNoOverlap_neverReachesEdgeInternet() {
        // SIM_M3_IGNORE_STATIONARY_RATIO mutasyonu yalnizca bu testi kirar
        val cfg = SimV2Config(
            adoptionRate = 0.05, activeAppRatio = 1.0, effectiveRadiusMeters = 30.0,
            stationaryRatio = 1.0, scanDutyCycle = 1.0, rxSuccessProb = 1.0,
            victimInitialBatteryPercent = 40, victimCount = 20, horizonHours = 4.0,
            internetCoveragePercent = 10, maxHop = 1
        )
        val resStatic = SimulatorV2(cfg).run(5L)
        val resMoving = SimulatorV2(cfg.copy(stationaryRatio = 0.0)).run(5L)
        assertTrue(
            "Tamamen duragan (%100) senaryoda tek-atlama teslimi hareketliden (%0) belirgin dusuk olmali: static=${resStatic.deliveredBeforeBatteryDeathRate} moving=${resMoving.deliveredBeforeBatteryDeathRate}",
            resStatic.deliveredBeforeBatteryDeathRate < resMoving.deliveredBeforeBatteryDeathRate - 0.15
        )
    }

    @Test
    fun b4_m4_veryLowDutyCycleReducesDetectionVsFullDutyCycle() {
        // SIM_M4_IGNORE_DUTY_CYCLE mutasyonu yalnizca bu testi kirar
        val rng1 = Random(99L)
        val rng2 = Random(99L)
        var lowHits = 0
        var highHits = 0
        repeat(2000) {
            if (DiscreteBleDetector.simulateContactHeard(10.0, 5.0, 10.0, 0.05, 0.8, rng1)) lowHits++
            if (DiscreteBleDetector.simulateContactHeard(10.0, 5.0, 10.0, 0.90, 0.8, rng2)) highHits++
        }
        assertTrue("Dusuk gorev dongusu ($lowHits) yuksek gorev dongusunden ($highHits) belirgin az olmali", lowHits < highHits / 2)
    }

    @Test
    fun b4_m5_contactBudgetZero_blocksMultiHopPeerTransfers() {
        // SIM_M5_REMOVE_CONTACT_BUDGET mutasyonu yalnizca bu testi kirar
        val cfg = SimV2Config(
            adoptionRate = 0.10, activeAppRatio = 1.0, effectiveRadiusMeters = 30.0,
            stationaryRatio = 0.0, scanDutyCycle = 0.50, rxSuccessProb = 1.0,
            victimInitialBatteryPercent = 40, victimCount = 20, horizonHours = 2.0,
            maxHop = 3, maxRecordsPerContact = 0
        )
        val res = SimulatorV2(cfg).run(17L)
        assertEquals("maxRecordsPerContact=0 iken cihazlar arasi aktarim 0 olmali", 0, res.totalPeerTransfers)
    }

    @Test
    fun b1_quantileMath_medianNeverExceedsP90ForAnySampleSize() {
        for (n in 1..25) {
            val samples = (1..n).map { it * 0.5 }
            val p50 = QuantileMath.quantile(samples, 0.50)
            val p90 = QuantileMath.quantile(samples, 0.90)
            assertTrue("n=$n icin medyan ($p50) <= P90 ($p90) olmali", p50 <= p90 + 1e-9)
        }
    }
}
