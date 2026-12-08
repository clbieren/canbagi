package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12 G4 — ScanOrchestrator tek karar noktası, tüm tetikleyiciler, sebep kodları, izin raporu ve UI durumu testleri.
 */
class ScanOrchestratorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeScanner : BleScanner {
        var scanning = false
        var startCount = 0
        var shouldFailStart = false
        override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean =
            startScanningWithProfile(ScanStartParams(ScanProfile.FOREGROUND_REALTIME, dutyCyclePercent, 0L, "COMPANY_ID"), onFrame)

        override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
            if (shouldFailStart) {
                scanning = false
                return false
            }
            startCount++
            scanning = true
            return true
        }

        override fun stopScanning() { scanning = false }
        override fun isScanning(): Boolean = scanning
    }

    @Test
    fun g4_everyBlockedReasonLoggedWithExactCodeAndPermissionMatrixFormatted() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scanner = FakeScanner()
        val coord = ForegroundScanCoordinator(scanner, ScanRestartGuard(clock), clock, { _, _ -> })
        val logFile = tmp.newFile("g4_blocks.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)
        val orch = ScanOrchestrator(coord, clock, rec)

        // 1) Rıza yok -> RIZA_YOK
        var ui = orch.evaluateAndEnsureScanning(
            ScanTrigger.APP_LAUNCH,
            ScanPrerequisites(consentAccepted = false, missingPermissions = emptyList(), bluetoothEnabled = true, locationEnabled = true)
        )
        assertFalse(ui.isGreenListening)
        assertEquals(ScanBlockReason.NO_CONSENT, ui.blockReason)

        // 2) Eksik izin -> EKSIK_IZIN:BLUETOOTH_SCAN
        ui = orch.evaluateAndEnsureScanning(
            ScanTrigger.ON_RESUME,
            ScanPrerequisites(consentAccepted = true, missingPermissions = listOf("android.permission.BLUETOOTH_SCAN"), bluetoothEnabled = true, locationEnabled = true)
        )
        assertFalse(ui.isGreenListening)
        assertEquals(ScanBlockReason.MISSING_PERMISSION, ui.blockReason)

        // 3) BT kapalı -> BT_KAPALI
        ui = orch.evaluateAndEnsureScanning(
            ScanTrigger.BLUETOOTH_ON,
            ScanPrerequisites(consentAccepted = true, missingPermissions = emptyList(), bluetoothEnabled = false, locationEnabled = true)
        )
        assertEquals(ScanBlockReason.BLUETOOTH_OFF, ui.blockReason)

        // 4) Konum kapalı -> KONUM_SERVISI_KAPALI
        ui = orch.evaluateAndEnsureScanning(
            ScanTrigger.LOCATION_ON,
            ScanPrerequisites(consentAccepted = true, missingPermissions = emptyList(), bluetoothEnabled = true, locationEnabled = false)
        )
        assertEquals(ScanBlockReason.LOCATION_OFF, ui.blockReason)

        // 5) Guard reddi -> GUARD_BEKLEMESI; scanner false -> DIGER
        scanner.shouldFailStart = true
        ui = orch.evaluateAndEnsureScanning(
            ScanTrigger.PERMISSION_GRANTED,
            ScanPrerequisites(consentAccepted = true, missingPermissions = emptyList(), bluetoothEnabled = true, locationEnabled = true)
        )
        assertEquals(ScanBlockReason.OTHER, ui.blockReason)

        val lines = rec.readRawLines()
        assertTrue(lines.any { it.contains("RIZA_YOK") })
        assertTrue(lines.any { it.contains("EKSIK_IZIN:android.permission.BLUETOOTH_SCAN") })
        assertTrue(lines.any { it.contains("BT_KAPALI") })
        assertTrue(lines.any { it.contains("KONUM_SERVISI_KAPALI") })
        assertTrue(lines.any { it.contains("DIGER") })

        // API 33 izin raporu satırında tüm 5 izin ayrı görünür
        val permBlock = PermissionSnapshotBuilder.forApi(
            33,
            setOf("android.permission.BLUETOOTH_SCAN", "android.permission.ACCESS_FINE_LOCATION")
        )
        assertTrue(permBlock.any { it.permission == "BLUETOOTH_SCAN" && it.applicable && it.granted })
        assertTrue(permBlock.any { it.permission == "BLUETOOTH_ADVERTISE" && it.applicable && !it.granted })
        assertTrue(permBlock.any { it.permission == "POST_NOTIFICATIONS" && it.applicable && !it.granted })
    }

    @Test
    fun g4_eachTriggerAutoStartsWithinZeroDelayNoDoubleStartsAndFreshness15sForGreenUi() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val triggers = listOf(
            ScanTrigger.APP_LAUNCH,
            ScanTrigger.ON_RESUME,
            ScanTrigger.CONSENT_GRANTED,
            ScanTrigger.PERMISSION_GRANTED,
            ScanTrigger.BLUETOOTH_ON,
            ScanTrigger.LOCATION_ON
        )
        val okPrereqs = ScanPrerequisites(consentAccepted = true, missingPermissions = emptyList(), bluetoothEnabled = true, locationEnabled = true)

        for (trig in triggers) {
            val scanner = FakeScanner()
            val coord = ForegroundScanCoordinator(scanner, ScanRestartGuard(clock), clock, { _, _ -> })
            val orch = ScanOrchestrator(coord, clock, null)

            // Her tetikleyici tek başına başlatabilmeli
            val ui = orch.evaluateAndEnsureScanning(trig, okPrereqs)
            assertTrue("$trig yeşil Dinleniyor olmalı", ui.isGreenListening)
            assertEquals("$trig taramayı başlatmalı", 1, scanner.startCount)

            // Aynı durumda tekrar tetiklenirse çift başlatma OLMAMALI
            orch.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, okPrereqs)
            assertEquals("$trig sonrası çift başlatma olmamalı", 1, scanner.startCount)

            // 15 sn ham sonuç/onay olmazsa yeşil kalkar; ham paket gelince tekrar yeşil olur
            nowMs += 16_000L
            assertFalse("15 sn veri yoksa yeşil Dinleniyor olmamalı", orch.currentListeningState(okPrereqs).isGreenListening)
            orch.onRawScanActivity(nowMs)
            assertTrue("Ham sonuç gelince yeşil Dinleniyor dönmeli", orch.currentListeningState(okPrereqs).isGreenListening)
        }
    }
}
