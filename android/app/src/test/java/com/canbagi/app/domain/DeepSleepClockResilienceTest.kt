package com.canbagi.app.domain

import android.os.SystemClock
import com.canbagi.app.platform.AndroidLocationSource
import com.canbagi.app.platform.LocationProviderGateway
import com.canbagi.app.platform.RawLocationFix
import com.canbagi.app.platform.SystemClockImpl
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPausedSystemClock

/**
 * Faz 9.5 G3 — Derin uyku (deep sleep) saat dayanıklılığı testleri.
 * Derin uykuda elapsedRealtime ilerlerken uptimeMillis donar; tüm süre hesapları elapsedRealtime kullanmalıdır.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeepSleepClockResilienceTest {

    @Test
    fun systemClockImplMonotonicMsAdvancesDuringDeepSleepUnlikeUptimeMillis() {
        val clock = SystemClockImpl()
        val beforeMonotonic = clock.monotonicMs()
        val beforeUptime = SystemClock.uptimeMillis()

        // Derin uyku simülasyonu: elapsedRealtime 60 sn ilerler, uptimeMillis donmuş kalır
        object : ShadowPausedSystemClock() {
            fun triggerDeepSleep(ms: Long) = deepSleep(ms)
        }.triggerDeepSleep(60_000L)

        val afterMonotonic = clock.monotonicMs()
        val afterUptime = SystemClock.uptimeMillis()

        assertEquals("Derin uyku sırasında uptimeMillis ilerlememeli", beforeUptime, afterUptime)
        assertTrue(
            "SystemClockImpl.monotonicMs() derin uykuda 60 sn ilerlemeli (elapsedRealtime kullanmalı, uptimeMillis DEĞİL; fark=${afterMonotonic - beforeMonotonic}ms)",
            (afterMonotonic - beforeMonotonic) >= 60_000L
        )
    }

    @Test
    fun fakeClockDeepSleepSimulation_broadcastLivenessAndFixAgeAdvanceWhileUptimeFrozen() {
        var elapsedMs = 10_000L
        val frozenUptimeMs = 10_000L // Derin uykuda donmuş uptimeMillis temsili
        val lastAdvSuccess: Long = 10_000L

        val fakeClock = object : Clock {
            override fun monotonicMs(): Long = elapsedMs
            override fun epochSecondsHint(): Long = 1_770_000_000L
        }
        val fakeAdv = object : BleAdvertiser {
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode) = true
            override fun stopAdvertising() {}
            override fun isAdvertising() = true
            override fun lastSuccessMonotonicMs(): Long = lastAdvSuccess
        }
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val controller = VictimSosController(
            deviceKey = ByteArray(32) { 7 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = fakeAdv,
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = fakeClock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )

        controller.triggerSos()

        // 3 saatlik derin uyku: elapsedMs +10.800.000 ms, uptimeMs hâlâ 10.000 ms
        elapsedMs += 3 * 3_600_000L
        assertEquals(10_000L, frozenUptimeMs)

        val liveness = controller.evaluateBroadcastLiveness(elapsedMs)
        assertEquals("Derin uyku sonrası son yayın yaşı 10800 sn olmalı", 10_800L, liveness.secondsSinceLastSuccess)
        assertTrue("3 saat yenilenmeyen yayın durmuş (stalled) sayılmalı", liveness.isStalled)

        // AndroidLocationSource fix_age: 3 saatlik derin uykuda elapsedRealtimeNanos ile doğru yaş hesaplar
        val fixTimeNanos = 10_000L * 1_000_000L
        val nowNanosAfterSleep = elapsedMs * 1_000_000L
        val gateway = object : LocationProviderGateway {
            override fun hasFineLocationPermission() = true
            override fun isLocationEnabled() = true
            override fun getLastKnown(provider: String): RawLocationFix? =
                if (provider == "gps") RawLocationFix("gps", 39.92, 32.85, 20f, fixTimeNanos, false) else null
            override fun nowElapsedRealtimeNanos(): Long = nowNanosAfterSleep
            override fun requestCurrentFix(timeoutMs: Long, onResult: (RawLocationFix?) -> Unit) { onResult(null) }
            override fun cancelPendingRequest() {}
        }
        val snap = AndroidLocationSource(gateway).lastKnownLocation()
        assertEquals("Derin uyku sonrası konum fix_age 10800 sn olmalı", 10_800, snap?.fixAgeSeconds)
    }
}
