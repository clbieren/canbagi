package com.canbagi.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.BroadcastLiveness
import com.canbagi.app.domain.FollowIndicatorState
import com.canbagi.app.domain.FollowSignalUiState
import com.canbagi.app.domain.SignalStrengthLevel
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.core.SosState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

/**
 * Faz 11 G8 — Sistem çubuğu insets (çakışma yok) ve Ara ekranı tüm durum x tema WCAG AA kontrast testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-480dpi")
class InsetsAndFollowContrastTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = fg.luminance().toDouble()
        val l2 = bg.luminance().toDouble()
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    @Test
    fun g8_followScreenRespects48dpTopStatusBarInsetSoTitleNeverOverlapsStatusBar() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    FollowSignalScreen(
                        uiState = FollowSignalUiState("a1b2c3", "0 dk önce duyuldu", FollowIndicatorState.NO_SIGNAL, SignalStrengthLevel.WEAK),
                        onCall112 = {},
                        onBack = {},
                        topInsets = WindowInsets(top = 48.dp)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val backBounds = composeRule.onNodeWithTag("follow_top_back_btn").getUnclippedBoundsInRoot()
        assertTrue(
            "Ara başlık satırı 48dp status bar inset'in ALTINDAN başlamalı (top=${backBounds.top})",
            backBounds.top >= 47.5.dp
        )
    }

    @Test
    fun g8_nearbyReadyAndActiveScreensRespect48dpTopStatusBarInset() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    NearbyAroundMeScreen(
                        items = emptyList(),
                        isInternetAvailable = false,
                        pendingCount = 0,
                        topInsets = WindowInsets(top = 48.dp)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val nearbyBounds = composeRule.onNodeWithTag("nearby_large_title").getUnclippedBoundsInRoot()
        assertTrue("Çevremde başlığı 48dp inset altında olmalı (top=${nearbyBounds.top})", nearbyBounds.top >= 47.5.dp)
    }

    @Test
    fun g8_readyAndActiveScreensRespect48dpTopStatusBarInset() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                ReadySosScreen(
                    state = VictimSosUiState(peopleCount = 1, batteryPercent = 75),
                    onSelectPeople = {},
                    onTriggerSos = {},
                    onCall112 = {},
                    topInsets = WindowInsets(top = 48.dp)
                )
            }
        }
        composeRule.waitForIdle()
        val readyBounds = composeRule.onNodeWithTag("ready_scrollable_content").getUnclippedBoundsInRoot()
        assertTrue("Hazır ekran içeriği 48dp inset altında olmalı (top=${readyBounds.top})", readyBounds.top >= 47.5.dp)
    }

    @Test
    fun g8_activeScreenRespects48dpTopStatusBarInset() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(sosState = SosState.ACTIVE, peopleCount = 1, batteryPercent = 75),
                    liveness = BroadcastLiveness(hasEverBroadcast = true, secondsSinceLastSuccess = 1L, isStalled = false),
                    nowMonotonicMs = 2_000L,
                    reduceMotion = true,
                    onCall112 = {},
                    onCancelSos = {},
                    onMarkSafe = {},
                    onRestartBroadcast = {},
                    topInsets = WindowInsets(top = 48.dp)
                )
            }
        }
        composeRule.waitForIdle()
        val activeBounds = composeRule.onNodeWithTag("active_scrollable_content").getUnclippedBoundsInRoot()
        assertTrue("Aktif SOS ekran içeriği 48dp inset altında olmalı (top=${activeBounds.top})", activeBounds.top >= 47.5.dp)
    }

    @Test
    fun g8_followIndicatorAllStatesMeetWcagAa45ContrastInLightAndDarkThemes() {
        val palettes = listOf("Light" to CanBagiTokens.LightColors, "Dark" to CanBagiTokens.DarkColors)
        for ((themeName, palette) in palettes) {
            for (state in FollowIndicatorState.entries) {
                val fg = followIndicatorTextColor(state, palette)
                assertTrue("$themeName/$state metin rengi outline rengi OLMAMALI", fg != palette.outline)
                val ratioOnSurface = contrastRatio(fg, palette.surface)
                val ratioOnBg = contrastRatio(fg, palette.background)
                assertTrue(
                    "$themeName/$state surface kontrastı >= 4.5 olmalı (mevcut=${"%.2f".format(ratioOnSurface)})",
                    ratioOnSurface >= 4.5
                )
                assertTrue(
                    "$themeName/$state background kontrastı >= 4.5 olmalı (mevcut=${"%.2f".format(ratioOnBg)})",
                    ratioOnBg >= 4.5
                )
            }
        }
    }
}
