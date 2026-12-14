package com.canbagi.app.domain

import android.bluetooth.le.AdvertiseSettings
import com.canbagi.app.platform.buildCarrierAdvertiseSettings
import com.canbagi.app.spike.BleCapabilityCache
import com.canbagi.app.spike.DeviceCapabilities
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.SosLifecycle
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SyncEngine
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Executors

/**
 * Faz 14.5 — 3 telefon canlı rapor incelemesi + Claude çapraz doğrulama kırmızı->yeşil testleri.
 */
@RunWith(RobolectricTestRunner::class)
class Faz145FullAuditFixesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
        override fun isAcked(itemKey: String): Boolean = false
    }

    private class MutableClock(var now: Long = 10_000L) : Clock {
        override fun epochSecondsHint(): Long = 1_700_000_000L + (now / 1_000L)
        override fun monotonicMs(): Long = now
    }

    private class FakeScanner : BleScanner {
        var startCount = 0
        var stopCount = 0
        var scanning = false
        val startedParams = mutableListOf<ScanStartParams>()
        override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean = true
        override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
            startCount++
            startedParams.add(params)
            scanning = true
            return true
        }
        override fun stopScanning() {
            stopCount++
            scanning = false
        }
        override fun isScanning(): Boolean = scanning
    }

    private fun sampleCapabilities(btEnabled: Boolean, multiAdv: Boolean?): DeviceCapabilities = DeviceCapabilities(
        deviceTag = "Xiaomi_2303CRA44A",
        manufacturer = "Xiaomi",
        model = "2303CRA44A",
        androidVersion = "13",
        apiLevel = 33,
        hasBleFeature = true,
        bluetoothAdapterPresent = true,
        bluetoothEnabled = btEnabled,
        scanPolicyVariant = "standard",
        isMultipleAdvertisementSupported = multiAdv,
        isLeExtendedAdvertisingSupported = true,
        leMaximumAdvertisingDataLength = 304,
        isLeCodedPhySupported = true,
        isLe2MPhySupported = true,
        isOffloadedFilteringSupported = true,
        isOffloadedScanBatchingSupported = true
    )

    @Test
    fun f1_stopAllCancelsPendingBackgroundGraceAndSafeDispatchHandlesShutdown() {
        val clock = MutableClock(10_000L)
        val scanner = FakeScanner()
        val guard = ScanRestartGuard(clock, maxStartsPerWindow = 5, windowMs = 30_000L)
        val delayedTasks = mutableListOf<Pair<Long, () -> Unit>>()
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = guard,
            clock = clock,
            scheduleDelayed = { d, a -> delayedTasks.add((clock.now + d) to a) }
        )

        coord.onAppForegroundChanged(true)
        coord.setConsentAndEnsureReturn(true)
        assertEquals("Baslangic taramasi acilmali", 1, scanner.startCount)

        // Arka plana gec -> 10 sn bekleme kuruldu, hemen ardindan stopAll() (onDispose) geldi
        coord.onAppForegroundChanged(false)
        assertEquals("10 sn arka plan zamanlayicisi kurulmali", 1, delayedTasks.size)
        coord.stopAll()
        assertFalse("stopAll sonrasi tarama durmus olmali", scanner.isScanning())

        // 10 sn sonra eski zamanlayici ateslense bile zombi tarama baslamamali
        clock.now += 10_000L
        delayedTasks.forEach { it.second.invoke() }
        assertEquals(
            "stopAll() bekleyen arka plan gecisini iptal etmeli (zombi LOW_POWER yok)",
            1,
            scanner.startCount
        )
        assertFalse("Zombi tarama aktif olmamali", scanner.isScanning())

        // Kapatilmis executor uzerine gecikmeli BLE batch sonucu dusse bile RejectedExecutionException firlatmamali
        val exec = Executors.newSingleThreadExecutor()
        exec.shutdownNow()
        val dispatched = safeDispatchToExecutor(exec) { /* no-op */ }
        assertFalse("Kapatilmis executor gorevi cokmeden reddetmeli", dispatched)
    }

    @Test
    fun f2_relayDefaultTimeoutIsAtLeast15s_carrierUsesBalanced_andStageTimingsLogged() {
        val cfg = RelaySchedulerConfig()
        assertTrue(
            "Relay oturum tavani 2 sn aralikta baglantiya yetecek sekilde >= 15000 ms olmali (mevcut=${cfg.sessionTimeoutMs})",
            cfg.sessionTimeoutMs >= 15_000L
        )
        val carrierSettings = buildCarrierAdvertiseSettings(AdvertiseTxPowerLevel.MEDIUM)
        assertEquals(
            "Tasiyici yayin bekleyen kayit varken BALANCED (~250ms) modunda olmali",
            AdvertiseSettings.ADVERTISE_MODE_BALANCED,
            carrierSettings.mode
        )

        val clock = MutableClock(1_000L)
        val logFile = tmp.newFile("f2_relay_stages.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)
        val store = FakeStore()
        val signer = JvmEcdsaP256Signer()
        val syncEngine = SyncEngine(signer, signer.publicKeyX509(), store)
        val transport = object : RelayGattClientTransport {
            override fun exchangeWithCarrier(
                peerHandle: String,
                clientSummaryBytes: ByteArray,
                pendingServerAcksFrameBytes: ByteArray?,
                timeoutMs: Long,
                onResult: (Result<RelayExchangeOutput>) -> Unit
            ) {
                clock.now += 1_200L
                onResult(
                    Result.success(
                        RelayExchangeOutput(
                            transferFrameBytes = ByteArray(0),
                            ackSent = false,
                            connectMs = 850L,
                            mtuMs = 120L,
                            discoverMs = 140L,
                            transferMs = 90L
                        )
                    )
                )
            }
        }
        val scheduler = RelayScheduler(
            syncEngine = syncEngine,
            observerSigner = signer,
            store = store,
            clientTransport = transport,
            clock = clock,
            sessionRecorder = rec
        )
        scheduler.onCarrierDiscovered("c93a", "AA:BB:CC:DD:EE:01", captureRefMs = 1_000L)
        val endLine = rec.readRawLines().firstOrNull { it.contains("RELAY_SESSION_END") }
        assertNotNull("RELAY_SESSION_END yazilmali", endLine)
        assertTrue("connect_ms asama suresi loglanmali: $endLine", endLine!!.contains("\"connect_ms\":\"850\""))
        assertTrue("mtu_ms asama suresi loglanmali: $endLine", endLine.contains("\"mtu_ms\":\"120\""))
        assertTrue("discover_ms asama suresi loglanmali: $endLine", endLine.contains("\"discover_ms\":\"140\""))
        assertTrue("transfer_ms asama suresi loglanmali: $endLine", endLine.contains("\"transfer_ms\":\"90\""))
    }

    @Test
    fun f3_gattAttemptLogsPeerHashAndConnectable_andOperationGuardPreventsDoubleRead() {
        val guard = GattClientOperationGuard()
        assertTrue("Ilk discoverServices acik olmali", guard.tryBeginDiscoverServices())
        assertFalse("Ikinci onMtuChanged discoverServices'i tekrar baslatmamali", guard.tryBeginDiscoverServices())
        assertTrue("Ilk readCharacteristic acik olmali", guard.tryBeginRead())
        assertFalse("Cift onServicesDiscovered readCharacteristic'i tekrar baslatip status=-3 uretmemeli", guard.tryBeginRead())

        val signer = JvmEcdsaP256Signer()
        val devKey = ByteArray(32) { 0x11 }
        val kisaId = byteArrayOf(0xF8.toByte(), 0x5D, 0x9F.toByte(), 0x01)
        val payload = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 62,
                accuracyMeters = 10,
                kisaId = kisaId,
                seq = 0,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            deviceKey = devKey
        )
        val logFile = tmp.newFile("f3_gatt_attempt.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)
        val pipeline = VolunteerCapturePipeline(
            observerSigner = signer,
            store = FakeStore(),
            gattClient = object : GattClientTransport {
                override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                    onResult(Result.failure(IllegalStateException("timeout")))
                }
                override fun cancelAll() = Unit
            },
            clock = MutableClock(5_000L),
            sessionRecorder = rec
        )
        val frame = ScannedBleFrame(
            deviceAddressHash = "4a0d11223344",
            rssiDbm = -70,
            phy = BlePhyType.LE_1M,
            manufacturerData = payload,
            hasGattServiceHint = true,
            gattAddress = "AA:BB:CC:DD:EE:FF",
            companyIdMatched = true,
            isConnectable = false
        )
        pipeline.onBleFrame(frame)
        val attemptLine = rec.readRawLines().firstOrNull { it.contains("GATT_ATTEMPT") }
        assertNotNull("GATT_ATTEMPT yazilmali", attemptLine)
        assertTrue("GATT_ATTEMPT peer 4-hex hash icermeli: $attemptLine", attemptLine!!.contains("\"peer\":\"4a0d\""))
        assertTrue("GATT_ATTEMPT connectable bayragini icermeli: $attemptLine", attemptLine.contains("\"connectable\":\"false\""))
    }

    @Test
    fun f4_backgroundGraceDoesNotStartScanWhenBluetoothIsOff() {
        val clock = MutableClock(20_000L)
        val scanner = FakeScanner()
        var btLive = true
        val logFile = tmp.newFile("f4_bt_off.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)
        val delayed = mutableListOf<() -> Unit>()
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock, maxStartsPerWindow = 5, windowMs = 30_000L),
            clock = clock,
            scheduleDelayed = { _, a -> delayed.add(a) },
            sessionRecorder = rec,
            isBluetoothEnabled = { btLive }
        )
        coord.onAppForegroundChanged(true)
        coord.setConsentAndEnsureReturn(true)
        assertEquals(1, scanner.startCount)

        // Arka plana gectikten sonra Bluetooth kapandi
        coord.onAppForegroundChanged(false)
        btLive = false
        clock.now += 10_000L
        delayed.forEach { it.invoke() }

        assertEquals(
            "Bluetooth kapaliyken 10 sn arka plan zamanlayicisi SCAN_START basmamali",
            1,
            scanner.startCount
        )
        assertFalse(
            "BT kapaliyken sahte LOW_POWER SCAN_START loglanmamali",
            rec.readRawLines().any { it.contains("LOW_POWER") && it.contains("SCAN_START") }
        )
    }

    @Test
    fun f5_sessionSummaryCountsSyncReadWriteAndDisconnectEvents() {
        val rec = SessionRecorder(tmp.newFile("f5_srv.jsonl"), enabled = true)
        rec.record(1_000L, SessionEventType.GATT_SERVER_EVENT, "op" to "service_added", "uuid" to "0000cb01", "status" to 0)
        rec.record(1_100L, SessionEventType.GATT_SERVER_EVENT, "op" to "connected", "peer" to "e03a")
        rec.record(1_200L, SessionEventType.GATT_SERVER_EVENT, "op" to "read", "peer" to "e03a", "len" to 172)
        rec.record(1_300L, SessionEventType.GATT_SERVER_EVENT, "op" to "sync_write", "peer" to "e03a", "char" to "0000cb12", "ok" to true)
        rec.record(1_400L, SessionEventType.GATT_SERVER_EVENT, "op" to "sync_read", "peer" to "e03a", "char" to "0000cb12", "ok" to true)
        rec.record(1_500L, SessionEventType.GATT_SERVER_EVENT, "op" to "disconnected", "peer" to "e03a", "status" to 0)

        val txt = rec.computeSummary().formatText()
        assertTrue("Mevcut format korunmali: $txt", txt.contains("GATT sunucu olaylari: servis=1, baglanti=1, okuma=1"))
        assertTrue("Kopma/sync_okuma/sync_yazma raporda yer almali: $txt", txt.contains("kopma=1, sync_okuma=1, sync_yazma=1"))
    }

    @Test
    fun f6_syncCarrierPacketNotDoubleCountedInSourceHash() {
        val clock = MutableClock(1_000L)
        val metrics = RawRadioMetricsTracker(clock)
        metrics.onRawScanCallback(ScanCallbackKind.SINGLE, packetCountInCallback = 1, nowMs = 1_000L, sourceHash = "c93a11223344")
        metrics.onSyncServiceCallback(sourceHash = "c93a11223344", countSourceHash = false)

        val snap = metrics.snapshot()
        assertEquals("Ham paket sayisi 1 olmali", 1, snap.totalRawPackets)
        assertEquals("SYNC servisi sayaci 1 olmali", 1, snap.syncServicePacketCount)
        assertEquals(
            "Kaynak hash sayisi cift sayilip 2 olmamali",
            1,
            snap.sourceHashStats["c93a"]?.count
        )
    }

    @Test
    fun f7_sessionStartIsolation_openCarrierDuration_exitInfoHintOverride_andCapabilityCache() {
        val rec = SessionRecorder(tmp.newFile("f7_session.jsonl"), enabled = true)
        rec.record(1_000L, SessionEventType.APP_PROCESS_START, "death_hint" to "FIRST_START")
        rec.record(1_500L, SessionEventType.BATTERY_PCT, "pct" to 64, "charging" to false)
        rec.record(2_000L, SessionEventType.UPLOAD_RESULT, "ok" to false, "reason_code" to "OLD_ERR")

        // Yeni APK / yeni seans
        rec.record(100_000L, SessionEventType.SESSION_START, "session_id" to "s_57680db_1", "build" to "57680db")
        rec.record(100_010L, SessionEventType.APP_PROCESS_START, "death_hint" to "CLEAN_STOP")
        rec.record(100_020L, SessionEventType.BATTERY_PCT, "pct" to 45, "charging" to false)
        rec.record(105_000L, SessionEventType.CARRIER_BEACON_START, "records" to 1, "bat" to 45)
        rec.record(155_000L, SessionEventType.BATTERY_PCT, "pct" to 44, "charging" to false)

        val summary = rec.computeSummary()
        val txt = summary.formatText()
        assertEquals("Yalnızca son SESSION_START sonrasi 1 surec sayilmali", 1, summary.processRestartCount)
        assertEquals("Eski seanstaki basarisiz upload sayilmamali", 0, summary.uploadFailureCount)
        assertEquals("Pil baslangic 45 olmali (eski 64 degil)", 45, summary.batteryStartPercent)
        assertTrue("Seans ID raporda yer almali: $txt", txt.contains("Seans ID: s_57680db_1"))
        assertEquals(
            "Kapanmamis CARRIER_BEACON_START son olaya (155000 - 105000 = 50000 ms) kadar sure hesaplamali",
            50_000L,
            summary.carrierBeaconDurationMs
        )

        val resolved = ProcessDeathHintResolver.resolveEffectiveHint(
            heuristic = PreviousProcessHint(false, false, false, ProcessDeathHintCode.BG_KILLED_NO_FGS),
            exitInfoLine = "USER_REQUESTED(status=0, imp=230)"
        )
        assertTrue("ExitInfo USER_REQUESTED varsa BG_KILLED yerine USER_REQUESTED raporu verilmeli: $resolved", resolved.startsWith("USER_REQUESTED"))

        val cache = BleCapabilityCache()
        val whenOn = cache.merge(sampleCapabilities(btEnabled = true, multiAdv = true))
        assertEquals(true, whenOn.isMultipleAdvertisementSupported)
        val whenOff = cache.merge(sampleCapabilities(btEnabled = false, multiAdv = false))
        assertFalse("Canli BT kapali bilgisi guncel kalmali", whenOff.bluetoothEnabled)
        assertEquals("BT kapali iken donanim multi_adv degeri cache'den korunmali", true, whenOff.isMultipleAdvertisementSupported)
    }

    @Test
    fun f8_directThenRelayedRecordsEmitMergeAndEnrichMetadata() {
        val clock = MutableClock(10_000L)
        val store = FakeStore()
        val rec = SessionRecorder(tmp.newFile("f8_merge.jsonl"), enabled = true)
        val repo = NearbyCallsRepository(store = store, clock = clock, sessionRecorder = rec)

        val signer = JvmEcdsaP256Signer()
        val devKey = ByteArray(32) { (0x20 + it).toByte() }
        val msgId = ByteArray(16) { 0x76 }
        val emission = SosLifecycle(
            deviceKey = devKey,
            signer = signer,
            isTestBuild = true,
            monotonicMsProvider = { clock.monotonicMs() },
            epochSecHintProvider = { clock.epochSecondsHint() }
        ).startSos(msgId, peopleCount = 2, batteryPercent = 62, location = GeoPoint(41.0, 29.0), accuracyMeters = 12)
        val msgIdHex = emission.packet.messageId.joinToString("") { "%02x".format(it) }
        val kisaIdHex = emission.packet.kisaId.joinToString("") { "%02x".format(it) }
        val miniBytes = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 62,
                accuracyMeters = 12,
                kisaId = emission.packet.kisaId,
                seq = emission.packet.seq,
                ageMinutes = 0,
                location = GeoPoint(41.0, 29.0),
                fullPacketAvailable = true
            ),
            deviceKey = devKey
        )

        // Once dogrudan cozumsuz mini-beacon geldi (hop=0)
        store.upsert(
            StoredMessageRecord(
                key = "mini:$kisaIdHex:0",
                messageIdHex = null,
                kisaIdHex = kisaIdHex,
                seq = 0,
                ageMinutes = 0,
                batteryPercent = 62,
                payloadBytes = miniBytes,
                trustLevel = TrustLevel.LOW_UNREGISTERED,
                isTombstone = false,
                firstSeenMs = 10_000L,
                lastUpdatedMs = 10_000L,
                hopCount = 0
            ),
            10_000L
        )
        repo.onStoreChanged()

        // Sonra ayni cagrinin tam paketi B uzerinden relay ile geldi (hop=1)
        store.upsert(
            StoredMessageRecord(
                key = "msg:$msgIdHex",
                messageIdHex = msgIdHex,
                kisaIdHex = kisaIdHex,
                seq = 0,
                ageMinutes = 0,
                batteryPercent = 62,
                payloadBytes = emission.encodedBytes,
                trustLevel = TrustLevel.HIGH_REGISTERED,
                isTombstone = false,
                firstSeenMs = 15_000L,
                lastUpdatedMs = 15_000L,
                hopCount = 1,
                carrierIdHash = "c93a"
            ),
            15_000L
        )
        repo.onStoreChanged()

        assertEquals("Listede tek satir olmali", 1, repo.calls.value.size)
        assertNotNull(
            "Relay'den gelen tam paket dogrudan satirin senderDeviceIdHex bilgisini zenginlestirmeli",
            repo.calls.value.first().senderDeviceIdHex
        )
        assertEquals(
            "Once dogrudan sonra relay geldiginde de Dogrudan-aktarilan birlesme=1 sayilmali",
            1,
            rec.computeSummary().relayDirectMergeCount
        )
    }

    @Test
    fun f9_powerRuntimeDoesNotEmitFakeStartTierAfterSosStopped() {
        val clock = MutableClock(1_000L)
        val rec = SessionRecorder(tmp.newFile("f9_power.jsonl"), enabled = true)
        val ctrl = PowerRuntimeController(clock = clock, sessionRecorder = rec)

        ctrl.onSosStarted(batteryPercent = 62, isCharging = false, nowMs = 1_000L)
        ctrl.onSosStopped(nowMs = 10_000L)
        // LaunchedEffect/Servis tick yarisinda sosActive=true ile evaluate gelse dahi POWER_TIER_CHANGE basmamali
        ctrl.evaluateStep(batteryPercent = 62, isCharging = false, sosActive = true, nowMs = 10_010L)

        val tierChanges = rec.readRawLines().count { it.contains("POWER_TIER_CHANGE") }
        assertEquals("Durdurma sonrasi ikinci POWER_TIER_CHANGE(from=START) uretilmemeli", 1, tierChanges)
    }

    @Test
    fun f10_directUploadBackoffExponentialAndSeparateAttemptResultTimestamps() {
        val backoff = DirectUploadBackoff(baseMs = 10_000L, capMs = 300_000L)
        assertTrue(backoff.shouldAllow(0L))
        backoff.onFailure(1_000L)
        assertFalse("Basarisizliktan hemen sonra 5 sn icinde yeni denemeye izin verilmemeli", backoff.shouldAllow(5_000L))
        assertTrue("10 sn dolunca izin verilmeli", backoff.shouldAllow(11_000L))
        backoff.onFailure(11_000L)
        assertFalse("Ikinci hatadan sonra 15 sn'de izin verilmemeli (20 sn bekleme)", backoff.shouldAllow(26_000L))
        backoff.onSuccess()
        assertTrue("Basarida backoff sifirlanmali", backoff.shouldAllow(26_100L))

        val rec = SessionRecorder(tmp.newFile("f10_ts.jsonl"), enabled = true)
        DirectUploadOutcomeRecorder.recordOutcome(
            sessionRecorder = rec,
            nowMs = 12_000L,
            attemptMs = 10_500L,
            reason = "on_enqueue",
            pendingCount = 1,
            ok = false,
            failureReason = UploadFailureReason.CONNECT_REFUSED,
            durationMs = 1_500L
        )
        val lines = rec.readRawLines()
        val attemptLine = lines.first { it.contains("UPLOAD_ATTEMPT") }
        val resultLine = lines.first { it.contains("UPLOAD_RESULT") }
        assertTrue("UPLOAD_ATTEMPT baslangic damgasiyla yazilmali: $attemptLine", attemptLine.contains("\"tMs\":10500"))
        assertTrue("UPLOAD_RESULT bitis damgasiyla yazilmali: $resultLine", resultLine.contains("\"tMs\":12000"))
    }
}
