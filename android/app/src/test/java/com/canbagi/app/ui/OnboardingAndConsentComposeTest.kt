package com.canbagi.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.canbagi.app.domain.AdvertisingTransportMode
import com.canbagi.app.domain.BleAdvertiser
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.EmergencyDialer
import com.canbagi.app.domain.GattServerTransport
import com.canbagi.app.domain.InMemoryConsentStore
import com.canbagi.app.domain.LocationSnapshot
import com.canbagi.app.domain.LocationSource
import com.canbagi.app.domain.OemBatteryGuidance
import com.canbagi.app.domain.SignerProvider
import com.canbagi.app.domain.VictimSosController
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Faz 9 B — İlk Kurulum Sihirbazı ve KVKK Rıza Kapısı Compose JVM Testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnboardingAndConsentComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeAdvertiser : BleAdvertiser {
        var active = false
        var startCount = 0
        var stopCount = 0
        override fun startAdvertising(
            miniBeaconBytes: ByteArray,
            fullPacketBytes: ByteArray?,
            intervalMs: Long,
            mode: AdvertisingTransportMode
        ): Boolean {
            active = true
            startCount++
            return true
        }
        override fun stopAdvertising() {
            active = false
            stopCount++
        }
        override fun isAdvertising(): Boolean = active
    }

    private class FakeGatt : GattServerTransport {
        var running = false
        override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean { running = true; return true }
        override fun stopServer() { running = false }
        override fun isRunning(): Boolean = running
    }

    private fun buildController(
        consentStore: InMemoryConsentStore,
        adv: FakeAdvertiser,
        gatt: FakeGatt,
        onDial: () -> Unit = {}
    ): VictimSosController {
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        return VictimSosController(
            deviceKey = ByteArray(32) { 11 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = gatt,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = object : Clock {
                override fun monotonicMs(): Long = 5_000L
                override fun epochSecondsHint(): Long = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer(): Boolean { onDial(); return true } },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            isTestBuild = true,
            consentProvider = { consentStore.load().accepted }
        )
    }

    @Test
    fun withoutConsent_sosBroadcastIsBlocked_but112ButtonWorks() {
        val consentStore = InMemoryConsentStore(ConsentRecord(accepted = false))
        val adv = FakeAdvertiser()
        val gatt = FakeGatt()
        var dialCount = 0
        val controller = buildController(consentStore, adv, gatt) { dialCount++ }

        composeRule.setContent {
            var state by remember { mutableStateOf(controller.uiState) }
            VictimSosSection(
                state = state,
                onSelectPeople = { state = controller.selectPeopleCount(it) },
                onTriggerSos = { state = controller.triggerSos() },
                onCall112 = { state = controller.open112Dialer() },
                onCancelSos = { state = controller.cancelSosAndStop() },
                onMarkSafe = { state = controller.markSafeAndStop() }
            )
        }

        composeRule.onNodeWithContentDescription("Enkazdayım yardım çağrısı oluştur").performClick()
        assertFalse("Rıza olmadan BLE yayını başlamamalı", adv.active)
        assertEquals(0, adv.startCount)

        composeRule.onNodeWithContentDescription("112 acil arama ekranını aç").performClick()
        assertEquals("Rıza olmasa da 112 düğmesi çalışmalı", 1, dialCount)
    }

    @Test
    fun revokingConsentStopsActiveSosBroadcastImmediately() {
        val consentStore = InMemoryConsentStore(ConsentRecord(accepted = true, acceptedEpochSec = 100L))
        val adv = FakeAdvertiser()
        val gatt = FakeGatt()
        val controller = buildController(consentStore, adv, gatt)

        controller.triggerSos()
        assertTrue("Rıza varken SOS başlamalı", adv.active)

        consentStore.saveConsent(accepted = false, epochSec = 200L)
        val stopped = controller.stopIfConsentRevoked()
        assertFalse("Rıza geri çekilince yayın durmalı", adv.active)
        assertFalse(stopped.protectionModeActive)
        assertTrue(stopped.statusNote.contains("Rıza geri çekildi"))
    }

    @Test
    fun wizardNavigatesAll7Steps_showsKvkkDraft_permissionDenial_andOemGuide() {
        val consentStore = InMemoryConsentStore()
        var settingsOpened = false
        var batteryOptRequested = false
        var finished = false

        composeRule.setContent {
            var consent by remember { mutableStateOf(consentStore.load()) }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OnboardingWizardScreen(
                    consent = consent,
                    missingPermissions = listOf("android.permission.BLUETOOTH_SCAN"),
                    manufacturer = "Xiaomi",
                    deviceRegLabel = "cihaz: kayıtsız (yerel mod)",
                    onConsentChanged = { consent = consentStore.saveConsent(it, 1_770_000_000L) },
                    onRequestPermissions = {},
                    onOpenAppSettings = { settingsOpened = true },
                    onRequestBatteryOptimization = { batteryOptRequested = true },
                    onCall112 = {},
                    onFinish = { finished = true }
                )
            }
        }

        // Adım 1
        composeRule.onNodeWithText("1. CanBağı Nedir / Ne Değildir?").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Sonraki adım").performScrollTo().performClick()

        // Adım 2 — KVKK TASLAK
        composeRule.onNodeWithText("TASLAK: hukuki görüş bekliyor").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("KVKK açık rıza onayı").performScrollTo().performClick()
        assertTrue(consentStore.load().accepted)
        composeRule.onNodeWithContentDescription("Sonraki adım").performScrollTo().performClick()

        // Adım 3 — İzin reddi ve Ayarlar yönlendirmesi
        composeRule.onNodeWithText("Eksik izinler: BLUETOOTH_SCAN").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Uygulama ayarlarını aç").performScrollTo().performClick()
        assertTrue(settingsOpened)
        composeRule.onNodeWithContentDescription("Sonraki adım").performScrollTo().performClick()

        // Adım 4 — Pil + Xiaomi OEM rehberi
        composeRule.onNodeWithText(OemBatteryGuidance.forManufacturer("Xiaomi")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Pil optimizasyonundan muaf tut").performScrollTo().performClick()
        assertTrue(batteryOptRequested)
        composeRule.onNodeWithContentDescription("Sonraki adım").performScrollTo().performClick()

        // Adım 5 -> 6 -> 7
        composeRule.onNodeWithText("5. Herkes Hem Afetzede Hem Gönüllüdür").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Sonraki adım").performScrollTo().performClick()
        composeRule.onNodeWithText("6. Cihaz Kayıt Durumu").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Sonraki adım").performScrollTo().performClick()
        composeRule.onNodeWithText("7. Kısa İki Telefon Test Rehberi").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Kurulumu tamamla").performScrollTo().performClick()
        assertTrue(finished)
    }
}
