package com.canbagi.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SimulatorTest {

    @Test
    fun analyticalValidation_staticSpecialCaseMatchesPoissonWithin5Percent() {
        val cases = listOf(
            Triple(0.01, 30.0, 0.2463), // rapor ~%25
            Triple(0.05, 30.0, 0.7568), // rapor ~%76
            Triple(0.10, 30.0, 0.9408), // rapor ~%94
            Triple(0.05, 15.0, 0.2977),
            Triple(0.05, 50.0, 0.9803)
        )
        for ((p, r, _) in cases) {
            val exact = AnalyticalModel.staticFirstContactProbability(10_000.0, p, r)
            val sim = StoreAndForwardSimulator(SimConfig(adoptionRate = p, contactRadiusMeters = r))
            val samples = (1L..30L).map { seed -> sim.runStaticAnalyticalCheck(seed, sampleVictims = 300) }
            val summary = AnalyticalModel.summarize(samples)
            val relErr = abs(summary.mean - exact) / exact
            assertTrue(
                "p=$p r=$r exact=$exact sim=${summary.mean} relErr=$relErr must be < 0.05",
                relErr < 0.05
            )
        }
    }

    @Test
    fun dynamicSimulation_isDeterministicForSameSeed_andFloodEvictionRejectsFakeRecords() {
        val cfg = SimConfig(adoptionRate = 0.05, contactRadiusMeters = 30.0, maxHop = 3, floodFakeIdCount = 10_000)
        val sim = StoreAndForwardSimulator(cfg)
        val r1 = sim.runDynamic(42L)
        val r2 = sim.runDynamic(42L)
        assertEquals(r1, r2)
        assertTrue("10k fake flood must be mostly rejected by MessageStore", r1.floodRejectedCount > 9_500)
        assertTrue("Delivery rate should be in [0,1]", r1.deliveryRate in 0.0..1.0)
    }
}
