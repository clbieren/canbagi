package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12.1 G5 & G7(a) — Kalıcı seans sayaçları, eleme nedenleri, aralık histogramı,
 * kısaltılmış kaynak hash istatistikleri ve süreç blokları testleri.
 */
class SessionPersistenceAndDiagnosticsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g5_persistsCountersAcrossProcessRestart_tracksDropReasonsHistogramsSourceHashesAndNoMacOrCoordsLeak() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val persistFile = tmp.newFile("radio_metrics_persist.txt")

        // Süreç 1: örnekleri kaydet + diske yaz
        val tracker1 = RawRadioMetricsTracker(clock, persistenceFile = persistFile)
        tracker1.recordScanSettingsSnapshot(
            ScanSettingsSnapshot(
                mode = "LOW_LATENCY",
                reportDelayMs = 0L,
                filterKind = "COMPANY_ID",
                callbackType = "ALL_MATCHES",
                matchMode = "AGGRESSIVE",
                numOfMatches = "DEFAULT",
                legacyOnly = false,
                phy = "ALL_SUPPORTED"
            )
        )
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, packetCountInCallback = 1, nowMs = nowMs, sourceHash = "a1b2c3d4e5f6")
        tracker1.onCompanyIdDecision(true)
        tracker1.onDroppedMiniBeaconPayload(byteArrayOf(0x11, 0x22, 0x33), requireTestFlag = true) // WRONG_LENGTH

        nowMs += 2_000L
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, packetCountInCallback = 1, nowMs = nowMs, sourceHash = "a1b2c3d4e5f6")
        tracker1.onCompanyIdDecision(true)
        tracker1.onMiniBeaconDecision("deadbeef", nowMs = nowMs)

        nowMs += 4_000L
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, packetCountInCallback = 1, nowMs = nowMs, sourceHash = "a1b2c3d4e5f6")
        tracker1.onCompanyIdDecision(true)
        tracker1.onDroppedMiniBeaconPayload(ByteArray(20) { 0x20 }, requireTestFlag = true) // UNSUPPORTED_VERSION

        tracker1.saveToPersistence()

        // Süreç 2: aynı dosyadan yeni RawRadioMetricsTracker açılır -> sayaçlar sıfırlanmamalı
        val tracker2 = RawRadioMetricsTracker(clock, persistenceFile = persistFile)
        val snap2 = tracker2.snapshot()
        assertEquals("Süreç yenilenince ham sayaç korunmalı", 3, snap2.totalRawPackets)
        assertEquals(1, snap2.passedMiniBeaconCount)
        assertEquals(1, snap2.dropReasonCounts[MiniBeaconDropReason.WRONG_LENGTH])
        assertEquals(1, snap2.dropReasonCounts[MiniBeaconDropReason.UNSUPPORTED_VERSION])
        assertEquals(1, snap2.payloadLengthHistogram[3])
        assertEquals(1, snap2.payloadLengthHistogram[20])
        assertEquals(1, snap2.firstTwoBytesDistribution["1122"])
        assertTrue(snap2.sourceHashStats.containsKey("a1b2"))
        assertEquals(3, snap2.sourceHashStats["a1b2"]?.count)
        assertTrue(snap2.rawIntervalHistogram.containsKey("1-2s") || snap2.rawIntervalHistogram.containsKey("2-3s"))

        val formatted = snap2.formatSummaryLines().joinToString("\n")
        assertFalse("Tam 12 hex cihaz hash veya MAC sızmamalı", formatted.contains("a1b2c3d4e5f6"))
        assertFalse("MAC adresi içermemeli", Regex("""[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}""").containsMatchIn(formatted))
        assertTrue(formatted.contains("tarama_ayari"))

        // Sıfırlama düğmesi
        tracker2.resetSession()
        assertEquals(0, tracker2.snapshot().totalRawPackets)
    }

    @Test
    fun g5_sessionRecorderOutputsProcessBlocksUserNoteAndBatteryIntentStatus() {
        val recorder = SessionRecorder(tmp.newFile("g5_blocks.jsonl"), enabled = true)
        recorder.record(1_000L, SessionEventType.APP_PROCESS_START)
        recorder.record(2_000L, SessionEventType.BATTERY_OPT_INTENT, "action" to "DIRECT", "opened" to "true")
        recorder.record(3_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "aaaaaa", "rssi" to -60, "ham_sayisi" to 1)
        recorder.record(4_000L, SessionEventType.APP_PROCESS_START)
        recorder.record(5_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "bbbbbb", "rssi" to -65, "ham_sayisi" to 1)

        val summary = recorder.computeSummary(userNote = "Acik alanda 5m test").formatText()
        assertTrue(summary.contains("Olcum notu: Acik alanda 5m test"))
        assertTrue(summary.contains("Pil ayari intent: acildi"))
        assertTrue(summary.contains("SUREC BLOKLARI:"))
        assertTrue(summary.contains("Surec #1") && summary.contains("Surec #2"))
    }

    @Test
    fun bugfix5_persistsPacketsPerSecBucketsAndSourceHashMedianAcrossRestart() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val persistFile = tmp.newFile("radio_metrics_bugfix5.properties")
        val tracker1 = RawRadioMetricsTracker(clock, persistenceFile = persistFile)

        // Saniye 1: 2 paket; Saniye 2, 3, 4: 1'er paket (sourceHash aynı -> aralıklar: 200, 800, 1000, 1000 -> ortanca 900 ms)
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = 1_000L, sourceHash = "ab12cd34")
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = 1_200L, sourceHash = "ab12cd34")
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = 2_000L, sourceHash = "ab12cd34")
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = 3_000L, sourceHash = "ab12cd34")
        tracker1.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = 4_000L, sourceHash = "ab12cd34")
        tracker1.saveToPersistence()

        val snap1 = tracker1.snapshot()
        val preMedian = snap1.sourceHashStats["ab12"]?.medianIntervalMs

        // Süreç 2: dosyadan yeniden yüklenir
        val tracker2 = RawRadioMetricsTracker(clock, persistenceFile = persistFile)
        val snap2 = tracker2.snapshot()
        assertTrue("Süreç yenilenince saniye başına ham paket ortancası korunmalı", snap2.rawPacketsPerSecMedian > 0.0)
        assertTrue("Süreç yenilenince saniye başına ham paket P90 korunmalı", snap2.rawPacketsPerSecP90 > 0.0)
        assertEquals("Süreç yenilenince kaynak hash ortanca aralığı korunmalı", preMedian, snap2.sourceHashStats["ab12"]?.medianIntervalMs)
    }
}
