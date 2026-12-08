package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12 G5 — Ön plan ↔ Arka plan profil geçiş histerezisi (10 sn bekleme, maks 2/30 sn sınırı) testleri.
 */
class ScanProfileHysteresisTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeScanner : BleScanner {
        var scanning = false
        var startCount = 0
        val profiles = mutableListOf<ScanProfile>()
        override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean = true
        override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
            startCount++
            scanning = true
            profiles.add(params.profile)
            return true
        }
        override fun stopScanning() { scanning = false }
        override fun isScanning(): Boolean = scanning
    }

    @Test
    fun g5_short2400msBackgroundFlapTriggersZeroTransitions_10sSwitchesOnce_andMax2Per30sRateLimited() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val scanner = FakeScanner()
        val logFile = tmp.newFile("g5_hyst.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)

        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { delayMs, act -> scheduled.add(delayMs to act) },
            sessionRecorder = rec,
            backgroundGraceDelayMs = 10_000L,
            maxProfileTransitionsPer30s = 2,
            profileTransitionWindowMs = 30_000L
        )

        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)
        assertEquals(1, scanner.startCount)
        assertEquals(ScanProfile.FOREGROUND_REALTIME, scanner.profiles.last())

        // 1) Realme 2.4 sn çırpınma senaryosu: arka plana geç -> 2.4 sn sonra ön plana dön -> HİÇ geçiş YOK
        nowMs += 1_000L
        coord.onAppForegroundChanged(false)
        assertEquals("Arka plan geçişi için 10 sn bekleme kuyruklanmalı", 10_000L, scheduled.last().first)
        nowMs += 2_400L
        coord.onAppForegroundChanged(true)
        // Bekleyen timer geç kalmış olsa bile iptal olduğu için profil değişmemeli
        scheduled.removeAt(0).second.invoke()
        assertEquals("2.4 sn çırpınmada ek restart OLMAMALI", 1, scanner.startCount)
        assertEquals(ScanProfile.FOREGROUND_REALTIME, scanner.profiles.last())

        // 2) Gerçek arka plan (>10 sn bekleme dolunca geçer, sonra ön plana anında döner = 2 geçiş)
        nowMs += 1_000L
        coord.onAppForegroundChanged(false)
        nowMs += 10_100L
        scheduled.removeAt(0).second.invoke()
        assertEquals(ScanProfile.BACKGROUND_LOW_POWER, scanner.profiles.last())

        nowMs += 1_000L
        coord.onAppForegroundChanged(true)
        assertEquals("Ön plana dönüş anında gerçekleşmeli", ScanProfile.FOREGROUND_REALTIME, scanner.profiles.last())
        assertEquals(3, scanner.startCount) // 1 ilk + 1 BG + 1 FG

        // 3) Aynı 30 sn penceresinde 3. geçiş talebi sınırlandırılıp mevcut profilde kalmalı
        nowMs += 1_000L
        coord.onAppForegroundChanged(false)
        nowMs += 10_100L
        scheduled.removeAt(0).second.invoke()
        assertEquals("30 sn'de maks 2 geçiş kuralı nedeniyle mevcut profilde kalmalı", ScanProfile.FOREGROUND_REALTIME, scanner.profiles.last())
        assertTrue(rec.readRawLines().any { it.contains("SCAN_PROFILE_RATE_LIMITED") })
    }
}
