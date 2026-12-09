package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 13 G3 — AdvertiserStrategy (Legacy / AdvertisingSet) soyutlaması,
 * tüm 6 AdvertisingSetCallback olayının canlılık/hata izlemesi ve tek aktif set kuralı testleri.
 */
class AdvertiserStrategyTest {

    private class FakeStrategy(
        override val strategyKind: AdvertiserApiStrategy,
        var nowMs: () -> Long
    ) : AdvertiserStrategy {
        var active = false
        var startCount = 0
        var stopCount = 0
        var failCode: Int? = null
        var stoppedCb = false
        var lastSuccess: Long? = null
        var lastReq: AdvertiseRequest? = null
        var nextStartReturns = true

        override fun start(request: AdvertiseRequest): Boolean {
            startCount++
            lastReq = request
            if (!nextStartReturns) {
                active = false
                return false
            }
            active = true
            failCode = null
            stoppedCb = false
            lastSuccess = nowMs()
            return true
        }

        override fun stop() {
            stopCount++
            active = false
            lastSuccess = null
        }

        override fun isAdvertising(): Boolean = active
        override fun lastSuccessMonotonicMs(): Long? = lastSuccess
        override fun lastFailureCode(): Int? = failCode
        override fun isStoppedByCallback(): Boolean = stoppedCb
        override fun runtimeInfo(): AdvertiseRuntimeInfo = AdvertiseRuntimeInfo(
            apiUsed = strategyKind.name,
            requestedIntervalMs = lastReq?.intervalMs ?: 0L,
            grantedTxPowerDbm = if (strategyKind == AdvertiserApiStrategy.ADVERTISING_SET_API26) 1 else null,
            grantedIntervalUnits = if (strategyKind == AdvertiserApiStrategy.ADVERTISING_SET_API26) 160 else null,
            failureCode = failCode
        )
    }

    @Test
    fun g3_delegatingAdvertiserSwitchesStrategiesSafelyAndStopsPriorSetFirst() {
        var nowMs = 1_000L
        val legacy = FakeStrategy(AdvertiserApiStrategy.LEGACY_START_ADVERTISING) { nowMs }
        val advSet = FakeStrategy(AdvertiserApiStrategy.ADVERTISING_SET_API26) { nowMs }
        val delegating = DelegatingBleAdvertiser(
            configuredStrategy = AdvertiserApiStrategy.LEGACY_START_ADVERTISING,
            legacyStrategy = legacy,
            advSetStrategy = advSet
        )

        // Varsayılan M1 (Legacy) olmalı
        assertEquals("Varsayilan strateji LEGACY_START_ADVERTISING olmalidir", AdvertiserApiStrategy.LEGACY_START_ADVERTISING, delegating.configuredStrategy)
        val started1 = delegating.startAdvertising(ByteArray(20), ByteArray(150), 100L, AdvertisingTransportMode.LEGACY_1M_ONLY)
        assertTrue("Legacy strateji yayini baslatabilmelidir", started1)
        assertEquals("Legacy start sayisi 1 olmalidir", 1, legacy.startCount)
        assertEquals("AdvSet strateji henuz baslamamis olmalidir", 0, advSet.startCount)

        // Strateji M2 (AdvertisingSet) yapılınca önce eskisini durdurup tek set açmalı
        delegating.configuredStrategy = AdvertiserApiStrategy.ADVERTISING_SET_API26
        val started2 = delegating.startAdvertising(ByteArray(20), ByteArray(150), 100L, AdvertisingTransportMode.LEGACY_1M_ONLY)
        assertTrue("AdvSet strateji yayini baslatabilmelidir", started2)
        assertEquals("Tek set kurali geregi legacy durdurulmus olmalidir", 1, legacy.stopCount)
        assertFalse("Legacy aktif kalmamalidir", legacy.isAdvertising())
        assertTrue("AdvSet aktif olmalidir", delegating.isAdvertising())
        assertEquals("Calisan API ADVERTISING_SET_API26 olarak raporlanmalidir", AdvertiserApiStrategy.ADVERTISING_SET_API26.name, delegating.runtimeInfo()?.apiUsed)
    }

    @Test
    fun g3_advertisingSetCallbackTrackerCapturesAll6CallbacksAndFailures() {
        val loggedEvents = mutableListOf<Pair<String, Map<String, String>>>()
        val tracker = AdvertisingSetCallbackStateTracker(
            monotonicNow = { 2_500L },
            onEventLogged = { name, details -> loggedEvents.add(name to details) }
        )

        tracker.onAdvertisingSetStarted(status = 0, txPowerDbm = 4)
        assertTrue("Basarili started callback aktiflik isaretlemelidir", tracker.isActive)
        assertEquals("Gerceklesen txPower callback degeri kaydedilmelidir", 4, tracker.grantedTxPowerDbm)
        assertEquals("Hata kodu 0 iken failureCode null kalmalidir", null, tracker.lastFailureCode)

        tracker.onAdvertisingParametersUpdated(status = 0, txPowerDbm = 2, intervalUnits = 160)
        assertEquals("ParametersUpdated ile interval birimi kaydedilmelidir", 160, tracker.grantedIntervalUnits)
        assertEquals("ParametersUpdated ile guncel txPower kaydedilmelidir", 2, tracker.grantedTxPowerDbm)

        tracker.onAdvertisingDataSet(status = 0)
        tracker.onScanResponseDataSet(status = 0)
        tracker.onAdvertisingEnabled(enabled = true, status = 0)
        tracker.onAdvertisingEnabled(enabled = false, status = 5)
        assertEquals("Non-zero status callback failureCode olarak kaydedilmelidir", 5, tracker.lastFailureCode)

        tracker.onAdvertisingSetStopped()
        assertFalse("AdvertisingSetStopped sonrasi aktiflik false olmalidir", tracker.isActive)
        assertTrue("Stopped callback isareti true olmalidir", tracker.isStoppedByCallback)
        assertTrue("Tum 6 AdvertisingSetCallback olayi kaydedilmelidir", tracker.callbackEvents.size >= 6)
        assertTrue("Hata durumlari log callbackine iletilmelidir", loggedEvents.any { it.second["status"] == "5" })
    }
}
