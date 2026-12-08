package com.canbagi.app.domain

import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 11 G1 — Tarama mimarisi (tek sürekli oturum, guard yenileme, profil geçişi ve aralık istatistiği) testleri.
 */
class ForegroundScanCoordinatorTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private class FakeBleScanner : BleScanner {
        var startCount = 0
        var stopCount = 0
        var scanning = false
        val startedParams = mutableListOf<ScanStartParams>()
        private var callback: ((ScannedBleFrame) -> Unit)? = null

        override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
            return startScanningWithProfile(
                ScanStartParams(
                    profile = if (dutyCyclePercent >= 40) ScanProfile.FOREGROUND_REALTIME else ScanProfile.BACKGROUND_LOW_POWER,
                    dutyCyclePercent = dutyCyclePercent,
                    reportDelayMs = if (dutyCyclePercent >= 40) 0L else 5_000L,
                    filterKind = "COMPANY_ID"
                ),
                onFrame
            )
        }

        override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
            startCount++
            startedParams.add(params)
            scanning = true
            callback = onFrame
            return true
        }

        override fun stopScanning() {
            stopCount++
            scanning = false
            callback = null
        }

        override fun isScanning(): Boolean = scanning

        fun emit(frame: ScannedBleFrame) {
            callback?.invoke(frame)
        }
    }

    private fun makeFrame(kisaIdHex: String, rssiDbm: Int): ScannedBleFrame {
        val kisaId = kisaIdHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val key = ByteArray(32) { 0x11 }
        val payload = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 2,
                batteryPercent = 43,
                accuracyMeters = 25,
                kisaId = kisaId,
                seq = 1,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            deviceKey = key
        )
        return ScannedBleFrame("hash_$kisaIdHex", rssiDbm, BlePhyType.LE_1M, payload, hasGattServiceHint = true, gattAddress = "AA:BB:CC:DD:EE:01")
    }

    @Test
    fun g1_tabSwitchesAndFollowEnterExitNeverRestartScanner() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = FakeBleScanner()
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> }
        )

        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)
        assertEquals(1, scanner.startCount)
        assertEquals(ScanProfile.FOREGROUND_REALTIME, scanner.startedParams.last().profile)
        assertEquals(0L, scanner.startedParams.last().reportDelayMs)

        // 10 kez sekme ve Ara ekranı geçişi tarayıcıyı ASLA durdurup başlatmamalı
        val followSamples = mutableListOf<Int>()
        repeat(10) { i ->
            coord.onTabChanged(i % 2)
            coord.subscribeFollow("a1b2c3d4") { r -> followSamples.add(r) }
            scanner.emit(makeFrame("a1b2c3d4", -60 - i))
            coord.unsubscribeFollow()
        }

        assertEquals("Sekme ve Ara geçişlerinde tarama yeniden başlatılmamalı", 1, scanner.startCount)
        assertEquals("Ön planda sekme geçişi stopScanning çağırmamalı", 0, scanner.stopCount)
        assertEquals("Ara abonesi tüm örnekleri almalı", 10, followSamples.size)
    }

    @Test
    fun g1_guardRateLimitRecordsEventShowsUiBannerAndAutoRetriesWhenWindowOpens() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = FakeBleScanner()
        val guard = ScanRestartGuard(clock, maxStartsPerWindow = 5, windowMs = 30_000L)
        // Guard kotasını dışarıdan 5 kez doldur
        repeat(5) {
            assertEquals(ScanStartDecision.Allowed, guard.tryAcquireStart())
            nowMs += 1_000L
        }
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val logFile = tmpDir.newFile("g1_guard.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)

        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = guard,
            clock = clock,
            scheduleDelayed = { delayMs, action -> scheduled.add(delayMs to action) },
            sessionRecorder = recorder
        )

        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)

        assertTrue("Guard reddi UI durumunda gösterilmeli", coord.uiStatus.value.isRateLimited)
        assertTrue(coord.uiStatus.value.statusNote.contains("Tarama kısa süre bekletiliyor"))
        assertEquals(1, coord.uiStatus.value.guardRejectionCount)
        assertEquals(1, scheduled.size)
        assertTrue(recorder.readRawLines().any { it.contains("SCAN_GUARD_RATE_LIMITED") })

        // Pencere dolunca otomatik yeniden deneme başarılı olur
        nowMs += scheduled.first().first + 100L
        scheduled.first().second.invoke()

        assertFalse("Yeniden deneme sonrası bekletme kalkmalı", coord.uiStatus.value.isRateLimited)
        assertTrue("Tarama çalışıyor olmalı", scanner.isScanning())
    }

    @Test
    fun g1_foregroundBackgroundProfileTransitionSwitchesBetweenRealtimeAndLowPower() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = FakeBleScanner()
        val logFile = tmpDir.newFile("g1_profile.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> },
            sessionRecorder = recorder,
            backgroundGraceDelayMs = 0L
        )

        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)
        assertEquals(ScanProfile.FOREGROUND_REALTIME, scanner.startedParams.last().profile)
        assertEquals(0L, scanner.startedParams.last().reportDelayMs)

        // Arka plana geçince LOW_POWER + reportDelay <= 5000ms profiline geçer
        nowMs += 5_000L
        coord.onAppForegroundChanged(false)
        assertEquals(ScanProfile.BACKGROUND_LOW_POWER, scanner.startedParams.last().profile)
        assertTrue(scanner.startedParams.last().reportDelayMs in 1L..5_000L)

        // Aynı durum tekrar çağrılırsa gereksiz restart yapılmaz
        val countAfterBg = scanner.startCount
        coord.onAppForegroundChanged(false)
        assertEquals(countAfterBg, scanner.startCount)

        // Ön plana dönünce tekrar FOREGROUND_REALTIME + reportDelay=0
        nowMs += 5_000L
        coord.onAppForegroundChanged(true)
        assertEquals(ScanProfile.FOREGROUND_REALTIME, scanner.startedParams.last().profile)
        assertEquals(0L, scanner.startedParams.last().reportDelayMs)
        assertTrue(recorder.readRawLines().any { it.contains("SCAN_PROFILE_CHANGE") })
    }

    @Test
    fun g1_intervalStatsComputeMedianP90AndLongestSilencePerKisaId() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = FakeBleScanner()
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> }
        )
        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)

        // 1000, 2000, 3500, 9500 ms -> aralıklar: 1000, 1500, 6000 ms (ortanca=1500, en uzun=6000)
        for (dt in listOf(0L, 1_000L, 1_500L, 6_000L)) {
            nowMs += dt
            scanner.emit(makeFrame("deadbeef", -55))
        }

        val stats = coord.intervalTracker.statsFor("deadbeef")
        assertTrue(stats != null)
        assertEquals(4, stats!!.sampleCount)
        assertEquals(1_500L, stats.medianIntervalMs)
        assertEquals(6_000L, stats.longestSilenceMs)
        assertTrue((stats.p90IntervalMs ?: 0L) >= 1_500L)
    }
}
