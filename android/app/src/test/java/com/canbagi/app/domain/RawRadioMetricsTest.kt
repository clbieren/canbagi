package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12 G1 — Ham radyo ölçümü, katman eleme hunisi ve 1 sn BEACON_CAPTURED özet log testleri.
 */
class RawRadioMetricsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g1_countersIncrementBeforeFilteringAndFunnelCountsMatchExactly() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val tracker = RawRadioMetricsTracker(clock)

        // 5 ham geri çağrı (3 tekil, 1 toplu içinde 2 paket = 4 geri çağrı / 5 ham paket),
        // 3'ü company ID eşleşir, 2'si MiniBeacon çözülür ("a1b2c3", "deadbe"), 1'i aggregator geçer, 1 listeye girer
        tracker.onRawScanCallback(ScanCallbackKind.SINGLE, packetCountInCallback = 1, nowMs = nowMs)
        tracker.onCompanyIdDecision(matched = false)

        nowMs += 500L
        tracker.onRawScanCallback(ScanCallbackKind.SINGLE, packetCountInCallback = 1, nowMs = nowMs)
        tracker.onCompanyIdDecision(matched = true)
        tracker.onMiniBeaconDecision(kisaIdHex = null) // geçersiz/bozuk payload elendi

        nowMs += 1_500L
        tracker.onRawScanCallback(ScanCallbackKind.SINGLE, packetCountInCallback = 1, nowMs = nowMs)
        tracker.onCompanyIdDecision(matched = true)
        tracker.onMiniBeaconDecision(kisaIdHex = "a1b2c3d4")
        tracker.onAggregatorDecision(accepted = true)

        nowMs += 2_000L
        tracker.onRawScanCallback(ScanCallbackKind.BATCH, packetCountInCallback = 2, nowMs = nowMs)
        tracker.onCompanyIdDecision(matched = false)
        tracker.onCompanyIdDecision(matched = true)
        tracker.onMiniBeaconDecision(kisaIdHex = "deadbeef")
        tracker.onAggregatorDecision(accepted = false)
        tracker.onListedCount(1)

        val snap = tracker.snapshot()
        assertEquals(4, snap.totalRawCallbacks)
        assertEquals(3, snap.singleCallbackCount)
        assertEquals(1, snap.batchCallbackCount)
        assertEquals(5, snap.totalRawPackets)
        assertEquals(3, snap.passedCompanyIdCount)
        assertEquals(2, snap.droppedCompanyIdCount)
        assertEquals(2, snap.passedMiniBeaconCount)
        assertEquals(1, snap.droppedMiniBeaconCount)
        assertEquals(1, snap.passedAggregatorCount)
        assertEquals(1, snap.droppedAggregatorCount)
        assertEquals(1, snap.listedCount)
        assertEquals(1, snap.rawCountByKisaId["a1b2c3"])
        assertEquals(1, snap.rawCountByKisaId["deadbe"])
        assertEquals(2_000L, snap.rawLongestSilenceMs)
        assertEquals(1_500L, snap.rawMedianIntervalMs)
        assertTrue(snap.rawP90IntervalMs != null && snap.rawP90IntervalMs!! >= 1_500L)
    }

    @Test
    fun g1_highRate100PacketsPerSecLogsBoundedBeaconCapturedOncePerSecondWithKisaId() {
        val logFile = tmp.newFile("g1_throttle.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        val logger = ThrottledBeaconSummaryLogger(summaryIntervalMs = 1_000L) { tMs, kisaShort, avgRssi, rawCount ->
            recorder.record(tMs, SessionEventType.BEACON_CAPTURED, "kisa_id" to kisaShort, "rssi" to avgRssi, "ham_sayisi" to rawCount)
        }

        // 5 saniye boyunca saniyede 100 paket (toplam 500 paket)
        for (i in 0 until 500) {
            val tMs = 1_000L + (i * 10L)
            logger.onDecodedBeacon(tMs, "a1b2c3d4", -60)
        }
        logger.flush()

        val lines = recorder.readRawLines()
        assertTrue("500 pakette BEACON_CAPTURED <= 6 satır olmalı (mevcut=${lines.size})", lines.size in 4..6)
        assertTrue(lines.all { it.contains("\"kisa_id\":\"a1b2c3\"") && it.contains("\"ham_sayisi\":") && it.contains("\"rssi\":") })
    }
}
