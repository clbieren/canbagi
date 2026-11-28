package com.canbagi.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.AdvertisingTransportMode
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.PrerequisiteChecker
import com.canbagi.app.domain.SessionSummary
import com.canbagi.app.domain.VictimSosUiState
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
 * Faz 9.1 Görev 3 — 10 Compose ekran görüntüsü (1080x2400, açık tema, Robolectric NATIVE).
 * Çıktı dizini: docs/screens/android/
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-480dpi")
class AndroidScreenshotsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val outputDir: File by lazy {
        // Çalışma dizini android/app -> iki üst dizin repo kökü
        val repoRoot = File(System.getProperty("user.dir") ?: ".").parentFile?.parentFile ?: File(".")
        File(repoRoot, "docs/screens/android").apply { mkdirs() }
    }

    @Composable
    private fun ScreenFrame(fontScale: Float = 1.0f, content: @Composable () -> Unit) {
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = fontScale)) {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFFB71C1C),
                    onPrimary = Color.White,
                    background = Color(0xFFFAFAFA),
                    surface = Color.White,
                    onSurface = Color(0xFF111111)
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFFFAFAFA))
                        .padding(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        content()
                    }
                }
            }
        }
    }

    private fun saveScreenshot(filename: String) {
        composeRule.waitForIdle()
        val rootView = composeRule.activity.window.decorView
        val w = rootView.width.coerceAtLeast(1080)
        val h = rootView.height.coerceAtLeast(2400)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        rootView.draw(canvas)
        assertEquals("Genişlik 1080 px olmalı", 1080, bmp.width)
        assertEquals("Yükseklik 2400 px olmalı", 2400, bmp.height)
        val out = File(outputDir, filename)
        FileOutputStream(out).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("PNG dosyası oluşturulmalı: ${out.absolutePath}", out.exists() && out.length() > 1_000L)
    }

    @Test
    fun a_wizardConsentScreen() {
        composeRule.setContent {
            ScreenFrame {
                OnboardingWizardScreen(
                    consent = ConsentRecord(accepted = false),
                    missingPermissions = listOf("android.permission.BLUETOOTH_SCAN"),
                    manufacturer = "Xiaomi",
                    deviceRegLabel = "cihaz: kayıtsız (yerel mod)",
                    onConsentChanged = {},
                    onRequestPermissions = {},
                    onOpenAppSettings = {},
                    onRequestBatteryOptimization = {},
                    onCall112 = {},
                    onFinish = {}
                )
            }
        }
        composeRule.onNodeWithContentDescription("Sonraki adım").performClick()
        saveScreenshot("a_wizard_consent.png")
    }

    @Test
    fun b_sosIdle() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(sosState = SosState.IDLE, peopleCount = 1, batteryPercent = 82),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                )
            }
        }
        saveScreenshot("b_sos_idle.png")
    }

    @Test
    fun c_sosActive() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 2,
                        batteryPercent = 76,
                        protectionModeActive = true,
                        advertisingMode = AdvertisingTransportMode.LEGACY_1M_ONLY,
                        statusNote = "BLE SOS yayını aktif (TEST)"
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                )
            }
        }
        saveScreenshot("c_sos_active.png")
    }

    @Test
    fun d_noConsentBlocked() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.IDLE,
                        peopleCount = 1,
                        batteryPercent = 80,
                        protectionModeActive = false,
                        statusNote = "Açık rıza olmadan SOS yayını başlatılamaz. Yalnızca 112 düğmesi çalışır."
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                )
            }
        }
        saveScreenshot("d_no_consent.png")
    }

    @Test
    fun e_bluetoothOff() {
        val status = PrerequisiteChecker.evaluate(false, emptyList(), true, true)
        composeRule.setContent {
            ScreenFrame {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(status.message, color = Color(0xFFE65100), fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                            Text(status.buttonLabel ?: "Bluetooth'u Aç")
                        }
                    }
                }
                VictimSosSection(
                    state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 65, statusNote = "Bluetooth kapalı"),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                )
            }
        }
        saveScreenshot("e_bluetooth_off.png")
    }

    @Test
    fun f_battery10Percent() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 1,
                        batteryPercent = 10,
                        protectionModeActive = true,
                        statusNote = "Düşük pil (%10) — uzun aralıklı BLE SOS yayını aktif"
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                )
            }
        }
        saveScreenshot("f_battery_10.png")
    }

    @Test
    fun g_fontScale200Percent() {
        composeRule.setContent {
            ScreenFrame(fontScale = 2.0f) {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 2,
                        batteryPercent = 70,
                        protectionModeActive = true,
                        statusNote = "BLE SOS yayını aktif"
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                )
            }
        }
        saveScreenshot("g_font_scale_200.png")
    }

    @Test
    fun h_call112ButtonView() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 1,
                        batteryPercent = 80,
                        protectionModeActive = true,
                        dialerOpenedCount = 1,
                        statusNote = "112 telefon ekranı açıldı; BLE yayını paralel sürüyor"
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                )
            }
        }
        saveScreenshot("h_call_112_button.png")
    }

    @Test
    fun i_volunteerTwoStatusBadges() {
        val sampleRecords = listOf(
            StoredMessageRecord(
                key = "msg:a1b2c3d4:1",
                messageIdHex = "a1b2c3d4e5f60001",
                kisaIdHex = "a1b2c3d4",
                seq = 1,
                ageMinutes = 2,
                batteryPercent = 74,
                payloadBytes = ByteArray(24),
                trustLevel = TrustLevel.HIGH_REGISTERED,
                isTombstone = false,
                firstSeenMs = 1_000L,
                lastUpdatedMs = 2_000L,
                sightingCount = 4,
                uploadedToServer = false
            ),
            StoredMessageRecord(
                key = "msg:deadbeef:2",
                messageIdHex = "deadbeef12345678",
                kisaIdHex = "deadbeef",
                seq = 2,
                ageMinutes = 5,
                batteryPercent = 52,
                payloadBytes = ByteArray(24),
                trustLevel = TrustLevel.HIGH_REGISTERED,
                isTombstone = false,
                firstSeenMs = 500L,
                lastUpdatedMs = 1_500L,
                sightingCount = 7,
                uploadedToServer = true
            )
        )
        composeRule.setContent {
            ScreenFrame {
                VolunteerNearbySection(records = sampleRecords)
            }
        }
        saveScreenshot("i_volunteer_two_badges.png")
    }

    @Test
    fun j_sessionReportScreen() {
        val summary = SessionSummary(
            totalEvents = 42,
            advDurationMs = 600_000L,
            totalCaptures = 18,
            longestSilenceMs = 12_400L,
            avgRssiDbm = -68,
            gattAttempts = 10,
            gattSuccesses = 9,
            gattSuccessPercent = 90,
            gattErr133Count = 1,
            uploadSuccessCount = 2,
            uploadFailureCount = 0,
            processRestartCount = 1,
            powerTierCounts = mapOf("TIER_HIGH_50_PLUS" to 12, "TIER_MED_20_50" to 3)
        )
        composeRule.setContent {
            ScreenFrame {
                SessionReportSection(
                    deviceSummaryLine = "Cihaz: TestModel (API 34) · ExtAdv=EVET · CodedPHY=HAYIR",
                    sessionSummary = summary,
                    onRefreshSummary = {},
                    onShareReport = {}
                )
            }
        }
        saveScreenshot("j_session_report.png")
    }

    @Test
    fun k_sosActiveWithLocation() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 2,
                        batteryPercent = 76,
                        protectionModeActive = true,
                        hasLocation = true,
                        locationAccuracyMeters = 25,
                        locationAgeSeconds = 120,
                        sosStartedMonotonicMs = 0L,
                        lastBroadcastMonotonicMs = 715_000L
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {},
                    nowMonotonicMs = 720_000L
                )
            }
        }
        saveScreenshot("k_sos_active_with_location.png")
    }

    @Test
    fun l_sosActiveNoLocation() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 1,
                        batteryPercent = 72,
                        protectionModeActive = true,
                        hasLocation = false,
                        sosStartedMonotonicMs = 0L,
                        lastBroadcastMonotonicMs = 295_000L
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {},
                    nowMonotonicMs = 300_000L
                )
            }
        }
        saveScreenshot("l_sos_active_no_location.png")
    }

    @Test
    fun m_sosActiveStaleLocation47Min() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 3,
                        batteryPercent = 64,
                        protectionModeActive = true,
                        hasLocation = true,
                        isLocationStale = true,
                        locationAccuracyMeters = 2280,
                        locationAgeSeconds = 47 * 60,
                        locationStatusNote = "Konum eski (47 dk önce, yaklaşık 2280 m)",
                        sosStartedMonotonicMs = 0L,
                        lastBroadcastMonotonicMs = 715_000L
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {},
                    nowMonotonicMs = 720_000L
                )
            }
        }
        saveScreenshot("m_sos_active_stale_47m.png")
    }

    @Test
    fun n_cancelConfirmDialog() {
        composeRule.setContent {
            ScreenFrame {
                VictimSosSection(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        peopleCount = 2,
                        batteryPercent = 76,
                        protectionModeActive = true,
                        hasLocation = true,
                        locationAccuracyMeters = 25,
                        locationAgeSeconds = 120,
                        sosStartedMonotonicMs = 0L,
                        lastBroadcastMonotonicMs = 715_000L
                    ),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {},
                    nowMonotonicMs = 720_000L,
                    initialPendingStopDialog = true
                )
            }
        }
        saveScreenshot("n_cancel_confirm_dialog.png")
    }
}
