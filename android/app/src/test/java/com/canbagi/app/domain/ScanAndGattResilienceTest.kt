package com.canbagi.app.domain

import com.canbagi.core.SightingAggregator
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.SightingTempKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Faz 9.5 G6 — Tarama dayanıklılığı, çift katman tekilleştirme, GATT 133/status 8 yeniden deneme ve hata kaydı testleri.
 */
class ScanAndGattResilienceTest {

    @Before
    fun clearTracker() {
        BleErrorTracker.reset()
    }

    @Test
    fun g6a_scanRestartGuardEnforcesMax5StartsPer30SecondsAndExponentialBackoff() {
        var nowMs = 1_000L
        val guard = ScanRestartGuard(
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            },
            maxStartsPerWindow = 5,
            windowMs = 30_000L
        )

        // İlk 5 başlatma 30 sn penceresinde izinli
        repeat(5) { i ->
            assertEquals("İlk 5 başlatma izinli olmalı (#${i + 1})", ScanStartDecision.Allowed, guard.tryAcquireStart())
            nowMs += 1_000L
        }
        // 6. başlatma 30 sn içinde REDDEDİLMELİ
        val sixth = guard.tryAcquireStart()
        assertTrue("30 sn içinde 6. tarama başlatması engellenmeli (sonuç=$sixth)", sixth is ScanStartDecision.RateLimited)
        assertTrue((sixth as ScanStartDecision.RateLimited).retryAfterMs > 0L)

        // 30 sn penceresi dolunca tekrar izin verilir
        nowMs += 30_000L
        assertEquals(ScanStartDecision.Allowed, guard.tryAcquireStart())

        // Üstel bekleme kontrolü
        assertEquals(1_000L, guard.failureBackoffMs(1))
        assertEquals(2_000L, guard.failureBackoffMs(2))
        assertEquals(4_000L, guard.failureBackoffMs(3))
    }

    @Test
    fun g6b_dualLayerBatchAndPendingIntentSameBeaconDeduplicatesToSingleSighting() {
        var nowMs = 10_000L
        val agg = SightingAggregator(monotonicMsProvider = { nowMs }, replayDedupWindowMs = 500L)
        val tempKey = SightingTempKey(kisaId = ByteArray(4) { (it + 1).toByte() }, seq = 1)
        // 1. katman: ScanFilter + reportDelay toplu tarama sonucu
        val firstAccepted = agg.recordObservation(tempKey, rssiDbm = -68, phy = BlePhyType.LE_1M)
        // 2. katman: 200 ms sonra PendingIntent taramasından gelen aynı yayın -> çift sayım engellenir
        nowMs = 10_200L
        val secondAccepted = agg.recordObservation(tempKey, rssiDbm = -64, phy = BlePhyType.LE_1M)

        assertTrue("İlk katman yayını kabul edilmeli", firstAccepted)
        assertFalse("İkinci katmandan 500 ms içinde gelen aynı yayın çift sayılmamalı", secondAccepted)
        val snap = agg.getSummary(tempKey)
        assertEquals("Tek kayıt / tek örnek olarak tutulmalı", 1, snap?.sampleCount)
    }

    @Test
    fun g6c_bleErrorTrackerRecordsAdvertiseAndScanFailureCodes() {
        BleErrorTracker.recordAdvertiseFailure(2) // TOO_MANY_ADVERTISERS
        BleErrorTracker.recordAdvertiseFailure(2)
        BleErrorTracker.recordScanFailure(6) // SCAN_FAILED_SCANNING_TOO_FREQUENTLY

        assertEquals(mapOf(2 to 2), BleErrorTracker.advertiseFailureCounts())
        assertEquals(mapOf(6 to 1), BleErrorTracker.scanFailureCounts())
    }

    @Test
    fun g6d_gatt133AndStatus8CallCloseBeforeRetryWithin300To1000msAndCapAt3Attempts() {
        var closeCount = 0
        val delays = mutableListOf<Long>()
        val events = mutableListOf<String>()
        val expectedPayload = byteArrayOf(1, 2, 3, 4)

        val coord = GattRetryCoordinator(
            connectAndRead = { _, attempt, onOutcome ->
                events.add("connect#$attempt")
                when (attempt) {
                    1 -> onOutcome(GattAttemptOutcome.Failure(133, "GATT_ERROR"))
                    2 -> onOutcome(GattAttemptOutcome.Failure(8, "GATT_CONN_TIMEOUT"))
                    else -> onOutcome(GattAttemptOutcome.Success(expectedPayload))
                }
            },
            closeGatt = {
                closeCount++
                events.add("close")
            },
            scheduleDelayed = { delayMs, action ->
                delays.add(delayMs)
                events.add("wait:$delayMs")
                action()
            },
            maxAttempts = 3
        )

        var result: Result<ByteArray>? = null
        coord.fetchWithRetry("AA:BB:CC:DD:EE:FF") { result = it }

        assertTrue("3. denemede başarılı olmalı", result?.isSuccess == true)
        assertEquals(
            "Her 133/status 8 hatası sonrası yeniden denemeden ÖNCE close() çağrılmalı",
            listOf("connect#1", "close", "wait:300", "connect#2", "close", "wait:600", "connect#3", "close"),
            events
        )
        assertEquals("Her deneme sonrası close() çağrılmalı (toplam 3)", 3, closeCount)
        assertTrue("Tüm beklemeler 300-1000 ms aralığında olmalı: $delays", delays.all { it in 300L..1_000L })
        assertFalse("İşlem bitince tek eşzamanlı kilit serbest kalmalı", coord.isBusy())
    }

    @Test
    fun g6d_gattSingleConcurrentConnectionRejectsSecondSimultaneousCall() {
        var heldCallback: ((GattAttemptOutcome) -> Unit)? = null
        val coord = GattRetryCoordinator(
            connectAndRead = { _, _, onOutcome -> heldCallback = onOutcome },
            closeGatt = {},
            scheduleDelayed = { _, a -> a() }
        )

        var secondResult: Result<ByteArray>? = null
        coord.fetchWithRetry("11:22:33:44:55:66") {}
        assertTrue(coord.isBusy())
        coord.fetchWithRetry("AA:BB:CC:DD:EE:FF") { secondResult = it }
        assertTrue("Eşzamanlı ikinci GATT isteği reddedilmeli", secondResult?.isFailure == true)

        heldCallback?.invoke(GattAttemptOutcome.Success(byteArrayOf(9)))
        assertFalse(coord.isBusy())
    }
}
