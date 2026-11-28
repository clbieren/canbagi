package com.canbagi.app.domain

import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.2 Görev 2 — Eski konumda doğruluk yarıçapı büyütme testleri.
 */
class StaleLocationRadiusTest {

    @Test
    fun g2_freshLocationRadiusUnchanged() {
        val acc = LocationAccuracyExpander.effectiveAccuracyMeters(
            rawAccuracyMeters = 25,
            fixAgeSeconds = 30,
            isLastKnown = true
        )
        assertEquals("Taze konumda yarıçap değişmemeli", 25, acc)
    }

    @Test
    fun g2_tenMinuteOldLocationExpandsRadiusByDefaultSpeed() {
        // 25 + round(0.8 * 600) = 25 + 480 = 505 m
        val acc = LocationAccuracyExpander.effectiveAccuracyMeters(
            rawAccuracyMeters = 25,
            fixAgeSeconds = 600,
            isLastKnown = true
        )
        assertEquals(505, acc)
    }

    @Test
    fun g2_upperCapIs5000Meters() {
        // 100 + 0.8 * 20000 = 16100 -> 5000 m tavan
        val acc = LocationAccuracyExpander.effectiveAccuracyMeters(
            rawAccuracyMeters = 100,
            fixAgeSeconds = 20_000,
            isLastKnown = true
        )
        assertEquals(5_000, acc)
    }

    @Test
    fun g2_unknownFixAgeOnLastKnownAssumes5Minutes() {
        // 30 + round(0.8 * 300) = 30 + 240 = 270 m
        val acc = LocationAccuracyExpander.effectiveAccuracyMeters(
            rawAccuracyMeters = 30,
            fixAgeSeconds = null,
            isLastKnown = true
        )
        assertEquals(270, acc)
    }

    @Test
    fun g2_customSpeedConfigAndPacketEncoding() {
        val cfg = LocationAccuracyConfig(staleDriftSpeedMps = 1.5)
        // 20 + round(1.5 * 600) = 920 m
        val acc = LocationAccuracyExpander.effectiveAccuracyMeters(20, 600, true, cfg)
        assertEquals(920, acc)

        // VictimSosController pakete büyütülmüş yarıçapı yazar
        var capturedFull: ByteArray? = null
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 4 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                    capturedFull = fullPacketBytes
                    return true
                }
                override fun stopAdvertising() {}
                override fun isAdvertising() = true
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource {
                override fun lastKnownLocation() = LocationSnapshot(GeoPoint(37.06, 37.38), accuracyMeters = 25, fixAgeSeconds = 600, isLastKnown = true)
            },
            clock = object : Clock {
                override fun monotonicMs() = 10_000L
                override fun epochSecondsHint() = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )
        val st = ctrl.triggerSos()
        assertEquals(505, st.locationAccuracyMeters)
        assertEquals(505, FullPacketCodec.decode(capturedFull!!).accuracyMeters)
        assertTrue(st.locationStatusNote.contains("10 dk önce alındı, yaklaşık 505 m"))
    }
}
