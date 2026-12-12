package com.canbagi.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.BroadcastLiveness
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.FollowIndicatorState
import com.canbagi.app.domain.FollowSignalUiState
import com.canbagi.app.domain.NearbyCallItem
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.PriorityWarningBanner
import com.canbagi.app.domain.SignalStrengthLevel
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.LocalCanBagiColors
import com.canbagi.core.SosState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Faz 10 G6 — 19 adet 1080x2400 (01..19) + 3 adet 360x640 (20..22) = 22 PNG ekran görüntüsü.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-480dpi")
class AndroidScreenshotsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val outputDir: File by lazy {
        val repoRoot = File(System.getProperty("user.dir") ?: ".").parentFile?.parentFile ?: File(".")
        File(repoRoot, "docs/screens/android").apply { mkdirs() }
    }

    @Composable
    private fun Frame(
        darkTheme: Boolean,
        fontScale: Float = 1.0f,
        bottomNavTab: Int? = null,
        nearbyBadgeCount: Int = 0,
        wrapInScroll: Boolean = false,
        content: @Composable () -> Unit
    ) {
        val base = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
            CanBagiTheme(darkTheme = darkTheme) {
                Scaffold(
                    containerColor = LocalCanBagiColors.current.background,
                    bottomBar = {
                        if (bottomNavTab != null) {
                            CanBagiBottomNavBar(
                                selectedTab = bottomNavTab,
                                nearbyBadgeCount = nearbyBadgeCount,
                                onSelectTab = {}
                            )
                        }
                    }
                ) { inner ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(inner)
                            .consumeWindowInsets(inner)
                            .background(LocalCanBagiColors.current.background)
                    ) {
                        if (wrapInScroll) {
                            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                content()
                            }
                        } else {
                            content()
                        }
                    }
                }
            }
        }
    }

    private fun savePng(name: String, expectedW: Int = 1080, expectedH: Int = 2400) {
        composeRule.waitForIdle()
        val rootView = composeRule.activity.window.decorView
        val bmp = Bitmap.createBitmap(rootView.width.coerceAtLeast(expectedW), rootView.height.coerceAtLeast(expectedH), Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(bmp))
        assertEquals(expectedW, bmp.width)
        assertEquals(expectedH, bmp.height)
        val out = File(outputDir, name)
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.exists() && out.length() > 1_000L)
    }

    @Test
    fun s01_hazir() {
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 0, nearbyBadgeCount = 2) {
                ReadySosScreen(
                    state = VictimSosUiState(sosState = SosState.IDLE, peopleCount = 1, batteryPercent = 80),
                    showDevGear = true,
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                )
            }
        }
        composeRule.onNodeWithText("YARDIM İSTE").assertIsDisplayed()
        composeRule.onNodeWithTag("people_segmented_selector").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("nearby_tab_badge", useUnmergedTree = true).assertIsDisplayed()
        savePng("01_hazir.png")
    }

    @Test
    fun s02_hazirUyari() {
        val banner = PriorityWarningBanner(PriorityBannerKind.BLUETOOTH_OFF, "Bluetooth kapalı. Çağrı duyulamaz.", "Bluetooth'u Aç")
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 0) {
                ReadySosScreen(
                    state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 78),
                    warningBanner = banner,
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                )
            }
        }
        composeRule.onNodeWithText("Bluetooth kapalı. Çağrı duyulamaz.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        savePng("02_hazir_uyari.png")
    }

    @Test
    fun s03_hazirRizaYok() {
        val banner = PriorityWarningBanner(PriorityBannerKind.NO_CONSENT, "Çağrı için önce izin vermelisiniz. Şimdilik yalnızca 112'yi arayabilirsiniz.", "İzin Ver")
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 0) {
                ReadySosScreen(
                    state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 80, consentBlockedAttempt = true),
                    warningBanner = banner,
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                )
            }
        }
        composeRule.onNodeWithTag("priority_warning_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        savePng("03_hazir_riza_yok.png")
    }

    @Test
    fun s04_aktif() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE, protectionModeActive = true, peopleCount = 2, batteryPercent = 76,
                        hasLocation = true, locationAgeSeconds = 120, locationAccuracyMeters = 25,
                        sosStartedMonotonicMs = 0L, lastBroadcastMonotonicMs = 716_000L
                    ),
                    liveness = BroadcastLiveness(true, 4L, false),
                    nowMonotonicMs = 720_000L, reduceMotion = true, initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Çağrınız yayında").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("04_aktif.png")
    }

    @Test
    fun s05_aktifKonumYok() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 72, hasLocation = false),
                    liveness = BroadcastLiveness(true, 3L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true, initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Konum alınamadı").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("05_aktif_konum_yok.png")
    }

    @Test
    fun s06_aktifYayinDurdu() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 68, hasLocation = true, broadcastStalled = true),
                    liveness = BroadcastLiveness(true, 28L, true),
                    nowMonotonicMs = 60_000L, reduceMotion = true, initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithTag("broadcast_stalled_row").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("06_aktif_yayin_durdu.png")
    }

    @Test
    fun s07_durdurSayfasi() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 74),
                    liveness = BroadcastLiveness(true, 2L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialStopSheetStep = StopSheetStep.WHY_STOP,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithTag("sheet_grabber").assertIsDisplayed()
        composeRule.onNodeWithText("Çağrıyı neden durduruyorsunuz?").assertIsDisplayed()
        savePng("07_durdur_sayfasi.png")
    }

    @Test
    fun s08_guvendeyimSayfasi() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 74),
                    liveness = BroadcastLiveness(true, 2L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialStopSheetStep = StopSheetStep.CONFIRM_SAFE,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithTag("sheet_grabber").assertIsDisplayed()
        composeRule.onNodeWithText("Güvende olduğunuzu bildirin").assertIsDisplayed()
        savePng("08_guvendeyim_sayfasi.png")
    }

    @Test
    fun s09_cevremdeListe() {
        val items = listOf(
            NearbyCallItem("c1", "a1b2c3d4", ageMinutes = 4, sightingCount = 7, peopleCount = 2, rssiDbm = -56, uploadedToServer = false),
            NearbyCallItem("c2", "deadbeef", ageMinutes = 9, sightingCount = 3, peopleCount = 1, rssiDbm = -74, uploadedToServer = true),
            NearbyCallItem("c3", "00112233", ageMinutes = 34, sightingCount = 2, peopleCount = 1, rssiDbm = -88, uploadedToServer = true)
        )
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1) {
                NearbyAroundMeScreen(items = items, isInternetAvailable = true, pendingCount = 1)
            }
        }
        composeRule.onNodeWithTag("nearby_large_title").assertIsDisplayed()
        composeRule.onNodeWithText("3 çağrı duyuluyor").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("09_cevremde_liste.png")
    }

    @Test
    fun s10_cevremdeBos() {
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1) {
                NearbyAroundMeScreen(items = emptyList(), isInternetAvailable = true, pendingCount = 0)
            }
        }
        composeRule.onNodeWithText("Şu an yakınınızda çağrı yok.").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("10_cevremde_bos.png")
    }

    @Test
    fun s11_cevremdeBtKapali() {
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1) {
                NearbyAroundMeScreen(items = emptyList(), isInternetAvailable = false, pendingCount = 0, bluetoothEnabled = false)
            }
        }
        composeRule.onNodeWithText("Bluetooth kapalı").assertIsDisplayed()
        composeRule.onNodeWithTag("nearby_btn_open_bt").assertIsDisplayed()
        savePng("11_cevremde_bt_kapali.png")
    }

    @Test
    fun s12_araIsiniyor() {
        composeRule.setContent {
            Frame(darkTheme = false) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "4 dk önce duyuldu · 2 kişi", FollowIndicatorState.WARMING, SignalStrengthLevel.STRONG, secondsSinceLastSeen = 2L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Isınıyor").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        savePng("12_ara_isiniyor.png")
    }

    @Test
    fun s13_araSoguyor() {
        composeRule.setContent {
            Frame(darkTheme = false) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "4 dk önce duyuldu · 2 kişi", FollowIndicatorState.COOLING, SignalStrengthLevel.MEDIUM, secondsSinceLastSeen = 3L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Soğuyor").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        savePng("13_ara_soguyor.png")
    }

    @Test
    fun s14_araSinyalYok() {
        composeRule.setContent {
            Frame(darkTheme = false) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "4 dk önce duyuldu · 2 kişi", FollowIndicatorState.NO_SIGNAL, SignalStrengthLevel.WEAK, secondsSinceLastSeen = 9L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Sinyal yok").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        savePng("14_ara_sinyal_yok.png")
    }

    @Test
    fun s15_araYazi200() {
        composeRule.setContent {
            Frame(darkTheme = false, fontScale = 2.0f) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "4 dk önce duyuldu · 2 kişi", FollowIndicatorState.WARMING, SignalStrengthLevel.STRONG, secondsSinceLastSeen = 2L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Isınıyor").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_follow_back").assertIsDisplayed()
        savePng("15_ara_yazi_200.png")
    }

    @Test
    fun s16_sihirbaz1() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(), missingPermissions = emptyList(), manufacturer = "Xiaomi", initialStep = 1,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("CanBağı nedir?").assertIsDisplayed()
        savePng("16_sihirbaz_1.png")
    }

    @Test
    fun s17_sihirbaz2() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(accepted = false), missingPermissions = emptyList(), manufacturer = "Xiaomi", initialStep = 2,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("TASLAK: hukuki görüş bekliyor").assertIsDisplayed()
        savePng("17_sihirbaz_2.png")
    }

    @Test
    fun s18_sihirbaz3() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(accepted = true), missingPermissions = listOf("android.permission.BLUETOOTH_SCAN"), manufacturer = "Xiaomi", initialStep = 3,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("İzinler").assertIsDisplayed()
        savePng("18_sihirbaz_3.png")
    }

    @Test
    fun s19_sihirbaz4() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(accepted = true), missingPermissions = emptyList(), manufacturer = "Xiaomi", initialStep = 4,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("Pil ayarı ve hazırsınız").assertIsDisplayed()
        savePng("19_sihirbaz_4.png")
    }

    @Test
    fun s23_araOlculuyorAcik() {
        composeRule.setContent {
            Frame(darkTheme = false) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "0 dk önce duyuldu · 2 kişi", FollowIndicatorState.MEASURING, SignalStrengthLevel.MEDIUM, secondsSinceLastSeen = 1L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Ölçülüyor").assertIsDisplayed()
        savePng("23_ara_olculuyor_acik.png")
    }

    @Test
    fun s24_araSinyalYokKoyu() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "0 dk önce duyuldu", FollowIndicatorState.NO_SIGNAL, SignalStrengthLevel.WEAK, secondsSinceLastSeen = null),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Sinyal yok").assertIsDisplayed()
        savePng("24_ara_sinyal_yok_koyu.png")
    }

    @Test
    fun s25_araIsiniyorKoyu() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "0 dk önce duyuldu · 2 kişi", FollowIndicatorState.WARMING, SignalStrengthLevel.STRONG, secondsSinceLastSeen = 2L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Isınıyor").assertIsDisplayed()
        savePng("25_ara_isiniyor_koyu.png")
    }

    @Test
    fun s26_araSoguyorKoyu() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "0 dk önce duyuldu · 2 kişi", FollowIndicatorState.COOLING, SignalStrengthLevel.MEDIUM, secondsSinceLastSeen = 4L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Soğuyor").assertIsDisplayed()
        savePng("26_ara_soguyor_koyu.png")
    }

    @Test
    fun s27_araOlculuyorKoyu() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "0 dk önce duyuldu · 2 kişi", FollowIndicatorState.MEASURING, SignalStrengthLevel.MEDIUM, secondsSinceLastSeen = 1L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Ölçülüyor").assertIsDisplayed()
        savePng("27_ara_olculuyor_koyu.png")
    }

    @Test
    fun s28_araAyniKoyu() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "0 dk önce duyuldu · 2 kişi", FollowIndicatorState.STEADY, SignalStrengthLevel.STRONG, secondsSinceLastSeen = 3L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Aynı").assertIsDisplayed()
        savePng("28_ara_ayni_koyu.png")
    }

    @Test
    fun s29_cevremdeAktarilanAcik() {
        val items = listOf(
            NearbyCallItem("d1", "a1b2c3d4", ageMinutes = 3, sightingCount = 5, peopleCount = 2, rssiDbm = -60, uploadedToServer = false, isRelayed = false),
            NearbyCallItem("r1", "deadbeef", ageMinutes = 8, sightingCount = 1, peopleCount = 3, rssiDbm = null, uploadedToServer = false, isRelayed = true, carrierIdHash = "b1b2")
        )
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1) {
                NearbyAroundMeScreen(items = items, isInternetAvailable = false, pendingCount = 2)
            }
        }
        composeRule.onNodeWithTag("nearby_summary_relayed_line").assertIsDisplayed()
        composeRule.onNodeWithText("Aktarılan · 8 dk önce").assertIsDisplayed()
        savePng("29_cevremde_aktarilan_acik.png")
    }

    @Test
    fun s30_cevremdeAktarilanKoyu() {
        val items = listOf(
            NearbyCallItem("d1", "a1b2c3d4", ageMinutes = 3, sightingCount = 5, peopleCount = 2, rssiDbm = -60, uploadedToServer = false, isRelayed = false),
            NearbyCallItem("r1", "deadbeef", ageMinutes = 8, sightingCount = 1, peopleCount = 3, rssiDbm = null, uploadedToServer = false, isRelayed = true, carrierIdHash = "b1b2")
        )
        composeRule.setContent {
            Frame(darkTheme = true, bottomNavTab = 1) {
                NearbyAroundMeScreen(items = items, isInternetAvailable = false, pendingCount = 2)
            }
        }
        composeRule.onNodeWithTag("nearby_summary_relayed_line").assertIsDisplayed()
        savePng("30_cevremde_aktarilan_koyu.png")
    }

    @Test
    fun s31_aktarilanBilgiSayfasi() {
        val items = listOf(
            NearbyCallItem("r1", "deadbeef", ageMinutes = 8, sightingCount = 1, peopleCount = 3, rssiDbm = null, uploadedToServer = false, isRelayed = true)
        )
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1) {
                NearbyAroundMeScreen(items = items, isInternetAvailable = false, pendingCount = 1)
            }
        }
        composeRule.onNodeWithTag("nearby_call_row_r1").performClick()
        composeRule.onNodeWithTag("relayed_follow_info_sheet").assertIsDisplayed()
        savePng("31_aktarilan_bilgi_sayfasi.png")
    }

    @Test
    fun s32_ayarlarAktarim() {
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 0) {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    RelaySettingsSection(
                        relayEnabled = true,
                        carrierState = com.canbagi.app.domain.CarrierBeaconState(
                            isActive = true,
                            multiAdvSupported = true,
                            reasonCode = "AKTIF",
                            userStatusText = "Taşıyıcı yayını: açık (1 kayıt)"
                        ),
                        onToggleRelay = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("relay_settings_card").assertIsDisplayed()
        savePng("32_ayarlar_aktarim.png")
    }
}

