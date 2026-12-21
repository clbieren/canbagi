package com.canbagi.app.domain

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.app.ui.ActiveSosScreen
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.core.SosState
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Faz 12.1 G2 — Doğrulanabilir işaretlere dayalı yayın canlılığı ve tombstone'suz yeniden başlatma testleri.
 */
@RunWith(RobolectricTestRunner::class)
class BroadcastLivenessAndRestartTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun g2_fiveMinutesAdvertisingNeverStallsOnTimeAlone_onlyStallsOnVerifiableSign_andRestartKeepsSeqNoTombstone() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val adv = object : BleAdvertiser {
            var active = false
            var failCode: Int? = null
            var stoppedCb = false
            var starts = 0
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                starts++
                active = true
                failCode = null
                stoppedCb = false
                return true
            }
            override fun stopAdvertising() { active = false }
            override fun isAdvertising() = active
            override fun lastSuccessMonotonicMs(): Long? = if (starts > 0) 10_000L else null
            override fun lastFailureCode(): Int? = failCode
            override fun isStoppedByCallback(): Boolean = stoppedCb
        }
        var activeGattConn = false
        var gattStops = 0
        var gattStarts = 0
        val gattSrv = object : GattServerTransport {
            var running = false
            override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean { gattStarts++; running = true; return true }
            override fun stopServer() { gattStops++; running = false }
            override fun isRunning() = running
            override fun hasActiveConnections() = activeGattConn
        }
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val recorder = SessionRecorder(tmp.newFile("g2_live.jsonl"), enabled = true)
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 5 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = gattSrv,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            sessionRecorder = recorder
        )

        ctrl.triggerSos()
        assertEquals(0, ctrl.currentSeq)
        val seqAfterStart = ctrl.currentSeq

        // 1) 5 dk sahte saat ilerler -> asla sahte stall üretmemeli
        nowMs += 300_000L
        val after5Min = ctrl.evaluateBroadcastLiveness(nowMs, protectionServiceRunning = true, bluetoothEnabled = true)
        assertFalse("5 dk boyunca Android callback gelmese de sahte stall olmamalı", after5Min.isStalled)
        assertEquals(5, after5Min.elapsedBroadcastMinutes)

        // 2) Bluetooth kapanınca stall üretir
        val btOff = ctrl.evaluateBroadcastLiveness(nowMs, protectionServiceRunning = true, bluetoothEnabled = false)
        assertTrue("Bluetooth kapanınca stall görünmeli", btOff.isStalled)

        // 3) onStartFailure gelince stall üretir
        adv.failCode = 4
        val failed = ctrl.evaluateBroadcastLiveness(nowMs, protectionServiceRunning = true, bluetoothEnabled = true)
        assertTrue("onStartFailure kodunda stall görünmeli", failed.isStalled)
        adv.failCode = null

        // 4) Aktif GATT bağlantısı varken yeniden başlatma ertelenir ve GATT sunucusunu kapatmaz
        activeGattConn = true
        val delayed = mutableListOf<Pair<Long, () -> Unit>>()
        val startsBeforeDeferred = adv.starts
        ctrl.restartBroadcastWithoutTombstone { d, r -> delayed.add(d to r) }
        assertEquals("Aktif GATT varken restart ertelenmeli", startsBeforeDeferred, adv.starts)
        assertEquals(0, gattStops)

        // Bağlantı kapanınca erteleme tamamlanır; seq artmaz, tombstone üretilmez!
        activeGattConn = false
        delayed.removeAt(0).second.invoke()
        assertEquals(startsBeforeDeferred + 1, adv.starts)
        assertEquals("Yeniden başlatma seq'i artırmamalı", seqAfterStart, ctrl.currentSeq)
        assertNull("Yeniden başlatma CANCEL tombstone üretmemeli", ctrl.lastTombstoneBytes)
        assertEquals(0, gattStops)
    }

    @Test
    fun g2_uiShowsElapsedMinutesAndNeverLastBroadcastPhrase() {
        composeRule.setContent {
            CanBagiTheme(darkTheme = true) {
                ActiveSosScreen(
                    state = VictimSosUiState(
                        sosState = SosState.ACTIVE,
                        protectionModeActive = true,
                        batteryPercent = 80,
                        sosStartedMonotonicMs = 10_000L
                    ),
                    liveness = BroadcastLiveness(
                        hasEverBroadcast = true,
                        secondsSinceLastSuccess = 300L,
                        isStalled = false,
                        elapsedBroadcastMinutes = 5
                    ),
                    nowMonotonicMs = 310_000L,
                    reduceMotion = true,
                    onCall112 = {},
                    onCancelSos = {},
                    onMarkSafe = {},
                    onRestartBroadcast = {}
                )
            }
        }
        composeRule.onNodeWithContentDescription("Ayrıntıları aç veya kapat").performScrollTo().performClick()
        composeRule.onNodeWithText("Yayın sürüyor · 5 dk").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(androidx.compose.ui.test.hasText("Son yayın", substring = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun bugfix2_cancelDuringDeferredGattRestartDoesNotRestartAdvertising() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val adv = object : BleAdvertiser {
            var active = false
            var starts = 0
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                starts++
                active = true
                return true
            }
            override fun stopAdvertising() { active = false }
            override fun isAdvertising() = active
            override fun lastSuccessMonotonicMs(): Long? = if (starts > 0) nowMs else null
        }
        var activeGattConn = true
        val gattSrv = object : GattServerTransport {
            var running = false
            override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean { running = true; return true }
            override fun stopServer() { running = false }
            override fun isRunning() = running
            override fun hasActiveConnections() = activeGattConn
        }
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val recorder = SessionRecorder(tmp.newFile("b2_cancel.jsonl"), enabled = true)
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 5 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = gattSrv,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            sessionRecorder = recorder
        )

        ctrl.triggerSos()
        val delayed = mutableListOf<Pair<Long, () -> Unit>>()
        ctrl.restartBroadcastWithoutTombstone { d, r -> delayed.add(d to r) }
        val startsBeforeCancel = adv.starts

        // 8 sn GATT penceresi içindeyken kullanıcı İptal'e basar
        nowMs += 2_000L
        ctrl.cancelSosAndStop()
        assertFalse(adv.isAdvertising())

        // Erteleme zamanlayıcısı 8 sn dolduğunda veya bağlantı kapanınca tetiklenir -> ASLA tekrar başlatmamalı
        activeGattConn = false
        nowMs += 9_000L
        while (delayed.isNotEmpty()) {
            delayed.removeAt(0).second.invoke()
        }
        assertEquals("İptal sonrası ertelenen restart yayın başlatmamalı", startsBeforeCancel, adv.starts)
        assertFalse("İptal sonrası reklam aktif kalmamalı", adv.isAdvertising())
        assertFalse(
            "İptal sonrası restart_broadcast olayı loglanmamalı",
            recorder.readRawLines().any { it.contains("restart_broadcast") }
        )
    }

    @Test
    fun bugfix2_markSafeDuringDeferredGattRestartDoesNotRestartAdvertising() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val adv = object : BleAdvertiser {
            var active = false
            var starts = 0
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                starts++
                active = true
                return true
            }
            override fun stopAdvertising() { active = false }
            override fun isAdvertising() = active
            override fun lastSuccessMonotonicMs(): Long? = if (starts > 0) nowMs else null
        }
        val gattSrv = object : GattServerTransport {
            var running = false
            override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean { running = true; return true }
            override fun stopServer() { running = false }
            override fun isRunning() = running
            override fun hasActiveConnections() = true
        }
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val recorder = SessionRecorder(tmp.newFile("b2_safe.jsonl"), enabled = true)
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 5 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = gattSrv,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            sessionRecorder = recorder
        )

        ctrl.triggerSos()
        val delayed = mutableListOf<Pair<Long, () -> Unit>>()
        ctrl.restartBroadcastWithoutTombstone { d, r -> delayed.add(d to r) }
        val startsBeforeSafe = adv.starts

        nowMs += 1_000L
        ctrl.markSafeAndStop()
        assertFalse(adv.isAdvertising())

        nowMs += 9_000L
        while (delayed.isNotEmpty()) {
            delayed.removeAt(0).second.invoke()
        }
        assertEquals("Güvendeyim sonrası ertelenen restart yayın başlatmamalı", startsBeforeSafe, adv.starts)
        assertFalse(adv.isAdvertising())
    }

    @Test
    fun deferredPermissionGrant_recordsAdvStartOnRestartAndComputesExactAdvDuration() {
        var nowMs = 36_840L
        var allowAdvertise = false
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val adv = object : BleAdvertiser {
            var active = false
            override fun startAdvertising(
                miniBeaconBytes: ByteArray,
                fullPacketBytes: ByteArray?,
                intervalMs: Long,
                mode: AdvertisingTransportMode
            ): Boolean {
                if (!allowAdvertise) return false
                active = true
                return true
            }
            override fun stopAdvertising() { active = false }
            override fun isAdvertising() = active
            override fun lastSuccessMonotonicMs(): Long? = if (active) nowMs else null
        }
        val gattSrv = object : GattServerTransport {
            var running = false
            override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean { running = true; return true }
            override fun stopServer() { running = false }
            override fun isRunning() = running
            override fun hasActiveConnections() = false
        }
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val recorder = SessionRecorder(tmp.newFile("deferred_adv_start.jsonl"), enabled = true)
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 9 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = gattSrv,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            sessionRecorder = recorder
        )

        // 1) İzin yokken triggerSos -> SOS aktifleşir, yayın henüz başlamaz, ADV_START yazılmaz
        ctrl.triggerSos()
        assertEquals(SosState.ACTIVE, ctrl.uiState.sosState)
        assertFalse(ctrl.uiState.protectionModeActive)
        assertFalse(
            "Yayın başlamadan ADV_START yazılmamalı",
            recorder.readRawLines().any { it.contains("\"ev\":\"ADV_START\"") }
        )

        // 2) 4 sn sonra izinler verildi -> restartBroadcastWithoutTombstone yayını başlatır ve ADV_START kaydeder
        nowMs = 40_903L
        allowAdvertise = true
        ctrl.restartBroadcastWithoutTombstone()
        assertTrue(ctrl.uiState.protectionModeActive)
        val advStartLine = recorder.readRawLines().firstOrNull { it.contains("\"ev\":\"ADV_START\"") }
        assertTrue("restartBroadcastWithoutTombstone ADV_START kaydetmeli: $advStartLine", advStartLine != null)
        assertTrue(advStartLine!!.contains("\"tMs\":40903"))
        assertTrue(advStartLine.contains("\"adv_mode\":\"LOW_LATENCY\""))
        assertTrue(advStartLine.contains("\"phase\":\"fast_discovery\""))

        // 3) 35.153 ms sonra Güvendeyim -> ADV_STOP(safe) kaydedilir ve özet yayın süresi tam 35.153 ms olur
        nowMs = 76_056L
        ctrl.markSafeAndStop()
        val advStopLine = recorder.readRawLines().firstOrNull { it.contains("\"ev\":\"ADV_STOP\"") }
        assertTrue("markSafeAndStop ADV_STOP kaydetmeli", advStopLine != null && advStopLine.contains("\"reason\":\"safe\""))
        val summary = recorder.computeSummary()
        assertEquals(35_153L, summary.advDurationMs)
        assertEquals(listOf("LOW_LATENCY"), summary.advModesObserved)

        // 4) Yayın hiç başlamadan durdurulursa yetim ADV_STOP yazılmamalı
        val recorderNoStart = SessionRecorder(tmp.newFile("no_adv_start.jsonl"), enabled = true)
        allowAdvertise = false
        val ctrlNoStart = VictimSosController(
            deviceKey = ByteArray(32) { 11 },
            signerProvider = object : SignerProvider { override fun getSigner(): PacketSigner = signer },
            advertiser = adv,
            gattServer = gattSrv,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            sessionRecorder = recorderNoStart
        )
        ctrlNoStart.triggerSos()
        assertFalse(ctrlNoStart.uiState.protectionModeActive)
        ctrlNoStart.markSafeAndStop()
        assertFalse(
            "Yayın hiç başlamadıysa yetim ADV_STOP yazılmamalı",
            recorderNoStart.readRawLines().any { it.contains("\"ev\":\"ADV_STOP\"") }
        )
    }
}
