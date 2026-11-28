package com.canbagi.app.platform

import android.location.LocationManager
import com.canbagi.app.domain.AdvertisingTransportMode
import com.canbagi.app.domain.BleAdvertiser
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.EmergencyDialer
import com.canbagi.app.domain.GattServerTransport
import com.canbagi.app.domain.LocationSnapshot
import com.canbagi.app.domain.SignerProvider
import com.canbagi.app.domain.VictimSosController
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.2 Görev 1 — AndroidLocationSource ve VictimSosController canlı konum akışı JVM testleri.
 */
class AndroidLocationSourceTest {

    private class FakeGateway(
        var hasPerm: Boolean = true,
        var locEnabled: Boolean = true,
        var nowNanos: Long = 1_000_000_000_000L, // 1000 sn
        val lastKnownMap: MutableMap<String, RawLocationFix> = linkedMapOf(),
        var freshFixResult: RawLocationFix? = null,
        var deliverFreshImmediately: Boolean = true
    ) : LocationProviderGateway {
        var freshRequests = 0
        var lastTimeoutMs = 0L
        private var pendingCallback: ((RawLocationFix?) -> Unit)? = null

        override fun hasFineLocationPermission(): Boolean = hasPerm
        override fun isLocationEnabled(): Boolean = locEnabled
        override fun getLastKnown(provider: String): RawLocationFix? = lastKnownMap[provider]
        override fun requestCurrentFix(timeoutMs: Long, onResult: (RawLocationFix?) -> Unit) {
            freshRequests++
            lastTimeoutMs = timeoutMs
            if (deliverFreshImmediately) {
                onResult(freshFixResult)
            } else {
                pendingCallback = onResult
            }
        }
        fun triggerPending(fix: RawLocationFix?) {
            pendingCallback?.invoke(fix)
            pendingCallback = null
        }
        override fun cancelPendingRequest() { pendingCallback = null }
        override fun nowElapsedRealtimeNanos(): Long = nowNanos
    }

    private class MutableClock(var ms: Long = 10_000L) : Clock {
        override fun monotonicMs(): Long = ms
        override fun epochSecondsHint(): Long = 1_770_000_000L + (ms / 1000L)
    }

    private class RecordingAdvertiser : BleAdvertiser {
        var active = false
        var startCalls = 0
        var lastFull: ByteArray? = null
        override fun startAdvertising(
            miniBeaconBytes: ByteArray,
            fullPacketBytes: ByteArray?,
            intervalMs: Long,
            mode: AdvertisingTransportMode
        ): Boolean {
            active = true
            startCalls++
            lastFull = fullPacketBytes
            return true
        }
        override fun stopAdvertising() { active = false }
        override fun isAdvertising(): Boolean = active
    }

