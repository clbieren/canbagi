package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 12.1 G6 — Zaman tabanlı EMA + medyan + trend tahmin edicisi,
 * 3 dB / 2 ardışık örnek bant geçişi, ekran-bağımsız repository,
 * "Ölçülüyor" başlangıcı, gerçek alım zamanı ve dokunulabilir aday çağrı geçişi.
 */
class TimeAwareFollowEstimatorTest {

    @Test
    fun g6_6sWalkAwayTransitionsToCoolingAndWeakWithin12s_withoutSteadyFlipFlopUnder15DbNoise() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val estimator = TimeAwareSignalEstimator()

        // Yürüyerek uzaklaşma (-55 -> -85 dBm, 6 sn aralıklı)
        estimator.addSample(nowMs, -55)
        nowMs += 6_000L
        estimator.addSample(nowMs, -72)
        nowMs += 6_000L
        val res12s = estimator.addSample(nowMs, -86)
        assertEquals("6 sn aralıklı uzaklaşmada 12 sn'de Soğuyor'a geçmeli", FollowIndicatorState.COOLING, res12s.indicator)
        assertTrue(
            "12 sn'de bant Orta veya Zayıf'a düşmeli (mevcut=${res12s.band})",
            res12s.band == SignalBand.MEDIUM || res12s.band == SignalBand.WEAK
        )

