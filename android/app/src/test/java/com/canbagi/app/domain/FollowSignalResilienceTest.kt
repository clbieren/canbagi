package com.canbagi.app.domain

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Faz 11 G3 — Ara ekranı mantığı (seyrek örnek, "Ölçülüyor", dinamik zaman aşımı, yenilenmiş çağrı bandı, main thread) testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FollowSignalResilienceTest {

    @Test
    fun g3_initialInsufficientSamplesOrShortWindowShowsMeasuringBeforeTrend() {
        var nowMs = 1_000L
        val ctrl = FollowSignalController(
            targetKisaIdHex = "a1b2c3d4",
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            }
        )

        // İlk örnek -> <3 örnek ve <4 sn -> MEASURING ("Ölçülüyor")
        val (s1, h1) = ctrl.onSignalSample(-84)
        assertEquals(FollowIndicatorState.MEASURING, s1.indicator)
        assertFalse("Ölçülüyor durumunda titreşim olmamalı", h1)

        // 2. örnek (2 sn sonra) -> hâlâ <3 örnek -> MEASURING
        nowMs += 2_000L
        val (s2, _) = ctrl.onSignalSample(-78)
        assertEquals(FollowIndicatorState.MEASURING, s2.indicator)

        // 3. örnek (4.5 sn sonra, toplam >=3 örnek ve >=4 sn) -> belirgin yükselme -> WARMING
        nowMs += 2_500L
        val (s3, _) = ctrl.onSignalSample(-60)
        assertEquals(FollowIndicatorState.WARMING, s3.indicator)
    }

    @Test
    fun g3_sparseSamplesWith1_3_5_6SecIntervalsProduceStableWarmingAndCooling() {
        for (intervalMs in listOf(1_000L, 3_000L, 5_000L, 6_000L)) {
            var nowMs = 10_000L
            val ctrl = FollowSignalController(
                targetKisaIdHex = "deadbeef",
                clock = object : Clock {
                    override fun monotonicMs() = nowMs
                    override fun epochSecondsHint() = 1_770_000_000L
                }
            )
            // Başlangıç + 6 sn yükselme -> WARMING üretmeli
            val rssiUp = listOf(-86, -85, -84, -74, -64, -56, -54)
            var sawWarming = false
            for (r in rssiUp) {
                nowMs += intervalMs
                val (st, _) = ctrl.onSignalSample(r)
                if (st.indicator == FollowIndicatorState.WARMING) sawWarming = true
            }
            assertTrue("${intervalMs}ms aralıkta WARMING üretilmeli", sawWarming)

            // Uzaklaşma -> COOLING üretmeli
            val rssiDown = listOf(-68, -80, -88, -92, -94)
            var sawCooling = false
            for (r in rssiDown) {
                nowMs += intervalMs
                val (st, _) = ctrl.onSignalSample(r)
                if (st.indicator == FollowIndicatorState.COOLING) sawCooling = true
            }
            assertTrue("${intervalMs}ms aralıkta COOLING üretilmeli", sawCooling)
        }
    }

    @Test
    fun g3_dynamicTimeoutUsesMax15sOr3xMedianCappedAt45s() {
        var nowMs = 1_000L
        val ctrl = FollowSignalController(
            targetKisaIdHex = "a1b2c3d4",
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            }
        )

        // 1 sn aralık -> 3*1s = 3s ama alt sınır 15s! 8 sn'de ASLA NO_SIGNAL olmamalı
        repeat(4) {
            nowMs += 1_000L
            ctrl.onSignalSample(-70)
        }
        assertEquals(15_000L, ctrl.effectiveTimeoutMs())
        nowMs += 8_000L
        assertTrue("8 sn sonra hâlâ sinyal var sayılmalı", ctrl.tick().indicator != FollowIndicatorState.NO_SIGNAL)
        nowMs += 7_000L // toplam 15 sn
        assertEquals(FollowIndicatorState.NO_SIGNAL, ctrl.tick().indicator)

        // 6 sn aralıklarla yeni örnekler -> ortanca 6s -> 3 * 6s = 18s!
        repeat(4) {
            nowMs += 6_000L
            ctrl.onSignalSample(-68)
        }
        assertTrue("6 sn aralıkta zaman aşımı >= 18 sn olmalı (${ctrl.effectiveTimeoutMs()})", ctrl.effectiveTimeoutMs() >= 18_000L)

        // 20 sn aralık -> üst sınır 45 sn!
        repeat(10) {
            nowMs += 20_000L
            ctrl.onSignalSample(-68)
        }
        assertEquals(45_000L, ctrl.effectiveTimeoutMs())
    }

    @Test
    fun g3_silent30sWithNewKisaIdInListShowsRenewedBannerWithoutAutoSwitchingTarget() {
        var nowMs = 1_000L
        val ctrl = FollowSignalController(
            targetKisaIdHex = "4f8f73aa",
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            },
            initialActiveKisaIds = setOf("4f8f73aa")
        )
        ctrl.onSignalSample(-65)
        ctrl.onNearbyCallsSnapshot(setOf("4f8f73aa"))
        assertFalse(ctrl.uiState.possibleRenewedCallBanner)

        // 30 sn sessizlik + listede yeni bir kisa_id belirdi ("2820b1cc")
        nowMs += 31_000L
        val updated = ctrl.onNearbyCallsSnapshot(setOf("4f8f73aa", "2820b1cc"))
        assertTrue("30 sn sessizlikte yeni çağrı çıkınca uyarı bandı açılmalı", updated.possibleRenewedCallBanner)
        assertEquals("Hedef otomatik değiştirilmemeli", "4f8f73", updated.targetKisaIdShort)
    }

    @Test
    fun g3_scannerCallbacksAreDispatchedOnMainLooperThread() {
        val mainHandler = Handler(Looper.getMainLooper())
        val clock = object : Clock {
            override fun monotonicMs() = 5_000L
            override fun epochSecondsHint() = 1_770_000_000L
        }
        var capturedCallbackThread: Thread? = null
        val latch = CountDownLatch(1)

        val workerScanner = object : BleScanner {
            var cb: ((ScannedBleFrame) -> Unit)? = null
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                cb = onFrame; return true
            }
            override fun stopScanning() { cb = null }
            override fun isScanning() = cb != null
            fun triggerFromWorker() {
                Thread {
                    val payload = com.canbagi.protocol.MiniBeaconCodec.encode(
                        com.canbagi.protocol.MiniBeacon(
                            isTest = true,
                            peopleCount = 2,
                            batteryPercent = 50,
                            accuracyMeters = 20,
                            kisaId = byteArrayOf(0x11, 0x22, 0x33, 0x44),
                            seq = 1,
                            ageMinutes = 0,
                            location = null,
                            fullPacketAvailable = true
                        ),
                        deviceKey = ByteArray(32) { 0x11 }
                    )
                    cb?.invoke(
                        ScannedBleFrame(
                            deviceAddressHash = "h",
                            rssiDbm = -60,
                            phy = com.canbagi.protocol.BlePhyType.LE_1M,
                            manufacturerData = payload,
                            hasGattServiceHint = true
                        )
                    )
                }.start()
            }
        }
        val coord = ForegroundScanCoordinator(
            scanner = workerScanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> },
            postToMain = { block -> mainHandler.post(block) }
        )
        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)
        coord.subscribeFollow("11223344") {
            capturedCallbackThread = Thread.currentThread()
            latch.countDown()
        }
        workerScanner.triggerFromWorker()

        // Worker thread'in mainHandler'a post etmesini bekle ve Looper'ı boşalt
        Thread.sleep(150L)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(latch.await(1, TimeUnit.SECONDS))
        assertEquals("Takip geri çağrısı ana thread'de çalışmalı", Looper.getMainLooper().thread, capturedCallbackThread)
        coord.stopAll()
    }
}
