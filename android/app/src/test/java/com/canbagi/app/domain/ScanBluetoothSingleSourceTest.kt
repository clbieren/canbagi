package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12.1 G1 & G8(a) — Bluetooth canlı tek kaynak testleri.
 * Önbelleğe alınmış capabilities.bluetoothEnabled bayat kalsa bile karar canlı adaptörden verilir.
 */
class ScanBluetoothSingleSourceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g1_startsScanWhenLiveBtTurnsOnEvenIfCachedCapabilitiesRemainsFalse_andLogsRawPrereqsWhenBlocked() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = object : BleScanner {
            var active = false
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                active = true
                return true
            }
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                active = true
                return true
            }
            override fun stopScanning() { active = false }
            override fun isScanning(): Boolean = active
        }
        val logFile = tmp.newFile("g1_bt_single.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        val coordinator = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> },
            sessionRecorder = recorder
        )
        val orchestrator = ScanOrchestrator(coordinator, clock, recorder)

        // 1) Uygulama BT kapalıyken açılır
        val btOffPrereqs = ScanPrerequisitesResolver.resolve(
            consentAccepted = true,
            missingPermissions = emptyList(),
            liveBluetoothEnabled = false,
            locationEnabled = true,
            locationRequiredForBle = true,
            cachedCapabilitiesBtForReportOnly = false
        )
        val blockedUi = orchestrator.evaluateAndEnsureScanning(ScanTrigger.APP_LAUNCH, btOffPrereqs)
        assertFalse(blockedUi.isGreenListening)
        assertEquals(ScanBlockReason.BLUETOOTH_OFF, blockedUi.blockReason)
        assertEquals("Bluetooth kapalı", blockedUi.shortReasonTr)

        val blockedLine = recorder.readRawLines().last { it.contains("SCAN_START_BLOCKED") }
        assertTrue("SCAN_START_BLOCKED ham bt alanını içermeli", blockedLine.contains("\"bt\":\"false\""))
        assertTrue("SCAN_START_BLOCKED ham loc alanını içermeli", blockedLine.contains("\"loc\":\"true\""))
        assertTrue("SCAN_START_BLOCKED eksik izin sayısını içermeli", blockedLine.contains("\"missing_perms\":\"0\""))
        assertTrue("SCAN_START_BLOCKED rıza alanını içermeli", blockedLine.contains("\"consent\":\"true\""))

        // 2) Kullanıcı Bluetooth'u açar; capabilities bayat (false) kalsa bile canlı adaptör true olduğu için 2 sn içinde başlar
        nowMs += 1_500L
        val btOnWithStaleCaps = ScanPrerequisitesResolver.resolve(
            consentAccepted = true,
            missingPermissions = emptyList(),
            liveBluetoothEnabled = true,
            locationEnabled = true,
            locationRequiredForBle = true,
            cachedCapabilitiesBtForReportOnly = false
        )
        val startedUi = orchestrator.evaluateAndEnsureScanning(ScanTrigger.BLUETOOTH_ON, btOnWithStaleCaps)
        assertTrue("Canlı BT açılınca önbellek bayat olsa bile tarama ve yeşil UI başlamalı", startedUi.isGreenListening)
        assertTrue(scanner.isScanning())
        assertEquals(ScanBlockReason.NONE, startedUi.blockReason)
    }
}
