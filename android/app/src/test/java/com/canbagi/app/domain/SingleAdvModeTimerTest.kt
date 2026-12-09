package com.canbagi.app.domain

import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12.1 G3 — ADV_MODE_CHANGE yalnızca PowerRuntimeController'dan tek kez üretilir ve
 * aynı SOS içinde yeniden başlatma 60 sn hızlı keşfi sıfırlamaz.
 */
class SingleAdvModeTimerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g3_emitsSingleAdvModeChangePerSosTransition_andRestartDoesNotResetFastDiscovery() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val recorder = SessionRecorder(tmp.newFile("g3_adv.jsonl"), enabled = true)
        val powerCtrl = PowerRuntimeController(clock, recorder)
        val adv = object : BleAdvertiser {
            var active = false
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                active = true; return true
            }
            override fun stopAdvertising() { active = false }
            override fun isAdvertising() = active
        }
        val gatt = object : GattServerTransport {
            var running = false
            override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean { running = true; return true }
            override fun stopServer() { running = false }
            override fun isRunning() = running
        }
        val victim = VictimSosController(
            deviceKey = ByteArray(32) { 7 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair()) },
            advertiser = adv,
            gattServer = gatt,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            sessionRecorder = recorder
        )

        victim.updateBattery(85, isCharging = false)
        victim.triggerSos()
        powerCtrl.onSosStarted(85, isCharging = false, nowMs = nowMs)

        // 20 sn'de yayın yeniden başlatılır (aynı SOS içinde) -> hızlı keşif sayacı sıfırlanmaz
        nowMs = 21_000L
        victim.restartBroadcastWithoutTombstone { _, a -> a() }
        powerCtrl.onSosBroadcastRestarted()
        val s25 = powerCtrl.evaluateStep(85, isCharging = false, sosActive = true, nowMs = nowMs)
        assertEquals("Restart sonrası ilk SOS başlangıcından 20 sn geçtiği için hâlâ fast_discovery", "fast_discovery", s25.advDecision.phase)

        // 60. saniyede hızlı keşif biter -> tam 1 ADV_MODE_CHANGE loglanır
        nowMs = 62_000L
        val step62 = powerCtrl.evaluateStep(85, isCharging = false, sosActive = true, nowMs = nowMs)
        if (step62.advModeChanged) {
            victim.applyAdvertiseModeDecision(step62.advDecision, step62.effectiveAdvIntervalMs)
        }
        // Bir daha adım atıldığında tekrar ADV_MODE_CHANGE loglanmaz
        nowMs = 72_000L
        val step72 = powerCtrl.evaluateStep(85, isCharging = false, sosActive = true, nowMs = nowMs)
        if (step72.advModeChanged) {
            victim.applyAdvertiseModeDecision(step72.advDecision, step72.effectiveAdvIntervalMs)
        }

        val advChanges = recorder.readRawLines().filter { it.contains("ADV_MODE_CHANGE") }
        assertEquals("Bir SOS geçişi boyunca tam 1 ADV_MODE_CHANGE olayı loglanmalı", 1, advChanges.size)
    }
}