/**
 * Faz 10 G6 — Küçük ekran (360x640dp): 20_kucuk_ekran_hazir, 21_kucuk_ekran_cevremde, 22_kucuk_ekran_ara.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-320dpi")
class CompactScreenScreenshotsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val outputDir: File by lazy {
        val repoRoot = File(System.getProperty("user.dir") ?: ".").parentFile?.parentFile ?: File(".")
        File(repoRoot, "docs/screens/android").apply { mkdirs() }
    }

    private fun saveCompactPng(name: String) {
        composeRule.waitForIdle()
        val rootView = composeRule.activity.window.decorView
        val bmp = Bitmap.createBitmap(rootView.width.coerceAtLeast(720), rootView.height.coerceAtLeast(1280), Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(bmp))
        val out = File(outputDir, name)
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.exists() && out.length() > 1_000L)
    }

    @Test
    fun s20_kucukEkranHazir() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Scaffold(
                    containerColor = LocalCanBagiColors.current.background,
                    bottomBar = { CanBagiBottomNavBar(selectedTab = 0, nearbyBadgeCount = 1, onSelectTab = {}) }
                ) { inner ->
                    Box(modifier = Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
                        ReadySosScreen(
                            state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 80),
                            onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("YARDIM İSTE").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        saveCompactPng("20_kucuk_ekran_hazir.png")
    }

    @Test
    fun s21_kucukEkranCevremde() {
        val items = listOf(
            NearbyCallItem("c1", "a1b2c3d4", ageMinutes = 4, sightingCount = 7, peopleCount = 2, rssiDbm = -58, uploadedToServer = false)
        )
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Scaffold(
                    containerColor = LocalCanBagiColors.current.background,
                    bottomBar = { CanBagiBottomNavBar(selectedTab = 1, onSelectTab = {}) }
                ) { inner ->
                    Box(modifier = Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
                        NearbyAroundMeScreen(items = items, isInternetAvailable = false, pendingCount = 1)
                    }
                }
            }
        }
        composeRule.onNodeWithTag("nearby_large_title").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        saveCompactPng("21_kucuk_ekran_cevremde.png")
    }

    @Test
    fun s22_kucukEkranAra() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState("a1b2c3", "4 dk önce duyuldu · 2 kişi", FollowIndicatorState.WARMING, SignalStrengthLevel.STRONG, secondsSinceLastSeen = 2L),
                    onCall112 = {}, onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("Isınıyor").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_follow_back").assertIsDisplayed()
        saveCompactPng("22_kucuk_ekran_ara.png")
    }

    @Test
    fun s33_kucukEkranAktarilan() {
        val items = listOf(
            NearbyCallItem("d1", "a1b2c3d4", ageMinutes = 2, sightingCount = 4, peopleCount = 1, rssiDbm = -64, isRelayed = false),
            NearbyCallItem("r1", "deadbeef", ageMinutes = 6, sightingCount = 1, peopleCount = 2, rssiDbm = null, isRelayed = true)
        )
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Scaffold(
                    containerColor = LocalCanBagiColors.current.background,
                    bottomBar = { CanBagiBottomNavBar(selectedTab = 1, onSelectTab = {}) }
                ) { inner ->
                    Box(modifier = Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
                        NearbyAroundMeScreen(items = items, isInternetAvailable = false, pendingCount = 2)
                    }
                }
            }
        }
        composeRule.onNodeWithText("+1 aktarılan").assertIsDisplayed()
        saveCompactPng("33_kucuk_ekran_aktarilan_360x640.png")
    }
}
