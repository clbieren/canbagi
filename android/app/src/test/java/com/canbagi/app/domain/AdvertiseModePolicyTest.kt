package com.canbagi.app.domain

import com.canbagi.core.PowerTier
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 11 G2 — Yayın hızı politikası (ilk 60 sn hızlı keşif, ilk 5 dk BALANCED/LOW_LATENCY, sonra kademeli) testleri.
 */
class AdvertiseModePolicyTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    @Test
    fun g2_first60SecondsAlwaysUsesFastDiscoveryLowLatency() {
        val decAt0 = AdvertiseModePolicy.decide(elapsedSinceSosStartMs = 0L, tier = PowerTier.TIER_MEDIUM_30_50)
        val decAt59 = AdvertiseModePolicy.decide(elapsedSinceSosStartMs = 59_000L, tier = PowerTier.TIER_LOW_15_30)
        assertEquals(BleAdvPowerMode.LOW_LATENCY, decAt0.mode)
        assertEquals("fast_discovery", decAt0.phase)
        assertEquals(BleAdvPowerMode.LOW_LATENCY, decAt59.mode)
    }

    @Test
    fun g2_after60sUsesBalancedWhenBatteryAtLeast50AndStepsDownAfter5MinByTier() {
        // 60 sn - 5 dk arası pil >= %50 -> BALANCED (~250ms)
        val highInWindow = AdvertiseModePolicy.decide(elapsedSinceSosStartMs = 120_000L, tier = PowerTier.TIER_HIGH_50_PLUS)
        assertEquals(BleAdvPowerMode.BALANCED, highInWindow.mode)
        assertEquals("high_window", highInWindow.phase)

        // 5 dk sonrası pil %30-%50 -> LOW_POWER
        val medAfter5m = AdvertiseModePolicy.decide(elapsedSinceSosStartMs = 360_000L, tier = PowerTier.TIER_MEDIUM_30_50)
        assertEquals(BleAdvPowerMode.LOW_POWER, medAfter5m.mode)
        assertEquals("tier_steady", medAfter5m.phase)

        // 5 dk sonrası pil >= %50 -> BALANCED
        val highAfter5m = AdvertiseModePolicy.decide(elapsedSinceSosStartMs = 360_000L, tier = PowerTier.TIER_HIGH_50_PLUS)
        assertEquals(BleAdvPowerMode.BALANCED, highAfter5m.mode)

        // Şarjdayken 5 dk sonrası da BALANCED kalır
        val chargingLow = AdvertiseModePolicy.decide(elapsedSinceSosStartMs = 600_000L, tier = PowerTier.TIER_LOW_15_30, isCharging = true)
        assertEquals(BleAdvPowerMode.BALANCED, chargingLow.mode)
        assertTrue(chargingLow.phase.contains("charging"))
    }

    @Test
    fun g2_victimControllerTransitionsFromFastDiscovery100msToBalanced250msToLowPower1000ms() {
        var nowMs = 10_000L
        val intervals = mutableListOf<Long>()
        val signer = JvmEcdsaP256Signer()
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 3 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = object : BleAdvertiser {
                private var on = false
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                    intervals.add(intervalMs); on = true; return true
                }
                override fun stopAdvertising() { on = false }
                override fun isAdvertising() = on
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = true
            },
            locationSource = object : LocationSource {
                override fun lastKnownLocation() = LocationSnapshot(GeoPoint(39.0, 32.0), 20, 5)
            },
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31)
        )
        ctrl.updateBattery(45) // %30-50 kademesi
        ctrl.triggerSos()
        assertEquals("İlk 60 sn hızlı keşif (100 ms)", 100L, intervals.last())
        assertEquals(BleAdvPowerMode.LOW_LATENCY, ctrl.currentAdvModeDecision.mode)

        // 30 sn içinde geçiş olmaz
        nowMs += 30_000L
        assertNull(ctrl.evaluateAdvertiseModeTransition(nowMs))

        // 65 sn sonra pil %45 iken -> LOW_POWER (1000 ms)
        nowMs += 35_000L
        val trans = ctrl.evaluateAdvertiseModeTransition(nowMs)
        assertEquals(BleAdvPowerMode.LOW_POWER, trans?.mode)
        assertEquals(1_000L, intervals.last())
    }
}
