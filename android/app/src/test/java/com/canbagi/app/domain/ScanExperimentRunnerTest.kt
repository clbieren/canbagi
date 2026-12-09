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
 * Faz 12 G2 — Debug A/B/C tarama deneyi aracı testleri (GATT deney boyunca kapalı, gerçek rapor tablosu).
 */
class ScanExperimentRunnerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g2_runsSequentialABC60sWithGattSuspendedAndEmitsTableToSessionRecorder() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val gattSuspendHistory = mutableListOf<Boolean>()
        var currentGattSuspended = false
        val startedStrategies = mutableListOf<ScanFilterStrategy>()
        var frameListener: ((ScannedBleFrame) -> Unit)? = null
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()

        val scanner = object : BleScanner {
            var active = false
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                active = true
                frameListener = onFrame
                return true
            }
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                startedStrategies.add(params.filterStrategy)
                active = true
                frameListener = onFrame
                return true
            }
            override fun stopScanning() { active = false; frameListener = null }
            override fun isScanning(): Boolean = active
        }

        val logFile = tmp.newFile("g2_exp.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        val states = mutableListOf<ExperimentRunState>()

        val runner = ScanExperimentRunner(
            scanner = scanner,
            clock = clock,
            scheduleDelayed = { delayMs, action -> scheduled.add(delayMs to action) },
            setGattSuspended = { suspended ->
                currentGattSuspended = suspended
                gattSuspendHistory.add(suspended)
            },
            sessionRecorder = recorder,
            phaseDurationMs = 60_000L,
            onStateUpdated = { states.add(it) }
        )

        val payload = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 80,
                accuracyMeters = 15,
                kisaId = byteArrayOf(1, 2, 3, 4),
                seq = 1,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            ByteArray(32) { 3 }
        )

        runner.startExperiment()
        assertTrue("Deney başlarken GATT kapatılmalı", currentGattSuspended)
        assertEquals(ScanFilterStrategy.HARDWARE_COMPANY_ID, startedStrategies.last())

        // Faz A sırasında 3 ham paket üret
        repeat(3) {
            nowMs += 2_000L
            runner.onRawFrameObserved(rssiDbm = -55, nowMs = nowMs)
            frameListener?.invoke(ScannedBleFrame("h", -55, BlePhyType.LE_1M, payload, true))
        }
        // Faz A 60 sn bitsin -> Faz B başlamalı, GATT hâlâ kapalı
        nowMs = 61_000L
        scheduled.removeAt(0).second.invoke()
        assertTrue("Faz B sırasında GATT kapalı kalmalı", currentGattSuspended)
        assertEquals(ScanFilterStrategy.UNFILTERED_SW_COMPANY_ID, startedStrategies.last())

        // Faz B sırasında 6 paket üret
        repeat(6) {
            nowMs += 1_000L
            runner.onRawFrameObserved(rssiDbm = -52, nowMs = nowMs)
        }
        // Faz B bitsin -> Faz C başlamalı
        nowMs = 121_000L
        scheduled.removeAt(0).second.invoke()
        assertTrue("Faz C sırasında GATT kapalı kalmalı", currentGattSuspended)
        assertEquals(ScanFilterStrategy.HARDWARE_COMPANY_ID_MAX_MATCHES, startedStrategies.last())

        // Faz C bitsin -> deney biter, GATT geri açılır
        nowMs = 181_000L
        scheduled.removeAt(0).second.invoke()
        assertFalse("Deney bitince GATT tekrar açılmalı", currentGattSuspended)
        assertEquals(listOf(true, false), gattSuspendHistory)
        assertEquals(3, states.last().results.size)
        val table = states.last().tableText
        assertTrue(table.contains("A (Filtreli)") && table.contains("B (Filtresiz)") && table.contains("C (MaxMatch)"))
        assertTrue(recorder.readRawLines().any { it.contains("SCAN_EXPERIMENT_RESULT") })
    }

    @Test
    fun g2_invokesOnFinishedOnBothNaturalCompletionAndCancel() {
        var nowMs = 500L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scheduled = mutableListOf<() -> Unit>()
        val scanner = object : BleScanner {
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit) = true
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit) = true
            override fun stopScanning() {}
            override fun isScanning() = false
        }
        var finishCount = 0
        val runner = ScanExperimentRunner(
            scanner = scanner,
            clock = clock,
            scheduleDelayed = { _, action -> scheduled.add(action) },
            setGattSuspended = {},
            phaseDurationMs = 60_000L,
            onFinished = { finishCount++ }
        )

        runner.startExperiment()
        assertEquals(0, finishCount)
        repeat(3) {
            nowMs += 60_000L
            scheduled.removeAt(0).invoke()
        }
        assertEquals("Doğal 3 faz bitişinde onFinished çağrılmalı", 1, finishCount)

        runner.startExperiment()
        runner.cancelExperiment()
        assertEquals("İptal edince onFinished çağrılmalı", 2, finishCount)
    }

    @Test
    fun bugfix1_lifecycleTriggersDoNotOverrideActiveExperiment() {
        var nowMs = 5_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        var startCalls = 0
        var stopCalls = 0
        var active = false
        val scanner = object : BleScanner {
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                startCalls++; active = true; return true
            }
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                startCalls++; active = true; return true
            }
            override fun stopScanning() { stopCalls++; active = false }
            override fun isScanning() = active
        }
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, a -> a() }
        )
        val orchestrator = ScanOrchestrator(scanCoordinator = coord, clock = clock)
        val prereqs = ScanPrerequisites(
            consentAccepted = true,
            missingPermissions = emptyList(),
            bluetoothEnabled = true,
            locationEnabled = true,
            locationRequiredForBle = false
        )

        orchestrator.isExperimentRunning = true
        for (trigger in listOf(
            ScanTrigger.ON_RESUME,
            ScanTrigger.APP_LAUNCH,
            ScanTrigger.BLUETOOTH_ON,
            ScanTrigger.LOCATION_ON,
            ScanTrigger.CONSENT_GRANTED
        )) {
            orchestrator.evaluateAndEnsureScanning(trigger, prereqs)
        }
        assertEquals("Deney sürerken yaşam döngüsü tetikleri taramayı başlatmamalı", 0, startCalls)
        assertEquals("Deney sürerken yaşam döngüsü tetikleri taramayı durdurmamalı", 0, stopCalls)

        orchestrator.isExperimentRunning = false
        val resumed = orchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, prereqs)
        assertEquals("Deney bitince ON_RESUME normal taramayı başlatmalı", 1, startCalls)
        assertTrue(resumed.isGreenListening)
    }

    @Test
    fun bugfix3_scanOrchestratorConcurrentRawActivityIsThreadSafe() {
        val nowMs = java.util.concurrent.atomic.AtomicLong(10_000L)
        val clock = object : Clock {
            override fun monotonicMs() = nowMs.get()
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = object : BleScanner {
            var active = false
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean { active = true; return true }
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean { active = true; return true }
            override fun stopScanning() { active = false }
            override fun isScanning() = active
        }
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, a -> a() }
        )
        val orchestrator = ScanOrchestrator(scanCoordinator = coord, clock = clock)
        val prereqs = ScanPrerequisites(true, emptyList(), true, true, false)
        orchestrator.evaluateAndEnsureScanning(ScanTrigger.APP_LAUNCH, prereqs)

        val latch = java.util.concurrent.CountDownLatch(1)
        val threads = (1..4).map {
            Thread {
                latch.await()
                repeat(250) { idx ->
                    orchestrator.onRawScanActivity(10_000L + idx)
                }
            }.apply { start() }
        }
        latch.countDown()
        var lastState = orchestrator.currentListeningState(prereqs, 10_200L)
        repeat(100) {
            lastState = orchestrator.currentListeningState(prereqs, 10_249L)
        }
        threads.forEach { it.join(3_000L) }
        assertTrue("Arka plan thread yazmalarından sonra yeşil dinleme korunmalı", lastState.isGreenListening)
    }
}
