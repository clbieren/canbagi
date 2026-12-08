package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 11 G5 — NetworkStateTracker (activeNetwork okumadan NetworkCallback kümesi + 1 sn debounce) testleri.
 */
class NetworkStateTrackerTest {

    @Test
    fun g5_onLostTransitionsToOfflineWithoutReadingActiveNetwork() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val transitions = mutableListOf<Boolean>()
        val tracker = NetworkStateTracker(
            clock = clock,
            scheduleDelayed = { d, act -> scheduled.add(d to act) },
            debounceMs = 1_000L,
            onTransition = { transitions.add(it) }
        )

        tracker.seedInitialNetwork(networkId = 100L, hasInternet = true, isValidated = true)
        assertTrue(tracker.isOnline.value)

        // Ağ kayboldu -> hemen (ve debounce sonrası) offline!
        nowMs += 2_000L
        tracker.onLost(100L)
        while (scheduled.isNotEmpty()) {
            val (d, act) = scheduled.removeAt(0)
            nowMs += d
            act()
        }
        assertFalse("onLost sonrası internet false olmalı", tracker.isOnline.value)
        assertFalse(tracker.isOnlineNow())
    }

    @Test
    fun g5_losingOneOfTwoValidatedNetworksStaysOnline_andValidationLossTurnsOffline_andDebounceFiltersFlap() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        val transitions = mutableListOf<Boolean>()
        val tracker = NetworkStateTracker(
            clock = clock,
            scheduleDelayed = { d, act -> scheduled.add(d to act) },
            debounceMs = 1_000L,
            onTransition = { transitions.add(it) }
        )

        // 2 ağ: Wi-Fi (1) ve Hücresel (2)
        tracker.seedInitialNetwork(1L, hasInternet = true, isValidated = true)
        tracker.onCapabilitiesChanged(2L, hasInternet = true, isValidated = true)
        assertTrue(tracker.isOnline.value)

        // Wi-Fi kesilirse Hücresel kaldığı için hâlâ online
        nowMs += 2_000L
        tracker.onLost(1L)
        assertTrue(tracker.isOnlineNow())

        // Hücresel VALIDATED kaybederse -> artık offline
        tracker.onCapabilitiesChanged(2L, hasInternet = true, isValidated = false)
        while (scheduled.isNotEmpty()) {
            val (d, act) = scheduled.removeAt(0)
            nowMs += d
            act()
        }
        assertFalse(tracker.isOnline.value)

        // Hızlı gidip gelme (300 ms içinde aç-kapa) titreme yapmaz
        transitions.clear()
        nowMs += 500L
        tracker.onCapabilitiesChanged(3L, hasInternet = true, isValidated = true)
        nowMs += 300L
        tracker.onLost(3L)
        while (scheduled.isNotEmpty()) {
            val (d, act) = scheduled.removeAt(0)
            nowMs += d
            act()
        }
        assertEquals("Kısa gel-git sırasında false->true->false titremesi olmamalı", emptyList<Boolean>(), transitions)
    }
}
