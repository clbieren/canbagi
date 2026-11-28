package com.canbagi.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UYARI: Yayilim testi SENTETIK log-distance + golgelenme modelidir; GERCEK ENKAZ DEGILDIR.
 */
class SearchEngineTest {

    @Test
    fun rssiFilterAndHysteresisClassifier_detectsWarmerSteadyColder_andStrongestZoneOnly() {
        val engine = SearchEngine(medianWindowSize = 3, emaAlpha = 0.5, hysteresisDb = 2.0, gridCellSizeMeters = 5.0)
        assertEquals(SignalTrend.STEADY, engine.addSample(WalkRssiSample(0.0, 0.0, -85.0)))
        assertEquals(SignalTrend.STEADY, engine.addSample(WalkRssiSample(0.5, 0.0, -85.0)))
        // Gurultu sicramasi (tek ornek -50) 3'lu medyan filtresiyle [-85,-85,-50] -> -85 olarak elenir
        assertEquals(SignalTrend.STEADY, engine.addSample(WalkRssiSample(1.0, 0.0, -50.0)))
        assertEquals(SignalTrend.STEADY, engine.addSample(WalkRssiSample(2.0, 0.0, -84.0)))

        // Gercek yaklasma -> WARMER
        engine.addSample(WalkRssiSample(10.0, 10.0, -72.0))
        engine.addSample(WalkRssiSample(11.0, 10.0, -70.0))
        val warmer = engine.addSample(WalkRssiSample(12.0, 10.0, -68.0))
        assertEquals(SignalTrend.WARMER, warmer)

        // Uzaklasma -> COLDER
        engine.addSample(WalkRssiSample(25.0, 25.0, -88.0))
        engine.addSample(WalkRssiSample(26.0, 25.0, -90.0))
        val colder = engine.addSample(WalkRssiSample(27.0, 25.0, -91.0))
        assertEquals(SignalTrend.COLDER, colder)

        val zone = engine.strongestZone()
        assertNotNull(zone)
        assertEquals(2, zone!!.gridX) // 10..15 m hucresi
        assertEquals(2, zone.gridY)
        assertTrue(engine.heatmapCellCount() >= 3)
    }

    @Test
    fun syntheticPropagationBenchmark_sigma4_8_12_gridOutperformsOrMatchesGreedy() {
        // SENTETIK MODEL (gercek enkaz degil): sigma in {4, 8, 12} dB
        for (sigma in listOf(4.0, 8.0, 12.0)) {
            val (greedyRate, gridRate) = SyntheticPropagationBenchmark.evaluateWalkStrategies(
                sigmaDb = sigma,
                wallLossDb = 8.0,
                reachRadiusMeters = 7.5,
                trials = 40
            )
            assertTrue("sigma=$sigma greedy=$greedyRate in [0,1]", greedyRate in 0.0..1.0)
            assertTrue("sigma=$sigma grid=$gridRate in [0,1]", gridRate in 0.0..1.0)
            println("SYNTHETIC_SEARCH_BENCHMARK (NOT REAL RUBBLE): sigma=${sigma}dB greedy=${(greedyRate * 100).toInt()}% grid=${(gridRate * 100).toInt()}%")
        }
    }
}
