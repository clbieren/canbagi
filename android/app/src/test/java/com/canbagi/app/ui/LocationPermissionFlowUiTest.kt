package com.canbagi.app.ui

import android.Manifest
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.WarningBannerSelector
import com.canbagi.app.ui.theme.CanBagiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Faz 13 G5 — Samsung ACCESS_FINE_LOCATION eksikliği için ayrı izin satırları,
 * net açıklama (<120 krk), ana ekran engelleyici bandı ve Çevremde hata yolu UI testleri.
 */
@RunWith(RobolectricTestRunner::class)
class LocationPermissionFlowUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun g5_wizardShowsEachPermissionRowWithVerildiEksikAndLocationExplanationCard() {
        val required = listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        val missing = listOf(Manifest.permission.ACCESS_FINE_LOCATION)

        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OnboardingWizardScreen(
                        consent = ConsentRecord(accepted = true, acceptedEpochSec = 100L, onboardingCompleted = false),
                        missingPermissions = missing,
                        requiredPermissions = required,
                        manufacturer = "samsung",
                        initialStep = 3,
                        onConsentChanged = {},
                        onRequestPermissions = {},
                        onOpenAppSettings = {},
                        onRequestBatteryOptimization = {},
                        onCall112 = {},
                        onFinish = {}
                    )
                }
            }
        }

        val locMsg = "Çevremdekileri duymak için konum izni gerekli. Konum bilginiz yalnızca çağrı bildirirken kullanılır."
        assertTrue("Konum aciklamasi 120 karakterden kisa olmalidir", locMsg.length <= 120)
        composeRule.onNodeWithText("Bluetooth tarama").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Konum izni").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(locMsg).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("İzin ver").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun g5_warningBannerBlocksScanWhenLocationPermMissingAndNearbyShowsReason() {
        val banner = WarningBannerSelector.select(
            consentAccepted = true,
            consentAttemptedWithoutConsent = false,
            bluetoothEnabled = true,
            missingPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION),
            locationEnabled = true,
            locationRequiredForBle = true
        )
        assertNotNull("Konum izni eksikken engelleyici bant gosterilmelidir", banner)
        assertEquals("Bant turu MISSING_PERMISSIONS olmalidir", PriorityBannerKind.MISSING_PERMISSIONS, banner?.kind)
        assertTrue("Konum izni eksikken engelleyici olmali", banner?.isBlocking == true)
        assertEquals("Konum izni eksik mesaji birebir gorunmelidir", "Tarama için konum izni gerekli", banner?.message)

        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                NearbyAroundMeScreen(
                    items = emptyList(),
                    isInternetAvailable = false,
                    pendingCount = 0,
                    scanListeningActive = false,
                    scanNotStartedReason = "İzin gerekli"
                )
            }
        }
        composeRule.onNodeWithText("Tarama başlamadı: İzin gerekli", substring = true).assertIsDisplayed()
    }
}
