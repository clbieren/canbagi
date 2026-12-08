package com.canbagi.app.domain

import com.canbagi.core.PowerPolicyConfig
import com.canbagi.core.PowerStateMachine
import com.canbagi.core.PowerTier
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 11 G7 — Gerçek pil kaynağı (sabit 80 yok), şarjdayken kademe kuralı, histerezis ve paket pil alanı testleri.
 */
class BatteryAndPowerIntegrationTest {

    @Test
    fun g7_realBatteryPercentFlowsToUiAndPacketNeverHardcoded80() {
        val signer: PacketSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val fakeBattery = object : BatterySource {
            var snap = BatterySnapshot(percent = 43, isCharging = false)
            override fun current(): BatterySnapshot = snap
        }
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 9 },
            signerProvider = object : SignerProvider { override fun getSigner() = signer },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode) = true
                override fun stopAdvertising() {}
                override fun isAdvertising() = true
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = true
            },
            locationSource = object : LocationSource { override fun lastKnownLocation() = LocationSnapshot(GeoPoint(39.0, 32.0), 20, 5) },
            clock = object : Clock { override fun monotonicMs() = 10_000L; override fun epochSecondsHint() = 1_770_000_000L },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31)
        )

        // Varsayılan değer asla sabit 80 olmamalı!
        assertNull("Başlangıç pil değeri bilinmiyor (null) olmalı", VictimSosUiState().batteryPercent)

        val snap = fakeBattery.current()
        ctrl.updateBattery(snap.percent, snap.isCharging)
        assertEquals(43, ctrl.uiState.batteryPercent)
        assertNotEquals(80, ctrl.uiState.batteryPercent)
        assertEquals(PowerTier.TIER_MEDIUM_30_50, ctrl.uiState.powerTier)

        ctrl.triggerSos()
        val full = FullPacketCodec.decode(ctrl.latestFullPacketBytes!!)
        assertEquals("Tam paketteki pil yüzdesi gerçek kaynakla aynı olmalı", 43, full.batteryPercent)
    }

    @Test
    fun g7_chargingUsesSeparateConfigRuleWithoutLowBatteryThrottling() {
        val cfg = PowerPolicyConfig()
        val sm = PowerStateMachine(cfg, initialBatteryPercent = 12)
        assertEquals(PowerTier.TIER_VERY_LOW_5_15, sm.currentTier)

        // Şarjdayken ayrı config kuralı devrededir ve yüksek profil seçilir
        val chargingProfile = sm.updateBattery(12, isCharging = true)
        assertEquals(PowerTier.TIER_HIGH_50_PLUS, chargingProfile.tier)
        assertTrue(chargingProfile.gattServerEnabled)
    }
}
