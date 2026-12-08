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

    @Test
    fun g10_summaryIncludesScanAdvModesIntervalStatsGattHintsFollowNetworkAndBatterySeries() {
        val logFile = File(tmp.root, "g10_summary.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)

        rec.record(500L, SessionEventType.BATTERY_PCT, "pct" to 43, "charging" to false)
        rec.record(1_000L, SessionEventType.ADV_START, "adv_mode" to "FAST_DISCOVERY_60S", "interval_ms" to 100)
        rec.record(2_000L, SessionEventType.SCAN_START, "mode" to "LOW_LATENCY", "profile" to "FOREGROUND_REALTIME", "report_delay_ms" to 0)
        rec.record(3_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "abcdef12", "rssi" to -65)
        rec.record(5_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "abcdef12", "rssi" to -61)
        rec.record(9_000L, SessionEventType.BEACON_CAPTURED, "kisa_id" to "abcdef12", "rssi" to -58)
        rec.record(10_000L, SessionEventType.SCAN_GUARD_RATE_LIMITED, "retry_after_ms" to 2_000, "count" to 1)
        rec.record(10_500L, SessionEventType.SCAN_PROFILE_CHANGE, "from" to "FOREGROUND_REALTIME", "to" to "BACKGROUND_LOW_POWER")
        rec.record(11_000L, SessionEventType.SCAN_START, "mode" to "LOW_POWER", "profile" to "BACKGROUND_LOW_POWER", "report_delay_ms" to 5000)
        rec.record(12_000L, SessionEventType.ADV_MODE_CHANGE, "adv_mode" to "BALANCED", "interval_ms" to 250)
        rec.record(13_000L, SessionEventType.GATT_ATTEMPT, "kisa_id" to "abcdef", "hints" to "SERVICE_UUID,REPEATED_SAMPLES_3")
        rec.record(13_400L, SessionEventType.GATT_SUCCESS, "kisa_id" to "abcdef")
        rec.record(14_000L, SessionEventType.FOLLOW_STATE_TRANSITION, "kisa_id" to "abcdef", "from" to "MEASURING", "to" to "WARMING")
        rec.record(15_000L, SessionEventType.FOLLOW_SESSION, "kisa_id" to "abcdef", "measuring_ms" to 4200L)
        rec.record(16_000L, SessionEventType.NETWORK_STATE, "online" to true)
        rec.record(17_000L, SessionEventType.NETWORK_STATE, "online" to false)
        rec.record(18_000L, SessionEventType.BATTERY_PCT, "pct" to 41, "charging" to true)
        rec.record(20_000L, SessionEventType.ADV_STOP)

        val summary = rec.computeSummary()
        assertEquals(listOf("FAST_DISCOVERY_60S", "BALANCED"), summary.advModesObserved)
        assertEquals(1, summary.advModeTransitions)
        assertEquals(listOf("LOW_LATENCY/FOREGROUND_REALTIME", "LOW_POWER/BACKGROUND_LOW_POWER"), summary.scanModesObserved)
        assertEquals(1, summary.scanProfileTransitions)
        assertEquals(1, summary.scanGuardRejections)
        assertEquals(1, summary.gattHintCounts["SERVICE_UUID"])
        assertEquals(1, summary.gattHintCounts["REPEATED_SAMPLES_3"])
        assertEquals(1, summary.kisaIdIntervalStats.size)
        val stat = summary.kisaIdIntervalStats.first()
        assertEquals("abcdef", stat.kisaIdHex)
        assertEquals(3_000L, stat.medianIntervalMs)
        assertEquals(4_000L, stat.longestSilenceMs)
        assertEquals(1, summary.followStateTransitions)
        assertEquals(4_200L, summary.followMeasuringTotalMs)
        assertEquals(1, summary.networkOnlineTransitions)
        assertEquals(1, summary.networkOfflineTransitions)
        assertEquals(43, summary.batteryStartPercent)
        assertEquals(41, summary.batteryEndPercent)
        assertTrue(summary.batteryChargingSeen)

        val txt = summary.formatText()
        assertTrue(txt.contains("Yayin modlari: FAST_DISCOVERY_60S -> BALANCED (gecis=1)"))
        assertTrue(txt.contains("ScanRestartGuard red sayaci: 1"))
        assertTrue(txt.contains("GATT ipucu kurallari: SERVICE_UUID=1, REPEATED_SAMPLES_3=1"))
        assertTrue(txt.contains("Ara durum gecisleri: 1, Olculuyor toplam (ms): 4200"))
        assertTrue(txt.contains("Ag gecisleri: online=1, offline=1"))
        assertTrue(txt.contains("Pil serisi (%): baslangic=43, bitis=41, sarj=true"))
    }
}
