package com.canbagi.app.domain

import android.bluetooth.le.AdvertiseSettings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.canbagi.app.platform.buildCarrierAdvertiseSettings
import com.canbagi.app.platform.buildLegacyAdvertiseSettings
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.app.ui.TxPowerSettingsSection
import com.canbagi.app.ui.theme.CanBagiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/**
 * Faz 14.1 G1 — Debug/Test yayın gücü seçici kuralları:
 * - Debug derlemede Çok düşük / Düşük / Orta / Yüksek (SOS + Taşıyıcı ayrı)
 * - Seçim hem SOS (AdvertiseRequest / AdvertiseSettings) hem Taşıyıcı yayınına yansır
 * - Release derlemede seçici GİZLİ ve her zaman varsayılan (SOS=HIGH, Taşıyıcı=MEDIUM)
 * - ADV_START ve Seans Raporu seçim kodunu gösterir
 */
@RunWith(RobolectricTestRunner::class)
class TxPowerOverrideTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    private class RecordingStrategy : AdvertiserStrategy {
        override val strategyKind = AdvertiserApiStrategy.LEGACY_START_ADVERTISING
        var lastRequest: AdvertiseRequest? = null
        var active = false

        override fun start(request: AdvertiseRequest): Boolean {
            lastRequest = request
            active = true
            return true
        }

        override fun stop() {
            active = false
        }

