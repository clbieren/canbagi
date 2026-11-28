package com.canbagi.app.domain

import com.canbagi.app.spike.SpikeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Faz 9 C1–C4 — CANBAGI log etiketi, SessionRecorder formatı, sıfır koordinat, 5 MB halka tampon ve özet testleri.
 */
class SessionRecorderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun c1_logTagIsUnifiedToCanbagi() {
        assertEquals("CANBAGI", SpikeConfig.LOG_TAG)
    }

    @Test
    fun c4_formatIsSingleLineJsonlAndZeroCoordinatesEnforced() {
        val logFile = File(tmp.root, "session.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)

        rec.record(1_000L, SessionEventType.BEACON_CAPTURED,
            "kisa_id" to "a1b2c3d4",
            "rssi" to -67,
            "phy" to "LE_1M",
            "lat" to "37.06622",
            "lon" to "37.38332",
            "note" to "near 41.0082,28.9784"
        )

        val lines = rec.readRawLines()
        assertEquals(1, lines.size)
        val line = lines.first()
        assertTrue(line.startsWith("{\"tMs\":1000,\"ev\":\"BEACON_CAPTURED\""))
        assertTrue("kisa_id 6 karaktere kısaltılmalı", line.contains("\"kisa_id\":\"a1b2c3\""))

        // Sıfır koordinat doğrulaması: enlem/boylam anahtarları ve ondalık koordinatlar ASLA görünmemeli
        val coordRegex = Regex("""-?\d{1,2}\.\d{3,}""")
        assertFalse("Log satırında koordinat bulunmamalı: $line", coordRegex.containsMatchIn(line))
        assertFalse("lat anahtarı yazılmamalı", line.contains("\"lat\""))
        assertFalse("lon anahtarı yazılmamalı", line.contains("\"lon\""))
    }

    @Test
    fun c4_ringBufferEnforces5MbDefaultAndSmallCap() {
        assertEquals(5L * 1024L * 1024L, SessionRecorder.DEFAULT_MAX_BYTES)

        val logFile = File(tmp.root, "ring.jsonl")
        val cap = 1024L
        val rec = SessionRecorder(logFile, enabled = true, maxBytes = cap)
        for (i in 1..60) {
            rec.record(i * 100L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "abcd$i", "rssi" to -70)
        }
        assertTrue("Dosya boyutu sınırı aşmamalı (${rec.currentSizeBytes()} <= $cap)", rec.currentSizeBytes() <= cap)
        val lines = rec.readRawLines()
        assertTrue("En yeni kayıtlar korunmalı", lines.last().contains("\"tMs\":6000"))
        assertFalse("En eski kayıt atılmış olmalı", lines.first().contains("\"tMs\":100,"))
    }

    @Test
    fun c4_summaryComputesExactStatsFromSyntheticStreamAndExportsTxt() {
        val logFile = File(tmp.root, "summary.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)

        rec.record(100L, SessionEventType.APP_PROCESS_START)
        rec.record(1_000L, SessionEventType.ADV_START, "phy" to "LE_1M")
        rec.record(2_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "11223344", "rssi" to -60)
        rec.record(5_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "11223344", "rssi" to -70)
        rec.record(12_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "11223344", "rssi" to -80)
        rec.record(13_000L, SessionEventType.GATT_ATTEMPT)
        rec.record(13_500L, SessionEventType.GATT_SUCCESS)
        rec.record(14_000L, SessionEventType.GATT_ATTEMPT)
        rec.record(14_500L, SessionEventType.GATT_ERROR, "code" to "133")
        rec.record(15_000L, SessionEventType.UPLOAD_RESULT, "ok" to "true")
        rec.record(15_500L, SessionEventType.UPLOAD_RESULT, "ok" to "false")
        rec.record(16_000L, SessionEventType.POWER_TIER, "tier" to "TIER_HIGH_50_PLUS")
        rec.record(21_000L, SessionEventType.ADV_STOP)

        val summary = rec.computeSummary()
        assertEquals(20_000L, summary.advDurationMs)
        assertEquals(3, summary.totalCaptures)
        assertEquals(7_000L, summary.longestSilenceMs)
        assertEquals(-70, summary.avgRssiDbm)
        assertEquals(2, summary.gattAttempts)
        assertEquals(1, summary.gattSuccesses)
        assertEquals(50, summary.gattSuccessPercent)
        assertEquals(1, summary.gattErr133Count)
        assertEquals(1, summary.uploadSuccessCount)
        assertEquals(1, summary.uploadFailureCount)
        assertEquals(1, summary.processRestartCount)
        assertEquals(1, summary.powerTierCounts["TIER_HIGH_50_PLUS"])

        val exported = rec.exportReportTxt(File(tmp.root, "canbagi_seans_raporu.txt"), "Xiaomi Redmi, API 34")
        assertTrue(exported.exists())
        val text = exported.readText()
        val summaryIdx = text.indexOf("=== CANBAGI SEANS OZETI ===")
        val eventsIdx = text.indexOf("=== OLAY KAYITLARI")
        assertTrue("Özet üstte, olaylar altta olmalı", summaryIdx in 0 until eventsIdx)
        assertTrue(text.contains("Xiaomi Redmi, API 34"))
    }
}
