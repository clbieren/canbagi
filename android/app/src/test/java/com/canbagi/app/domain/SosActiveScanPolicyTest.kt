package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 13 G2 — SOS aktifken tarama politikası (P0 varsayılan vs P1 düşük görev / ekran kapalı durdur) testleri.
 */
class SosActiveScanPolicyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g2_defaultIsP0AndP1ThrottlesForegroundToLowPowerAndStopsOnBackground() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val startedParams = mutableListOf<ScanStartParams>()
        var stopCalls = 0
        var scanning = false
        val scanner = object : BleScanner {
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                scanning = true; return true
            }
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                startedParams.add(params)
                scanning = true
                return true
            }
            override fun stopScanning() { stopCalls++; scanning = false }
            override fun isScanning() = scanning
        }
        val logFile = tmp.newFile("g2_policy.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock, maxStartsPerWindow = 20),
            clock = clock,
            scheduleDelayed = { _, act -> act() },
            sessionRecorder = recorder,
            backgroundGraceDelayMs = 0L
        )

        assertEquals("Varsayilan politika P0_KEEP_LOW_LATENCY kalmalidir", SosActiveScanPolicy.P0_KEEP_LOW_LATENCY, coord.sosActiveScanPolicy)

        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)
        assertEquals("Baslangicta FOREGROUND_REALTIME kullanilmalidir", ScanProfile.FOREGROUND_REALTIME, startedParams.last().profile)

        // P0 iken SOS başlasa bile ön plan LOW_LATENCY korunur
        nowMs += 2_000L
        coord.onSosActiveChanged(true)
        assertEquals("P0 politikasinda SOS baslayinca tarama durmamalidir", 0, stopCalls)
        assertTrue("P0 politikasinda tarama aktif kalmalidir", coord.isScanActive())

        // P1 politikasına geçince (SOS aktif + ön plan) duty <= 20 ve LOW_POWER'a inmeli
        nowMs += 2_000L
        coord.sosActiveScanPolicy = SosActiveScanPolicy.P1_THROTTLE_AND_STOP_SCREEN_OFF
        assertEquals("P1 on planda BACKGROUND_LOW_POWER profiline inmelidir", ScanProfile.BACKGROUND_LOW_POWER, startedParams.last().profile)
        assertTrue("P1 on planda duty <= 20 olmalidir", startedParams.last().dutyCyclePercent <= 20)

        // Ekran kapanınca / arka plana geçince P1 taramayı tamamen durdurmalı
        nowMs += 2_000L
        coord.onAppForegroundChanged(false)
        assertFalse("P1 politikasinda SOS aktif + ekran kapaliyken tarama tamamen durmalidir", coord.isScanActive())
        assertTrue("SCAN_STOP olayi sos_p1 neden koduyla kaydedilmelidir", recorder.readRawLines().any { it.contains("SCAN_STOP") })

        // Ön plana dönünce P1 düşük görevde tekrar açılır; SOS kapanınca tam hıza (FOREGROUND_REALTIME) döner
        nowMs += 2_000L
        coord.onAppForegroundChanged(true)
        assertTrue("P1 on plana donunce tarama dusuk gorevle acilmalidir", coord.isScanActive())
        coord.onSosActiveChanged(false)
        assertEquals("SOS bitince normal FOREGROUND_REALTIME profiline donulmelidir", ScanProfile.FOREGROUND_REALTIME, startedParams.last().profile)

        val summary = recorder.computeSummary(sosScanPolicyCode = coord.sosActiveScanPolicy.code).formatText()
        assertTrue("Seans raporunda etkin SOS tarama politikasi yazmalidir", summary.contains("Sos aktif tarama politikasi: P1"))
    }
}
