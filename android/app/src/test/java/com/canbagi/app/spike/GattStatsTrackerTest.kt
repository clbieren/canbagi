package com.canbagi.app.spike

import org.junit.Assert.assertEquals
import org.junit.Test

class GattStatsTrackerTest {

    @Test
    fun tracker_computesSuccessRateError133Status8AndAvgMs() {
        val tracker = GattStatsTracker()
        tracker.record(GattTrialOutcome(1, true, 0, 420L, 132))
        tracker.record(GattTrialOutcome(2, false, GattStatsTracker.STATUS_GATT_ERROR_133, 1200L, 0))
        tracker.record(GattTrialOutcome(3, true, 0, 580L, 132))
        tracker.record(GattTrialOutcome(4, false, GattStatsTracker.STATUS_CONN_TIMEOUT_8, 3000L, 0))
        tracker.record(GattTrialOutcome(5, false, 19, 900L, 0))

        val snap = tracker.snapshot()
        assertEquals(5, snap.totalAttempts)
        assertEquals(2, snap.successCount)
        assertEquals(1, snap.err133Count)
        assertEquals(1, snap.status8Count)
        assertEquals(1, snap.otherErrorCount)
        assertEquals(40, snap.successPercent)
        assertEquals(500L, snap.avgSuccessMs)
    }

    @Test
    fun backoffDelay_growsExponentiallyAndCapsAt5000Ms() {
        assertEquals(300L, GattStatsTracker.backoffDelayMs(0))
        assertEquals(400L, GattStatsTracker.backoffDelayMs(1))
        assertEquals(800L, GattStatsTracker.backoffDelayMs(2))
        assertEquals(1600L, GattStatsTracker.backoffDelayMs(3))
        assertEquals(3200L, GattStatsTracker.backoffDelayMs(4))
        assertEquals(5000L, GattStatsTracker.backoffDelayMs(5))
        assertEquals(5000L, GattStatsTracker.backoffDelayMs(20))
    }
}