    private fun buildController(
        gateway: FakeGateway,
        clock: MutableClock = MutableClock(),
        adv: RecordingAdvertiser = RecordingAdvertiser()
    ): Pair<VictimSosController, RecordingAdvertiser> {
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 7 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = AndroidLocationSource(gateway),
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )
        return ctrl to adv
    }

    @Test
    fun g1a_selectsBestLastKnownAcrossGpsNetworkPassive() {
        val now = 1_000_000_000_000L
        val gw = FakeGateway(nowNanos = now)
        // Passive: 10 dk eski, 10 m
        gw.lastKnownMap[LocationManager.PASSIVE_PROVIDER] = RawLocationFix("passive", 37.01, 37.31, 10f, now - 600_000_000_000L)
        // Network: 20 sn eski, 80 m
        gw.lastKnownMap[LocationManager.NETWORK_PROVIDER] = RawLocationFix("network", 37.02, 37.32, 80f, now - 20_000_000_000L)
        // GPS: 25 sn eski, 12 m -> benzer tazelikte (<30 sn fark) daha dar yarıçap kazanır
        gw.lastKnownMap[LocationManager.GPS_PROVIDER] = RawLocationFix("gps", 37.03, 37.33, 12f, now - 25_000_000_000L)

        val snap = AndroidLocationSource(gw).lastKnownLocation()
        assertNotNull(snap)
        assertEquals(37.03, snap!!.point.latitude, 1e-6)
        assertEquals(12, snap.accuracyMeters)
        assertEquals(25, snap.fixAgeSeconds)
    }

    @Test
    fun g1c_twoMinuteThreshold_freshDoesNotRequest_staleTriggersBackgroundRequestWithoutBlocking() {
        val now = 1_000_000_000_000L
        // 90 sn eski (< 2 dk): taze istek atılmamalı
        val gwFresh = FakeGateway(nowNanos = now)
        gwFresh.lastKnownMap[LocationManager.GPS_PROVIDER] = RawLocationFix("gps", 37.06, 37.38, 20f, now - 90_000_000_000L)
        val (ctrlFresh, advFresh) = buildController(gwFresh)
        ctrlFresh.triggerSos()
        assertTrue(advFresh.active)
        assertEquals("2 dk altındaki konumda ekstra taze istek atılmamalı", 0, gwFresh.freshRequests)

        // 150 sn eski (> 2 dk): SOS hemen başlar, arka planda 10 sn zaman aşımlı taze istek atılır
        val gwStale = FakeGateway(nowNanos = now, deliverFreshImmediately = false)
        gwStale.lastKnownMap[LocationManager.GPS_PROVIDER] = RawLocationFix("gps", 37.06, 37.38, 40f, now - 150_000_000_000L)
        val (ctrlStale, advStale) = buildController(gwStale)
        val st = ctrlStale.triggerSos()
        assertTrue("SOS taze konumu beklemeden hemen yayınlanmalı", advStale.active && st.protectionModeActive)
        assertEquals("2 dk üstündeki konumda arka plan taze istek atılmalı", 1, gwStale.freshRequests)
        assertEquals(10_000L, gwStale.lastTimeoutMs)
    }

    @Test
    fun g1c_freshLocationTimeoutKeepsSosActiveWithoutLocation() {
        val gw = FakeGateway(deliverFreshImmediately = false)
        val (ctrl, adv) = buildController(gw)
        ctrl.triggerSos()
        assertTrue(adv.active)
        assertTrue(ctrl.uiState.isLocationFetching)

        gw.triggerPending(null) // 10 sn zaman aşımı -> null
        assertTrue("Zaman aşımında SOS yayını kesilmemeli", adv.active)
        assertFalse(ctrl.uiState.isLocationFetching)
        assertTrue(ctrl.uiState.locationStatusNote.contains("Konum alınamadı"))
    }

    @Test
    fun g1e_missingPermissionOrServiceOffBroadcastsWithoutLocationAndShowsMessage() {
        val gwNoPerm = FakeGateway(hasPerm = false)
        val (c1, a1) = buildController(gwNoPerm)
        val s1 = c1.triggerSos()
        assertTrue("İzin yokken SOS yine de yayınlanmalı", a1.active && s1.protectionModeActive)
        assertFalse(s1.hasLocation)
        assertTrue(s1.locationStatusNote.contains("Konum izni yok"))

        val gwOff = FakeGateway(locEnabled = false)
        val (c2, a2) = buildController(gwOff)
        val s2 = c2.triggerSos()
        assertTrue("Konum servisi kapalıyken SOS yine de yayınlanmalı", a2.active && s2.protectionModeActive)
        assertFalse(s2.hasLocation)
        assertTrue(s2.locationStatusNote.contains("Konum servisi kapalı"))
    }

    @Test
    fun g1d_betterFixUpdatesSeqPlus1AndEnforcesOneMinuteThrottle() {
        val now = 1_000_000_000_000L
        val gw = FakeGateway(nowNanos = now)
        gw.lastKnownMap[LocationManager.GPS_PROVIDER] = RawLocationFix("gps", 37.06, 37.38, 100f, now - 30_000_000_000L)
        val clock = MutableClock(10_000L)
        val (ctrl, adv) = buildController(gw, clock)

        ctrl.triggerSos()
        assertEquals(0, ctrl.currentSeq)

        // 20 sn sonra daha dar konum -> 1 dk sınırı nedeniyle reddedilmeli
        clock.ms = 30_000L
        val rejected = ctrl.onFreshLocationUpdate(LocationSnapshot(GeoPoint(37.061, 37.381), accuracyMeters = 15, fixAgeSeconds = 1))
        assertFalse("1 dakika dolmadan yeni paket güncellenmemeli", rejected)
        assertEquals(0, ctrl.currentSeq)

        // 65 sn sonra daha dar konum -> seq+1 ile güncellenmeli
        clock.ms = 75_000L
        val accepted = ctrl.onFreshLocationUpdate(LocationSnapshot(GeoPoint(37.061, 37.381), accuracyMeters = 15, fixAgeSeconds = 1))
        assertTrue("60 sn sonrası daha iyi konum seq+1 üretmeli", accepted)
        assertEquals(1, ctrl.currentSeq)
        assertEquals(1, FullPacketCodec.decode(adv.lastFull!!).seq)
    }

    @Test
    fun g1f_mockLocationFlagsUiWarningLocally() {
        val now = 1_000_000_000_000L
        val gw = FakeGateway(nowNanos = now)
        gw.lastKnownMap[LocationManager.GPS_PROVIDER] = RawLocationFix("gps", 37.06, 37.38, 10f, now - 5_000_000_000L, isMock = true)
        val (ctrl, _) = buildController(gw)
        val st = ctrl.triggerSos()
        assertTrue("Sahte konum yerel olarak işaretlenmeli", st.isMockLocation)
        assertTrue(st.locationStatusNote.contains("Sahte konum"))
    }

    @Test
    fun g1g_rejectsZeroZeroNaNInfinityOutOfRangeAndNegativeAccuracy() {
        val now = 1_000_000_000_000L
        assertNull(AndroidLocationSource.toValidSnapshot(RawLocationFix("gps", 0.0, 0.0, 10f, now), now, true))
        assertNull(AndroidLocationSource.toValidSnapshot(RawLocationFix("gps", Double.NaN, 37.0, 10f, now), now, true))
        assertNull(AndroidLocationSource.toValidSnapshot(RawLocationFix("gps", 37.0, Double.POSITIVE_INFINITY, 10f, now), now, true))
        assertNull(AndroidLocationSource.toValidSnapshot(RawLocationFix("gps", 95.0, 37.0, 10f, now), now, true))
        assertNull(AndroidLocationSource.toValidSnapshot(RawLocationFix("gps", 37.0, -185.0, 10f, now), now, true))
        assertNull(AndroidLocationSource.toValidSnapshot(RawLocationFix("gps", 37.0, 37.0, -5f, now), now, true))
    }
}
