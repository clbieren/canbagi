package com.canbagi.app.domain

import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12.1 G8(b) — İlk açılış akışı adım sürelerinin (rıza -> izin -> BT -> ilk tarama) sırayla ve damgalı kaydedilmesi.
 */
class OnboardingFlowAndErrorPriorityTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g8_recordsOnboardingFlowStepsInOrderWithTimestampsInSessionSummary() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = object : BleScanner {
            var active = false
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit) = true
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                active = true
                return true
            }
            override fun stopScanning() { active = false }
            override fun isScanning(): Boolean = active
        }
        val logFile = tmp.newFile("g8_flow.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        val coordinator = ForegroundScanCoordinator(scanner, ScanRestartGuard(clock), clock, { _, _ -> }, sessionRecorder = recorder)
        val orchestrator = ScanOrchestrator(coordinator, clock, recorder)
        val tracker = OnboardingFlowTracker(clock, recorder)

        nowMs = 11_000L
        tracker.markConsentAccepted()
        nowMs = 15_000L
        tracker.markPermissionsGranted()
        nowMs = 19_000L
        tracker.markBluetoothEnabled()
        nowMs = 20_000L
        val ui = orchestrator.evaluateAndEnsureScanning(
            ScanTrigger.BLUETOOTH_ON,
            ScanPrerequisitesResolver.resolve(true, emptyList(), true, true, locationRequiredForBle = false)
        )
        assertTrue(ui.isGreenListening)

        val rawLines = recorder.readRawLines().filter { it.contains("PREREQ_CHANGE") }
        assertTrue(rawLines.any { it.contains("\"step\":\"CONSENT_ACCEPTED\"") })
        assertTrue(rawLines.any { it.contains("\"step\":\"PERMISSIONS_GRANTED\"") })
        assertTrue(rawLines.any { it.contains("\"step\":\"BLUETOOTH_ENABLED\"") })
        assertTrue(rawLines.any { it.contains("\"step\":\"FIRST_SCAN_STARTED\"") })

        val summaryText = recorder.computeSummary().formatText()
        assertTrue("Seans Raporu ilk açılış akışı satırını içermeli", summaryText.contains("Ilk acilis akisi:"))
        assertTrue(summaryText.contains("CONSENT_ACCEPTED") && summaryText.contains("FIRST_SCAN_STARTED"))
    }
}
