package com.canbagi.app.domain

import com.canbagi.core.SosState
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.5 G4 + G5 — Cihaz ayar sağlık kontrolü, genişletilmiş uyarı bandı önceliği,
 * SOS'un engellenmemesi, metin standardı (≤120 karakter, jargon yok) ve OTA/üretici algısı testleri.
 */
class DeviceHealthAndOtaTest {

    private val forbiddenJargon = listOf("BLE", "GATT", "RSSI", "FGS", "Doze", "Standby", "ADR", "tombstone")

    @Test
    fun g4_bannerPriorityOrderCoversAllLevelsAndRespectsLengthAndNoJargon() {
        val banners = listOf(
            WarningBannerSelector.select(false, false, false, listOf("p"), false, true, false, false, true),
            WarningBannerSelector.select(true, false, false, listOf("p"), false, true, false, false, true),
            WarningBannerSelector.select(true, false, true, listOf("p"), false, true, false, false, true),
            WarningBannerSelector.select(true, false, true, emptyList(), false, true, false, false, true),
            WarningBannerSelector.select(true, false, true, emptyList(), true, true, false, false, true),
            WarningBannerSelector.select(true, false, true, emptyList(), true, true, false, false, false),
            WarningBannerSelector.select(true, false, true, emptyList(), true, true, true, false, false)
        )
        val expectedKinds = listOf(
            PriorityBannerKind.NO_CONSENT,
            PriorityBannerKind.BLUETOOTH_OFF,
            PriorityBannerKind.MISSING_PERMISSIONS,
            PriorityBannerKind.LOCATION_OFF,
            PriorityBannerKind.OTA_RECHECK_BATTERY,
            PriorityBannerKind.BATTERY_OPT_DISABLED,
            PriorityBannerKind.NOTIFICATION_PERMISSION_MISSING
        )
        assertEquals(expectedKinds, banners.map { it?.kind })

        for (b in banners) {
            assertNotNull(b)
            assertTrue("Uyarı metni ≤120 karakter olmalı: '${b!!.message}' (${b.message.length})", b.message.length <= 120)
            for (tok in forbiddenJargon) {
                assertFalse("Uyarı metninde teknik jargon ('$tok') olmamalı: '${b.message}'", b.message.contains(tok))
            }
        }

        // Engelleyici olmayan uyarılar isBlocking=false olmalı
        assertFalse("Pil ayarı uyarısı engelleyici olmamalı", banners[5]!!.isBlocking)
        assertFalse("Bildirim izni uyarısı engelleyici olmamalı", banners[6]!!.isBlocking)
        assertFalse("OTA pil kontrol uyarısı engelleyici olmamalı", banners[4]!!.isBlocking)

        // Tüm ayarlar sağlıklıysa null
        assertNull(WarningBannerSelector.select(true, false, true, emptyList(), true, true, true, true, false))
    }

    @Test
    fun g4_batteryOptimizationOrNotificationWarningDoesNotBlockSosTrigger() {
        val banner = WarningBannerSelector.select(
            consentAccepted = true,
            consentAttemptedWithoutConsent = false,
            bluetoothEnabled = true,
            missingPermissions = emptyList(),
            locationEnabled = true,
            locationRequiredForBle = true,
            ignoringBatteryOptimizations = false,
            hasNotificationPermission = false
        )
        assertEquals(PriorityBannerKind.BATTERY_OPT_DISABLED, banner?.kind)
        assertFalse("Pil ayarı uyarısı SOS'u ENGELLEMEMELİ (isBlocking=false)", banner!!.isBlocking)

        // Gerçek VictimSosController da pil ayarı uyarısı varken SOS'u engellemeden başlatabilmeli
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        var advStarted = false
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 4 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = object : BleAdvertiser {
                override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                    advStarted = true; return true
                }
                override fun stopAdvertising() { advStarted = false }
                override fun isAdvertising() = advStarted
            },
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = object : Clock { override fun monotonicMs() = 1_000L; override fun epochSecondsHint() = 1_770_000_000L },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )
        val ui = ctrl.triggerSos()
        assertEquals("Pil uyarısı varken SOS yine de ACTIVE olmalı", SosState.ACTIVE, ui.sosState)
        assertTrue(advStarted)
    }

    @Test
    fun g4_activeCriticalHealthWarningHighlightsBtOffAndBackgroundRestricted() {
        assertEquals("Bluetooth kapalı. Çağrı duyulamaz.", DeviceHealthSnapshot(bluetoothEnabled = false).activeCriticalWarning())
        assertEquals(
            "Arka plan kısıtlı. Pil ayarından izin verin.",
            DeviceHealthSnapshot(bluetoothEnabled = true, isBackgroundRestricted = true).activeCriticalWarning()
        )
        assertNull(DeviceHealthSnapshot(bluetoothEnabled = true, isBackgroundRestricted = false).activeCriticalWarning())
    }

    @Test
    fun g5_systemChangeDetectorTriggersOnFingerprintOrVersionChangeOnly() {
        val store = InMemorySystemFingerprintStore()
        val detector = SystemChangeDetector(store)

        // İlk açılış: kaydeder, false döner
        assertFalse("İlk açılışta OTA değişikliği bildirilmemeli", detector.checkAndUpdate("xiaomi/fp1", 10L))
        // Aynı parmak izi ve sürüm: false
        assertFalse("Aynı parmak izi ve sürümde false dönmeli", detector.checkAndUpdate("xiaomi/fp1", 10L))
        // OS OTA güncellemesi: parmak izi değişti -> true
        assertTrue("Build.FINGERPRINT değiştiğinde OTA algılanmalı", detector.checkAndUpdate("xiaomi/fp2", 10L))
        // Sonraki açılışta tekrar false
        assertFalse(detector.checkAndUpdate("xiaomi/fp2", 10L))
        // Uygulama sürümü değişti -> true
        assertTrue("Uygulama sürümü değiştiğinde yeniden kontrol uyarısı tetiklenmeli", detector.checkAndUpdate("xiaomi/fp2", 11L))
    }

    @Test
    fun g5_oemExtraLockOrSleepTipsMatchRequiredManufacturers() {
        assertEquals("Son uygulamalar ekranında CanBağı'nı kilitleyin.", OemBatteryGuidance.extraLockOrSleepTip("Xiaomi"))
        assertEquals("Son uygulamalar ekranında CanBağı'nı kilitleyin.", OemBatteryGuidance.extraLockOrSleepTip("Redmi"))
        assertEquals("Uyku listesinden çıkarın.", OemBatteryGuidance.extraLockOrSleepTip("Samsung"))
        assertEquals("Uygulama başlatmayı elle yönetin.", OemBatteryGuidance.extraLockOrSleepTip("Huawei"))
        assertEquals("Uygulama başlatmayı elle yönetin.", OemBatteryGuidance.extraLockOrSleepTip("HONOR"))
        assertNotNull(OemBatteryGuidance.extraLockOrSleepTip("OPPO"))
        assertNotNull(OemBatteryGuidance.extraLockOrSleepTip("vivo"))
        assertNotNull(OemBatteryGuidance.extraLockOrSleepTip("OnePlus"))
    }
}
