package com.canbagi.app.domain

import com.canbagi.app.spike.SpikeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.UUID

/**
 * Faz 14 G3 — Taşıyıcı varlık yayını (K2/K3) kırmızı->yeşil testleri.
 */
class CarrierBeaconControllerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeCarrierTransport(
        var multiAdv: Boolean = true
    ) : CarrierBeaconTransport {
        var active = false
        var startCalls = 0
        var stopCalls = 0
        var lastUuid: UUID? = null
        var nextStartOk = true

        override fun isMultipleAdvertisementSupported(): Boolean = multiAdv
        override fun startCarrierBeacon(serviceUuid: UUID, txPowerLevel: AdvertiseTxPowerLevel): Boolean {
            startCalls++
            lastUuid = serviceUuid
            active = nextStartOk
            return nextStartOk
        }
        override fun stopCarrierBeacon() {
            if (active) stopCalls++
            active = false
        }
        override fun isCarrierBeaconActive(): Boolean = active
    }

    @Test
    fun g3_enforcesAllK2ConditionsStopsOnLowBatteryEmptyRecordsOrActiveSosAndLogsEvents() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val transport = FakeCarrierTransport(multiAdv = true)
        val recorder = SessionRecorder(tmp.newFile("carrier_beacon.jsonl"), enabled = true)
        val ctrl = CarrierBeaconController(
            transport = transport,
            clock = clock,
            sessionRecorder = recorder,
            serviceUuid = SpikeConfig.SYNC_SERVICE_UUID
        )

        // Tüm şartlar tamam -> yayın başlamalı (yalnızca SYNC_SERVICE_UUID)
        val st1 = ctrl.evaluate(
            relayableRecordCount = 1,
            batteryPercent = 45,
            relayEnabled = true,
            consentAccepted = true,
            bluetoothEnabled = true,
            activeSos = false
        )
        assertTrue("Tum K2 kosullari saglaninca tasiyici yayini acilmalidir", st1.isActive)
        assertEquals("Yalnizca SYNC_SERVICE_UUID yayinlanmalidir", SpikeConfig.SYNC_SERVICE_UUID, transport.lastUuid)
        assertTrue("CARRIER_BEACON_START olayi kaydedilmelidir", recorder.readRawLines().any { it.contains("CARRIER_BEACON_START") })

        // Pil %20 altına (%19) düşünce durmalı
        nowMs += 2_000L
        val stLowBat = ctrl.evaluate(
            relayableRecordCount = 1,
            batteryPercent = 19,
            relayEnabled = true,
            consentAccepted = true,
            bluetoothEnabled = true,
            activeSos = false
        )
        assertFalse("Pil %20 altina dusunce tasiyici yayini durmalidir", stLowBat.isActive)
        assertTrue("CARRIER_BEACON_STOP olayi kaydedilmelidir", recorder.readRawLines().any { it.contains("CARRIER_BEACON_STOP") })

        // Pil yükselince geri açılır, ancak aktif SOS başlayınca K3 gereği KAPATILIR
        nowMs += 2_000L
        assertTrue("Pil duzelince tekrar acilabilmelidir", ctrl.evaluate(1, 50, true, true, true, activeSos = false).isActive)
        nowMs += 2_000L
        val stSos = ctrl.evaluate(
            relayableRecordCount = 1,
            batteryPercent = 50,
            relayEnabled = true,
            consentAccepted = true,
            bluetoothEnabled = true,
            activeSos = true
        )
        assertFalse("Aktif SOS baslayinca tek set kurali (K3) geregi tasiyici yayini durmalidir", stSos.isActive)
        assertFalse("Aktif transport reklam yapmamalidir", transport.isCarrierBeaconActive())

        // Kayıt sayısı 0 olunca durur
        ctrl.evaluate(1, 50, true, true, true, activeSos = false)
        assertTrue("Aktif SOS kapaninca tekrar acilmalidir", ctrl.state.isActive)
        val stEmpty = ctrl.evaluate(0, 50, true, true, true, activeSos = false)
        assertFalse("Tasinabilir kayit bitince tasiyici yayini durmalidir", stEmpty.isActive)
    }

    @Test
    fun g3_reportsUnsupportedWhenMultiAdvIsFalseAndRespectsRelayToggle() {
        val clock = object : Clock {
            override fun monotonicMs() = 1_000L
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val transport = FakeCarrierTransport(multiAdv = false)
        val ctrl = CarrierBeaconController(transport = transport, clock = clock)

        val st = ctrl.evaluate(2, 80, relayEnabled = true, consentAccepted = true, bluetoothEnabled = true, activeSos = false)
        assertFalse("Coklu yayin destegi yokken tasiyici yayini acilmamalidir", st.isActive)
        assertEquals("startCalls 0 kalmalidir", 0, transport.startCalls)
        assertTrue("Desteklenmiyor metni raporlanmalidir", st.userStatusText.contains("taşıyıcı: desteklenmiyor"))

        // Destek varken relay anahtarı kapatılırsa durur
        transport.multiAdv = true
        ctrl.evaluate(2, 80, relayEnabled = true, consentAccepted = true, bluetoothEnabled = true, activeSos = false)
        assertTrue("Anahtar acikken yayin acik olmalidir", ctrl.state.isActive)
        val off = ctrl.evaluate(2, 80, relayEnabled = false, consentAccepted = true, bluetoothEnabled = true, activeSos = false)
        assertFalse("Relay anahtari kapaninca tasiyici yayini kapanmalidir", off.isActive)
    }
}
