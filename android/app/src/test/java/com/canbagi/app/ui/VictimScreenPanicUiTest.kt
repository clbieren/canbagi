package com.canbagi.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import com.canbagi.app.domain.AdvertisingTransportMode
import com.canbagi.app.domain.BleAdvertiser
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.BroadcastLiveness
import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.EmergencyDialer
import com.canbagi.app.domain.GattServerTransport
import com.canbagi.app.domain.LocationSnapshot
import com.canbagi.app.domain.LocationSource
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.SignerProvider
import com.canbagi.app.domain.VictimSosController
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.domain.WarningBannerSelector
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Faz 9.3 T1 — Tüm ekran/düzeltme (G1–G6) ve tasarım ilkeleri tek sorumluluklu Compose JVM testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-480dpi")
class VictimScreenPanicUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val forbiddenJargon = listOf(
        "BLE", "GATT", "ACTIVE", "IDLE", "PENDING_SEND", "CANCELLED", "CLOSED",
        "advertising", "RSSI", "ADR", "seq=", "tombstone", "gözlem", "güncelleme"
    )

    private fun collectAllVisibleText(): String {
        val texts = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { texts.add(it.text) }
            node.children.forEach { walk(it) }
        }
        walk(composeRule.onRoot().fetchSemanticsNode())
        return texts.joinToString("\n")
    }

    @Test
    fun t1_g1_readyScreenShowsZeroLocationOrBroadcastText() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                ReadySosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.IDLE,
                        batteryPercent = 80,
                        hasLocation = false,
                        locationStatusNote = "Konum alınamadı"
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                )
            }
        }
        val all = collectAllVisibleText()
        assertFalse("Çağrı kapalıyken konumsuz/konum uyarısı görünmemeli:\n$all", all.contains("Konum"))
        assertFalse("Çağrı kapalıyken yayınlanıyor metni görünmemeli:\n$all", all.contains("yayınlanıyor"))
        assertTrue(all.contains("YARDIM İSTE"))
        assertTrue(all.contains("Enkazdayım"))
    }

    @Test
    fun t1_g2_realBroadcastLivenessNeverFakes5SecAndDetectsStall() {
        var advActive = true
        var lastSuccess: Long? = null
        val fakeAdv = object : BleAdvertiser {
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean = advActive
            override fun stopAdvertising() { advActive = false }
            override fun isAdvertising(): Boolean = advActive
            override fun lastSuccessMonotonicMs(): Long? = lastSuccess
        }
        var nowMs = 10_000L
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 3 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = fakeAdv,
            gattServer = object : GattServerTransport {
                override fun startServer(fullPacketProvider: () -> ByteArray?) = true
                override fun stopServer() {}
                override fun isRunning() = false
            },
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            },
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            consentProvider = { true }
        )

        // Hiç yayın başlamadan önce: secondsSinceLastSuccess null olmalı (asla "5 sn önce" değil!)
        val idleLive = ctrl.evaluateBroadcastLiveness(nowMs)
        assertFalse("Yayın hiç başlamadan hasEverBroadcast false olmalı", idleLive.hasEverBroadcast)
        assertNull("Yayın başlamadan son yayın süresi null olmalı (sahte '5 sn önce' üretilmemeli)", idleLive.secondsSinceLastSuccess)

        // Yayın başlar (t=10s) -> t=14s ve t=30s'de yalnızca doğrulanabilir işaret yoksa stalled=false (Faz 12.1 G2)
        lastSuccess = 10_000L
        ctrl.triggerSos()
        nowMs = 14_000L
        val liveOk = ctrl.evaluateBroadcastLiveness(nowMs)
        assertTrue("Gerçek yayın başladıktan sonra hasEverBroadcast true olmalı", liveOk.hasEverBroadcast)
        assertEquals("Yayın süresi farkı gerçek zaman (4 sn) olmalı", 4L, liveOk.secondsSinceLastSuccess)
        assertFalse("4 sn farkında yayın durmuş (stalled) sayılmamalı", liveOk.isStalled)

        // t=30s'de (20 sn sonra) hâlâ aktifken zamana bağlı sahte stall olmamalı; yalnızca BT kapanınca stall olmalı
        nowMs = 30_000L
        assertFalse("Aktif yayın zamana bağlı sahte stall üretmemeli", ctrl.evaluateBroadcastLiveness(nowMs, bluetoothEnabled = true).isStalled)
        assertTrue("Bluetooth kapanınca yayın durmuş sayılmalı", ctrl.evaluateBroadcastLiveness(nowMs, bluetoothEnabled = false).isStalled)
    }

    @Test
    fun t1_g5_activeStatusCircleIsNonClickableAndBlocksSecondSos() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 76),
                    liveness = BroadcastLiveness(true, 2L, false),
                    nowMonotonicMs = 12_000L,
                    reduceMotion = true,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        val circleNode = composeRule.onNodeWithTag("active_status_circle").fetchSemanticsNode()
        assertNull(
            "Aktif durum dairesi tıklanamaz olmalı (ikinci SOS başlatılamaz)",
            circleNode.config.getOrNull(SemanticsActions.OnClick)
        )
    }

    @Test
    fun t1_g3_stopBottomSheetHasDominantVazgecOnTopAndPreventsAccidentalStop() {
        var cancelled = 0
        var safe = 0
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 70),
                    liveness = BroadcastLiveness(true, 3L, false),
                    nowMonotonicMs = 10_000L,
                    reduceMotion = true,
                    onCall112 = {},
                    onCancelSos = { cancelled++ },
                    onMarkSafe = { safe++ },
                    onRestartBroadcast = {}
                )
            }
        }

        // Çağrıyı Durdur -> sayfa açılır, yayın henüz durmaz (sabit alt çubukta olduğu için kaydırma gerekmez)
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed().performClick()
        assertEquals(0, cancelled)
        composeRule.onNodeWithTag("stop_sos_bottom_sheet").assertIsDisplayed()

        // "Vazgeç, çağrı sürsün" EN ÜSTTE ve BASKIN olmalı
        val keepTop = composeRule.onNodeWithTag("sheet_primary_keep_running").getUnclippedBoundsInRoot().top
        val cancelOptTop = composeRule.onNodeWithContentDescription("Yardıma gerek kalmadı seçeneği").getUnclippedBoundsInRoot().top
        assertTrue("Vazgeç düğmesi iptal seçeneğinin ÜSTÜNDE ve baskın olmalı", keepTop < cancelOptTop)

        // Yardıma gerek kalmadı -> onay sayfası -> Evet, durdur
        composeRule.onNodeWithContentDescription("Yardıma gerek kalmadı seçeneği").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("İkinci onay verilmeden yayın durmamalı", 0, cancelled)
        assertTrue("CONFIRM_CANCEL başlığı görünmeli", collectAllVisibleText().contains("Çağrı durdurulsun mu?"))
        composeRule.onNodeWithContentDescription("Evet çağrıyı durdur").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals(1, cancelled)
        assertEquals(0, safe)
    }

    @Test
    fun t1_g6_noRawEnumsOrJargonInActiveVolunteerAndWizardScreens() {
        val sample = listOf(
            StoredMessageRecord(
                key = "msg:abc:1", messageIdHex = "abc", kisaIdHex = "a1b2c3d4", seq = 1,
                ageMinutes = 4, batteryPercent = 70, payloadBytes = ByteArray(8),
                trustLevel = TrustLevel.HIGH_REGISTERED, isTombstone = false,
                firstSeenMs = 1L, lastUpdatedMs = 2L, sightingCount = 7, uploadedToServer = false
            )
        )
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Box(modifier = Modifier.height(800.dp)) {
                        ActiveSosScreen(
                            state = VictimSosUiState(
                                sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 76,
                                hasLocation = true, locationAgeSeconds = 120, locationAccuracyMeters = 25
                            ),
                            liveness = BroadcastLiveness(true, 4L, false),
                            nowMonotonicMs = 720_000L,
                            reduceMotion = true,
                            onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                        )
                    }
                    VolunteerNearbySection(records = sample, isInternetAvailable = true, pendingCount = 1)
                    OnboardingWizardScreen(
                        consent = ConsentRecord(accepted = false),
                        missingPermissions = emptyList(),
                        manufacturer = "Samsung",
                        initialStep = 2,
                        onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {},
                        onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                    )
                }
            }
        }
        // Sihirbaz ayrıntı metnini de aç ki RSSI/ADR-016 kontrol edilsin
        composeRule.onNodeWithContentDescription("Ayrıntılı aydınlatma metnini aç").performScrollTo().performClick()
        val all = collectAllVisibleText()
        for (tok in forbiddenJargon) {
            assertFalse("UI ve sihirbazda yasak terim/ham enum ('$tok') bulunmamalı:\n$all", all.contains(tok))
        }
        assertTrue("Gönüllüde '7 kez duyuldu' yazmalı", all.contains("7 kez duyuldu"))
        assertTrue("Sihirbazda 'sinyal gücü' yazmalı", all.contains("sinyal gücü"))
    }

    @Test
    fun t1_reduceMotionMarksStaticRingAndAllTouchTargetsAtLeast56dp() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Box(modifier = Modifier.height(800.dp)) {
                        ReadySosScreen(
                            state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 80),
                            onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                        )
                    }
                    Box(modifier = Modifier.height(800.dp)) {
                        ActiveSosScreen(
                            state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 70),
                            liveness = BroadcastLiveness(true, 2L, false),
                            nowMonotonicMs = 10_000L,
                            reduceMotion = true,
                            onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                        )
                    }
                }
            }
        }
        // Reduce-motion doğrulaması
        composeRule.onNodeWithContentDescription("Yayın aktif durum halkası sabit").assertExists()

        // Dokunma hedefleri >= 56dp ve ana SOS dairesi >= 240dp
        val sosBounds = composeRule.onNodeWithTag("sos_main_circle_button").getUnclippedBoundsInRoot()
        assertTrue(
            "Ana SOS düğmesi normal ekranda 240dp olmalı (mevcut=${sosBounds.bottom - sosBounds.top})",
            (sosBounds.bottom - sosBounds.top) >= 239.5.dp
        )

        val chip1 = composeRule.onNodeWithContentDescription("1 kişi seç").getUnclippedBoundsInRoot()
        assertTrue(
            "Kişi seçici >= 56dp olmalı (mevcut=${chip1.bottom - chip1.top})",
            (chip1.bottom - chip1.top) >= 55.5.dp
        )

        val stopBtn = composeRule.onNodeWithTag("btn_stop_call").getUnclippedBoundsInRoot()
        assertTrue(
            "Çağrıyı Durdur düğmesi >= 56dp olmalı (mevcut=${stopBtn.bottom - stopBtn.top})",
            (stopBtn.bottom - stopBtn.top) >= 55.5.dp
        )
    }

    @Test
    fun t1_g5b_reduceMotionControlsRealPulseAlphaAnimationOverTime() {
        composeRule.mainClock.autoAdvance = false
        var reduceMotion by mutableStateOf(false)
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 70),
                    liveness = BroadcastLiveness(true, 2L, false),
                    nowMonotonicMs = 10_000L,
                    reduceMotion = reduceMotion,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val alphaOffStart = composeRule.onNodeWithTag("active_pulse_ring")
            .fetchSemanticsNode().config.getOrNull(PulseAlphaSemanticsKey)
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.mainClock.advanceTimeByFrame()
        val alphaOffLater = composeRule.onNodeWithTag("active_pulse_ring")
            .fetchSemanticsNode().config.getOrNull(PulseAlphaSemanticsKey)
        assertTrue(
            "reduceMotion=false iken gerçek nabız alpha değeri 1 sn içinde değişmeli (başlangıç=$alphaOffStart, 1sn=$alphaOffLater)",
            alphaOffStart != null && alphaOffLater != null && abs(alphaOffLater - alphaOffStart) > 0.05f
        )

        reduceMotion = true
        composeRule.mainClock.advanceTimeByFrame()
        val alphaOnStart = composeRule.onNodeWithTag("active_pulse_ring")
            .fetchSemanticsNode().config.getOrNull(PulseAlphaSemanticsKey)
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.mainClock.advanceTimeByFrame()
        val alphaOnLater = composeRule.onNodeWithTag("active_pulse_ring")
            .fetchSemanticsNode().config.getOrNull(PulseAlphaSemanticsKey)
        assertTrue(
            "reduceMotion=true iken gerçek nabız alpha değeri 1 sn boyunca sabit kalmalı (başlangıç=$alphaOnStart, 1sn=$alphaOnLater)",
            alphaOnStart != null && alphaOnLater != null && abs(alphaOnLater - alphaOnStart) < 0.001f
        )
    }

    @Test
    fun t1_g4_warningBannerPriorityAndNoConsentBannerShownOnAttempt() {
        // Öncelik: rıza > Bluetooth > izin > konum servisi (aynı anda EN FAZLA 1)
        val b1 = WarningBannerSelector.select(false, true, false, listOf("p1"), false, true)
        assertEquals(PriorityBannerKind.NO_CONSENT, b1?.kind)
        assertTrue(b1!!.message.contains("önce izin vermelisiniz"))

        val b2 = WarningBannerSelector.select(true, false, false, listOf("p1"), false, true)
        assertEquals(PriorityBannerKind.BLUETOOTH_OFF, b2?.kind)

        val b3 = WarningBannerSelector.select(true, false, true, listOf("p1"), false, true)
        assertEquals(PriorityBannerKind.MISSING_PERMISSIONS, b3?.kind)

        val b4 = WarningBannerSelector.select(true, false, true, emptyList(), false, true)
        assertEquals(PriorityBannerKind.LOCATION_OFF, b4?.kind)

        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                ReadySosScreen(
                    state = VictimSosUiState(sosState = SosState.IDLE, consentBlockedAttempt = true),
                    warningBanner = b1,
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                )
            }
        }
        composeRule.onNodeWithTag("priority_warning_banner").assertIsDisplayed()
        composeRule.onNodeWithText(b1.message).assertIsDisplayed()
    }
}
