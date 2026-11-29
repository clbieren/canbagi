package com.canbagi.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.SharedPrefsSosUiStateStore
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.core.SosState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

/**
 * Faz 9.1 G7 + Faz 9.3 — Erişilebilirlik (%200 yazı boyutu, WCAG AA kontrast, TalkBack, durum kalıcılığı, koyu tema).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-480dpi")
class AccessibilityAndResilienceComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun contrastRatio(c1: Color, c2: Color): Double {
        val l1 = c1.luminance().toDouble()
        val l2 = c2.luminance().toDouble()
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    @Test
    fun g7_fontScale200Percent_sosButtonAndLabelsDoNotClipOrOverflow() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                CanBagiTheme(darkTheme = false) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        ReadySosScreen(
                            state = VictimSosUiState(sosState = SosState.IDLE, peopleCount = 2, batteryPercent = 64),
                            onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                        )
                    }
                }
            }
        }

        val rootBounds = composeRule.onRoot().getUnclippedBoundsInRoot()
        val sosNode = composeRule.onNodeWithContentDescription("Enkazdayım yardım çağrısı oluştur")
        sosNode.performScrollTo()
        val sosBounds = sosNode.getUnclippedBoundsInRoot()
        val sosHeightDp = sosBounds.bottom - sosBounds.top
        assertTrue("SOS düğmesi %200 yazı boyutunda en az 200dp çapında olmalı (mevcut=$sosHeightDp)", sosHeightDp >= 200.dp)
        assertTrue("SOS düğmesi ekran genişliğinden taşmamalı", sosBounds.right <= rootBounds.right + 1.dp)
    }

    @Test
    fun g7_wcagAaContrastVerifiedForLightAndDarkThemes() {
        val l = CanBagiTokens.LightColors
        val d = CanBagiTokens.DarkColors
        assertTrue(contrastRatio(l.onPrimaryAction, l.primaryAction) >= 4.5)
        assertTrue(contrastRatio(l.textPrimary, l.background) >= 4.5)
        assertTrue(contrastRatio(l.info, l.infoContainer) >= 4.5)
        assertTrue(contrastRatio(d.onPrimaryAction, d.primaryAction) >= 4.5)
        assertTrue(contrastRatio(d.textPrimary, d.background) >= 4.5)
        assertTrue(contrastRatio(d.success, d.surface) >= 4.5)
    }

    @Test
    fun g7_talkBackContentDescriptionsAndFocusOrderInDarkTheme() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    VictimSosSection(
                        state = VictimSosUiState(
                            sosState = SosState.ACTIVE,
                            peopleCount = 3,
                            batteryPercent = 45,
                            protectionModeActive = true,
                            hasLocation = true,
                            locationAgeSeconds = 60,
                            sosStartedMonotonicMs = 0L,
                            lastBroadcastMonotonicMs = 1_000L
                        ),
                        onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {},
                        reduceMotion = true
                    )
                }
            }
        }

        val statusTop = composeRule.onNodeWithContentDescription("Çağrı yayında").getUnclippedBoundsInRoot().top
        val dialTop = composeRule.onNodeWithContentDescription("112 acil arama ekranını aç").getUnclippedBoundsInRoot().top
        val stopTop = composeRule.onNodeWithContentDescription("Çağrıyı durdur seçeneklerini aç").getUnclippedBoundsInRoot().top

        assertTrue("TalkBack odak sırası yukarıdan aşağıya olmalı: durum < 112 < durdur",
            statusTop < dialTop && dialTop < stopTop)
        composeRule.onNodeWithText("Çağrınız yayında").assertExists()
    }

    @Test
    fun g7_sosStatePersistsAcrossRotationAndProcessRecreation() {
        val ctx = RuntimeEnvironment.getApplication()
        val store1 = SharedPrefsSosUiStateStore(ctx)
        store1.save(
            VictimSosUiState(
                sosState = SosState.ACTIVE,
                peopleCount = 4,
                protectionModeActive = true,
                statusNote = "Çağrınız yayında",
                locationStatusNote = "Konum alınamadı"
            )
        )
        val restored = SharedPrefsSosUiStateStore(ctx).load()
        assertEquals(SosState.ACTIVE, restored.sosState)
        assertEquals(4, restored.peopleCount)
        assertTrue(restored.protectionModeActive)
    }
}
