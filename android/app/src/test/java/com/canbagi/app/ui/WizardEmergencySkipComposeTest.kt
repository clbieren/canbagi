package com.canbagi.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.InMemoryConsentStore
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.domain.WizardEmergencyFlowState
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.core.SosState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-320dpi")
class WizardEmergencySkipComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun collectAllVisibleText(): String {
        val texts = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { texts.add(it.text) }
            node.children.forEach { walk(it) }
        }
        walk(composeRule.onRoot().fetchSemanticsNode())
        return texts.joinToString("\n")
    }

    @Composable
    private fun TestHost(
        store: InMemoryConsentStore,
        initialStep: Int = 1,
        fontScale: Float = 1.0f,
        missingPermissions: List<String> = listOf("android.permission.BLUETOOTH_SCAN"),
        onSosLaunched: () -> Unit = {},
        onCall112: () -> Unit = {}
    ) {
        val base = LocalDensity.current
        var consent by remember { mutableStateOf(store.load()) }
        var flow by remember {
            mutableStateOf(
                WizardEmergencyFlowState(
                    showWizard = !consent.onboardingCompleted,
                    wizardInitialStep = initialStep
                )
            )
        }
        CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
            CanBagiTheme(darkTheme = false) {
                if (flow.showWizard) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        OnboardingWizardScreen(
                            consent = consent,
                            missingPermissions = missingPermissions,
                            manufacturer = "TestOEM",
                            initialStep = flow.wizardInitialStep,
                            onConsentChanged = { accepted ->
                                consent = store.saveConsent(accepted, 1_700_000_000L)
                            },
                            onRequestPermissions = {},
                            onOpenAppSettings = {},
                            onRequestBatteryOptimization = {},
                            onCall112 = onCall112,
                            onEmergencySkip = { step ->
                                flow = flow.onEmergencySkipClicked(step)
                            },
                            onFinish = {
                                consent = store.markOnboardingCompleted(emergencySkipped = false)
                                flow = flow.onWizardFinished()
                            }
                        )
                    }
                } else {
                    ReadySosScreen(
                        state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 80),
                        onSelectPeople = {},
                        onTriggerSos = {
                            if (!store.load().accepted) {
                                flow = flow.onOpenEmergencySheetFromReady()
                            } else {
                                onSosLaunched()
                            }
                        },
                        onCall112 = onCall112,
                        showEmergencyConsentSheet = flow.showEmergencyConsentSheet,
                        onAcceptEmergencyConsent = {
                            val skipped = flow.wizardBypassPending || consent.emergencySetupSkipped
                            consent = store.saveConsent(
                                accepted = true,
                                epochSec = 1_700_000_123L,
                                version = ConsentRecord.EMERGENCY_CONSENT_VERSION
                            )
                            consent = store.markOnboardingCompleted(emergencySkipped = skipped)
                            flow = flow.onEmergencyConsentAccepted()
                            onSosLaunched()
                        },
                        onDismissEmergencyConsent = {
                            flow = flow.onEmergencyConsentDismissed(consent.onboardingCompleted)
                        },
                        showSetupReminder = consent.accepted && consent.emergencySetupSkipped && missingPermissions.isNotEmpty(),
                        onCompleteSetup = {
                            flow = flow.onOpenWizardForSetup(3)
                        }
                    )
                }
            }
        }
    }

    @Test
    fun emergencySkipButton_isVisibleOnAllFourStepsAndMeetsMinTouchHeight() {
        var currentStep by mutableStateOf(1)
        composeRule.setContent {
            val store = remember { InMemoryConsentStore() }
            androidx.compose.runtime.key(currentStep) {
                TestHost(store = store, initialStep = currentStep)
            }
        }
        for (step in 1..4) {
            composeRule.runOnIdle { currentStep = step }
            composeRule.waitForIdle()
            val btn = composeRule.onNodeWithTag("btn_wizard_emergency_skip")
                .performScrollTo()
                .assertIsDisplayed()
            val bounds = btn.getUnclippedBoundsInRoot()
            val heightDp = bounds.bottom - bounds.top
            assertTrue("Adım $step kısayol düğmesi >= 56dp olmalı (mevcut=$heightDp)", heightDp >= 56.dp)
            assertTrue("Adım $step düğme metni görünmeli", collectAllVisibleText().contains("Acil Durumdayım"))
        }
    }

    @Test
    fun emergencySkip_opensConsentSheet_andAcceptPersistsVersionAndLaunchesSosWithReminder() {
        val store = InMemoryConsentStore()
        var sosLaunched = 0
        composeRule.setContent {
            TestHost(store = store, initialStep = 1, onSosLaunched = { sosLaunched++ })
        }

        // Tıklayınca wizard kaybolur ve acil rıza sayfası açılır
        composeRule.onNodeWithTag("btn_wizard_emergency_skip").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_wizard_emergency_skip").assertDoesNotExist()
        composeRule.onNodeWithTag("emergency_consent_sheet").assertIsDisplayed()

        // Kabul -> kvkk-acil-v1 + timestamp + onboardingCompleted + emergencySetupSkipped + launchSos
        composeRule.onNodeWithTag("btn_emergency_consent_accept")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val saved = store.load()
        assertTrue(saved.accepted)
        assertEquals(ConsentRecord.EMERGENCY_CONSENT_VERSION, saved.version)
        assertEquals(1_700_000_123L, saved.acceptedEpochSec)
        assertTrue(saved.onboardingCompleted)
        assertTrue(saved.emergencySetupSkipped)
        assertEquals(1, sosLaunched)

        // Hatırlatma kartı görünür ve SOS tetiklemeyi engellemez
        composeRule.onNodeWithTag("card_complete_skipped_setup").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_complete_skipped_setup").performScrollTo().assertIsDisplayed()
        val readyText = collectAllVisibleText()
        assertFalse("Hazır ekranda 'Konum' kelimesi olmamalı:\n$readyText", readyText.contains("Konum"))
        assertFalse("Hazır ekranda 'yayınlanıyor' kelimesi olmamalı:\n$readyText", readyText.contains("yayınlanıyor"))
        val forbiddenJargon = listOf("BLE", "GATT", "RSSI", "hop", "relay", "gözlem", "güncelleme")
        for (tok in forbiddenJargon) {
            assertFalse("Yasaklı terim '$tok' görünmemeli:\n$readyText", readyText.contains(tok, ignoreCase = false))
        }

        // "Kurulumu Tamamla" tıklandığında sihirbazın izin adımına (3) döner ve normal tamamlama bayrağı temizler
        composeRule.onNodeWithTag("btn_complete_skipped_setup").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue("Adım 3 görünmeli", collectAllVisibleText().contains("03 / 04"))
    }

    @Test
    fun emergencySkip_dismissReturnsToWizardAtSameStep_and112DoesNotGrantConsent() {
        val store = InMemoryConsentStore()
        var called112 = 0
        composeRule.setContent {
            TestHost(store = store, initialStep = 2, onCall112 = { called112++ })
        }

        composeRule.onNodeWithTag("btn_wizard_emergency_skip").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("emergency_consent_sheet").assertIsDisplayed()

        // İzin vermeden 112'yi ara yalnızca dialer callback'ini tetikler, rıza kaydetmez
        composeRule.onNodeWithTag("btn_emergency_consent_112")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, called112)
        assertFalse(store.load().accepted)

        // Vazgeç -> kullanıcı sihirbazın 2. adımına geri döner (kilitlenme/boş ekran yok)
        composeRule.onNodeWithTag("btn_emergency_consent_cancel")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_wizard_emergency_skip").performScrollTo().assertIsDisplayed()
        assertTrue("Aynı adım (02 / 04) korunmalı", collectAllVisibleText().contains("02 / 04"))
        assertFalse(store.load().onboardingCompleted)
    }

    @Test
    fun emergencySkip_360x640Font200_rendersAndTransitionsWithoutClipping() {
        val store = InMemoryConsentStore()
        composeRule.setContent {
            TestHost(store = store, initialStep = 1, fontScale = 2.0f)
        }

        val btn = composeRule.onNodeWithTag("btn_wizard_emergency_skip")
            .performScrollTo()
            .assertIsDisplayed()
        val rootWidth = composeRule.onRoot().getUnclippedBoundsInRoot().right
        val btnBounds = btn.getUnclippedBoundsInRoot()
        assertTrue("Kısayol düğmesi sağdan taşmamalı ($btnBounds vs root=$rootWidth)", btnBounds.right <= rootWidth + 1.dp)

        btn.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("emergency_consent_sheet").assertIsDisplayed()
    }
}
