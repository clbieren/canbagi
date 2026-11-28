package com.canbagi.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
 * Faz 9.1 Görev 7 — Erişilebilirlik (%200 yazı boyutu, WCAG AA kontrast, TalkBack, durum kalıcılığı, koyu tema).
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
                MaterialTheme(colorScheme = lightColorScheme()) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        VictimSosSection(
                            state = VictimSosUiState(
                                sosState = SosState.ACTIVE,
                                peopleCount = 2,
                                batteryPercent = 64,
                                protectionModeActive = true,
                                statusNote = "BLE SOS yayını aktif",
                                locationStatusNote = "Konum alınamadı — SOS konumsuz yayınlanıyor."
                            ),
                            onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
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
        assertTrue("SOS düğmesi %200 yazı boyutunda en az 68dp yüksekliğinde ve kırpılmamış olmalı (mevcut=$sosHeightDp)", sosHeightDp >= 68.dp)
        assertTrue("SOS düğmesi ekran genişliğinden taşmamalı", sosBounds.right <= rootBounds.right + 1.dp)

        val statusNode = composeRule.onNodeWithContentDescription("SOS ve koruma modu durum özeti")
        statusNode.performScrollTo()
        val statusBounds = statusNode.getUnclippedBoundsInRoot()
        assertTrue("Durum kartı genişliği ekrandan taşmamalı", statusBounds.right <= rootBounds.right + 1.dp)
        assertTrue("Durum kartı yüksekliği yeterli olmalı", (statusBounds.bottom - statusBounds.top) >= 80.dp)
    }

    @Test
    fun g7_wcagAaContrastVerifiedForLightAndDarkThemes() {
        // Açık tema çiftleri (>= 4.5:1)
        assertTrue("SOS düğmesi kontrast >= 4.5", contrastRatio(CanBagiPalette.sosButtonFg, CanBagiPalette.sosButtonBg) >= 4.5)
        assertTrue("Açık tema aktif başlık >= 4.5", contrastRatio(CanBagiPalette.statusCardTitle(false, true), CanBagiPalette.statusCardBg(false, true)) >= 4.5)
        assertTrue("Açık tema pasif başlık >= 4.5", contrastRatio(CanBagiPalette.statusCardTitle(false, false), CanBagiPalette.statusCardBg(false, false)) >= 4.5)
        assertTrue("Açık tema güç ipucu >= 4.5", contrastRatio(CanBagiPalette.tipCardFg(false), CanBagiPalette.tipCardBg(false)) >= 4.5)
        assertTrue("Açık tema 112 metni >= 4.5", contrastRatio(CanBagiPalette.call112Text(false), Color.White) >= 4.5)

        // Koyu tema çiftleri (>= 4.5:1)
        assertTrue("Koyu tema aktif başlık >= 4.5", contrastRatio(CanBagiPalette.statusCardTitle(true, true), CanBagiPalette.statusCardBg(true, true)) >= 4.5)
        assertTrue("Koyu tema pasif başlık >= 4.5", contrastRatio(CanBagiPalette.statusCardTitle(true, false), CanBagiPalette.statusCardBg(true, false)) >= 4.5)
        assertTrue("Koyu tema gövde metni >= 4.5", contrastRatio(CanBagiPalette.statusCardBody(true), CanBagiPalette.statusCardBg(true, true)) >= 4.5)
        assertTrue("Koyu tema güç ipucu >= 4.5", contrastRatio(CanBagiPalette.tipCardFg(true), CanBagiPalette.tipCardBg(true)) >= 4.5)
        assertTrue("Koyu tema 112 metni >= 4.5", contrastRatio(CanBagiPalette.call112Text(true), Color(0xFF121212)) >= 4.5)
    }

    @Test
    fun g7_talkBackContentDescriptionsAndFocusOrderInDarkTheme() {
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF121212), surface = Color(0xFF1E1E1E))) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    VictimSosSection(
                        state = VictimSosUiState(
                            sosState = SosState.ACTIVE,
                            peopleCount = 3,
                            batteryPercent = 45,
                            protectionModeActive = true,
                            statusNote = "BLE SOS yayını aktif"
                        ),
                        onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onCancelSos = {}, onMarkSafe = {}
                    )
                }
            }
        }

        val statusTop = composeRule.onNodeWithContentDescription("SOS ve koruma modu durum özeti").getUnclippedBoundsInRoot().top
        val sosTop = composeRule.onNodeWithContentDescription("Enkazdayım yardım çağrısı oluştur").getUnclippedBoundsInRoot().top
        val cancelTop = composeRule.onNodeWithContentDescription("SOS çağrısını iptal et").getUnclippedBoundsInRoot().top
        val dialTop = composeRule.onNodeWithContentDescription("112 acil arama ekranını aç").getUnclippedBoundsInRoot().top

        assertTrue("TalkBack odak sırası yukarıdan aşağıya olmalı: durum < SOS < iptal < 112",
            statusTop < sosTop && sosTop < cancelTop && cancelTop < dialTop)
        composeRule.onNodeWithText("BLE Koruma Modu: AKTİF (TEST)").assertExists()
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
                statusNote = "BLE SOS yayını aktif",
                locationStatusNote = "Konum alınamadı — SOS konumsuz yayınlanıyor."
            )
        )

        // Yeni örnek (ekran döndürme / süreç yeniden oluşturma simülasyonu)
        val store2 = SharedPrefsSosUiStateStore(ctx)
        val restored = store2.load()
        assertEquals(SosState.ACTIVE, restored.sosState)
        assertEquals(4, restored.peopleCount)
        assertTrue(restored.protectionModeActive)
        assertEquals("BLE SOS yayını aktif", restored.statusNote)
        assertEquals("Konum alınamadı — SOS konumsuz yayınlanıyor.", restored.locationStatusNote)
    }
}
