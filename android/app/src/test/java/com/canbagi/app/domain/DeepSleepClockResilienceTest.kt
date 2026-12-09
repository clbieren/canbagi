package com.canbagi.app.domain

import android.os.SystemClock
import com.canbagi.app.platform.AndroidLocationSource
import com.canbagi.app.platform.LocationProviderGateway
import com.canbagi.app.platform.RawLocationFix
import com.canbagi.app.platform.SystemClockImpl
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStoreConfig
import com.canbagi.core.SightingAggregator
import com.canbagi.core.SosLifecycle
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.JvmEcdsaP256Verifier
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.SightingTempKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPausedSystemClock

/**
 * Faz 9.5 G3 + Faz 9.6 G1 — Derin uyku (deep sleep, CLOCK_BOOTTIME / elapsedRealtime) saat enjeksiyonu testleri.
 * Android'de System.nanoTime() ve uptimeMillis derin uykuda donar; tüm sınıflar SystemClockImpl (elapsedRealtime)
 * enjekte edilerek 3 saatlik derin uykuyu doğru saymalıdır.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeepSleepClockResilienceTest {

    private fun simulateDeepSleepMs(ms: Long) {
        object : ShadowPausedSystemClock() {
            fun triggerDeepSleep(millis: Long) = deepSleep(millis)
        }.triggerDeepSleep(ms)
    }

    @Test
    fun systemClockImplMonotonicMsAdvancesDuringDeepSleepUnlikeUptimeMillis() {
        val clock = SystemClockImpl()
        val beforeMonotonic = clock.monotonicMs()
        val beforeUptime = SystemClock.uptimeMillis()

        // Derin uyku simülasyonu: elapsedRealtime 60 sn ilerler, uptimeMillis donmuş kalır
        simulateDeepSleepMs(60_000L)

        val afterMonotonic = clock.monotonicMs()
        val afterUptime = SystemClock.uptimeMillis()

        assertEquals("Derin uyku sırasında uptimeMillis ilerlememeli", beforeUptime, afterUptime)
        assertTrue(
            "SystemClockImpl.monotonicMs() derin uykuda 60 sn ilerlemeli (elapsedRealtime kullanmalı, uptimeMillis DEĞİL; fark=${afterMonotonic - beforeMonotonic}ms)",
            (afterMonotonic - beforeMonotonic) >= 60_000L
        )
    }

    @Test
    fun allCoreAndDomainClassesCount3HoursOfRobolectricDeepSleepAccuratelyViaSystemClockImpl() {
        val clock = SystemClockImpl()
        val threeHoursMs = 3L * 3_600_000L
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val deviceKey = ByteArray(32) { 7 }

        // 1) SosLifecycle (çağrı süresi / age_min) — SystemClockImpl enjeksiyonu
        val lifecycle = SosLifecycle(
            deviceKey = deviceKey,
            signer = signer,
            monotonicMsProvider = { clock.monotonicMs() },
            epochSecHintProvider = { clock.epochSecondsHint() }
        )
        lifecycle.startSos(
            messageId = ByteArray(16) { (it + 1).toByte() },
            peopleCount = 1,
            batteryPercent = 80,
            location = GeoPoint(39.92, 32.85),
            accuracyMeters = 20
        )

        // 2) VictimSosController (son yayın sayacı & durgunluk) — SystemClockImpl enjeksiyonu
        var lastAdvSuccess: Long = clock.monotonicMs()
        val controller = VictimSosController(
            deviceKey = deviceKey,
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                    lastAdvSuccess = clock.monotonicMs(); return true
                }
                override fun stopAdvertising() {}
                override fun isAdvertising() = true
                override fun lastSuccessMonotonicMs(): Long = lastAdvSuccess
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )
        controller.triggerSos()

        // 3) AndroidLocationSource (fix_age) — SystemClock.elapsedRealtimeNanos()
        val fixCapturedNanos = SystemClock.elapsedRealtimeNanos()
        val locGateway = object : LocationProviderGateway {
            override fun hasFineLocationPermission() = true
            override fun isLocationEnabled() = true
            override fun getLastKnown(provider: String): RawLocationFix? =
                if (provider == "gps") RawLocationFix("gps", 39.92, 32.85, 20f, fixCapturedNanos, false) else null
            override fun nowElapsedRealtimeNanos(): Long = SystemClock.elapsedRealtimeNanos()
            override fun requestCurrentFix(timeoutMs: Long, onResult: (RawLocationFix?) -> Unit) { onResult(null) }
            override fun cancelPendingRequest() {}
        }
        val locationSource = AndroidLocationSource(locGateway)

        // 4) InMemoryMessageStore (TTL süresi — 2 saatlik TTL 3 saatlik derin uykuda dolmalı)
        val store = InMemoryMessageStore(MessageStoreConfig(ttlMs = 2L * 3_600_000L))
        val rec = StoredMessageRecord(
            key = "k1", messageIdHex = "aa", kisaIdHex = "01020304", seq = 1, ageMinutes = 0,
            batteryPercent = 80, payloadBytes = ByteArray(16), trustLevel = TrustLevel.HIGH_REGISTERED,
            isTombstone = false, firstSeenMs = clock.monotonicMs(), lastUpdatedMs = clock.monotonicMs(),
            sightingCount = 1, uploadedToServer = false
        )
        store.upsert(rec, clock.monotonicMs())

        // 5) SightingAggregator (replay penceresi & yaş) — SystemClockImpl enjeksiyonu
        val aggregator = SightingAggregator(monotonicMsProvider = { clock.monotonicMs() }, replayDedupWindowMs = 500L)
        val tempKey = SightingTempKey(ByteArray(4) { 3 }, seq = 1)
        assertTrue(aggregator.recordObservation(tempKey, -70, BlePhyType.LE_1M))

        // 6) ScanRestartGuard (30 sn hız sınırı penceresi) — SystemClockImpl enjeksiyonu
        val scanGuard = ScanRestartGuard(clock = clock, maxStartsPerWindow = 5, windowMs = 30_000L)
        repeat(5) { assertEquals(ScanStartDecision.Allowed, scanGuard.tryAcquireStart()) }
        assertTrue("5 başlatma sonrası 6. istek kilitli olmalı", scanGuard.tryAcquireStart() is ScanStartDecision.RateLimited)

        // === 3 SAATLİK DERİN UYKU (elapsedRealtime +3 saat, uptimeMillis DONMUŞ) ===
        val uptimeBefore = SystemClock.uptimeMillis()
        simulateDeepSleepMs(threeHoursMs)
        assertEquals("Derin uykuda uptimeMillis ilerlememeli", uptimeBefore, SystemClock.uptimeMillis())

        // Doğrulama 1: SosLifecycle age_min == 180 dk
        val updated = lifecycle.updateActiveSos(1, 75, GeoPoint(39.92, 32.85), 20)
        val decoded = FullPacketCodec.decode(updated.encodedBytes, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        assertEquals("SosLifecycle 3 saatlik derin uykuda age_min=180 dk hesaplamalı", 180, decoded.ageMinutes)

        // Doğrulama 2: VictimSosController derin uyku süresini elapsedRealtime üzerinden doğru ölçer ve
        // yalnızca doğrulanabilir BT kapanması gibi işaretlerde stalled=true üretir (Faz 12.1 G2)
        val liveness = controller.evaluateBroadcastLiveness(clock.monotonicMs(), protectionServiceRunning = true, bluetoothEnabled = true)
        assertTrue(
            "VictimSosController 3 saatlik derin uykuda yayın süresini >= 10800 sn saymalı (mevcut=${liveness.secondsSinceLastSuccess})",
            (liveness.secondsSinceLastSuccess ?: 0L) >= 10_800L
        )
        assertFalse("Yayıncı ve BT açıkken yalnızca süre geçti diye sahte stall üretilmemeli", liveness.isStalled)
        assertTrue("BT kapanınca stall üretilmeli", controller.evaluateBroadcastLiveness(clock.monotonicMs(), bluetoothEnabled = false).isStalled)

        // Doğrulama 3: AndroidLocationSource fix_age >= 10800 sn
        val snap = locationSource.lastKnownLocation()
        assertNotNull(snap)
        assertTrue(
            "AndroidLocationSource 3 saatlik derin uykuda fix_age >= 10800 sn saymalı (mevcut=${snap!!.fixAgeSeconds})",
            (snap.fixAgeSeconds ?: 0) >= 10_800
        )

        // Doğrulama 4: InMemoryMessageStore 2 saatlik TTL 3 saatlik derin uykuda düşer
        val pruned = store.pruneExpired(clock.monotonicMs())
        assertEquals("2 saatlik TTL 3 saatlik derin uyku sonrası silinmeli", 1, pruned)
        assertNull(store.findByKey("k1"))

        // Doğrulama 5: SightingAggregator 3 saat sonra aynı yayını yeni örnek olarak kabul eder
        assertTrue(
            "SightingAggregator 3 saatlik derin uyku sonrası replay penceresini geçmiş saymalı",
            aggregator.recordObservation(tempKey, -65, BlePhyType.LE_1M)
        )

        // Doğrulama 6: ScanRestartGuard 30 sn penceresi 3 saatlik derin uykuda açılır
        assertEquals(
            "ScanRestartGuard 3 saatlik derin uyku sonrası 30 sn penceresini sıfırlamış olmalı",
            ScanStartDecision.Allowed,
            scanGuard.tryAcquireStart()
        )
    }
}
