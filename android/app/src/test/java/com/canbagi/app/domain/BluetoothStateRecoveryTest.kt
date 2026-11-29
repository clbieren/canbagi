package com.canbagi.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.5 G2 — BluetoothStateRecoveryManager birim testleri (sahte adapter durum geçişleri).
 */
class BluetoothStateRecoveryTest {

    @Test
    fun btOffThenOn_whileProtectionActive_showsWarningThenAutoRestartsAdvAndScan() {
        var advRestarts = 0
        var scanRestarts = 0
        val mgr = BluetoothStateRecoveryManager(
            isProtectionActive = { true },
            restartAdvertising = { advRestarts++; true },
            restartScanning = { scanRestarts++; true },
            scheduleDelayed = { _, action -> action() }
        )

        mgr.onBluetoothStateChanged(BluetoothAdapterState.OFF)
        assertTrue("Bluetooth kapanınca uyarı bandı gösterilmeli", mgr.showBluetoothOffWarning)
        assertEquals(1, mgr.offEventCount)
        assertEquals(0, advRestarts)

        mgr.onBluetoothStateChanged(BluetoothAdapterState.ON)
        assertFalse("Bluetooth açılınca uyarı bandı kapanmalı", mgr.showBluetoothOffWarning)
        assertEquals(1, mgr.onEventCount)
        assertEquals("Koruma Modu aktifken Bluetooth açılınca yayın kendiliğinden yeniden başlamalı", 1, advRestarts)
        assertEquals("Koruma Modu aktifken Bluetooth açılınca tarama kendiliğinden yeniden başlamalı", 1, scanRestarts)
    }

    @Test
    fun rapidFlapping_cancelsStaleRetriesAndRestartsCleanlyOnFinalOn() {
        val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
        var allowSuccess = false
        var restarts = 0
        val mgr = BluetoothStateRecoveryManager(
            isProtectionActive = { true },
            restartAdvertising = { restarts++; allowSuccess },
            restartScanning = { allowSuccess },
            scheduleDelayed = { d, a -> scheduled.add(d to a) }
        )

        // OFF -> ON (başarısız -> bekleme kuyruğuna girer) -> tekrar OFF -> ON (başarılı)
        mgr.onBluetoothStateChanged(BluetoothAdapterState.OFF)
        mgr.onBluetoothStateChanged(BluetoothAdapterState.ON)
        assertEquals(1, scheduled.size)
        val staleRetry = scheduled.first().second

        mgr.onBluetoothStateChanged(BluetoothAdapterState.OFF)
        allowSuccess = true
        mgr.onBluetoothStateChanged(BluetoothAdapterState.ON)
        val countAfterFinalOn = restarts

        // Eski nesil (stale) retry çalıştırılsa bile yok sayılmalı
        staleRetry.invoke()
        assertEquals("Eski nesil yeniden deneme iptal edilmiş olmalı", countAfterFinalOn, restarts)
        assertFalse(mgr.retriesExhausted)
    }

    @Test
    fun repeatedFailures_usesExponentialBackoffAndStopsAtMax5Attempts() {
        val delays = mutableListOf<Long>()
        var attempts = 0
        val mgr = BluetoothStateRecoveryManager(
            isProtectionActive = { true },
            restartAdvertising = { attempts++; false },
            restartScanning = { false },
            scheduleDelayed = { d, action ->
                delays.add(d)
                action()
            },
            maxAttempts = 5,
            baseBackoffMs = 1_000L
        )

        mgr.onBluetoothStateChanged(BluetoothAdapterState.OFF)
        mgr.onBluetoothStateChanged(BluetoothAdapterState.ON)

        assertEquals("En fazla 5 yeniden başlatma denemesi yapılmalı", 5, attempts)
        assertTrue("5 başarısız deneme sonrası retriesExhausted true olmalı", mgr.retriesExhausted)
        assertEquals("Üstel bekleme sırası 1s, 2s, 4s, 8s olmalı", listOf(1_000L, 2_000L, 4_000L, 8_000L), delays)
    }

    @Test
    fun airplaneModeTurnsOffBt_thenManualBtOn_restartsProtection() {
        var advRestarts = 0
        val mgr = BluetoothStateRecoveryManager(
            isProtectionActive = { true },
            restartAdvertising = { advRestarts++; true },
            restartScanning = { true },
            scheduleDelayed = { _, a -> a() }
        )

        mgr.onAirplaneModeChanged(airplaneModeOn = true, bluetoothCurrentlyEnabled = false)
        assertTrue(mgr.showBluetoothOffWarning)
        assertFalse(mgr.isBluetoothOn)

        mgr.onAirplaneModeChanged(airplaneModeOn = true, bluetoothCurrentlyEnabled = true)
        assertFalse(mgr.showBluetoothOffWarning)
        assertTrue(mgr.isBluetoothOn)
        assertEquals(1, advRestarts)
    }
}
