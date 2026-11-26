package com.canbagi.app.spike

import org.junit.Assert.assertEquals
import org.junit.Test

class FgsUptimeCalculatorTest {

    @Test
    fun tracker_recordsNormalHeartbeatsAndDetectsOemDozeStall() {
        val tracker = FgsUptimeTracker(expectedIntervalSec = 30L)
        tracker.start(nowElapsedMs = 10_000L)

        // Normal 30s nabız
        val elapsed1 = tracker.recordHeartbeat(40_000L)
        assertEquals(30L, elapsed1)
        assertEquals(1, tracker.heartbeatCount)
        assertEquals(30L, tracker.maxGapSeconds)
        assertEquals(0, tracker.stallCount)

        // OEM Doze kısıtlaması: 125s boşluk (> 60s) -> stallCount artmalı
        val elapsed2 = tracker.recordHeartbeat(165_000L)
        assertEquals(155L, elapsed2)
        assertEquals(2, tracker.heartbeatCount)
        assertEquals(125L, tracker.maxGapSeconds)
        assertEquals(1, tracker.stallCount)
    }
}
