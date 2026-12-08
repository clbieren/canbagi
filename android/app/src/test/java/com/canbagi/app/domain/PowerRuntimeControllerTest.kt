package com.canbagi.app.domain

import com.canbagi.core.PowerTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12 G6 — PowerStateMachine çalışma zamanı kontrolcüsü: 60 sn hızlı keşif bitişi,
 * pil %33'te beklenen kademe/mod, güç kademesi dağılımı (süre), pil log sınırı (değişim + >=30 sn).
 */
class PowerRuntimeControllerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g6_60sFastDiscoveryEndsToTierMode_battery33SelectsMediumLowPower_andTierDurationsInReport() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val logFile = tmp.newFile("g6_power.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)
        val ctrl = PowerRuntimeController(clock = clock, sessionRecorder = rec)

        // SOS başlar -> ilk 60 sn hızlı keşif (LOW_LATENCY)
        ctrl.onSosStarted(batteryPercent = 33, isCharging = false, nowMs = nowMs)
        var step = ctrl.evaluateStep(batteryPercent = 33, isCharging = false, sosActive = true, nowMs = nowMs)
        assertEquals(PowerTier.TIER_MEDIUM_30_50, step.powerProfile.tier)
        assertEquals(BleAdvPowerMode.LOW_LATENCY, step.advDecision.mode)
        assertEquals(30, step.powerProfile.scanDutyCyclePercent)

        // 65 sn sonra hızlı keşif biter -> %33 pilde PowerStateMachine kademesi LOW_POWER (2000 ms) ve ADV_MODE_CHANGE
        nowMs += 65_000L
        step = ctrl.evaluateStep(batteryPercent = 33, isCharging = false, sosActive = true, nowMs = nowMs)
        assertEquals(BleAdvPowerMode.LOW_POWER, step.advDecision.mode)
        assertEquals(2_000L, step.effectiveAdvIntervalMs)

        // Şarja takılırsa şarj kuralı devreye girer -> BALANCED (250 ms), POWER_TIER_CHANGE + ADV_MODE_CHANGE loglanır
        nowMs += 40_000L
        step = ctrl.evaluateStep(batteryPercent = 33, isCharging = true, sosActive = true, nowMs = nowMs)
        assertEquals(BleAdvPowerMode.BALANCED, step.advDecision.mode)
        assertEquals(PowerTier.TIER_HIGH_50_PLUS, step.powerProfile.tier)

        nowMs += 20_000L
        ctrl.onSosStopped(nowMs)

        val tierMs = ctrl.tierDurationsMs()
        assertTrue((tierMs[PowerTier.TIER_MEDIUM_30_50] ?: 0L) >= 100_000L)
        assertTrue((tierMs[PowerTier.TIER_HIGH_50_PLUS] ?: 0L) >= 20_000L)

        val lines = rec.readRawLines()
        assertTrue(lines.any { it.contains("ADV_MODE_CHANGE") })
        assertTrue(lines.any { it.contains("POWER_TIER") })

        val summaryText = rec.computeSummary(externalTierDurationsMs = tierMs).formatText()
        assertFalse("Güç kademesi dağılımı yok olmamalı", summaryText.contains("Guc kademesi dagilimi: yok"))
        assertTrue(summaryText.contains("TIER_MEDIUM_30_50"))
    }

    @Test
    fun g6_batteryLogThrottleLogsOnlyOnChangeAndAtMostOncePer30s() {
        val throttle = BatteryLogThrottle(minIntervalMs = 30_000L)
        var logged = 0
        // Başlangıçta %50 loglanır
        if (throttle.shouldLog(50, false, 1_000L)) logged++
        assertEquals(1, logged)

        // İlk logdan 10 sn sonra (%50 -> %49 düşüşü) -> 30 sn penceresi dolmadığı için bastırılır
        if (throttle.shouldLog(49, false, 10_000L)) logged++
        assertEquals("30 sn'den sık pil logu yazılmamalı", 1, logged)

        // Aynı değer 5 dk boyunca gelse bile EK LOG YOK (sayı = 1 kalır)
        for (i in 1..60) {
            if (throttle.shouldLog(50, false, 10_000L + i * 5_000L)) logged++
        }
        // Şu an son başarılı log 1_000L (t=310_000), değişiklik %50->%48 (ve 10 sn sonra tekrar %47):
        if (throttle.shouldLog(48, false, 315_000L)) logged++
        assertEquals(2, logged)
        if (throttle.shouldLog(47, false, 325_000L)) logged++
        assertEquals("30 sn dolmadan ikinci değişiklik bastırılmalı", 2, logged)
        if (throttle.shouldLog(47, false, 346_000L)) logged++
        assertEquals(3, logged)
    }
}
