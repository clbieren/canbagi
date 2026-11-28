package com.canbagi.core.trigger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UYARI: Bu testteki tum 42 iz ACIKCA SENTETIKTIR.
 * Yanlis alarm / kacirma tablosu GERCEK KALIBRASYON DEGILDIR; gercek ivmeolcer verisi cihazda olculmelidir.
 */
class AutoTriggerMachineTest {

    private data class SyntheticTrace(
        val id: String,
        val category: String,
        val expectedAutoSos: Boolean,
        val run: (AutoTriggerMachine) -> Unit
    )

    private fun feedStillness(m: AutoTriggerMachine, startMs: Long, durationSec: Int, stepMs: Long = 1000L) {
        var t = startMs
        val end = startMs + durationSec * 1000L
        while (t <= end) {
            m.onAccelSample(AccelSample(t, 0.05, 0.02, 9.80))
            t += stepMs
        }
    }

    @Test
    fun synthetic42Traces_falseAlarmAndMissMatrix_notRealCalibration() {
        val traces = ArrayList<SyntheticTrace>()

        // 1) Masa ustune dusme (5 sentetik iz) -> tek kisa darbe + hareketsizlik => TETIKLENMEMELI
        for (i in 1..5) {
            traces += SyntheticTrace("desk_drop_$i", "masa_dusmesi", false) { m ->
                m.onAccelSample(AccelSample(1000, 0.0, 0.0, 9.81))
                m.onAccelSample(AccelSample(1100, 12.0 + i, 5.0, 15.0)) // tek darbe
                m.onAccelSample(AccelSample(1250, 3.0, 1.0, 11.0))
                feedStillness(m, 2000, 70)
            }
        }

        // 2) Cepte yurume (5 sentetik iz) -> periyodik adim + orta ivme => TETIKLENMEMELI
        for (i in 1..5) {
            traces += SyntheticTrace("walking_$i", "cepte_yurume", false) { m ->
                for (s in 0..40) {
                    val t = s * 500L
                    m.onAccelSample(AccelSample(t, 1.2, 2.5 + (s % 2) * 1.5, 11.0))
                    if (s % 2 == 0) m.onStepDetected(t)
                }
                feedStillness(m, 25_000, 60)
            }
        }

        // 3) Kosma (5 sentetik iz) -> yuksek ivme + surekli adim => TETIKLENMEMELI
        for (i in 1..5) {
            traces += SyntheticTrace("running_$i", "kosma", false) { m ->
                for (s in 0..30) {
                    val t = s * 400L
                    m.onAccelSample(AccelSample(t, 4.0, 6.0, 14.0 + i * 0.5))
                    m.onStepDetected(t)
                }
                feedStillness(m, 15_000, 60)
            }
        }

        // 4) Aracta cukur / kasis (5 sentetik iz) -> 1-2 saniyelik kisa sarsinti => TETIKLENMEMELI
        for (i in 1..5) {
            traces += SyntheticTrace("pothole_$i", "aracta_cukur", false) { m ->
                m.onAccelSample(AccelSample(1000, 0.5, 0.5, 16.0))
                m.onAccelSample(AccelSample(1400, 1.0, 1.0, 15.5))
                m.onAccelSample(AccelSample(1800, 0.5, 0.5, 15.0))
                feedStillness(m, 3000, 70)
            }
        }

        // 5) Telefon dusurup alma + etkilesim (5 sentetik iz) => TETIKLENMEMELI
        for (i in 1..5) {
            traces += SyntheticTrace("drop_pickup_$i", "dusurup_alma", false) { m ->
                for (k in 0..6) {
                    m.onAccelSample(AccelSample(k * 600L, 5.0, 4.0, 15.0))
                }
                feedStillness(m, 5000, 12) // countdown baslar
                m.onUserInteraction(20_000) // kullanici ekrana dokunur -> iptal
                feedStillness(m, 21_000, 60)
            }
        }

        // 6) Kisa sarsinti + kullanici etkilesimi (4 sentetik iz) => TETIKLENMEMELI
        for (i in 1..4) {
            traces += SyntheticTrace("short_shake_interact_$i", "kisa_sarsinti_etkilesim", false) { m ->
                for (k in 0..4) m.onAccelSample(AccelSample(k * 400L, 6.0, 2.0, 14.0))
                m.onUserInteraction(3000)
                feedStillness(m, 4000, 65)
            }
        }

        // 7) Hareketsiz uzun sure (sarsinti yok, 4 sentetik iz, sebeke var/yok) => TETIKLENMEMELI
        for (i in 1..4) {
            traces += SyntheticTrace("stillness_only_$i", "sadece_hareketsizlik", false) { m ->
                m.onConnectivityChanged(i % 2 == 0)
                feedStillness(m, 0, 120)
            }
        }

        // 8) Deprem benzeri uzun sarsinti + hareketsizlik + etkilesim yok (sebeke VAR, 4 sentetik iz) => AUTO_SOS
        for (i in 1..4) {
            traces += SyntheticTrace("quake_net_on_$i", "deprem_benzeri_sebeke_var", true) { m ->
                m.onConnectivityChanged(true)
                for (k in 0..8) {
                    m.onAccelSample(AccelSample(k * 500L, 4.0 + i * 0.4, 5.0, 15.5))
                }
                // 10 sn hareketsizlik + 45 sn geri sayim + pay
                feedStillness(m, 5_000, 65)
            }
        }

        // 9) Deprem benzeri uzun sarsinti + hareketsizlik + etkilesim yok (sebeke KAYBI, 5 sentetik iz) => AUTO_SOS
        for (i in 1..5) {
            traces += SyntheticTrace("quake_net_off_$i", "deprem_benzeri_sebeke_yok", true) { m ->
                m.onConnectivityChanged(false)
                for (k in 0..10) {
                    m.onAccelSample(AccelSample(k * 500L, 6.0, 4.0 + i * 0.3, 16.0))
                }
                feedStillness(m, 6_000, 65)
            }
        }

        assertEquals("En az 40 sentetik iz olmali", 42, traces.size)

        var falseAlarms = 0
        var misses = 0
        for (tr in traces) {
            val machine = AutoTriggerMachine(AutoTriggerConfig(countdownSeconds = 45))
            tr.run(machine)
            val triggered = machine.state == AutoTriggerState.AUTO_SOS
            if (tr.expectedAutoSos && !triggered) misses++
            if (!tr.expectedAutoSos && triggered) falseAlarms++
            if (triggered) {
                val ev = machine.lastAutoSosEvent
                assertNotNull(ev)
                assertEquals("auto", ev!!.triggerFlag)
            }
        }
        assertEquals("Sentetik izlerde yanlis alarm 0 olmali (gercek kalibrasyon DEGIL)", 0, falseAlarms)
        assertEquals("Sentetik izlerde kacirma 0 olmali (gercek kalibrasyon DEGIL)", 0, misses)
    }

    @Test
    fun countdownAlwaysCancellable_andConfigEnforces30To60Seconds() {
        assertThrows(IllegalArgumentException::class.java) { AutoTriggerConfig(countdownSeconds = 29) }
        assertThrows(IllegalArgumentException::class.java) { AutoTriggerConfig(countdownSeconds = 61) }

        val m = AutoTriggerMachine(AutoTriggerConfig(countdownSeconds = 30))
        for (k in 0..8) m.onAccelSample(AccelSample(k * 500L, 6.0, 5.0, 16.0))
        assertEquals(AutoTriggerState.SHOCK_DETECTED, m.state)
        feedStillness(m, 5_000, 11)
        assertEquals(AutoTriggerState.COUNTDOWN, m.state)

        // Kullanici geri sayimi her an iptal edebilir
        assertTrue(m.cancel())
        assertEquals(AutoTriggerState.IDLE, m.state)
        m.tick(100_000L)
        assertEquals(AutoTriggerState.IDLE, m.state)
    }
}
