package com.canbagi.app.domain

import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.1 Görev 4 — SOS konum akışı denetimi ve hata düzeltme testleri.
 */
class SosLocationAuditTest {

    private class CaptureAdvertiser : BleAdvertiser {
        var active = false
        var lastMini: ByteArray? = null
        var lastFull: ByteArray? = null
        override fun startAdvertising(
            miniBeaconBytes: ByteArray,
            fullPacketBytes: ByteArray?,
            intervalMs: Long,
            mode: AdvertisingTransportMode
        ): Boolean {
            active = true
            lastMini = miniBeaconBytes
            lastFull = fullPacketBytes
            return true
        }
        override fun stopAdvertising() { active = false }
        override fun isAdvertising(): Boolean = active
    }

    private class NoOpGatt : GattServerTransport {
        override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean = true
        override fun stopServer() {}
        override fun isRunning(): Boolean = false
    }

    private fun buildController(loc: LocationSnapshot?, adv: CaptureAdvertiser): VictimSosController {
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        return VictimSosController(
            deviceKey = ByteArray(32) { 5 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = NoOpGatt(),
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = loc },
            clock = object : Clock {
                override fun monotonicMs(): Long = 10_000L
                override fun epochSecondsHint(): Long = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer(): Boolean = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            isTestBuild = true,
            consentProvider = { true }
        )
    }

    @Test
    fun g4_sosBroadcastsWithoutLocationAndWarnsUser() {
        val adv = CaptureAdvertiser()
        val ctrl = buildController(loc = null, adv = adv)
        val state = ctrl.triggerSos()

        assertTrue("Konum olmasa bile SOS BLE yayını başlamalı", adv.active && state.protectionModeActive)
        assertFalse("hasLocation false olmalı", state.hasLocation)
        assertTrue("Kullanıcıya 'Konum alınamadı' uyarısı gösterilmeli", state.locationStatusNote.contains("Konum alınamadı"))

        val mini = MiniBeaconCodec.decode(adv.lastMini!!)
        assertNull("Mini-beacon konum alanı null (HAS_LOC=0) olmalı", mini.location)
        val full = FullPacketCodec.decode(adv.lastFull!!)
        assertNull("Tam paket konum alanı null olmalı", full.plainLocation)
    }

    @Test
    fun g4_zeroZeroNullIslandIsRejectedAsMissingLocation() {
        val adv = CaptureAdvertiser()
        val ctrl = buildController(LocationSnapshot(GeoPoint(0.0, 0.0), accuracyMeters = 50, fixAgeSeconds = 5), adv)
        val state = ctrl.triggerSos()

        assertTrue("Null Island gelse bile SOS konumsuz yayınlanmalı", adv.active)
        assertFalse(state.hasLocation)
        assertNull("0,0 koordinatı pakete yazılmamalı", FullPacketCodec.decode(adv.lastFull!!).plainLocation)
    }

    @Test
    fun g4_staleLocationIsFlaggedAsStaleNotFresh() {
        val adv = CaptureAdvertiser()
        val stale = LocationSnapshot(GeoPoint(37.066, 37.383), accuracyMeters = 35, fixAgeSeconds = 900)
        val ctrl = buildController(stale, adv)
        val state = ctrl.triggerSos()

        assertTrue("Eski konum isLocationStale=true olarak işaretlenmeli", state.isLocationStale)
        assertTrue("Kullanıcıya eski konum uyarısı gösterilmeli", state.locationStatusNote.contains("eski", ignoreCase = true))
        assertTrue("Eski konum da SOS yayınını engellememeli", adv.active)
    }

    @Test
    fun g4_freshLocationIsMarkedFreshWithAccuracy() {
        val adv = CaptureAdvertiser()
        val fresh = LocationSnapshot(GeoPoint(37.066, 37.383), accuracyMeters = 15, fixAgeSeconds = 10)
        val ctrl = buildController(fresh, adv)
        val state = ctrl.triggerSos()

        assertTrue(state.hasLocation)
        assertFalse("Taze konum stale işaretlenmemeli", state.isLocationStale)
        assertTrue(state.locationStatusNote.contains("±15 m"))
    }
}
