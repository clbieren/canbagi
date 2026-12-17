package com.canbagi.app.domain

import com.canbagi.core.SosLifecycle
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.ProtocolConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmergencyFeaturesAuditTest {

    @Test
    fun triageNoteCodec_allEightSubsetsRoundTripAndFitFullPacketBudgetWithUnregisteredPubKey() {
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val deviceKey = ByteArray(32) { (it + 7).toByte() }
        val allTags = TriageTag.entries

        // 2^3 = 8 tüm alt kümeler hem test hem release modunda round-trip + <= 200 B
        for (mask in 0 until 8) {
            val subset = linkedSetOf<TriageTag>()
            for (bit in allTags.indices) {
                if ((mask and (1 shl bit)) != 0) subset.add(allTags[bit])
            }
            for (isTest in listOf(false, true)) {
                val encodedNote = TriageNoteCodec.encodeNote(subset, isTestBuild = isTest)
                assertEquals(subset, TriageNoteCodec.decodeTags(encodedNote))

                val lifecycle = SosLifecycle(
                    deviceKey = deviceKey,
                    signer = signer,
                    isTestBuild = isTest,
                    monotonicMsProvider = { 10_000L },
                    epochSecHintProvider = { 1_770_000_000L },
                    includeUnregisteredPubKeyTlv = true
                )
                val emission = lifecycle.startSos(
                    messageId = ByteArray(16) { (mask + 1).toByte() },
                    peopleCount = 3,
                    batteryPercent = 80,
                    location = GeoPoint(39.925533, 32.866287),
                    accuracyMeters = 12,
                    note = encodedNote
                )
                assertTrue(
                    "Tam paket 200 B sınırını aşmamalı (size=${emission.encodedBytes.size})",
                    emission.encodedBytes.size <= ProtocolConstants.FULL_PACKET_MAX_BYTES
                )
                assertTrue(
                    "Kayıtsız pubkey TLV korunmalı",
                    emission.packet.tlvs.any { it.type == ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY }
                )
            }
        }

        // Bozuk/bilinmeyen girişler exception atmamalı
        assertEquals(emptySet<TriageTag>(), TriageNoteCodec.decodeTags(""))
        assertEquals(emptySet<TriageTag>(), TriageNoteCodec.decodeTags("TEST-SOS"))
        assertEquals(emptySet<TriageTag>(), TriageNoteCodec.decodeTags("TR:UNKNOWN,GARBAGE,"))
        assertEquals(setOf(TriageTag.INJURED), TriageNoteCodec.decodeTags("TR:YARALI,UNKNOWN"))
    }

    @Test
    fun victimSosController_togglesTriageTagsAndEncodesIntoEmittedPacket() {
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        var emittedBytes: ByteArray? = null
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 5 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode) = true
                override fun stopAdvertising() {}
                override fun isAdvertising() = true
                override fun lastSuccessMonotonicMs() = 1_000L
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = true
            },
            locationSource = object : LocationSource {
                override fun lastKnownLocation() = LocationSnapshot(GeoPoint(39.92553, 32.86628), accuracyMeters = 10, fixAgeSeconds = 5)
            },
            clock = object : Clock {
                override fun monotonicMs() = 5_000L
                override fun epochSecondsHint() = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            isTestBuild = false,
            onFullPacketEmitted = { _, _, _, _, _, _, bytes -> emittedBytes = bytes }
        )

        ctrl.toggleTriageTag(TriageTag.INJURED)
        ctrl.toggleTriageTag(TriageTag.MEDICATION_NEEDED)
        ctrl.toggleTriageTag(TriageTag.CHILD_OR_ELDERLY)
        ctrl.toggleTriageTag(TriageTag.CHILD_OR_ELDERLY) // toggle off
        assertEquals(setOf(TriageTag.INJURED, TriageTag.MEDICATION_NEEDED), ctrl.uiState.triageTags)

        val state = ctrl.triggerSos()
        assertEquals(39.92553, state.lastKnownLatitude!!, 1e-6)
        assertEquals(32.86628, state.lastKnownLongitude!!, 1e-6)
        val decoded = com.canbagi.protocol.FullPacketCodec.decode(emittedBytes!!)
        assertEquals(setOf(TriageTag.INJURED, TriageTag.MEDICATION_NEEDED), TriageNoteCodec.decodeTags(decoded.note))
    }

    @Test
    fun smsDraftBuilder_formatsDotDecimalUnderTurkishLocaleAndRejectsInvalidLocations() {
        val prevLocale = Locale.getDefault()
        Locale.setDefault(Locale("tr", "TR"))
        try {
            val valid = EmergencySmsDraftBuilder.buildBody(
                peopleCount = 2,
                triageTags = setOf(TriageTag.INJURED, TriageTag.MEDICATION_NEEDED),
                latitude = 39.925533,
                longitude = 32.866287,
                accuracyMeters = 15,
                locationAgeSeconds = 125,
                isMockLocation = false
            )
            assertTrue("Koordinat nokta ile yazılmalı:\n$valid", valid.contains("39.92553, 32.86629"))
            assertTrue("Harita linki bulunmalı:\n$valid", valid.contains("https://maps.google.com/?q=39.92553,32.86629"))
            assertTrue("Triage etiketleri bulunmalı:\n$valid", valid.contains("Yaralı var, İlaç gerekli"))
            for (jargon in listOf("BLE", "RSSI", "GATT", "ACTIVE", "seq=")) {
                assertFalse("SMS taslağında jargon ('$jargon') olmamalı", valid.contains(jargon))
            }

            val zeroIsland = EmergencySmsDraftBuilder.buildBody(1, emptySet(), 0.0, 0.0, 5, 1, false)
            assertTrue(zeroIsland.contains("Konum henüz alınamadı"))

            val mock = EmergencySmsDraftBuilder.buildBody(1, emptySet(), 39.9, 32.8, 5, 1, isMockLocation = true)
            assertTrue(mock.contains("Konum henüz alınamadı"))

            val nan = EmergencySmsDraftBuilder.buildBody(1, emptySet(), Double.NaN, 32.8, 5, 1, false)
            assertTrue(nan.contains("Konum henüz alınamadı"))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun rescueBeaconAuxController_enforcesBatteryProtectionAndHandlesBrokenHardwareGracefully() {
        var whistleRuns = 0
        var whistleStops = 0
        var lastPause = 0L
        var torchOn = false
        val audio = object : RescueAudioSink {
            override fun startSosWhistle(cyclePauseMs: Long): Boolean {
                whistleRuns++
                lastPause = cyclePauseMs
                return true
            }
            override fun stopWhistle() { whistleStops++ }
        }
        val flash = object : RescueFlashSink {
            override fun isFlashAvailable() = true
            override fun setTorch(on: Boolean): Boolean { torchOn = on; return true }
        }

        val ctrl = RescueBeaconAuxController(audio, flash)
        ctrl.onBatteryChanged(60, isCharging = false)
        assertTrue(ctrl.toggleWhistle().whistleEnabled)
        assertEquals(RescueBeaconAuxState.NORMAL_CYCLE_PAUSE_MS, lastPause)
        assertTrue(ctrl.toggleFlash().flashEnabled)
        assertTrue(torchOn)

        // %15 pil -> flaş otomatik kapanır, düdük 6000ms seyrekleşir
        val low = ctrl.onBatteryChanged(15, isCharging = false)
        assertFalse(low.flashEnabled)
        assertFalse(torchOn)
        assertTrue(low.flashAutoPausedForBattery)
        assertTrue(low.whistleEnabled)
        assertEquals(RescueBeaconAuxState.LOW_BATTERY_CYCLE_PAUSE_MS, lastPause)

        // %8 kritik pil -> düdük de otomatik kapanır
        val crit = ctrl.onBatteryChanged(8, isCharging = false)
        assertFalse(crit.whistleEnabled)
        assertTrue(crit.whistleAutoPausedForBattery)
        assertTrue(whistleStops >= 1)

        // Şarjda iken kısıtlama kalkar
        val charging = ctrl.onBatteryChanged(8, isCharging = true)
        assertFalse(charging.whistleAutoPausedForBattery)
        assertFalse(charging.flashAutoPausedForBattery)
        assertTrue(ctrl.toggleWhistle().whistleEnabled)
        assertTrue(ctrl.toggleFlash().flashEnabled)

        // stopAll her ikisini kapatır
        val stopped = ctrl.stopAll()
        assertFalse(stopped.whistleEnabled)
        assertFalse(stopped.flashEnabled)
        assertFalse(torchOn)

        // Donanımı bozuk / exception atan sinkler uygulamayı çökertmemeli
        val brokenCtrl = RescueBeaconAuxController(
            audioSink = object : RescueAudioSink {
                override fun startSosWhistle(cyclePauseMs: Long): Boolean = error("audio dead")
                override fun stopWhistle() { error("stop dead") }
            },
            flashSink = object : RescueFlashSink {
                override fun isFlashAvailable(): Boolean = error("cam dead")
                override fun setTorch(on: Boolean): Boolean = error("torch dead")
            }
        )
        assertFalse(brokenCtrl.state.flashSupported)
        assertFalse(brokenCtrl.toggleWhistle().whistleEnabled)
        assertFalse(brokenCtrl.toggleFlash().flashEnabled)
        brokenCtrl.stopAll()
    }

    @Test
    fun consentStore_persistsEmergencyConsentVersionAndSupportsRevocation() {
        val inMem = InMemoryConsentStore()
        val savedMem = inMem.saveConsent(true, 1_770_000_100L, ConsentRecord.EMERGENCY_CONSENT_VERSION)
        assertTrue(savedMem.accepted)
        assertEquals("kvkk-acil-v1", savedMem.version)
        assertEquals(1_770_000_100L, savedMem.acceptedEpochSec)

        val ctx = RuntimeEnvironment.getApplication()
        val prefsStore = SharedPrefsConsentStore(ctx)
        val savedPrefs = prefsStore.saveConsent(true, 1_770_000_200L, ConsentRecord.EMERGENCY_CONSENT_VERSION)
        assertTrue(savedPrefs.accepted)
        assertEquals("kvkk-acil-v1", savedPrefs.version)

        val revoked = prefsStore.saveConsent(false, 1_770_000_300L, ConsentRecord.EMERGENCY_CONSENT_VERSION)
        assertFalse(revoked.accepted)
        assertEquals(0L, revoked.acceptedEpochSec)
    }
}
