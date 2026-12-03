package com.canbagi.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.BroadcastLiveness
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.PriorityWarningBanner
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.LocalCanBagiColors
import com.canbagi.core.SosState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Faz 9.4 G1, G2, G3, G5c — Küçük ekranda (360x640dp) ve %200 yazı boyutunda
 * sabit alt eylem çubuğu, durum dairesi boyutu (120dp), 10 sn bilgi kartı kapanması ve alt gezinme çubuğu testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-320dpi")
class PinnedActionBarLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun g1_activeScreen360x640Font200_call112AndStopButtonsVisibleInsideViewportWithoutScrolling() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                CanBagiTheme(darkTheme = true) {
                    ActiveSosScreen(
                        state = VictimSosUiState(
                            sosState = SosState.ACTIVE,
                            protectionModeActive = true,
                            batteryPercent = 70,
                            hasLocation = true,
                            locationAgeSeconds = 120
                        ),
                        liveness = BroadcastLiveness(true, 3L, false),
                        nowMonotonicMs = 60_000L,
                        reduceMotion = true,
                        onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                    )
                }
            }
        }

        val rootBounds = composeRule.onRoot().getBoundsInRoot()
        composeRule.onNodeWithTag("active_pinned_bottom_bar").assertIsDisplayed()

        val call112Node = composeRule.onNodeWithTag("btn_call_112")
        call112Node.assertIsDisplayed()
        val callBounds = call112Node.getUnclippedBoundsInRoot()
        assertTrue(
            "112'yi Ara düğmesi 360x640/%200 ekranda kaydırmadan sınırlar içinde olmalı (bottom=${callBounds.bottom}, viewport=${rootBounds.bottom})",
            callBounds.top >= rootBounds.top && callBounds.bottom <= rootBounds.bottom + 1.dp
        )

        val stopNode = composeRule.onNodeWithTag("btn_stop_call")
        stopNode.assertIsDisplayed()
        val stopBounds = stopNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Çağrıyı Durdur düğmesi 360x640/%200 ekranda kaydırmadan sınırlar içinde olmalı (bottom=${stopBounds.bottom}, viewport=${rootBounds.bottom})",
            stopBounds.top >= rootBounds.top && stopBounds.bottom <= rootBounds.bottom + 1.dp
        )
    }

    @Test
    fun g1_readyScreen360x640Font200WithWarningBanner_call112VisibleInsideViewportWithoutScrolling() {
        val banner = PriorityWarningBanner(
            PriorityBannerKind.BLUETOOTH_OFF,
            "Bluetooth kapalı. Çağrı duyulamaz.",
            "Bluetooth'u Aç"
        )
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                CanBagiTheme(darkTheme = false) {
                    Scaffold(
                        containerColor = LocalCanBagiColors.current.background,
                        bottomBar = { CanBagiBottomNavBar(selectedTab = 0, onSelectTab = {}) }
                    ) { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(inner)
                                .consumeWindowInsets(inner)
                        ) {
                            ReadySosScreen(
                                state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 78),
                                warningBanner = banner,
                                onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                            )
                        }
                    }
                }
            }
        }

        val rootBounds = composeRule.onRoot().getBoundsInRoot()
        composeRule.onNodeWithTag("ready_pinned_bottom_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()

        val call112Node = composeRule.onNodeWithTag("btn_call_112")
        call112Node.assertIsDisplayed()
        val callBounds = call112Node.getUnclippedBoundsInRoot()
        assertTrue(
            "Hazır ekranda uyarı bandı ve alt gezinme çubuğu varken 112 düğmesi kaydırmadan görünür olmalı (bottom=${callBounds.bottom}, viewport=${rootBounds.bottom})",
            callBounds.top >= rootBounds.top && callBounds.bottom <= rootBounds.bottom + 1.dp
        )
    }

    @Test
    fun g2_compactStatusCircleIs120dp_andTipAutoDismissesAfter10sWhileStayingInDetails() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        protectionModeActive = true,
                        batteryPercent = 72,
                        hasLocation = true,
                        locationAgeSeconds = 60
                    ),
                    liveness = BroadcastLiveness(true, 2L, false),
                    nowMonotonicMs = 60_000L,
                    reduceMotion = true,
                    onCall112 = {}, onCancelSos = {}, onMarkSafe = {}, onRestartBroadcast = {}
                )
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        val circleBounds = composeRule.onNodeWithTag("active_status_circle").getUnclippedBoundsInRoot()
        val circleHeight = circleBounds.bottom - circleBounds.top
        assertTrue(
            "Küçük ekranda (<700dp) durum dairesi 120dp olmalı (mevcut=$circleHeight)",
            circleHeight in 118.dp..122.dp
        )

        // İlk açılışta bilgi kartı görünür
        composeRule.onNodeWithTag("active_auto_dismiss_tip").assertExists()

        // 10 saniye sonra ana ekrandan kendiliğinden kapanır
        composeRule.mainClock.advanceTimeBy(10_500L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("active_auto_dismiss_tip").assertDoesNotExist()

        // "Ayrıntılar" açıldığında bilgi metni orada mevcuttur
        composeRule.onNodeWithContentDescription("Ayrıntıları aç veya kapat").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Şebeke varsa önce 112'yi arayın", substring = true).assertExists()
    }

    @Test
    fun g3_bottomNavBarIsVisibleWhenIdleAndHiddenDuringActiveCall() {
        var sosActive by mutableStateOf(false)
        composeRule.setContent {
            CanBagiTheme(darkTheme = sosActive) {
                Scaffold(
                    containerColor = LocalCanBagiColors.current.background,
                    bottomBar = {
                        if (!sosActive) {
                            CanBagiBottomNavBar(selectedTab = 0, onSelectTab = {})
                        }
                    }
                ) { inner ->
                    Box(modifier = Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
                        VictimSosSection(
                            state = VictimSosUiState(
                                sosState = if (sosActive) SosState.ACTIVE else SosState.IDLE,
                                protectionModeActive = sosActive,
                                batteryPercent = 80
                            ),
                            onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}, onMarkSafe = {},
                            reduceMotion = true
                        )
                    }
                }
            }
        }

        // Hazır ekranda alt gezinme çubuğu görünür ("Yardım İste" / "Çevremde")
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Yardım İste").assertIsDisplayed()
        composeRule.onNodeWithText("Çevremde").assertIsDisplayed()

        // Aktif çağrıda gizlenir
        sosActive = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertDoesNotExist()

        // Çağrı bitince geri gelir
        sosActive = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("canbagi_bottom_nav_bar").assertIsDisplayed()
    }

    @Test
    fun g4_followScreen360x640Font200_pinnedCall112AndBackButtonsVisibleWithoutScrolling() {
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                CanBagiTheme(darkTheme = false) {
                    FollowSignalScreen(
                        uiState = com.canbagi.app.domain.FollowSignalUiState(
                            targetKisaIdShort = "a1b2c3",
                            indicator = com.canbagi.app.domain.FollowIndicatorState.WARMING,
                            signalLevel = com.canbagi.app.domain.SignalStrengthLevel.STRONG,
                            secondsSinceLastSeen = 3L
                        ),
                        onCall112 = {},
                        onBack = {}
                    )
                }
            }
        }
        val rootBounds = composeRule.onRoot().getBoundsInRoot()
        composeRule.onNodeWithTag("follow_pinned_bottom_bar").assertIsDisplayed()
        val callBounds = composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed().getUnclippedBoundsInRoot()
        val backBounds = composeRule.onNodeWithTag("btn_follow_back").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Ara ekranı 112 düğmesi 360x640/%200 sınırları içinde olmalı", callBounds.bottom <= rootBounds.bottom + 1.dp)
        assertTrue("Ara ekranı Geri düğmesi 360x640/%200 sınırları içinde olmalı", backBounds.bottom <= rootBounds.bottom + 1.dp)
    }

    @Test
    fun g1_nearby360x640Font200_safetyCardVisibleImmediatelyBelowSummaryWithoutScrolling() {
        val items = (1..5).map { idx ->
            com.canbagi.app.domain.NearbyCallItem(
                recordKey = "c$idx",
                kisaIdHex = "a1b2c30$idx",
                ageMinutes = idx * 2,
                sightingCount = 4,
                peopleCount = 1,
                rssiDbm = -55 - idx * 5
            )
        }
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                CanBagiTheme(darkTheme = false) {
                    Scaffold(
                        containerColor = LocalCanBagiColors.current.background,
                        bottomBar = { CanBagiBottomNavBar(selectedTab = 1, onSelectTab = {}) }
                    ) { inner ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(inner)
                                .consumeWindowInsets(inner)
                        ) {
                            NearbyAroundMeScreen(
                                items = items,
                                isInternetAvailable = true,
                                pendingCount = 0
                            )
                        }
                    }
                }
            }
        }

        val rootBounds = composeRule.onRoot().getBoundsInRoot()
        val summaryBounds = composeRule.onNodeWithTag("nearby_summary_card").assertIsDisplayed().getUnclippedBoundsInRoot()
        val safetyNode = composeRule.onNodeWithTag("nearby_safety_info_card")
        safetyNode.assertIsDisplayed()
        val safetyBounds = safetyNode.getUnclippedBoundsInRoot()
        val scrollBounds = composeRule.onNodeWithTag("nearby_scrollable_content").getUnclippedBoundsInRoot()

        assertTrue(
            "Güvenlik kartı 360x640/%200 ekranda kaydırmadan görünür olmalı (top=${safetyBounds.top}, bottom=${safetyBounds.bottom}, viewport=${rootBounds.bottom})",
            safetyBounds.top >= rootBounds.top && safetyBounds.bottom <= rootBounds.bottom + 1.dp
        )
        assertTrue(
            "Güvenlik kartı özet kartının hemen altında ve kaydırılan listenin üstünde olmalı (summaryBottom=${summaryBounds.bottom}, safetyTop=${safetyBounds.top}, safetyBottom=${safetyBounds.bottom}, scrollTop=${scrollBounds.top})",
            safetyBounds.top >= summaryBounds.bottom - 2.dp && safetyBounds.bottom <= scrollBounds.top + 2.dp
        )
    }

    @Test
    fun g5_compact360x640_scrollableContentAtLeast200dpOnReadyNearbyAndFollow() {
        var screenMode by mutableStateOf(0) // 0=Hazır, 1=Çevremde, 2=Ara
        val items = listOf(
            com.canbagi.app.domain.NearbyCallItem("c1", "a1b2c3d4", ageMinutes = 4, sightingCount = 7, peopleCount = 2, rssiDbm = -58)
        )
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                when (screenMode) {
                    0 -> Scaffold(
                        containerColor = LocalCanBagiColors.current.background,
                        bottomBar = { CanBagiBottomNavBar(selectedTab = 0, onSelectTab = {}) }
                    ) { inner ->
                        Box(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
                            ReadySosScreen(
                                state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 80),
                                onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                            )
                        }
                    }
                    1 -> Scaffold(
                        containerColor = LocalCanBagiColors.current.background,
                        bottomBar = { CanBagiBottomNavBar(selectedTab = 1, onSelectTab = {}) }
                    ) { inner ->
                        Box(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
                            NearbyAroundMeScreen(items = items, isInternetAvailable = true, pendingCount = 0)
                        }
                    }
                    else -> FollowSignalScreen(
                        uiState = com.canbagi.app.domain.FollowSignalUiState(
                            targetKisaIdShort = "a1b2c3",
                            targetSummaryLabel = "4 dk önce duyuldu · 2 kişi",
                            indicator = com.canbagi.app.domain.FollowIndicatorState.WARMING,
                            signalLevel = com.canbagi.app.domain.SignalStrengthLevel.STRONG,
                            secondsSinceLastSeen = 2L
                        ),
                        onCall112 = {}, onBack = {}
                    )
                }
            }
        }

        val readyBounds = composeRule.onNodeWithTag("ready_scrollable_content").getBoundsInRoot()
        val readyHeight = readyBounds.bottom - readyBounds.top
        assertTrue("Hazır ekranı kaydırılan içerik alanı >= 200dp olmalı (mevcut=$readyHeight)", readyHeight >= 200.dp)

        screenMode = 1
        composeRule.waitForIdle()
        val nearbyBounds = composeRule.onNodeWithTag("nearby_scrollable_content").getBoundsInRoot()
        val nearbyHeight = nearbyBounds.bottom - nearbyBounds.top
        assertTrue("Çevremde ekranı kaydırılan içerik alanı >= 200dp olmalı (mevcut=$nearbyHeight)", nearbyHeight >= 200.dp)

        screenMode = 2
        composeRule.waitForIdle()
        val followBounds = composeRule.onNodeWithTag("follow_scrollable_content").getBoundsInRoot()
        val followHeight = followBounds.bottom - followBounds.top
        assertTrue("Ara ekranı kaydırılan içerik alanı >= 200dp olmalı (mevcut=$followHeight)", followHeight >= 200.dp)
    }
}
