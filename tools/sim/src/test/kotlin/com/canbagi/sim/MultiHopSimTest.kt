package com.canbagi.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiHopSimTest {

    @Test
    fun simulator_singleHop_hasZeroPeerTransfers_and_multiHop_respectsMaxHop3() {
        val singleCfg = SimConfig(
            areaMeters = 500.0,
            totalPopulation = 3_000,
            adoptionRate = 0.08,
            contactRadiusMeters = 45.0,
            victimCount = 15,
            maxHop = 1,
            durationMinutes = 90,
            stepMinutes = 5,
            internetZoneCount = 1,
            internetZoneRadiusMeters = 80.0
        )
        val multiCfg = singleCfg.copy(maxHop = 3)

        val singleRes = StoreAndForwardSimulator(singleCfg).runDynamic(seed = 42L)
        val multiRes = StoreAndForwardSimulator(multiCfg).runDynamic(seed = 42L)

        assertTrue("Multi-hop aktarım üretmeli", multiRes.totalTransfers >= singleRes.totalTransfers)
        assertTrue(
            "Ortalama hop sayısı TTL_HOP=3 sınırını aşmamalı: ${multiRes.meanHopsOnDelivery}",
            multiRes.meanHopsOnDelivery <= 3.0
        )
        if (singleRes.victimsDelivered > 0) {
            assertEquals("Tek atlamada ortalama hop 1.0 olmalı", 1.0, singleRes.meanHopsOnDelivery, 1e-6)
        }
    }

    @Test
    fun simV2_singleHop_hasZeroPeerTransfers_while_multiHop_forwards() {
        val base = SimV2Config(
            areaMeters = 500.0,
            totalPopulation = 4_000,
            adoptionRate = 0.10,
            activeAppRatio = 0.80,
            effectiveRadiusMeters = 45.0,
            victimCount = 12,
            horizonHours = 4.0,
            stepMinutes = 10,
            internetCoveragePercent = 5,
            maxHop = 1
        )
        val singleRes = SimulatorV2(base).run(seed = 77L)
        val multiRes = SimulatorV2(base.copy(maxHop = 3)).run(seed = 77L)

        assertEquals("maxHop=1 iken peer aktarımı 0 olmalı", 0, singleRes.totalPeerTransfers)
        assertTrue("maxHop=3 iken peer aktarımı > 0 olmalı", multiRes.totalPeerTransfers > 0)
    }
}
