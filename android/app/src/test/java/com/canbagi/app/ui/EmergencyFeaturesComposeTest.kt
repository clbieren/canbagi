package com.canbagi.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import com.canbagi.app.domain.BroadcastLiveness
import com.canbagi.app.domain.RescueBeaconAuxState
import com.canbagi.app.domain.TriageTag
import com.canbagi.app.domain.VictimSosUiState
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
class EmergencyFeaturesComposeTest {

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

    @Test
    fun readyScreen_triageTagsToggleWithoutShowingForbiddenLocationOrBroadcastWords() {
        var tags by mutableStateOf(emptySet<TriageTag>())
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                ReadySosScreen(
                    state = VictimSosUiState(sosState = SosState.IDLE, triageTags = tags, batteryPercent = 82),
                    onSelectPeople = {},
                    onTriggerSos = {},
                    onCall112 = {},
                    onToggleTriageTag = { t ->
                        tags = if (t in tags) tags - t else tags + t
                    }
                )
            }
        }
        composeRule.onNodeWithTag("triage_chip_YARALI").performScrollTo().performClick()
        composeRule.onNodeWithTag("triage_chip_ILAC").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(setOf(TriageTag.INJURED, TriageTag.MEDICATION_NEEDED), tags)

        val all = collectAllVisibleText()
        assertFalse("Hazır ekranda 'Konum' kelimesi olmamalı:\n$all", all.contains("Konum"))
        assertFalse("Hazır ekranda 'yayınlanıyor' kelimesi olmamalı:\n$all", all.contains("yayınlanıyor"))
    }

    @Test
    fun emergencyConsentSheet_360x640Font200_showsLegalClausesAndTriggersCallbacks() {
        var accepted = 0
        var called112 = 0
        var dismissed = 0
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                CanBagiTheme(darkTheme = false) {
                    ReadySosScreen(
                        state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 75),
                        onSelectPeople = {},
                        onTriggerSos = {},
                        onCall112 = { called112++ },
                        showEmergencyConsentSheet = true,
                        onAcceptEmergencyConsent = { accepted++ },
                        onDismissEmergencyConsent = { dismissed++ }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("emergency_consent_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("TASLAK: hukuki görüş bekliyor").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_emergency_consent_read_full")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        val all = collectAllVisibleText()
        assertTrue("KVKK m. 5/1 ve m. 5/2-b hukuki dayanağı görünmeli. Mevcut metin:\n$all", all.contains("5/1") && all.contains("5/2-b"))
        assertTrue("KVKK m. 11 hakları görünmeli", all.contains("m. 11"))

        composeRule.onNodeWithTag("btn_emergency_consent_accept").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("btn_emergency_consent_112").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("btn_emergency_consent_cancel").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, accepted)
        assertEquals(1, called112)
        assertEquals(1, dismissed)
    }

    @Test
    fun activeScreen_showsWhistleFlashSmsToolsAndBatteryProtectionNotice() {
        var whistleClicks = 0
        var flashClicks = 0
        var smsClicks = 0
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        protectionModeActive = true,
                        batteryPercent = 14,
                        triageTags = setOf(TriageTag.INJURED)
                    ),
                    liveness = BroadcastLiveness(true, 2L, false),
                    nowMonotonicMs = 10_000L,
                    reduceMotion = true,
                    auxState = RescueBeaconAuxState(
                        whistleEnabled = true,
                        flashEnabled = false,
                        flashSupported = true,
                        flashAutoPausedForBattery = true
                    ),
                    onCall112 = {},
                    onCancelSos = {},
                    onMarkSafe = {},
                    onRestartBroadcast = {},
                    onToggleWhistle = { whistleClicks++ },
                    onToggleFlash = { flashClicks++ },
                    onOpenSmsDraft = { smsClicks++ }
                )
            }
        }

        composeRule.onNodeWithTag("btn_aux_whistle").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_aux_flash").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_active_sms_draft").performScrollTo().performClick()
        composeRule.onNodeWithTag("aux_battery_protected_note").performScrollTo().assertIsDisplayed()
        assertEquals(1, whistleClicks)
        assertEquals(1, flashClicks)
        assertEquals(1, smsClicks)
    }
}
