package com.canbagi.app.domain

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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * İki saha seans raporu (Xiaomi Android 13 + Realme Android 15) incelemesi sonrası
 * uygulanan tüm kök neden düzeltmelerinin regresyon testleri.
 */
@RunWith(RobolectricTestRunner::class)
class SessionReportAuditFixesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        private val acks = LinkedHashMap<String, Long>()
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
        override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
    }

    private class MutableClock(var now: Long = 10_000L) : Clock {
        override fun monotonicMs(): Long = now
        override fun epochSecondsHint(): Long = 1_770_000_000L + (now / 1_000L)
    }

    @Test
    fun resolvedFullPacketCleansUnresolvedMiniAndAvoidsSyncEngineDuplicate() {
        val clock = MutableClock(10_000L)
        val store = FakeStore()
        val victimSigner = JvmEcdsaP256Signer()
        val observerSigner = JvmEcdsaP256Signer()
        val devKey = ByteArray(32) { (0x10 + it).toByte() }
        val msgId = ByteArray(16) { (0x20 + it).toByte() }
        val emission = SosLifecycle(
            deviceKey = devKey,
            signer = victimSigner,
            isTestBuild = true,
            monotonicMsProvider = { clock.monotonicMs() },
            epochSecHintProvider = { clock.epochSecondsHint() }
        ).startSos(msgId, peopleCount = 2, batteryPercent = 80, location = GeoPoint(41.0, 29.0), accuracyMeters = 10)
        val kisaIdHex = emission.packet.kisaId.joinToString("") { "%02x".format(it) }
        val msgIdHex = emission.packet.messageId.joinToString("") { "%02x".format(it) }
        val miniBytes = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 2,
                batteryPercent = 80,
                accuracyMeters = 10,
                kisaId = emission.packet.kisaId,
                seq = 0,
                ageMinutes = 0,
                location = GeoPoint(41.0, 29.0),
                fullPacketAvailable = true
            ),
            deviceKey = devKey
        )

        val syncEngine = SyncEngine(
            localSigner = observerSigner,
            serverPublicKeyX509 = ByteArray(0),
            store = store
        )
        val pendingGatt = mutableListOf<(Result<ByteArray>) -> Unit>()
        val gattClient = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                pendingGatt.add(onResult)
            }
            override fun cancelAll() = Unit
        }
        val pipeline = VolunteerCapturePipeline(
            observerSigner = observerSigner,
            store = store,
            gattClient = gattClient,
            clock = clock,
            onFullPacketResolved = { fullBytes, rec ->
                syncEngine.ingestDirectFullPacketUnverified(fullBytes, rec.batteryPercent, rec.isTombstone, clock.monotonicMs())
            }
        )

        pipeline.onBleFrame(ScannedBleFrame("fdd2aabbccdd", -61, BlePhyType.LE_1M, miniBytes, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("Asenkron GATT oncesi mini on-kayit yazilmali", 1, store.allRecords().count { it.key.startsWith("mini:") })

        pendingGatt.removeAt(0).invoke(Result.success(emission.encodedBytes))

        val msgRecords = store.allRecords().filter { it.key.startsWith("msg:") }
        val miniRecords = store.allRecords().filter { it.key.startsWith("mini:") }
        assertEquals("Tam paket cozuldugunde yalnizca tek kanonik msg:<id> kaydi olmali", 1, msgRecords.size)
        assertEquals("msg:$msgIdHex", msgRecords.first().key)
        assertEquals("Cozulmus cagrinin mini: on-kaydi temizlenmeli", 0, miniRecords.size)
        assertEquals("Cozulmus cagrinin sight:mini: kaydi temizlenmeli", 0, store.allRecords().count { it.key.startsWith("sight:mini:$kisaIdHex:0") })
        assertEquals("1 cozulmus mesaj relayableRecordCount() == 1 olmali", 1, syncEngine.relayableRecordCount())
    }

    @Test
    fun foregroundScanCoordinatorDropsInvalidMiniBeaconBeforePipelineNoDoubleCount() {
        val clock = MutableClock(10_000L)
        val metrics = RawRadioMetricsTracker(clock)
        var capturedCallback: ((ScannedBleFrame) -> Unit)? = null
        val scanner = object : BleScanner {
            var active = false
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean = true
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                active = true
                capturedCallback = onFrame
                return true
            }
            override fun stopScanning() { active = false }
            override fun isScanning(): Boolean = active
        }
        var forwardedFrames = 0
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> },
            rawMetricsTracker = metrics,
            onBeaconFrame = { _, _ ->
                forwardedFrames++
                metrics.onAggregatorDecision(accepted = false)
            }
        )
        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)

        // 24B yabanci 0xFFFF / 1601 paketi
        val foreign24 = ByteArray(24) { if (it == 0) 0x16 else if (it == 1) 0x01 else 0x00 }
        capturedCallback!!.invoke(ScannedBleFrame("9559aabbccdd", -72, BlePhyType.LE_1M, foreign24, false, "11:22:33:44:55:66", true))

        val snap = metrics.snapshot()
        assertEquals(1, snap.droppedMiniBeaconCount)
        assertEquals("Gecersiz mini-beacon pipeline'a iletilip aggregator elenmesinde cift sayilmamali", 0, snap.droppedAggregatorCount)
        assertEquals(0, forwardedFrames)
    }

    @Test
    fun relayGattSessionHandlerDoesNotLockOnBareConnect_andPreservesMtuUntilSyncOp() {
        val clock = MutableClock(1_000L)
        val handler = RelayGattSessionHandler(
            clock = clock,
            onReadSummary = { ByteArray(48) { 0x01 } },
            onSummaryWrittenComputeTransfer = { ByteArray(32) },
            onAckFrameWritten = {}
        )
        val peer1 = "AA:BB:CC:11:22:33"
        val peer2 = "DD:EE:FF:44:55:66"

        handler.onConnectionStateChanged(peer1, connected = true)
        assertFalse("Salt ACL connected oturum kilidini kapatmamali", handler.hasActiveSession())
        handler.onMtuChanged(peer1, 247)

        val peer2Read = handler.onCharacteristicRead(peer2, com.canbagi.app.spike.SpikeConfig.SYNC_SUMMARY_CHAR_UUID)
        assertTrue("Salt baglanti diger esin okumasini BUSY ile engellememeli", peer2Read.success)
        assertTrue("Gercek SYNC okumasi oturumu aktif etmeli", handler.hasActiveSession())

        handler.onConnectionStateChanged(peer2, connected = false)
        assertFalse(handler.hasActiveSession())

        // peer1 icin daha once bildirilen MTU yeni oturuma korunarak gecmeli
        val bigSummaryHandler = RelayGattSessionHandler(
            clock = clock,
            onReadSummary = { ByteArray(100) { 0x05 } },
            onSummaryWrittenComputeTransfer = { ByteArray(10) },
            onAckFrameWritten = {}
        )
        bigSummaryHandler.onConnectionStateChanged(peer1, connected = true)
        bigSummaryHandler.onMtuChanged(peer1, 247)
        val rd = bigSummaryHandler.onCharacteristicRead(peer1, com.canbagi.app.spike.SpikeConfig.SYNC_SUMMARY_CHAR_UUID)
        assertTrue(rd.success)
        assertEquals("247 MTU korunarak 100B ozet tek parca (header+100B) okunmali", RelayTransportChunker.HEADER_BYTES + 100, rd.payload.size)
    }

    @Test
    fun victimSosStartsGattServerBeforeAdvertising_andRefreshesMiniBeaconAge() {
        val clock = MutableClock(50_000L)
        val order = mutableListOf<String>()
        val encodedMinis = mutableListOf<ByteArray>()
        val adv = object : BleAdvertiser {
            var active = false
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                order.add("ADV_START")
                encodedMinis.add(miniBeaconBytes.copyOf())
                active = true
                return true
            }
            override fun stopAdvertising() { active = false }
            override fun isAdvertising(): Boolean = active
            override fun lastSuccessMonotonicMs(): Long? = if (active) clock.now else null
        }
        val gattSrv = object : GattServerTransport {
            var running = false
            override fun startServer(fullPacketProvider: () -> ByteArray?): Boolean {
                order.add("GATT_START")
                running = true
                return true
            }
            override fun stopServer() { running = false }
            override fun isRunning(): Boolean = running
        }
        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 7 },
            signerProvider = object : SignerProvider {
                private val s = JvmEcdsaP256Signer()
                override fun getSigner() = s
            },
            advertiser = adv,
            gattServer = gattSrv,
            locationSource = object : LocationSource { override fun lastKnownLocation(): LocationSnapshot? = null },
            clock = clock,
            emergencyDialer = object : EmergencyDialer { override fun open112Dialer() = true },
            hardwareProfile = BleHardwareProfile(true, false, false, 31)
        )

        ctrl.triggerSos()
        assertEquals("GATT sunucusu yayindan ONCE baslatilmali", listOf("GATT_START", "ADV_START"), order)
        assertEquals(0, MiniBeaconCodec.decode(encodedMinis.last()).ageMinutes)

        // 30 sn sonra yenileme gerekmez
        clock.now += 30_000L
        assertFalse(ctrl.refreshActiveMiniBeaconIfNeeded(clock.now))

        // 60 sn dolunca ageMinutes=1 ile seq artirmadan yayini yenilemeli
        clock.now += 31_000L
        assertTrue(ctrl.refreshActiveMiniBeaconIfNeeded(clock.now))
        val refreshed = MiniBeaconCodec.decode(encodedMinis.last())
        assertEquals(1, refreshed.ageMinutes)
        assertEquals(0, refreshed.seq)
        assertEquals(0, ctrl.currentSeq)
    }

    @Test
    fun followStallWatchdogRefreshesForegroundScanOnlyAfterThreshold() {
        val clock = MutableClock(1_000L)
        var starts = 0
        val scanner = object : BleScanner {
            var active = false
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean = true
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                starts++
                active = true
                return true
            }
            override fun stopScanning() { active = false }
            override fun isScanning(): Boolean = active
        }
        val coord = ForegroundScanCoordinator(
            scanner = scanner,
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> }
        )
        coord.onAppForegroundChanged(true)
        coord.setConsentAccepted(true)
        assertEquals(1, starts)

        coord.subscribeFollow("96c3f3") {}
        clock.now += 5_000L
        assertFalse("10 sn dolmadan yenileme yapilmamali", coord.refreshFollowScanIfStalled(clock.now))
        assertEquals(1, starts)

        clock.now += 8_000L // toplam 13 sn
        assertTrue("10 sn sessizlik + 12 sn aralik dolunca tarama 1 kez yenilenmeli", coord.refreshFollowScanIfStalled(clock.now))
        assertEquals(2, starts)
        assertFalse("Hemen ardindan ikinci yenileme engellenmeli", coord.refreshFollowScanIfStalled(clock.now + 2_000L))
    }

    @Test
    fun verifiedOutboxSyncerAbortsBatchOnTransportDown_andDirectUploadPreservesMonotonicOrder() {
        val clock = MutableClock(10_000L)
        val store = FakeStore()
        repeat(4) { i ->
            store.upsert(
                StoredMessageRecord("mini:abcd:$i", null, "abcd", i, 0, 80, ByteArray(20), TrustLevel.LOW_UNREGISTERED, false, 1_000L, 1_000L),
                1_000L
            )
        }
        var calls = 0
        val api = object : VerifiedUploadApi {
            override fun uploadWithAck(itemKey: String, payloadBytes: ByteArray): VerifiedUploadOutcome {
                calls++
                return VerifiedUploadOutcome.TransientError("CONNECT_REFUSED", abortBatch = true)
            }
        }
        val syncer = VerifiedOutboxSyncer(
            store = store,
            uploadApi = api,
            connectivity = object : ConnectivityMonitor {
                override fun isInternetAvailable(): Boolean = true
                override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit = {}
            },
            clock = clock
        )
        val summary = syncer.syncOnce()
        assertEquals("Ilk baglanti reddinde kalan kayitlar icin bosuna retry yapilmamali", 1, calls)
        assertEquals(1, summary.transientFailedCount)
        assertEquals(4, summary.pendingRemaining)

        val rec = SessionRecorder(tmp.newFile("monotonic_upload.jsonl"), enabled = true)
        rec.record(10_000L, SessionEventType.UPLOAD_ATTEMPT, "reason" to "on_enqueue", "pending" to 4, "result" to "STARTED")
        DirectUploadOutcomeRecorder.recordOutcome(
            sessionRecorder = rec,
            nowMs = 11_520L,
            attemptMs = 10_000L,
            reason = "on_enqueue",
            pendingCount = 4,
            ok = false,
            failureReason = UploadFailureReason.CONNECT_REFUSED,
            durationMs = 1_520L,
            attemptAlreadyRecorded = true
        )
        val lines = rec.readRawLines()
        assertEquals("attemptAlreadyRecorded=true iken yalniz 1 UPLOAD_ATTEMPT olmali", 1, lines.count { it.contains("UPLOAD_ATTEMPT") })
        assertEquals(1, lines.count { it.contains("UPLOAD_RESULT") })
        assertTrue(lines[0].contains("\"tMs\":10000"))
        assertTrue(lines[1].contains("\"tMs\":11520"))
    }

    @Test
    fun powerRuntimeEmitsSingleTierEvent_scanOrchestratorDedupsRepeatedBlocks_andSessionSummaryPreservesTransitionsAndUsLocale() {
        val clock = MutableClock(1_000L)
        val rec = SessionRecorder(tmp.newFile("telemetry.jsonl"), enabled = true)
        val power = PowerRuntimeController(clock, rec)
        power.onSosStarted(100, isCharging = false, nowMs = 1_000L)
        assertEquals("Kademe baslangicinda tek POWER_TIER_CHANGE olayi yazilmali", 1, rec.readRawLines().size)
        assertTrue(rec.readRawLines().first().contains("POWER_TIER_CHANGE"))
        assertEquals(1, rec.computeSummary().powerTierCounts["TIER_HIGH_50_PLUS"])

        // ScanOrchestrator ardışık aynı sebebi tekilleştirmeli
        val orchFile = tmp.newFile("orch_dedup.jsonl")
        val orchRec = SessionRecorder(orchFile, enabled = true)
        val scanner = object : BleScanner {
            var active = false
            override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean = true
            override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                active = true
                return true
            }
            override fun stopScanning() { active = false }
            override fun isScanning(): Boolean = active
        }
        val coord = ForegroundScanCoordinator(scanner, ScanRestartGuard(clock), clock, { _, _ -> })
        val orch = ScanOrchestrator(coord, clock, orchRec)
        val noConsent = ScanPrerequisites(consentAccepted = false, missingPermissions = listOf("p1"), bluetoothEnabled = true, locationEnabled = true)
        repeat(3) { orch.evaluateAndEnsureScanning(ScanTrigger.APP_LAUNCH, noConsent) }
        assertEquals("Ayni RIZA_YOK engeli ardisik 1 kez loglanmali", 1, orchRec.readRawLines().count { it.contains("SCAN_START_BLOCKED") })
        val missingPerm = noConsent.copy(consentAccepted = true)
        orch.evaluateAndEnsureScanning(ScanTrigger.CONSENT_GRANTED, missingPerm)
        assertEquals("Farkli sebep (EKSIK_IZIN) loglanmali", 2, orchRec.readRawLines().count { it.contains("SCAN_START_BLOCKED") })

        // SessionSummary ardışık olmayan geri dönüşleri korumalı ve referenceNowMs ile açık taşıyıcı süresini hesaplamalı
        val sumRec = SessionRecorder(tmp.newFile("sum_transitions.jsonl"), enabled = true)
        sumRec.record(1_000L, SessionEventType.SCAN_START, "mode" to "LOW_LATENCY", "profile" to "FOREGROUND_REALTIME")
        sumRec.record(2_000L, SessionEventType.SCAN_START, "mode" to "LOW_LATENCY", "profile" to "FOREGROUND_REALTIME")
        sumRec.record(3_000L, SessionEventType.SCAN_START, "mode" to "LOW_POWER", "profile" to "BACKGROUND_LOW_POWER")
        sumRec.record(4_000L, SessionEventType.SCAN_START, "mode" to "LOW_LATENCY", "profile" to "FOREGROUND_REALTIME")
        sumRec.record(5_000L, SessionEventType.CARRIER_BEACON_START, "records" to 1, "bat" to 60)
        val summary = sumRec.computeSummary(referenceNowMs = 15_000L)
        assertEquals(
            listOf(
                "LOW_LATENCY/FOREGROUND_REALTIME",
                "LOW_POWER/BACKGROUND_LOW_POWER",
                "LOW_LATENCY/FOREGROUND_REALTIME"
            ),
            summary.scanModesObserved
        )
        assertEquals(10_000L, summary.carrierBeaconDurationMs)

        // RawRadioMetrics noktalı Locale.US biçimi kullanmalı
        val metrics = RawRadioMetricsTracker(clock)
        metrics.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = 1_000L)
        val ppsLine = metrics.snapshot().formatSummaryLines().first { it.startsWith("Saniye basina ham paket:") }
        assertTrue("Locale.US noktalı ondalik kullanilmali: $ppsLine", ppsLine.contains("ortanca=1.0, P90=1.0"))
    }

    @Test
    fun gattRetryCoordinatorDoesNotDuplicateStatusPrefix() {
        var finalError: String? = null
        val coord = GattRetryCoordinator(
            connectAndRead = { _, _, onOutcome ->
                onOutcome(GattAttemptOutcome.Failure(8, "GATT status=8: GATT toplam 6 sn siniri asildi"))
            },
            closeGatt = {},
            scheduleDelayed = { _, a -> a() },
            maxAttempts = 2
        )
        coord.fetchWithRetry("AA:BB:CC:DD:EE:FF") { res ->
            finalError = res.exceptionOrNull()?.message
        }
        assertEquals("GATT status=8: GATT toplam 6 sn siniri asildi", finalError)
    }
}
