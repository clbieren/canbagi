package com.canbagi.app.spike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryBenchmarkRecorderTest {

    @Test
    fun compute_calculatesExactOneHourDropRateAndCleanNote() {
        val start = BatterySnapshot(
            elapsedRealtimeMs = 1_000L,
            batteryPercent = 85,
            temperatureCelsius = 27.5f,
            isCharging = false,
            airplaneModeOn = true,
            networkSummary = "NONE"
        )
        val end = BatterySnapshot(
            elapsedRealtimeMs = 1_000L + 3_600_000L, // tam 60 dk
            batteryPercent = 82,
            temperatureCelsius = 28.0f,
            isCharging = false,
            airplaneModeOn = true,
            networkSummary = "NONE"
        )

        val result = BatteryBenchmarkCalculator.compute(start, end)
        assertEquals(60.0, result.durationMinutes, 0.01)
        assertEquals(3, result.dropPercent)
        assertEquals(3.0, result.dropPercentPerHour!!, 0.01)
        assertNull(result.warning)
        assertTrue(result.toMatrixNote().contains("bat=85->82 (3.00%/hr)"))
        assertTrue(result.toMatrixNote().contains("airplane=true->true"))
    }

    @Test
    fun compute_flagsShortSessionAndChargingWarning() {
        val start = BatterySnapshot(0L, 50, 30.0f, isCharging = true, airplaneModeOn = false, networkSummary = "WIFI")
        val end = BatterySnapshot(30_000L, 52, 31.0f, isCharging = true, airplaneModeOn = false, networkSummary = "WIFI")

        val result = BatteryBenchmarkCalculator.compute(start, end)
        assertNull(result.dropPercentPerHour) // < 1 dk -> oran hesaplanmaz
        assertTrue(result.warning!!.contains("sarj_takili_gecersiz"))
        assertTrue(result.warning!!.contains("1_saatten_kisa"))
        assertTrue(result.warning!!.contains("pil_yuzdesi_artti"))
    }
}
