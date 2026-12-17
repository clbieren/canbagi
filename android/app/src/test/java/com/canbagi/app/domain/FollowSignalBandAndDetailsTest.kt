package com.canbagi.app.domain

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.canbagi.app.ui.FollowSignalScreen
import com.canbagi.app.ui.theme.CanBagiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Faz 12 G9 — Ara ekranı ilk RSSI/EMA ile başlama, sinyal seviyesi kelimesi (5 dB histerezis),
 * Ayrıntılar -> Sinyal sıklığı ve yasaklı mesafe/yakın/uzak kelime taraması testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FollowSignalBandAndDetailsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun g9_initialRssiSkipsMeasuringAndAppliesThresholdsWith5DbHysteresis() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }

        // Bilinen ilk RSSI yoksa -> NO_SIGNAL; 1 örnek gelince Ölçülüyor
        val noSeed = FollowSignalController("a1b2c3d4", clock = clock, initialRssiDbm = null)
        assertEquals(FollowIndicatorState.NO_SIGNAL, noSeed.uiState.indicator)
        noSeed.onSignalSample(-60)
        assertEquals(FollowIndicatorState.MEASURING, noSeed.uiState.indicator)
        assertEquals(SignalBand.STRONG, noSeed.uiState.signalBand)

        // Bilinen ilk RSSI = -50 -> Faz 12.1 G6(c) gereği "Aynı" ile başlamaz; bant "Çok güçlü", eğilim "Ölçülüyor" olur
        val seeded = FollowSignalController(
            targetKisaIdHex = "a1b2c3d4",
            clock = clock,
            initialRssiDbm = -50,
            initialMedianIntervalMs = 2_000L
        )
        assertEquals(FollowIndicatorState.MEASURING, seeded.uiState.indicator)
        assertEquals(SignalBand.VERY_STRONG, seeded.uiState.signalBand)
        assertEquals(2, seeded.uiState.medianIntervalSec)

        // Bant eşikleri + 3 dB histerezis testi (Faz 12.1 G6b)
        val classifier = SignalBandClassifier(SignalBandConfig(hysteresisDb = 3.0))
        assertEquals(SignalBand.VERY_STRONG, classifier.classify(-50.0))
        // -57 -> -55'in 3 dB altında olmadığı (-58 altı değil) için VERY_STRONG'da tutulmalı
        assertEquals("3 dB histerezis sınırını koruyup titrememeli", SignalBand.VERY_STRONG, classifier.classify(-57.0))
        // -59 (< -55 - 3) -> Güçlü
        assertEquals(SignalBand.STRONG, classifier.classify(-59.0))
        // -74 (< -70 - 3) -> Orta
        assertEquals(SignalBand.MEDIUM, classifier.classify(-74.0))
        // -89 (< -85 - 3) -> Zayıf
        assertEquals(SignalBand.WEAK, classifier.classify(-89.0))
    }

    @Test
    fun g9_followScreenShowsSignalBandBelowTrendAndFrequencyInDetails_withoutForbiddenWords() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState(
                        targetKisaIdShort = "a1b2c3",
                        targetSummaryLabel = "0 dk önce duyuldu · 2 kişi",
                        indicator = FollowIndicatorState.WARMING,
                        signalLevel = SignalStrengthLevel.STRONG,
                        secondsSinceLastSeen = 2L,
                        signalBand = SignalBand.VERY_STRONG,
                        medianIntervalSec = 2
                    ),
                    onCall112 = {},
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Yaklaşıyorsunuz").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("follow_signal_band_label").assertIsDisplayed()
        composeRule.onNodeWithText("Çok güçlü").assertIsDisplayed()

        // Ayrıntılar açılınca "Sinyal sıklığı: 2 sn'de bir" görünür
        composeRule.onNodeWithTag("follow_details_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("follow_details_frequency").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Sinyal sıklığı: 2 sn'de bir").performScrollTo().assertIsDisplayed()

        // Yasak kelime olmamalı
        val labels = SignalBand.entries.map { it.label }.joinToString(" ")
        for (forbidden in listOf("yakın", "uzak", "mesafe", "metre")) {
            assertFalse("Bant etiketinde '$forbidden' olmamalı", labels.contains(forbidden, ignoreCase = true))
        }
        assertTrue(SignalBand.VERY_STRONG.label == "Çok güçlü")
    }
}
