package com.canbagi.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.FollowIndicatorState
import com.canbagi.app.domain.FollowSignalController
import com.canbagi.app.domain.FollowSignalUiState
import com.canbagi.app.domain.NearbyBadgeTracker
import com.canbagi.app.domain.NearbyCallItem
import com.canbagi.app.domain.SignalStrengthLevel
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.core.SosState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Faz 10 G5 — "Çevremde" sekmesi, "Ara" ekranı (SearchEngine), rozet, titreşim üst sınırı,
 * 8 sn sinyal zaman aşımı, keep-screen-on sınırı ve yasak metin (mesafe/jargon/eski uyarı) testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-480dpi")
class NearbyAndFollowUiTest {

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
    fun g5a_nearbyListSortsStrongestFirstAndMarksStale30MinAndNeverShowsDistanceOrForbiddenText() {
        val items = listOf(
            NearbyCallItem("weak", "11112222", ageMinutes = 3, sightingCount = 2, peopleCount = 1, rssiDbm = -90),
            NearbyCallItem("strong", "33334444", ageMinutes = 4, sightingCount = 7, peopleCount = 2, rssiDbm = -54),
            NearbyCallItem("stale", "55556666", ageMinutes = 35, sightingCount = 5, peopleCount = 1, rssiDbm = -50)
        )
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                NearbyAroundMeScreen(
                    items = items,
                    isInternetAvailable = true,
                    pendingCount = 1
                )
            }
        }

        val strongTop = composeRule.onNodeWithTag("nearby_call_row_strong").getUnclippedBoundsInRoot().top
        val weakTop = composeRule.onNodeWithTag("nearby_call_row_weak").getUnclippedBoundsInRoot().top
        val staleTop = composeRule.onNodeWithTag("nearby_call_row_stale").getUnclippedBoundsInRoot().top
        assertTrue(
            "En güçlü güncel sinyal zayıf sinyalin ÜSTÜNDE sıralanmalı (strong=$strongTop, weak=$weakTop)",
            strongTop < weakTop
        )
        assertTrue("30 dk+ eski kayıt listenin ALTINDA olmalı", weakTop < staleTop)
        composeRule.onNodeWithText("Eski").assertIsDisplayed()
        composeRule.onNodeWithText("Yapı tehlikeli olabilir. Önce 112'yi arayın ve yerinizi bildirin.").assertIsDisplayed()

        val all = collectAllVisibleText()
        for (forbidden in listOf("metre", "mesafe", "RSSI", "BLE", "kurtarıcı değilsiniz", "enkaza girmeyin", "Yakınımdakiler")) {
            assertFalse("Çevremde ekranında yasak ifade ('$forbidden') bulunmamalı:\n$all", all.contains(forbidden, ignoreCase = true))
        }
    }

    @Test
    fun g5a_nearbyEmptyNoConsentAndBluetoothOffStates() {
        var consent by mutableStateOf(false)
        var btOn by mutableStateOf(false)
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                NearbyAroundMeScreen(
                    items = emptyList(),
                    isInternetAvailable = false,
                    pendingCount = 0,
                    consentAccepted = consent,
                    bluetoothEnabled = btOn
                )
            }
        }
        composeRule.onNodeWithTag("nearby_no_consent_card").assertIsDisplayed()
        composeRule.onNodeWithText("Çevremdekileri görmek için önce izin vermelisiniz.").assertIsDisplayed()

        consent = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Şu an yakınınızda çağrı yok.").assertIsDisplayed()
        composeRule.onNodeWithText("Bluetooth kapalı").assertIsDisplayed()
        composeRule.onNodeWithTag("nearby_btn_open_bt").assertIsDisplayed()
    }

    @Test
    fun g5a_nearbyBadgeCounts1To9PlusAndResetsWhenTabOpened() {
        val tracker = NearbyBadgeTracker()
        tracker.onCallsUpdated(setOf("a", "b"), isNearbyTabOpen = false)
        assertEquals("2", tracker.badgeText())

        // 10+ çağrıda "9+"
        tracker.onCallsUpdated((1..12).map { "k$it" }.toSet(), isNearbyTabOpen = false)
        assertEquals("9+", tracker.badgeText())

        // Sekme açılınca rozet sıfırlanır
        tracker.onNearbyTabOpened((1..12).map { "k$it" }.toSet())
        assertEquals("Çevremde sekmesi açılınca okunmamış rozet 0 olmalı", 0, tracker.unreadCount)
        assertNull("Rozet sıfırlandığında badgeText null olmalı", tracker.badgeText())
    }

    @Test
    fun g5b_followSignalWarmingCoolingTrendsAnd8SecondTimeout() {
        var nowMs = 1_000L
        val ctrl = FollowSignalController(
            targetKisaIdHex = "a1b2c3d4",
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            }
        )

        // İlk örnekler -84 dBm taban (en az 3 örnek ve >= 4 sn pencere) -> sonra -60 dBm'e yükselir (Isınıyor / WARMING)
        var lastState = ctrl.uiState
        for (r in listOf(-84, -84, -84, -74, -64, -56)) {
            nowMs += 2_000L
            lastState = ctrl.onSignalSample(r).first
        }
        assertEquals(
            "RSSI belirgin yükseldiğinde gösterge WARMING (Isınıyor) olmalı",
            FollowIndicatorState.WARMING,
            lastState.indicator
        )
        assertTrue(lastState.warmingTransitions >= 1)

        // Şimdi -88 dBm'e düşer (Soğuyor / COOLING)
        for (r in listOf(-70, -82, -88, -90, -92)) {
            nowMs += 2_000L
            lastState = ctrl.onSignalSample(r).first
        }
        assertEquals(
            "RSSI belirgin düştüğünde gösterge COOLING (Soğuyor) olmalı",
            FollowIndicatorState.COOLING,
            lastState.indicator
        )
        assertTrue(lastState.coolingTransitions >= 1)

        // Dinamik zaman aşımı: max(15 sn, 3*2 sn = 6 sn) = 15 sn -> 15 sn sinyal gelmezse NO_SIGNAL
        nowMs += 15_000L
        val timedOut = ctrl.tick()
        assertEquals(
            "Dinamik zaman aşımı (15 sn) sonrası sinyal gelmeyince gösterge NO_SIGNAL olmalı",
            FollowIndicatorState.NO_SIGNAL,
            timedOut.indicator
        )
        assertEquals(1, timedOut.timeoutCount)
    }

    @Test
    fun g5b_followHapticRateLimitNeverExceeds3PerSecondAndZeroOnCooling() {
        var nowMs = 10_000L
        val ctrl = FollowSignalController(
            targetKisaIdHex = "deadbeef",
            clock = object : Clock {
                override fun monotonicMs() = nowMs
                override fun epochSecondsHint() = 1_770_000_000L
            }
        )
        // Faz 11 G3: En az 3 örnek / 4 sn penceresini geçmek için ilk 2 taban örnek (t=6s, t=8s)
        nowMs = 6_000L
        ctrl.onSignalSample(-84)
        nowMs = 8_000L
        ctrl.onSignalSample(-84)

        // 1 saniye içinde 20 hızlı ısınan örnek gönder -> en fazla 3 titreşim darbesi!
        var pulsesInWindow = 0
        for (i in 0 until 20) {
            nowMs = 10_000L + (i * 40L) // 800ms toplam aralık
            val (_, pulsed) = ctrl.onSignalSample(-80 + i * 2)
            if (pulsed) pulsesInWindow++
        }
        assertTrue(
            "1 saniyede titreşim darbesi üst sınırı 3 olmalı (mevcut=$pulsesInWindow)",
            pulsesInWindow in 1..3
        )

        // Soğuyor durumunda titreşim ASLA tetiklenmez
        nowMs = 20_000L
        var coolingPulses = 0
        for (r in listOf(-60, -75, -85, -92, -96)) {
            nowMs += 1_000L
            val (st, pulsed) = ctrl.onSignalSample(r)
            if (st.indicator == FollowIndicatorState.COOLING && pulsed) coolingPulses++
        }
        assertEquals("Soğuyor durumunda titreşim tetiklenmemeli", 0, coolingPulses)
    }

    @Test
    fun g5b_keepScreenOnActiveOnlyOnFollowScreenAndClearedOnExitAndNoDistanceInUi() {
        val keepEvents = mutableListOf<Boolean>()
        var showFollow by mutableStateOf(false)

        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                if (showFollow) {
                    FollowSignalScreen(
                        uiState = FollowSignalUiState(
                            targetKisaIdShort = "a1b2c3",
                            indicator = FollowIndicatorState.WARMING,
                            signalLevel = SignalStrengthLevel.STRONG,
                            secondsSinceLastSeen = 2L
                        ),
                        onCall112 = {},
                        onBack = { showFollow = false },
                        onKeepScreenOnChanged = { keepEvents.add(it) }
                    )
                } else {
                    ReadySosScreen(
                        state = VictimSosUiState(sosState = SosState.IDLE, batteryPercent = 80),
                        onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                    )
                }
            }
        }

        // Hazır ekranda FLAG_KEEP_SCREEN_ON açılmamalı
        assertTrue("Ara ekranı dışında FLAG_KEEP_SCREEN_ON çağrılmamalı", keepEvents.isEmpty())

        // Ara ekranına geç -> true; yasak metin (mesafe/metre/koordinat) YOK
        showFollow = true
        composeRule.waitForIdle()
        assertEquals("Ara ekranı açılınca FLAG_KEEP_SCREEN_ON true olmalı", listOf(true), keepEvents)
        composeRule.onNodeWithText("Yaklaşıyorsunuz").assertIsDisplayed()
        composeRule.onNodeWithText("Son duyulma: 2 sn önce").assertIsDisplayed()
        val all = collectAllVisibleText()
        for (forbidden in listOf("metre", "mesafe", "RSSI", "BLE", "39.", "32.")) {
            assertFalse("Ara ekranında yasak ifade ('$forbidden') bulunmamalı:\n$all", all.contains(forbidden, ignoreCase = true))
        }

        // Ara ekranından çık -> false (temizlenmeli!)
        showFollow = false
        composeRule.waitForIdle()
        assertEquals("Ara ekranından çıkınca FLAG_KEEP_SCREEN_ON temizlenmeli (false)", listOf(true, false), keepEvents)
    }

    @Test
    fun g5c_readyScreenHasSegmentedSelectorAndTouchTargetsAtLeast56dp() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                ReadySosScreen(
                    state = VictimSosUiState(sosState = SosState.IDLE, peopleCount = 2, batteryPercent = 80),
                    onSelectPeople = {}, onTriggerSos = {}, onCall112 = {}
                )
            }
        }
        val segBounds = composeRule.onNodeWithTag("people_segmented_selector").getUnclippedBoundsInRoot()
        assertTrue("Segmentli seçici >= 56dp yükseklikte olmalı", (segBounds.bottom - segBounds.top) >= 56.dp)
        composeRule.onNodeWithTag("btn_call_112").assertIsDisplayed()
    }

    @Test
    fun g2_followScreenShowsTargetSummaryMatchingListRowWithoutKisaIdOrDistance() {
        val item = NearbyCallItem(
            recordKey = "c1",
            kisaIdHex = "a1b2c3d4",
            ageMinutes = 4,
            sightingCount = 7,
            peopleCount = 2,
            rssiDbm = -58
        )
        val expectedSummary = item.followSummaryLabel()
        assertEquals("4 dk önce duyuldu · 2 kişi", expectedSummary)

        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                FollowSignalScreen(
                    uiState = FollowSignalUiState(
                        targetKisaIdShort = item.kisaIdHex.take(6),
                        targetSummaryLabel = expectedSummary,
                        indicator = FollowIndicatorState.WARMING,
                        signalLevel = SignalStrengthLevel.STRONG,
                        secondsSinceLastSeen = 2L
                    ),
                    onCall112 = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("follow_target_summary").assertIsDisplayed()
        composeRule.onNodeWithText("4 dk önce duyuldu · 2 kişi").assertIsDisplayed()
        val all = collectAllVisibleText()
        for (forbidden in listOf("a1b2c3d4", "a1b2c3", "metre", "mesafe")) {
            assertFalse("Ara ekranında yasak ifade ('$forbidden') bulunmamalı:\n$all", all.contains(forbidden, ignoreCase = true))
        }
    }

    @Test
    fun g4_noResValuesFilesContainLegacyRescuerText() {
        val userDir = java.io.File(System.getProperty("user.dir") ?: ".")
        val resDir = listOf(
            java.io.File(userDir, "src/main/res"),
            java.io.File(userDir, "android/app/src/main/res")
        ).firstOrNull { it.exists() }
        assertTrue("res dizini bulunmalı", resDir != null)
        val valuesDirs = resDir!!.listFiles { f -> f.isDirectory && f.name.startsWith("values") } ?: emptyArray()
        assertTrue("En az bir values dizini olmalı", valuesDirs.isNotEmpty())
        val forbiddenPhrases = listOf("kurtarıcı değilsiniz", "enkaza girmeyin", "name=\"safety_notice\"", "name=\"volunteer_warning\"", "name=\"wizard_step1_body\"")
        for (dir in valuesDirs) {
            dir.listFiles { f -> f.isFile }?.forEach { file ->
                val content = file.readText().lowercase()
                for (phrase in forbiddenPhrases) {
                    assertFalse(
                        "${file.name} içinde eski ifade/anahtar ('$phrase') bulunmamalı",
                        content.contains(phrase)
                    )
                }
            }
        }
    }
}
