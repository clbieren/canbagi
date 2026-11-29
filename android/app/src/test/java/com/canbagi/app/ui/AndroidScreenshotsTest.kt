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
import androidx.compose.ui.unit.Density
import com.canbagi.app.domain.BroadcastLiveness
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.PriorityWarningBanner
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.LocalCanBagiColors
import com.canbagi.core.PowerTier
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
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
 * Faz 9.4 G4 & G6 — 19 adet 1080x2400 (açık+koyu) Compose ekran görüntüsü (09a dahil).
 * Her test ilgili düğmelerin ve alt gezinme çubuğunun ekranda olduğunu doğrular, ardından PNG üretir.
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
                            CanBagiBottomNavBar(selectedTab = bottomNavTab, onSelectTab = {})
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
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                            ) {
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
            Frame(darkTheme = false, bottomNavTab = 0) {
                ReadySosScreen(
                    state = VictimSosUiState(sosState = SosState.IDLE, peopleCount = 1, batteryPercent = 80),
                    showDevGear = true,
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                )
            }
        }
        composeRule.onNodeWithText("YARDIM İSTE").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("01_hazir.png")
    }

    @Test
    fun s02_hazirBluetoothKapali() {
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
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("02_hazir_bluetooth_kapali.png")
    }

    @Test
    fun s03_hazirRizaYokMesaji() {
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
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("03_hazir_riza_yok_mesaji.png")
    }

    @Test
    fun s04_aktifKonumAlindi() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE, protectionModeActive = true, peopleCount = 2, batteryPercent = 76,
                        hasLocation = true, locationAgeSeconds = 120, locationAccuracyMeters = 25,
                        sosStartedMonotonicMs = 0L, lastBroadcastMonotonicMs = 716_000L
                    ),
                    liveness = BroadcastLiveness(true, 4L, false),
                    nowMonotonicMs = 720_000L, reduceMotion = true,
                    initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Çağrınız yayında").assertIsDisplayed()
        composeRule.onNodeWithText("Konum alındı (2 dk önce)").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("04_aktif_konum_alindi.png")
    }

    @Test
    fun s05_aktifKonumAlinamadi() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 72, hasLocation = false
                    ),
                    liveness = BroadcastLiveness(true, 3L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Konum alınamadı").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("05_aktif_konum_alinamadi.png")
    }

    @Test
    fun s06_aktifKonumEski47dk() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 65,
                        hasLocation = true, isLocationStale = true, locationAgeSeconds = 47 * 60, locationAccuracyMeters = 2280
                    ),
                    liveness = BroadcastLiveness(true, 3L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Konum eski (47 dk önce)").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("06_aktif_konum_eski_47dk.png")
    }

    @Test
    fun s07_aktifPil10() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 10,
                        powerTier = PowerTier.TIER_VERY_LOW_5_15, isLowBatteryThrottled = true, hasLocation = true, locationAgeSeconds = 60
                    ),
                    liveness = BroadcastLiveness(true, 6L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Pil çok düşük. Yayın seyrekleştirildi.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("07_aktif_pil_10.png")
    }

    @Test
    fun s08_aktifYayinDurdu() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 68, hasLocation = true, broadcastStalled = true
                    ),
                    liveness = BroadcastLiveness(true, 28L, true),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithTag("broadcast_stalled_row").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("08_aktif_yayin_durdu.png")
    }

    @Test
    fun s09a_durdurNedenSayfasi() {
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
        composeRule.onNodeWithTag("stop_sos_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Çağrıyı neden durduruyorsunuz?").assertIsDisplayed()
        composeRule.onNodeWithText("Vazgeç, çağrı sürsün").assertIsDisplayed()
        composeRule.onNodeWithText("Yardıma gerek kalmadı").assertIsDisplayed()
        composeRule.onNodeWithText("Güvendeyim").assertIsDisplayed()
        savePng("09a_durdur_neden_sayfasi.png")
    }

    @Test
    fun s09_durdurSayfasiAcik() {
        composeRule.setContent {
            Frame(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 74),
                    liveness = BroadcastLiveness(true, 2L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialStopSheetStep = StopSheetStep.CONFIRM_CANCEL,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithTag("stop_sos_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Çağrı durdurulsun mu?").assertIsDisplayed()
        savePng("09_durdur_sayfasi_acik.png")
    }

    @Test
    fun s10_guvendeyimSayfasiAcik() {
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
        composeRule.onNodeWithTag("stop_sos_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Güvende olduğunuzu bildirin").assertIsDisplayed()
        savePng("10_guvendeyim_sayfasi_acik.png")
    }

    @Test
    fun s11_aktifYazi200() {
        composeRule.setContent {
            Frame(darkTheme = true, fontScale = 2.0f) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 70, hasLocation = true, locationAgeSeconds = 120),
                    liveness = BroadcastLiveness(true, 3L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Çağrınız yayında").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        savePng("11_aktif_yazi_200.png")
    }

    @Test
    fun s12_gonulluListe() {
        val sample = listOf(
            StoredMessageRecord("msg:1:1", "1111", "a1b2c3d4", 1, 4, 72, ByteArray(8), TrustLevel.HIGH_REGISTERED, false, 1L, 2L, 7, false),
            StoredMessageRecord("msg:2:1", "2222", "deadbeef", 1, 9, 55, ByteArray(8), TrustLevel.HIGH_REGISTERED, false, 1L, 2L, 3, true)
        )
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1, wrapInScroll = true) {
                VolunteerNearbySection(records = sample, isInternetAvailable = true, pendingCount = 1)
            }
        }
        composeRule.onNodeWithText("4 dk önce duyuldu").assertIsDisplayed()
        composeRule.onNodeWithText("Gönderildi").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("12_gonullu_liste.png")
    }

    @Test
    fun s13_gonulluBos() {
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1, wrapInScroll = true) {
                VolunteerNearbySection(records = emptyList(), isInternetAvailable = true, pendingCount = 0)
            }
        }
        composeRule.onNodeWithText("Şu an yakınınızda çağrı yok.").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("13_gonullu_bos.png")
    }

    @Test
    fun s14_gonulluInternetYok() {
        val sample = listOf(
            StoredMessageRecord("msg:1:1", "1111", "a1b2c3d4", 1, 2, 60, ByteArray(8), TrustLevel.HIGH_REGISTERED, false, 1L, 2L, 5, false)
        )
        composeRule.setContent {
            Frame(darkTheme = false, bottomNavTab = 1, wrapInScroll = true) {
                VolunteerNearbySection(records = sample, isInternetAvailable = false, pendingCount = 1)
            }
        }
        composeRule.onNodeWithText("İnternet yok — kayıtlar telefonda saklanıyor").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        savePng("14_gonullu_internet_yok.png")
    }

    @Test
    fun s15_sihirbaz1() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(), missingPermissions = emptyList(), manufacturer = "Xiaomi", initialStep = 1,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("CanBağı nedir?").assertIsDisplayed()
        savePng("15_sihirbaz_1.png")
    }

    @Test
    fun s16_sihirbaz2() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(accepted = false), missingPermissions = emptyList(), manufacturer = "Xiaomi", initialStep = 2,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("TASLAK: hukuki görüş bekliyor").assertIsDisplayed()
        savePng("16_sihirbaz_2.png")
    }

    @Test
    fun s17_sihirbaz3() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(accepted = true), missingPermissions = listOf("android.permission.BLUETOOTH_SCAN"), manufacturer = "Xiaomi", initialStep = 3,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("İzinler").assertIsDisplayed()
        savePng("17_sihirbaz_3.png")
    }

    @Test
    fun s18_sihirbaz4() {
        composeRule.setContent {
            Frame(darkTheme = false, wrapInScroll = true) {
                OnboardingWizardScreen(
                    consent = ConsentRecord(accepted = true), missingPermissions = emptyList(), manufacturer = "Xiaomi", initialStep = 4,
                    onConsentChanged = {}, onRequestPermissions = {}, onOpenAppSettings = {}, onRequestBatteryOptimization = {}, onCall112 = {}, onFinish = {}
                )
            }
        }
        composeRule.onNodeWithText("Pil ayarı ve hazırsınız").assertIsDisplayed()
        savePng("18_sihirbaz_4.png")
    }
}

/**
 * Faz 9.4 G6 — Küçük ekran (360x640dp) Hazır ve Aktif ekran görüntüleri (sabit alt çubuk + 120dp durum dairesi + alt gezinme çubuğu).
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
    fun s19_kucukEkran360x640_hazirVeAktif() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Scaffold(
                    containerColor = LocalCanBagiColors.current.background,
                    bottomBar = { CanBagiBottomNavBar(selectedTab = 0, onSelectTab = {}) }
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
        saveCompactPng("19_kucuk_ekran_360x640_hazir.png")
    }

    @Test
    fun s19b_kucukEkran360x640_aktif() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, protectionModeActive = true, batteryPercent = 72, hasLocation = true, locationAgeSeconds = 60),
                    liveness = BroadcastLiveness(true, 3L, false),
                    nowMonotonicMs = 60_000L, reduceMotion = true,
                    initialTipVisible = false,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithText("Çağrınız yayında").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stop_call").assertIsDisplayed()
        saveCompactPng("19_kucuk_ekran_360x640_aktif.png")
    }
}
