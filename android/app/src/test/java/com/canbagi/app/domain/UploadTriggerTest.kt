package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Faz 9.5 G1 — UploadTrigger birim testleri (Android'den bağımsız).
 */
class UploadTriggerTest {

    @Test
    fun whenServiceRunning_triggersDirectUploadAndNotWorkManager() {
        var directCalls = 0
        var wmCalls = 0
        val trigger = UploadTrigger(
            isProtectionServiceRunning = { true },
            isInternetAvailable = { true },
            runDirectUpload = { done ->
                directCalls++
                done()
            },
            enqueueWorkManagerFallback = { wmCalls++ }
        )

        val path = trigger.onConnectivityChanged(true)
        assertEquals("Koruma Modu servisi çalışırken doğrudan servis içi yükleme kullanılmalı", UploadDispatchPath.DIRECT_IN_SERVICE, path)
        assertEquals("Servis çalışırken doğrudan yükleme 1 kez çağrılmalı", 1, directCalls)
        assertEquals("Servis çalışırken WorkManager yedeğine gidilmemeli", 0, wmCalls)
    }

    @Test
    fun whenServiceNotRunning_fallsBackToWorkManager() {
        var directCalls = 0
        var wmCalls = 0
        val trigger = UploadTrigger(
            isProtectionServiceRunning = { false },
            isInternetAvailable = { true },
            runDirectUpload = { done -> directCalls++; done() },
            enqueueWorkManagerFallback = { wmCalls++ }
        )

        val path = trigger.onConnectivityChanged(true)
        assertEquals("Servis çalışmıyorken WorkManager yedeği kullanılmalı", UploadDispatchPath.WORKMANAGER_FALLBACK, path)
        assertEquals(0, directCalls)
        assertEquals(1, wmCalls)
    }

    @Test
    fun doubleTriggerWhileInFlight_deduplicatesToSingleUpload() {
        var directCalls = 0
        var finishCallback: (() -> Unit)? = null
        val trigger = UploadTrigger(
            isProtectionServiceRunning = { true },
            isInternetAvailable = { true },
            runDirectUpload = { done ->
                directCalls++
                finishCallback = done
            },
            enqueueWorkManagerFallback = {}
        )

        assertEquals(UploadDispatchPath.DIRECT_IN_SERVICE, trigger.onConnectivityChanged(true))
        assertEquals("İlk yükleme sürerken ikinci tetikleme atlanmalı", UploadDispatchPath.SKIPPED_IN_FLIGHT, trigger.onConnectivityChanged(true))
        assertEquals(1, directCalls)

        // İlk yükleme bitince yeni tetikleme tekrar çalışabilir
        finishCallback?.invoke()
        assertFalse(trigger.isInFlight())
        assertEquals(UploadDispatchPath.DIRECT_IN_SERVICE, trigger.onConnectivityChanged(true))
        assertEquals(2, directCalls)
    }

    @Test
    fun connectivityFlapping_offlineSkippedAndOnlineTriggersOncePerCycle() {
        var online = false
        var directCalls = 0
        val trigger = UploadTrigger(
            isProtectionServiceRunning = { true },
            isInternetAvailable = { online },
            runDirectUpload = { done ->
                directCalls++
                done()
            },
            enqueueWorkManagerFallback = {}
        )

        assertEquals(UploadDispatchPath.SKIPPED_OFFLINE, trigger.onConnectivityChanged(false))
        assertEquals(0, directCalls)

        online = true
        assertEquals(UploadDispatchPath.DIRECT_IN_SERVICE, trigger.onConnectivityChanged(true))
        online = false
        assertEquals(UploadDispatchPath.SKIPPED_OFFLINE, trigger.onConnectivityChanged(false))
        online = true
        assertEquals(UploadDispatchPath.DIRECT_IN_SERVICE, trigger.onConnectivityChanged(true))
        assertEquals(2, directCalls)
    }
}
