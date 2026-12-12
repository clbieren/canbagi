package com.canbagi.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.CarrierBeaconState
import com.canbagi.app.domain.NearbyCallItem
import com.canbagi.app.domain.NearbyCallSorter
import com.canbagi.app.ui.theme.CanBagiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Faz 14 G6 — Aktarılan çağrı UI kuralları (K6):
 * - "Aktarılan · X dk önce", sinyal çubuğu YOK, kişi sayısı görünür
 * - Doğrudan üstte, aktarılan altta, özet "+1 aktarılan"
 * - Aktarılana dokununca Ara başlamaz, bilgi sayfası açılır
 * - Doğrudan duyulup birleşince Ara açılır
 * - Ayarlar "Aktarım" anahtarı + taşıyıcı durumu + 360x640 %200 taşmasız
 */
@RunWith(RobolectricTestRunner::class)
class RelayNearbyUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun g6_relayedRowOmitsSignalBarsShowsSummaryLineBlocksFollowAndOpensInfoSheet() {
        val relayed = NearbyCallItem(
            recordKey = "msg:relayed1",
            kisaIdHex = "aa11bb22",
            ageMinutes = 7,
            sightingCount = 1,
            peopleCount = 3,
            rssiDbm = -70,
            uploadedToServer = false,
            isRelayed = true,
            carrierIdHash = "c1c2"
        )
        val direct = NearbyCallItem(
            recordKey = "msg:direct1",
            kisaIdHex = "dd33ee44",
            ageMinutes = 2,
            sightingCount = 4,
            peopleCount = 1,
            rssiDbm = -82,
            uploadedToServer = true,
            isRelayed = false
        )
        // Sıralama: doğrudan üstte, aktarılan altta
        val sorted = NearbyCallSorter.sort(listOf(relayed, direct))
        assertEquals("Dogrudan cagri aktarilandan ustte siralanmalidir", direct.recordKey, sorted[0].recordKey)
        assertEquals("Aktarilan cagri dogrudan sonrasinda yer almalidir", relayed.recordKey, sorted[1].recordKey)

        var directFollowOpened = false
        var relayedFollowOpened = false
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                NearbyAroundMeScreen(
                    items = sorted,
                    isInternetAvailable = false,
                    pendingCount = 2,
                    onSelectCall = { item ->
                        if (item.isRelayed) relayedFollowOpened = true else directFollowOpened = true
                    }
                )
            }
        }

        composeRule.onNodeWithText("1 çağrı duyuluyor").assertIsDisplayed()
        composeRule.onNodeWithTag("nearby_summary_relayed_line").assertIsDisplayed()
        composeRule.onNodeWithText("+1 aktarılan").assertIsDisplayed()
        composeRule.onNodeWithText("Aktarılan · 7 dk önce").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3 kişi", substring = true).performScrollTo().assertIsDisplayed()

        // Doğrudan satırda sinyal çubuğu var, aktarılan satırda sinyal çubuğu KESİNLİKLE YOK
        composeRule.onNodeWithTag("nearby_call_row_${direct.recordKey}").performScrollTo()
        composeRule.onNodeWithTag("signal_bars_${direct.recordKey}", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("signal_bars_${relayed.recordKey}", useUnmergedTree = true).assertDoesNotExist()

        // Aktarılan satıra dokununca Ara açılmaz, bilgi sayfası açılır
        composeRule.onNodeWithTag("nearby_call_row_${relayed.recordKey}").performScrollTo().performClick()
        assertFalse("Aktarilan cagri icin Ara ekranina gecilmemelidir", relayedFollowOpened)
        composeRule.onNodeWithTag("relayed_follow_info_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Bu çağrı doğrudan duyulmuyor. Takip için yaklaşın.").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_relayed_info_ok").performClick()

        // Doğrudan satıra dokununca Ara açılır
        composeRule.onNodeWithTag("nearby_call_row_${direct.recordKey}").performScrollTo().performClick()
        assertTrue("Dogrudan duyulan cagri icin Ara acilmalidir", directFollowOpened)
    }

    @Test
    fun g6_settingsRelaySwitchTogglesAndCompact360x640Font200RendersCleanly() {
        var relayState by mutableStateOf(true)
        var carrier by mutableStateOf(
            CarrierBeaconState(
                isActive = true,
                multiAdvSupported = true,
                reasonCode = "AKTIF",
                userStatusText = "Taşıyıcı yayını: açık (1 kayıt)"
            )
        )
        val relayed = NearbyCallItem(
            recordKey = "msg:compact1",
            kisaIdHex = "11223344",
            ageMinutes = 4,
            sightingCount = 1,
            peopleCount = 2,
            rssiDbm = null,
            uploadedToServer = false,
            isRelayed = true
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, fontScale = 2.0f)) {
                CanBagiTheme(darkTheme = true) {
                    Box(modifier = Modifier.size(360.dp, 640.dp)) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            RelaySettingsSection(
                                relayEnabled = relayState,
                                carrierState = carrier,
                                onToggleRelay = { next ->
                                    relayState = next
                                    carrier = if (next) {
                                        CarrierBeaconState(true, true, "AKTIF", "Taşıyıcı yayını: açık (1 kayıt)")
                                    } else {
                                        CarrierBeaconState(false, true, "RELAY_KAPALI", "Taşıyıcı yayını: kapalı (devre dışı)")
                                    }
                                }
                            )
                            Box(modifier = Modifier.size(360.dp, 520.dp)) {
                                NearbyAroundMeScreen(
                                    items = listOf(relayed),
                                    isInternetAvailable = false,
                                    pendingCount = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("relay_settings_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Aktarım").assertIsDisplayed()
        composeRule.onNodeWithText("Taşıyıcı yayını: açık (1 kayıt)").assertIsDisplayed()
        composeRule.onNodeWithTag("relay_toggle_switch").performClick()
        assertFalse("Anahtara basinca relay kapatilmalidir", relayState)
        composeRule.onNodeWithText("Taşıyıcı yayını: kapalı (devre dışı)").assertIsDisplayed()
        composeRule.onNodeWithText("+1 aktarılan").performScrollTo().assertIsDisplayed()
    }
}
