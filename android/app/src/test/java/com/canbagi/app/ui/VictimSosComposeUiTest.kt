package com.canbagi.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.canbagi.app.domain.AdvertisingTransportMode
import com.canbagi.app.domain.BleAdvertiser
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.EmergencyDialer
import com.canbagi.app.domain.GattServerTransport
import com.canbagi.app.domain.LocationSnapshot
import com.canbagi.app.domain.LocationSource
import com.canbagi.app.domain.SignerProvider
import com.canbagi.app.domain.VictimSosController
import com.canbagi.app.platform.AndroidEmergencyDialer
import com.canbagi.core.SosState
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.JvmEcdsaP256Verifier
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Faz 3 A2 — Compose JVM UI Testi (Robolectric + Compose UI Test Rule).
 * Doğrulanan senaryolar:
 *  (a) SOS butonuna basınca fake BleAdvertiser başlatılıyor
 *  (b) 112 butonuna basınca ACTION_DIAL niyeti oluşuyor ve BLE yayını DURMUYOR
 *  (c) İptal Et ve Güvendeyim butonları imzalı tombstone üretiyor
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VictimSosComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeBleAdvertiser : BleAdvertiser {
        var active = false
        var startCount = 0
        var stopCount = 0
        var lastMiniBytes: ByteArray? = null

        override fun startAdvertising(
            miniBeaconBytes: ByteArray,
            fullPacketBytes: ByteArray?,
            intervalMs: Long,
            mode: AdvertisingTransportMode
        ): Boolean {
            active = true
            startCount++
            lastMiniBytes = miniBeaconBytes
            return true
        }

        override fun stopAdvertising() {
            active = false
            stopCount++
        }

        override fun isAdvertising(): Boolean = active
    }

    private class FakeGattServer : GattServerTransport {
        var running = false
        override fun startServer(packetProvider: () -> ByteArray?): Boolean {
            running = true
            return true
        }

        override fun stopServer() {
            running = false
        }

        override fun isRunning(): Boolean = running
    }

    private fun buildController(
        advertiser: FakeBleAdvertiser,
        gatt: FakeGattServer,
        dialer: EmergencyDialer,
        signer: JvmEcdsaP256Signer
    ): Pair<VictimSosController, ByteArray> {
        val deviceKey = ByteArray(32) { (0x5A + it).toByte() }
        val controller = VictimSosController(
            deviceKey = deviceKey,
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = advertiser,
            gattServer = gatt,
            locationSource = object : LocationSource {
                override fun lastKnownLocation(): LocationSnapshot = LocationSnapshot(GeoPoint(39.9207, 32.8541), 15, 2)
            },
            clock = object : Clock {
                override fun monotonicMs(): Long = 10_000L
                override fun epochSecondsHint(): Long = 1_760_000_000L
            },
            emergencyDialer = dialer,
            hardwareProfile = BleHardwareProfile(
                multiAdvSupported = true,
                extendedAdvSupported = false,
                codedPhySupported = false,
                maxAdvDataLen = 31
            ),
            isTestBuild = true
        )
        return controller to deviceKey
    }

    @Test
    fun sosButtonStartsFakeAdvertiser_and112FiresActionDialWithoutStoppingBroadcast() {
        val app = RuntimeEnvironment.getApplication()
        val advertiser = FakeBleAdvertiser()
        val gatt = FakeGattServer()
        val signer = JvmEcdsaP256Signer()
        val realDialer = AndroidEmergencyDialer(app)
        val (controller, _) = buildController(advertiser, gatt, realDialer, signer)

        composeRule.setContent {
            var uiState by remember { mutableStateOf(controller.uiState) }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                VictimSosSection(
                    state = uiState,
                    onSelectPeople = { uiState = controller.selectPeopleCount(it) },
                    onTriggerSos = { uiState = controller.triggerSos() },
                    onCall112 = { uiState = controller.open112Dialer() },
                    onCancelSos = { uiState = controller.cancelSosAndStop() },
                    onMarkSafe = { uiState = controller.markSafeAndStop() }
                )
            }
        }

        // (a) SOS butonuna bas -> fake BleAdvertiser başlatılır
        assertFalse(advertiser.isAdvertising())
        composeRule.onNodeWithContentDescription("Enkazdayım yardım çağrısı oluştur").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue("SOS butonuna basınca BleAdvertiser başlamalı", advertiser.isAdvertising())
        assertEquals(1, advertiser.startCount)
        assertNotNull(advertiser.lastMiniBytes)
        assertEquals(SosState.ACTIVE, controller.uiState.sosState)

        // (b) 112 butonuna bas -> ACTION_DIAL intent oluşur, ACTION_CALL oluşmaz ve BLE yayını DURMAZ
        composeRule.onNodeWithContentDescription("112 acil arama ekranını aç").performScrollTo().performClick()
        composeRule.waitForIdle()

        val startedIntent = shadowOf(app).nextStartedActivity
        assertNotNull("112 butonuna basınca Intent başlatılmalı", startedIntent)
        assertEquals(Intent.ACTION_DIAL, startedIntent.action)
        assertEquals("tel:112", startedIntent.dataString)
        assertTrue("112 açılırken BLE yayını DURMAMALI", advertiser.isAdvertising())
        assertEquals(0, advertiser.stopCount)
    }

    @Test
    fun cancelAndMarkSafeButtonsBothProduceSignedTombstones() {
        val advertiser = FakeBleAdvertiser()
        val gatt = FakeGattServer()
        val signer = JvmEcdsaP256Signer()
        val noopDialer = object : EmergencyDialer { override fun open112Dialer(): Boolean = true }
        val (controller, deviceKey) = buildController(advertiser, gatt, noopDialer, signer)
        val pubKey = signer.publicKeyX509()

        composeRule.setContent {
            var uiState by remember { mutableStateOf(controller.uiState) }
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                VictimSosSection(
                    state = uiState,
                    onSelectPeople = { uiState = controller.selectPeopleCount(it) },
                    onTriggerSos = { uiState = controller.triggerSos() },
                    onCall112 = { uiState = controller.open112Dialer() },
                    onCancelSos = { uiState = controller.cancelSosAndStop() },
                    onMarkSafe = { uiState = controller.markSafeAndStop() }
                )
            }
        }

        // 1) SOS başlat -> Çağrıyı Durdur -> Yardıma gerek kalmadı -> Evet, durdur -> imzalı tombstone + seq=1 + CANCELLED
        composeRule.onNodeWithContentDescription("Enkazdayım yardım çağrısı oluştur").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Çağrıyı durdur seçeneklerini aç").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Yardıma gerek kalmadı seçeneği").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Evet çağrıyı durdur").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertEquals(SosState.CANCELLED, controller.uiState.sosState)
        assertFalse("İptal sonrası yayın durmalı", advertiser.isAdvertising())
        val cancelBytes = controller.lastTombstoneBytes
        assertNotNull("İptal butonu imzalı tombstone üretmeli", cancelBytes)
        val cancelPacket = FullPacketCodec.decode(cancelBytes!!, deviceKey, JvmEcdsaP256Verifier, pubKey)
        assertTrue("İptal tombstone notu TOMBSTONE/CANCEL içermeli", cancelPacket.note.contains("TOMBSTONE:CANCELLED"))
        assertEquals(1, cancelPacket.seq)

        // 2) Yeniden SOS başlat -> Çağrıyı Durdur -> Güvendeyim -> Evet, güvendeyim -> imzalı tombstone + seq=1 + CLOSED
        composeRule.onNodeWithContentDescription("Enkazdayım yardım çağrısı oluştur").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Çağrıyı durdur seçeneklerini aç").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Güvendeyim seçeneği").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Evet güvendeyim").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertEquals(SosState.CLOSED, controller.uiState.sosState)
        assertFalse("Güvendeyim sonrası yayın durmalı", advertiser.isAdvertising())
        val safeBytes = controller.lastTombstoneBytes
        assertNotNull("Güvendeyim butonu imzalı tombstone üretmeli", safeBytes)
        val safePacket = FullPacketCodec.decode(safeBytes!!, deviceKey, JvmEcdsaP256Verifier, pubKey)
        assertTrue("Güvendeyim tombstone notu TOMBSTONE:SAFE içermeli", safePacket.note.contains("TOMBSTONE:SAFE"))
        assertEquals(1, safePacket.seq)
    }
}