        // Gürültülü ±15 dB sabit akış (-65 ± 15 dB) trendi sürekli çevirmemeli
        val noisyEst = TimeAwareSignalEstimator()
        var t = 1_000L
        val pattern = listOf(-50, -80, -50, -80, -50, -80, -50, -80)
        val trends = mutableListOf<FollowIndicatorState>()
        for (rssi in pattern) {
            trends.add(noisyEst.addSample(t, rssi).indicator)
            t += 3_000L
        }
        val reversals = trends.zipWithNext().count { (a, b) ->
            (a == FollowIndicatorState.WARMING && b == FollowIndicatorState.COOLING) ||
                (a == FollowIndicatorState.COOLING && b == FollowIndicatorState.WARMING)
        }
        assertEquals("±15 dB gürültüde trend Isınıyor<->Soğuyor yön değiştirmemeli", 0, reversals)
    }

    @Test
    fun g6_3DbHysteresisRequiresTwoConsecutiveConfirmations_andOpensWithMeasuringNotSteady() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val repo = FollowEstimatorRepository(clock, ttlMs = 60_000L)
        val ctrl = FollowSignalController(
            targetKisaIdHex = "a1b2c3d4",
            clock = clock,
            initialRssiDbm = -50,
            estimatorRepository = repo
        )

        // (c) Bilinen ilk RSSI varken "Aynı" (STEADY) ile BAŞLAMAMALI; seviye gösterilir, eğilim Ölçülüyor olur
        assertEquals(FollowIndicatorState.MEASURING, ctrl.uiState.indicator)
        assertNotEquals(FollowIndicatorState.STEADY, ctrl.uiState.indicator)
        assertEquals(SignalBand.VERY_STRONG, ctrl.uiState.signalBand)
        // Gerçek alım zamanı yoksa başlangıçta Son duyulma null kalmalı
        assertNull(ctrl.uiState.secondsSinceLastSeen)

        // 1. örnek (-64): 3 dB sınırı (-58) altında -> tek örnekte bant hemen düşmez
        nowMs = 4_000L
        ctrl.onSignalSample(-64)
        assertEquals("Tek örnekte 2-örnek onayı tamamlanmadığı için bant korunmalı", SignalBand.VERY_STRONG, ctrl.uiState.signalBand)

        // 2. ardışık örnek (-64): 2 örnek onayı -> Güçlü bandına iner
        nowMs = 8_000L
        ctrl.onSignalSample(-64)
        assertEquals("2 ardışık örnekte Güçlü bandına inmeli", SignalBand.STRONG, ctrl.uiState.signalBand)
        assertEquals(0L, ctrl.uiState.secondsSinceLastSeen)

        // 5 sn geçince gerçek alım zamanından 5 sn önce olmalı
        nowMs = 13_000L
        ctrl.tick()
        assertEquals(5L, ctrl.uiState.secondsSinceLastSeen)
    }

    @Test
    fun g6_repositoryPreservesEstimatorAcrossScreenExitWithin60s_andSilent12sOffersTappableSwitch() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val repo = FollowEstimatorRepository(clock, ttlMs = 60_000L)

        // 1. giriş: 3 örnek topla
        val ctrl1 = FollowSignalController(
            targetKisaIdHex = "aaaa1111",
            clock = clock,
            targetSenderDeviceIdHex = null,
            estimatorRepository = repo
        )
        ctrl1.onSignalSample(-52)
        nowMs += 4_000L
        ctrl1.onSignalSample(-64)
        nowMs += 4_000L
        ctrl1.onSignalSample(-76)
        assertEquals(FollowIndicatorState.COOLING, ctrl1.uiState.indicator)

        // Çıkıp 20 sn sonra tekrar girince (<60 sn) durum korunmalı!
        nowMs += 20_000L
        val switchedIds = mutableListOf<String>()
        val ctrl2 = FollowSignalController(
            targetKisaIdHex = "aaaa1111",
            clock = clock,
            targetSenderDeviceIdHex = null,
            initialActiveKisaIds = setOf("aaaa1111"),
            onAutoTargetSwitched = { switchedIds.add(it) },
            estimatorRepository = repo
        )
        assertEquals("Çıkıp girince tahmin edici durumu korunmalı", FollowIndicatorState.COOLING, ctrl2.uiState.indicator)

        // Hedef >= 12 sn sessiz + son 60 sn içinde yeni çözülmemiş kisa_id (band farkı <= 1) gelirse dokunulabilir geçiş bandı
        ctrl2.onNearbyCallsSnapshot(
            listOf(
                NearbyCallItem(
                    recordKey = "mini:bbbb2222:0",
                    kisaIdHex = "bbbb2222",
                    ageMinutes = 0,
                    sightingCount = 2,
                    peopleCount = 1,
                    batteryPercent = 80,
                    accuracyMeters = null,
                    rssiDbm = -72,
                    uploadedToServer = false,
                    senderDeviceIdHex = null
                )
            )
        )
        assertTrue("12 sn sessiz + yeni yakın bant kisa_id -> geçiş bandı açılmalı", ctrl2.uiState.possibleRenewedCallBanner)
        assertEquals("bbbb2222", ctrl2.uiState.possibleRenewedCandidateKisaId)

        ctrl2.switchToCandidateTarget()
        assertEquals(listOf("bbbb2222"), switchedIds)
        assertEquals("bbbb22", ctrl2.uiState.targetKisaIdShort)
        assertFalse(ctrl2.uiState.possibleRenewedCallBanner)
    }

    @Test
    fun bugfix4_backgroundSamplesUpdateTrackedEstimatorWhileFollowClosed() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val repo = FollowEstimatorRepository(clock, ttlMs = 60_000L)

        // Kullanıcı Ara ekranını açıp ilk örneği (-55 dBm -> Çok güçlü) alır, sonra Çevremde'ye döner
        val ctrl1 = FollowSignalController(
            targetKisaIdHex = "cccc3333",
            clock = clock,
            targetSenderDeviceIdHex = "dev1122",
            estimatorRepository = repo
        )
        ctrl1.onSignalSample(-55)
        assertEquals(SignalBand.VERY_STRONG, ctrl1.uiState.signalBand)

        // Ara ekranı kapalıyken Çevremde / arka plan hattından uzaklaşma örnekleri düşer
        assertFalse("Takip edilmeyen çağrı arka plan beslemesiyle eklenmemeli", repo.recordBackgroundSampleIfTracked("ffff9999", -60, 4_000L))
        nowMs = 5_000L
        assertTrue(repo.recordBackgroundSampleIfTracked("cccc3333", -88, nowMs))
        nowMs = 9_000L
        assertTrue(repo.recordBackgroundSampleIfTracked("cccc3333", -94, nowMs))
        nowMs = 13_000L
        assertTrue(repo.recordBackgroundSampleIfTracked("cccc3333", -96, nowMs))
        nowMs = 17_000L
        assertTrue(repo.recordBackgroundSampleIfTracked("cccc3333", -98, nowMs))

        // Kullanıcı tekrar Ara'yı açtığında eski (-55) yerine güncel Soğuyor + Zayıf/Orta durumu görmeli
        val ctrl2 = FollowSignalController(
            targetKisaIdHex = "cccc3333",
            clock = clock,
            targetSenderDeviceIdHex = "dev1122",
            estimatorRepository = repo
        )
        assertEquals("Arka planda beslenen uzaklaşma eğilimi Ara açılışında görünmeli", FollowIndicatorState.COOLING, ctrl2.uiState.indicator)
        assertEquals("Arka planda beslenen zayıflama bandı Ara açılışında Zayıf olmalı", SignalBand.WEAK, ctrl2.uiState.signalBand)
        assertEquals(0L, ctrl2.uiState.secondsSinceLastSeen)
    }
}
