package com.canbagi.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Faz 9.2 Görev 3 — Afetzede ve Gönüllü ekranı Türkçe metin, jargonsuzluk, ham enum yasağı ve onay penceresi testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-480dpi")
class VictimScreenPanicUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val forbiddenUiTokens = listOf("BLE", "ACTIVE", "IDLE", "PENDING_SEND", "CANCELLED", "CLOSED", "GATT", "advertising", "seq=")

    @Test
    fun g3_noRawEnumOrTechnicalJargonInVictimAndVolunteerScreens() {
        val sample = listOf(
            StoredMessageRecord(
                key = "msg:abc:1", messageIdHex = "abc", kisaIdHex = "a1b2c3d4", seq = 1,
                ageMinutes = 2, batteryPercent = 70, payloadBytes = ByteArray(8),
                trustLevel = TrustLevel.HIGH_REGISTERED, isTombstone = false,
                firstSeenMs = 1L, lastUpdatedMs = 2L, sightingCount = 3, uploadedToServer = false
            )
        )
        composeRule.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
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
                    VolunteerNearbySection(records = sample)
                }
            }
        }

        // Tüm görünür metin düğümlerini topla ve ham enum / jargon içermediğini doğrula
        val allTexts = mutableListOf<String>()
        fun collect(node: androidx.compose.ui.semantics.SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { allTexts.add(it.text) }
            node.children.forEach { collect(it) }
        }
        collect(composeRule.onRoot().fetchSemanticsNode())
        val joined = allTexts.joinToString("\n")

        for (tok in forbiddenUiTokens) {
            assertFalse("UI metinlerinde ham enum veya teknik jargon ('$tok') bulunmamalı:\n$joined", joined.contains(tok))
        }
        assertTrue("Türkçe başlık olmalı", joined.contains("Yardım çağrınız yayınlanıyor"))
        assertTrue("Alt satır olmalı", joined.contains("Yakındaki CanBağı kullanıcıları duyabilir."))
        assertTrue("Türkçe durum olmalı", joined.contains("Çağrı aktif"))
        assertTrue("Çağrı süresi olmalı", joined.contains("Çağrı başlayalı: 12 dk"))
        assertTrue("Son yayın göstergesi olmalı", joined.contains("Son yayın: 5 sn önce"))
        assertTrue("Pil satırı olmalı", joined.contains("Pil: %76"))
        assertTrue("Konum satırı olmalı", joined.contains("Konum: alındı, yaklaşık 25 m, 2 dk önce"))
    }

    @Test
    fun g3f_stopConfirmationDialogPreventsAccidentalStopAndFitsAt200PercentFontScale() {
        var cancelledCount = 0
        var safeCount = 0

        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                MaterialTheme(colorScheme = lightColorScheme()) {
                    var state by remember {
                        mutableStateOf(
                            VictimSosUiState(
                                sosState = SosState.ACTIVE,
                                protectionModeActive = true,
                                batteryPercent = 70
                            )
                        )
                    }
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        VictimSosSection(
                            state = state,
                            onSelectPeople = {},
                            onTriggerSos = {},
                            onCall112 = {},
                            onCancelSos = { cancelledCount++; state = state.copy(sosState = SosState.CANCELLED, protectionModeActive = false) },
                            onMarkSafe = { safeCount++; state = state.copy(sosState = SosState.CLOSED, protectionModeActive = false) }
                        )
                    }
                }
            }
        }

        // İptal Et'e bas -> onaylanmadan YAYIN DURMAMALI
        composeRule.onNodeWithContentDescription("SOS çağrısını iptal et").performScrollTo().performClick()
        assertEquals("Onay penceresi onaylanmadan iptal çalışmamalı", 0, cancelledCount)
        composeRule.onNodeWithText("Yardım çağrısı durdurulsun mu?").assertIsDisplayed()

        // Vazgeç -> pencere kapanır, yayın sürer
        composeRule.onNodeWithContentDescription("Durdurmaktan vazgeç").performClick()
        assertEquals(0, cancelledCount)
        assertTrue(composeRule.onAllNodesWithText("Yardım çağrısı durdurulsun mu?").fetchSemanticsNodes().isEmpty())

        // Tekrar İptal Et -> Onayla -> yayın durur
        composeRule.onNodeWithContentDescription("SOS çağrısını iptal et").performScrollTo().performClick()
        val confirmBounds = composeRule.onNodeWithContentDescription("Yardım çağrısını durdurmayı onayla").getUnclippedBoundsInRoot()
        assertTrue("Onay düğmesi %200 yazı boyutunda görünür yükseklikte olmalı", (confirmBounds.bottom - confirmBounds.top) >= 36.dp)
        composeRule.onNodeWithContentDescription("Yardım çağrısını durdurmayı onayla").performClick()
        assertEquals("Onaylandıktan sonra iptal çalışmalı", 1, cancelledCount)
    }
}
