package com.canbagi.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 14 G8 — Seans Raporu relay metrikleri + "SYNC servisi" satırı + PII/MAC sızıntı kontrolü kırmızı->yeşil testleri.
 */
class RelaySessionReportTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g8_reportsAllRelayMetricsAndSyncFunnelWithoutRawMacOrCoords() {
        val nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val recorder = SessionRecorder(tmp.newFile("relay_report.jsonl"), enabled = true)
        recorder.record(1_000L, SessionEventType.CARRIER_BEACON_START, "records" to 2, "bat" to 75)
        recorder.record(5_000L, SessionEventType.CARRIER_BEACON_STOP, "reason" to "AKTIF_SOS")
        recorder.record(6_000L, SessionEventType.RELAY_CARRIER_SEEN, "carrier" to "b1b2")
        recorder.record(6_100L, SessionEventType.RELAY_SESSION_START, "carrier" to "b1b2")
        recorder.record(6_520L, SessionEventType.RELAY_RECORD_RECEIVED, "msg_id" to "aa11bb", "carrier" to "b1b2", "hop" to 1, "latency_ms" to 2_400L)
        recorder.record(6_550L, SessionEventType.RELAY_SESSION_END, "carrier" to "b1b2", "ok" to true, "accepted" to 1, "duration_ms" to 450L)
        recorder.record(9_000L, SessionEventType.RELAY_DIRECT_MERGE, "msg_id" to "aa11bb")

        val metrics = RawRadioMetricsTracker(clock)
        metrics.onSyncServiceCallback("b1b2c3d4")
        val radioLines = metrics.snapshot().formatSummaryLines()

        val summary = recorder.computeSummary(serverConfigured = false)
        val txt = summary.formatText() + "\n" + radioLines.joinToString("\n")

        assertTrue("Raporda tasiyici yayin suresi (4000 ms) yer almalidir", txt.contains("Tasiyici yayini: sure=4000ms"))
        assertTrue("Raporda tasiyici durma nedeni yer almalidir", txt.contains("AKTIF_SOS=1"))
        assertTrue("Raporda tasiyici varlik hash sayimi yer almalidir", txt.contains("b1b2=1"))
        assertTrue("Raporda relay oturum basari/sure dagilimi yer almalidir", txt.contains("Relay oturumlari: basarili=1/1"))
        assertTrue("Raporda aktarilan kayit ve hop dagilimi yer almalidir", txt.contains("Aktarilan kayitlar: toplam=1") && txt.contains("hop1=1"))
        assertTrue("Raporda aktarım gecikmesi yer almalidir", txt.contains("Aktarim gecikmesi (ms): min=2400, med=2400, max=2400"))
        assertTrue("Raporda dogrudan birlesme sayisi yer almalidir", txt.contains("Dogrudan-aktarilan birlesme: 1"))
        assertTrue("Ham radyo satirlarinda SYNC servisi ayri satiri olmalidir", txt.contains("SYNC servisi (tasiyici varlik): paket=1"))

        val fullMacRegex = Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}")
        assertFalse("Raporda ham MAC adresi ASLA olmamalidir", fullMacRegex.containsMatchIn(txt))
    }
}
