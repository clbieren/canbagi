package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 13 G4 — Seans 4 rapor ve sayaç pürüzleri düzeltme testleri:
 * - G4(a): RawRadioMetricsTracker liste sayacı süreç yenilenince 0 ile ezilmez (azalmaz).
 * - G4(b): FollowSignalController MEASURING -> NO_SIGNAL ilk geçişinde timeoutCount artar.
 * - G4(c): OnboardingFlowTracker adımları kalıcıdır, süreç yenilenince tekrar yazılmaz (reset hariç).
 * - G4(d): ProcessDeathHintStore son bilinen durumdan önceki ölüm nedeni ipucunu üretir.
 * - G4(e): Seans Raporunda rol ve isteğe bağlı konum aralığı (m) yer alır.
 */
class Session4GlitchFixesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g4a_listedCountNeverDecreasesAndPersistsAcrossRestart() {
        val nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val persistFile = tmp.newFile("radio_g4a.properties")
        val tracker1 = RawRadioMetricsTracker(clock, persistenceFile = persistFile)
        tracker1.onListedCount(2)
        tracker1.saveToPersistence()

        // Süreç #2 boş listeyle açılıp onListedCount(0) çağırsa bile listedCount 0 ile ezilmemeli
        val tracker2 = RawRadioMetricsTracker(clock, persistenceFile = persistFile)
        tracker2.onListedCount(0)
        assertEquals("Surec yeniden baslayinca onListedCount(0) onceki liste sayacini ezmemelidir", 2, tracker2.snapshot().listedCount)

        tracker2.onListedCount(3)
        assertEquals("Daha buyuk liste sayisi guncellenmelidir", 3, tracker2.snapshot().listedCount)
    }

    @Test
    fun g4b_followControllerIncrementsTimeoutCountOnInitialMeasuringTimeout() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val ctrl = FollowSignalController(
            targetKisaIdHex = "8fb1b0aa",
            clock = clock,
            initialRssiDbm = -80,
            minSignalTimeoutMs = 15_000L,
            maxSignalTimeoutMs = 45_000L
        )
        assertEquals("Ilk acilista MEASURING durumunda olmalidir", FollowIndicatorState.MEASURING, ctrl.uiState.indicator)
        nowMs += 16_000L
        val ticked = ctrl.tick()
        assertEquals("Zaman asimi sonrasi NO_SIGNAL olmalidir", FollowIndicatorState.NO_SIGNAL, ticked.indicator)
        assertEquals("MEASURING -> NO_SIGNAL ilk gecisinde timeoutCount artmalidir", 1, ticked.timeoutCount)
    }

    @Test
    fun g4c_onboardingFlowTrackerPersistsAcrossProcessesAndSupportsReset() {
        val nowMs = 2_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val logFile = tmp.newFile("onboard_events.jsonl")
        val stateFile = tmp.newFile("onboard_steps.txt")
        val recorder = SessionRecorder(logFile, enabled = true)

        val tracker1 = OnboardingFlowTracker(clock, recorder, stateFile)
        tracker1.markConsentAccepted()
        tracker1.markPermissionsGranted()

        // Yeni süreçte aynı adımlar tekrar event yazmamalı
        val tracker2 = OnboardingFlowTracker(clock, recorder, stateFile)
        tracker2.markConsentAccepted()
        tracker2.markPermissionsGranted()
        assertEquals("Surec yenilenince CONSENT_ACCEPTED ve PERMISSIONS_GRANTED tekrar yazilmamalidir", 2, recorder.readRawLines().size)

        // Seansı sıfırla -> tekrar yazılabilir
        tracker2.reset()
        tracker2.markConsentAccepted()
        assertEquals("Sifirlama sonrasi CONSENT_ACCEPTED yeniden yazilabilmelidir", 3, recorder.readRawLines().size)
    }

    @Test
    fun g4d_and_g4e_processDeathHintAndRoleNoteAppearInReport() {
        val stateFile = tmp.newFile("proc_hint.properties")
        stateFile.delete()
        val store1 = ProcessDeathHintStore(stateFile)
        val firstHint = store1.readPreviousHintAndMarkStarting(screenOn = true, inForeground = true, fgsActive = false)
        assertEquals("Ilk acilista FIRST_START donmelidir", ProcessDeathHintCode.FIRST_START, firstHint.hintCode)

        // Arka plana geçip FGS yokken ani öldürülme simülasyonu
        store1.updateState(screenOn = false, inForeground = false, fgsActive = false)
        val store2 = ProcessDeathHintStore(stateFile)
        val killedHint = store2.readPreviousHintAndMarkStarting(screenOn = true, inForeground = true, fgsActive = false)
        assertEquals("Arka planda FGS yokken olen surec BG_KILLED_NO_FGS vermelidir", ProcessDeathHintCode.BG_KILLED_NO_FGS, killedHint.hintCode)

        val recorder = SessionRecorder(tmp.newFile("role_note.jsonl"), enabled = true)
        recorder.record(100L, SessionEventType.APP_PROCESS_START, "death_hint" to killedHint.hintCode.name)
        val txt = recorder.computeSummary(
            userNote = "Acik alan deneyi",
            sessionRole = "Alici",
            sessionRangeMeters = "32.5",
            isNeverForLocationVariant = true,
            scanStartedWithoutLocationPerm = true,
            previousProcessHintLine = killedHint.formatLine()
        ).formatText()
        assertTrue("Raporda rol satiri yer almalidir", txt.contains("Rol: Alici"))
        assertTrue("Raporda test araligi (m) yer almalidir", txt.contains("32.5"))
        assertTrue("Raporda nflTest varyant satiri yer almalidir", txt.contains("nflTest"))
        assertTrue("Raporda onceki surec ipucu yer almalidir", txt.contains("BG_KILLED_NO_FGS"))
    }
}
