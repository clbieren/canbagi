package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 13 G1 — Yayın Deneyi Aracı (M1..M5) testleri:
 * - Gerçek SOS veya rıza yokken çalışmaz; TEST etiketi taşır.
 * - M1..M5 sıralı veya tekil çalıştırılabilir.
 * - M4/M5 kendi taramasını deney süresince durdurup bitiş/iptalde MUTLAKA geri başlatır.
 * - Seans Raporuna ADV_EXPERIMENT başlangıç/bitiş ve sonuç tablosu yazar.
 */
class AdvertiseExperimentRunnerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g1_runsM1ThroughM5PausesAndResumesScanOnM4M5AndLogsToSessionRecorder() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val legacyStarts = mutableListOf<AdvertiseRequest>()
        val advSetStarts = mutableListOf<AdvertiseRequest>()
        val legacyStrategy = object : AdvertiserStrategy {
            override val strategyKind = AdvertiserApiStrategy.LEGACY_START_ADVERTISING
            var active = false
            override fun start(request: AdvertiseRequest): Boolean {
                legacyStarts.add(request); active = true; return true
            }
            override fun stop() { active = false }
            override fun isAdvertising() = active
            override fun lastSuccessMonotonicMs(): Long? = if (active) nowMs else null
            override fun runtimeInfo() = AdvertiseRuntimeInfo("LEGACY_START_ADVERTISING", 100L)
        }
        val advSetStrategy = object : AdvertiserStrategy {
            override val strategyKind = AdvertiserApiStrategy.ADVERTISING_SET_API26
            var active = false
            override fun start(request: AdvertiseRequest): Boolean {
                advSetStarts.add(request); active = true; return true
            }
            override fun stop() { active = false }
            override fun isAdvertising() = active
            override fun lastSuccessMonotonicMs(): Long? = if (active) nowMs else null
            override fun runtimeInfo() = AdvertiseRuntimeInfo("ADVERTISING_SET_API26", 100L, grantedTxPowerDbm = 1, grantedIntervalUnits = 160)
        }
        val delegating = DelegatingBleAdvertiser(
            configuredStrategy = AdvertiserApiStrategy.LEGACY_START_ADVERTISING,
            legacyStrategy = legacyStrategy,
            advSetStrategy = advSetStrategy
        )

        var scanPaused = false
        var pauseCalls = 0
        var resumeCalls = 0
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val logFile = tmp.newFile("adv_exp.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)

        val runner = AdvertiseExperimentRunner(
            advertiser = delegating,
            clock = clock,
            scheduleDelayed = { delayMs, act -> scheduled.add(delayMs to act) },
            consentProvider = { true },
            isRealSosActive = { false },
            pauseOwnScan = { scanPaused = true; pauseCalls++ },
            resumeOwnScan = { scanPaused = false; resumeCalls++ },
            sessionRecorder = recorder,
            phaseDurationMs = 60_000L
        )

        assertTrue("Riza varken ve SOS kapaliyken deney baslatilabilmelidir", runner.startSequentialAll())
        // M1 başladı (Legacy, scanPaused = false)
        assertEquals("Ilk mod M1 olmalidir", AdvExperimentMode.M1, runner.state.activeMode)
        assertFalse("M1 sirasinda kendi tarama durdurulmamalidir", scanPaused)

        // M1 -> M2 (AdvSet connectable+scannable)
        nowMs += 60_000L
        scheduled.removeAt(0).second.invoke()
        assertEquals("Ikinci mod M2 olmalidir", AdvExperimentMode.M2, runner.state.activeMode)
        assertTrue("M2 connectable olmalidir", advSetStarts.last().connectable)

        // M2 -> M3 (AdvSet connectable=false, scannable=false, scanResp=false)
        nowMs += 60_000L
        scheduled.removeAt(0).second.invoke()
        assertEquals("Ucuncu mod M3 olmalidir", AdvExperimentMode.M3, runner.state.activeMode)
        assertFalse("M3 connectable=false olmalidir", advSetStarts.last().connectable)
        assertFalse("M3 scannable=false olmalidir", advSetStarts.last().scannable)
        assertFalse("M3 scanResponse gondermemelidir", advSetStarts.last().includeScanResponse)

        // M3 -> M4 (Legacy + taramayi DURDUR)
        nowMs += 60_000L
        scheduled.removeAt(0).second.invoke()
        assertEquals("Dorduncu mod M4 olmalidir", AdvExperimentMode.M4, runner.state.activeMode)
        assertTrue("M4 sirasinda kendi tarama durdurulmalidir", scanPaused)
        assertEquals("M4 sirasinda pauseOwnScan cagrilmis olmalidir", 1, pauseCalls)

        // M4 -> M5 (AdvSet + tarama durmus halde)
        nowMs += 60_000L
        scheduled.removeAt(0).second.invoke()
        assertEquals("Besinci mod M5 olmalidir", AdvExperimentMode.M5, runner.state.activeMode)
        assertTrue("M5 sirasinda kendi tarama durdurulmalidir", scanPaused)

        // M5 bitis -> deney tamamlanir ve kendi tarama MUTLAKA geri baslatilir
        nowMs += 60_000L
        scheduled.removeAt(0).second.invoke()
        assertFalse("Deney bitiminde isRunning false olmalidir", runner.state.isRunning)
        assertFalse("M4/M5 deney bitince kendi tarama geri baslatilmalidir", scanPaused)
        assertTrue("resumeOwnScan en az 1 kez cagrilmis olmalidir", resumeCalls >= 1)
        assertEquals("Tum 5 mod sonucu kaydedilmelidir", 5, runner.state.results.size)
        val rawEvents = recorder.readRawLines()
        assertTrue("ADV_EXPERIMENT olaylari seans raporuna yazilmalidir", rawEvents.any { it.contains("ADV_EXPERIMENT") && it.contains("\"mode\":\"M4\"") })
    }

    @Test
    fun g1_blocksWhenRealSosActiveAndSingleM4CancelRestoresScan() {
        var nowMs = 5_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val legacyStrategy = object : AdvertiserStrategy {
            override val strategyKind = AdvertiserApiStrategy.LEGACY_START_ADVERTISING
            var active = false
            override fun start(request: AdvertiseRequest): Boolean { active = true; return true }
            override fun stop() { active = false }
            override fun isAdvertising() = active
        }
        val delegating = DelegatingBleAdvertiser(
            configuredStrategy = AdvertiserApiStrategy.LEGACY_START_ADVERTISING,
            legacyStrategy = legacyStrategy,
            advSetStrategy = legacyStrategy
        )
        var sosActive = true
        var scanPaused = false
        val runner = AdvertiseExperimentRunner(
            advertiser = delegating,
            clock = clock,
            scheduleDelayed = { _, _ -> },
            consentProvider = { true },
            isRealSosActive = { sosActive },
            pauseOwnScan = { scanPaused = true },
            resumeOwnScan = { scanPaused = false }
        )

        assertFalse("Gercek SOS aktifken yayin deneyi baslatilmamalidir", runner.startSingleMode(AdvExperimentMode.M4))
        sosActive = false
        assertTrue("SOS kapaliyken tekil M4 deneyi baslatilabilmelidir", runner.startSingleMode(AdvExperimentMode.M4))
        assertTrue("Tekil M4 baslayinca kendi tarama durmalidir", scanPaused)
        runner.cancelExperiment()
        assertFalse("Tekil M4 iptal edilince tarama MUTLAKA geri acilmalidir", scanPaused)
    }
}