        override fun isAdvertising(): Boolean = active
    }

    private class RecordingCarrierTransport : CarrierBeaconTransport {
        var active = false
        var lastTxPower: AdvertiseTxPowerLevel? = null
        override fun isMultipleAdvertisementSupported(): Boolean = true
        override fun startCarrierBeacon(serviceUuid: UUID, txPowerLevel: AdvertiseTxPowerLevel): Boolean {
            lastTxPower = txPowerLevel
            active = true
            return true
        }

        override fun stopCarrierBeacon() {
            active = false
        }

        override fun isCarrierBeaconActive(): Boolean = active
    }

    @Test
    fun g1_debugTxPowerReflectsInSosAndCarrierAdvertiseSettings() {
        val policy = TxPowerOverridePolicy(isDebugBuild = true)
        assertEquals(AdvertiseTxPowerLevel.HIGH, policy.effectiveSosTxPower())
        assertEquals(AdvertiseTxPowerLevel.MEDIUM, policy.effectiveCarrierTxPower())

        policy.selectSosTxPower(AdvertiseTxPowerLevel.ULTRA_LOW)
        policy.selectCarrierTxPower(AdvertiseTxPowerLevel.LOW)
        assertEquals(AdvertiseTxPowerLevel.ULTRA_LOW, policy.effectiveSosTxPower())
        assertEquals(AdvertiseTxPowerLevel.LOW, policy.effectiveCarrierTxPower())

        val legacy = RecordingStrategy()
        val advSet = RecordingStrategy()
        val delegating = DelegatingBleAdvertiser(
            configuredStrategy = AdvertiserApiStrategy.LEGACY_START_ADVERTISING,
            legacyStrategy = legacy,
            advSetStrategy = advSet
        )
        delegating.configuredTxPower = policy.effectiveSosTxPower()
        delegating.startAdvertising(ByteArray(24), ByteArray(96), 100L, AdvertisingTransportMode.LEGACY_1M_ONLY)

        val capturedReq = legacy.lastRequest!!
        assertEquals(
            "SOS yayin istegi secilen ULTRA_LOW gucunu tasimalidir",
            AdvertiseTxPowerLevel.ULTRA_LOW,
            capturedReq.txPowerLevel
        )
        val sosSettings = buildLegacyAdvertiseSettings(capturedReq)
        assertEquals(
            "Legacy AdvertiseSettings secilen ULTRA_LOW seviyesini yansitmalidir",
            AdvertiseSettings.ADVERTISE_TX_POWER_ULTRA_LOW,
            sosSettings.txPowerLevel
        )

        val carrierTransport = RecordingCarrierTransport()
        val recorder = SessionRecorder(File(tmp.root, "tx_session.jsonl"), enabled = true)
        val carrierController = CarrierBeaconController(
            transport = carrierTransport,
            clock = object : Clock {
                override fun monotonicMs() = 1_000L
                override fun epochSecondsHint() = 1L
            },
            sessionRecorder = recorder,
            serviceUuid = SpikeConfig.SYNC_SERVICE_UUID
        )
        carrierController.configuredTxPower = policy.effectiveCarrierTxPower()
        carrierController.evaluate(
            relayableRecordCount = 1,
            batteryPercent = 80,
            relayEnabled = true,
            consentAccepted = true,
            bluetoothEnabled = true,
            activeSos = false
        )
        assertEquals(
            "Tasiyici transport secilen LOW seviyesini almalidir",
            AdvertiseTxPowerLevel.LOW,
            carrierTransport.lastTxPower
        )
        val carrierSettings = buildCarrierAdvertiseSettings(carrierTransport.lastTxPower!!)
        assertEquals(
            "Tasiyici AdvertiseSettings secilen LOW seviyesini yansitmalidir",
            AdvertiseSettings.ADVERTISE_TX_POWER_LOW,
            carrierSettings.txPowerLevel
        )
    }

    @Test
    fun g1_releaseBuildHidesSelectorAndAlwaysEnforcesDefaults() {
        val releasePolicy = TxPowerOverridePolicy(isDebugBuild = false)
        assertFalse("Release derlemesinde secici gorunur olmamalidir", releasePolicy.isSelectorVisible)
        releasePolicy.selectSosTxPower(AdvertiseTxPowerLevel.ULTRA_LOW)
        releasePolicy.selectCarrierTxPower(AdvertiseTxPowerLevel.HIGH)

        assertEquals(
            "Release derlemesinde SOS yayin gucu daima varsayilan HIGH kalmalidir",
            AdvertiseTxPowerLevel.HIGH,
            releasePolicy.effectiveSosTxPower()
        )
        assertEquals(
            "Release derlemesinde tasiyici yayin gucu daima varsayilan MEDIUM kalmalidir",
            AdvertiseTxPowerLevel.MEDIUM,
            releasePolicy.effectiveCarrierTxPower()
        )

        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                TxPowerSettingsSection(
                    isDebugBuild = false,
                    sosTxPower = releasePolicy.effectiveSosTxPower(),
                    carrierTxPower = releasePolicy.effectiveCarrierTxPower(),
                    onSelectSosTxPower = {},
                    onSelectCarrierTxPower = {}
                )
            }
        }
        assertEquals(
            "Release modunda yayin gucu secici karti hic render edilmemelidir",
            0,
            composeRule.onAllNodesWithTag("tx_power_settings_card").fetchSemanticsNodes().size
        )
    }

    @Test
    fun g1_debugSelectorRendersAndDispatchesChanges() {
        var pickedSos: AdvertiseTxPowerLevel? = null
        var pickedCarrier: AdvertiseTxPowerLevel? = null
        composeRule.setContent {
            CanBagiTheme(darkTheme = false) {
                TxPowerSettingsSection(
                    isDebugBuild = true,
                    sosTxPower = AdvertiseTxPowerLevel.HIGH,
                    carrierTxPower = AdvertiseTxPowerLevel.MEDIUM,
                    onSelectSosTxPower = { pickedSos = it },
                    onSelectCarrierTxPower = { pickedCarrier = it }
                )
            }
        }
        composeRule.onNodeWithTag("tx_power_settings_card").assertIsDisplayed()
        composeRule.onNodeWithTag("tx_sos_ULTRA_LOW").performClick()
        composeRule.onNodeWithTag("tx_carrier_LOW").performClick()
        assertEquals("Debug secici SOS ULTRA_LOW secebilmelidir", AdvertiseTxPowerLevel.ULTRA_LOW, pickedSos)
        assertEquals("Debug secici Tasiyici LOW secebilmelidir", AdvertiseTxPowerLevel.LOW, pickedCarrier)
    }

    @Test
    fun g1_advStartAndSessionReportIncludeSelectedTxPower() {
        val logFile = File(tmp.root, "session_tx.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        recorder.record(
            1_000L,
            SessionEventType.ADV_START,
            "adv_mode" to "BALANCED",
            "tx_power" to AdvertiseTxPowerLevel.ULTRA_LOW.reportCode,
            "carrier_tx_power" to AdvertiseTxPowerLevel.LOW.reportCode,
            "interval_ms" to 250L
        )
        recorder.record(
            2_000L,
            SessionEventType.CARRIER_BEACON_START,
            "records" to 1,
            "bat" to 85,
            "tx_power" to AdvertiseTxPowerLevel.LOW.reportCode
        )

        val summary = recorder.computeSummary()
        val text = summary.formatText()
        assertEquals("ULTRA_LOW", summary.lastAdvTxPower)
        assertEquals("LOW", summary.lastCarrierTxPower)
        assertTrue(
            "Seans raporunda secilen SOS ve tasiyici yayin gucu satiri gorunmelidir",
            text.contains("Yayin gucu (tx_power): sos=ULTRA_LOW, tasiyici=LOW")
        )
    }
}
