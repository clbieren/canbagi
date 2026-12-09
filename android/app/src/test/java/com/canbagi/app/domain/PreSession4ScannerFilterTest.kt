package com.canbagi.app.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.canbagi.app.platform.AndroidBleScanner
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Bugfix #1 — A/B/C Tarama Deneyi Varyant B'nin ortam BLE cihazlarıyla şişmesini engelleme doğrulaması.
 */
@RunWith(RobolectricTestRunner::class)
class PreSession4ScannerFilterTest {

    @Test
    fun bugfix1_companyIdFilterExcludesAmbientNonCanBagiBleFromVariantB() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val scheduled = mutableListOf<() -> Unit>()
        lateinit var runnerRef: ScanExperimentRunner
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val scanner = AndroidBleScanner(
            context = ctx,
            useInternalGuard = false,
            onRawScanObserved = { /* yalnız orkestratör canlılığı için; deneyi beslemez */ },
            onCompanyMatchedRawObserved = { rssi -> runnerRef.onRawFrameObserved(rssi) }
        )
        runnerRef = ScanExperimentRunner(
            scanner = scanner,
            clock = clock,
            scheduleDelayed = { _, action -> scheduled.add(action) },
            setGattSuspended = {},
            phaseDurationMs = 60_000L
        )

        runnerRef.startExperiment()
        // Faz A bitsin -> Faz B (UNFILTERED_SW_COMPANY_ID) başlasın
        nowMs = 61_000L
        scheduled.removeAt(0).invoke()

        // Ortamdaki 5 adet ilgisiz BLE cihazı (mfgData = null) -> Varyant B'de SAYILMAMALI
        repeat(5) {
            nowMs += 1_000L
            scanner.observeDispatchDecisionForTest(mfgData = null, rssiDbm = -75)
        }
        // 2 adet CanBağı paketi (0xFFFF şirket kimliği mevcut) -> SAYILMALI
        repeat(2) {
            nowMs += 2_000L
            scanner.observeDispatchDecisionForTest(mfgData = byteArrayOf(0x11, 0x22, 0x33), rssiDbm = -58)
        }

        // Faz B bitsin
        nowMs = 121_000L
        scheduled.removeAt(0).invoke()

        val variantB = runnerRef.state.results.first { it.variant == ExperimentVariant.B }
        assertEquals(
            "Varyant B odadaki ilgisiz BLE cihazlarını değil yalnızca 0xFFFF CanBağı paketlerini saymalı",
            2,
            variantB.rawPackets
        )
    }
}
