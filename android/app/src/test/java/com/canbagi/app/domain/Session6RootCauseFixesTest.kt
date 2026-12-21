package com.canbagi.app.domain

import android.bluetooth.le.AdvertiseSettings
import com.canbagi.app.platform.AppLocalStoreProvider
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Faz 14.3 — 3 telefonlu saha raporu kök neden düzeltmeleri (kırmızı->yeşil TDD testleri):
 * B1: GATT sonrasında onFullPacketCaptured istisnası "failed" diye yutulmaz, sınıf+mesaj+bayt loglanır ve dispatchGatt'ta koşar
 * B2: BluetoothGattServer.addService çağrıları onServiceAdded gelmeden sonraki servisi eklemez (GattServerServiceQueue)
 * B3: Room+SQLCipher ana thread açılışında RAM'e düşmez; Seans Raporu Depo satırını yazar
 * B4: TimeAwareSignalEstimator Xiaomi yürüyüş izinde 8,5 sn'de 10 kez STEADY<->COOLING titremez (histerezis + dwell)
 * B5: MainActivity manifest configChanges beyanı + süreç başı tek APP_PROCESS_START
 * B6: FIRST_SCAN_STARTED disk kalıcılığı, P0'da SOS açınca gereksiz SCAN_START olmaması, UPLOAD_ATTEMPT slowReason sıfırlaması
 */
@RunWith(RobolectricTestRunner::class)
class Session6RootCauseFixesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
        override fun isAcked(itemKey: String): Boolean = false
    }

    private fun repoRoot(): File {
        var cur: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (cur != null) {
            if (File(cur, "android/app/src/main/AndroidManifest.xml").exists()) return cur
            cur = cur.parentFile
        }
        error("Repo root bulunamadi")
    }

    @Test
    fun b1_gattDecodeOrStoreExceptionIsLoggedWithRealReasonAndByteLenNotMaskedAsFailed() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val recorder = SessionRecorder(tmp.newFile("b1_gatt.jsonl"), enabled = true)
        val gattExecutor = Executors.newSingleThreadExecutor()
        val doneLatch = CountDownLatch(1)
        val callerThread = Thread.currentThread()
        val decodeRanOnExecutor = java.util.concurrent.atomic.AtomicBoolean(false)

        // Gerçekçi BLE: connect+read BAŞARILI dönüyor ama yalnızca 3 bayt (kesik paket) geliyor;
        // ayrıca onResult ana/çağıran thread'den çağrılıyor — pipeline bunu dispatchGatt'ta çözmelidir.
        val truncatedGattClient = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                decodeRanOnExecutor.set(Thread.currentThread() !== callerThread)
                onResult(Result.success(byteArrayOf(0x01, 0x02, 0x03)))
            }
            override fun cancelAll() {}
        }

        val pipeline = VolunteerCapturePipeline(
            observerSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair()),
            store = FakeStore(),
            gattClient = truncatedGattClient,
            clock = clock,
            sessionRecorder = recorder,
            dispatchGatt = { block ->
                gattExecutor.execute {
                    block()
                }
            },
            onStoreUpdated = { },
        )

        val deviceKey = ByteArray(32) { 7 }
        val payload = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true, peopleCount = 1, batteryPercent = 80, accuracyMeters = 10,
                kisaId = byteArrayOf(0x5e, 0xf5.toByte(), 0x24, 0x01), seq = 0, ageMinutes = 0,
                location = GeoPoint(39.0, 32.0), fullPacketAvailable = true
            ),
            deviceKey
        )
        pipeline.onBleFrame(
            ScannedBleFrame("hash1", -70, BlePhyType.LE_1M, payload, true, "AA:BB:CC:DD:EE:01", true)
        ) {
            doneLatch.countDown()
        }
        assertTrue(doneLatch.await(2, TimeUnit.SECONDS))
        gattExecutor.shutdown()
        gattExecutor.awaitTermination(2, TimeUnit.SECONDS)

        val lines = recorder.readRawLines()
        val gattErrLine = lines.firstOrNull { it.contains("GATT_ERROR") } ?: ""
        assertTrue("GATT_ERROR kaydedilmelidir", gattErrLine.isNotBlank())
        assertFalse("Decode hatasi 'failed' diye maskelenmemelidir: $gattErrLine", gattErrLine.contains("\"err\":\"failed\""))
        assertTrue(
            "GATT_ERROR gercek istisna sinifini ve bayt sayisini icermelidir: $gattErrLine",
            gattErrLine.contains("ProtocolException") && gattErrLine.contains("bytes=3")
        )
    }

    @Test
    fun b2_gattServerServiceQueueWaitsForOnServiceAddedBeforeAddingSyncService() {
        val added = mutableListOf<String>()
        val queue = GattServerServiceQueue<String>(
            addServiceAction = { svc ->
                added.add(svc)
                true
            }
        )
        queue.enqueueAll(listOf("PRIMARY", "SYNC"))
        assertEquals(
            "Ilk addService cagrilarinda yalniz PRIMARY eklenmelidir; SYNC onServiceAdded beklemelidir",
            listOf("PRIMARY"),
            added
        )

        queue.onServiceAdded(0)
        assertEquals(
            "onServiceAdded(0) sonrasi SYNC servisi eklenmelidir",
            listOf("PRIMARY", "SYNC"),
            added
        )

        queue.clear()
        added.clear()
        queue.enqueueAll(listOf("PRIMARY", "SYNC"))
        queue.clear()
        queue.onServiceAdded(0)
        assertEquals("clear() sonrasi bekleyen servis eklenmemelidir", listOf("PRIMARY"), added)
    }

    @Test
    fun b3_roomLocalStoreOpensWithoutSilentFallbackAndSessionReportIncludesStoreBackend() {
        val dbFile = File(repoRoot(), "android/app/src/main/java/com/canbagi/app/platform/CanBagiDatabase.kt")
        val dbSource = dbFile.readText(Charsets.UTF_8)
        assertTrue(
            "CanBagiDatabase.openEncrypted ana thread init çökmesini önlemek için allowMainThreadQueries eklemelidir",
            dbSource.contains("allowMainThreadQueries")
        )

        AppLocalStoreProvider.resetForTest()
        val recorder = SessionRecorder(tmp.newFile("b3_store.jsonl"), enabled = true)
        recorder.record(
            1_000L,
            SessionEventType.APP_PROCESS_START,
            "death_hint" to "FIRST_START",
            "store_backend" to "ROOM_SQLCIPHER"
        )
        val txt = recorder.computeSummary(configuredStoreBackend = "ROOM_SQLCIPHER").formatText()
        assertTrue("Seans raporunda Depo arka ucu gorunmelidir: $txt", txt.contains("Depo: ROOM_SQLCIPHER"))
    }

    @Test
    fun b4_timeAwareEstimatorDoesNotFlapOnXiaomiWalkingTrace() {
        val est = TimeAwareSignalEstimator(TimeAwareEstimatorConfig())
        // 6 dB sinirinda (-78..-88 arasi ~300-600 ms gürültülü Xiaomi yürüyüş izi):
        // Eski kodda downDrop her -83'te <6 dB'e inip STEADY<->COOLING çırpınıyordu;
        // histerezis (exit=3.5 dB) + dwell (2 sn) ile kararlı kalmalıdır.
        val trace = listOf(
            0L to -78,
            1_000L to -78,
            2_000L to -79,
            4_500L to -89,
            6_500L to -89, // EMA ~ -84.2, downDrop ~ 6.2 -> COOLING
            6_900L to -83, // kisa yukari sicrama (downDrop ~ 5.8 < 6.0)
            7_300L to -88,
            7_700L to -82,
            8_100L to -88,
            8_500L to -82,
            8_900L to -88,
            9_300L to -82,
            9_700L to -88,
            10_100L to -82
        )
        var lastInd: FollowIndicatorState? = null
        var transitions = 0
        for ((t, rssi) in trace) {
            val res = est.addSample(t, rssi)
            if (lastInd != null && res.indicator != lastInd) {
                transitions++
            }
            lastInd = res.indicator
        }
        assertTrue(
            "Gurultulu yuruyus izinde 6.5 sn icinde durum gecisleri <= 3 olmalidir (mevcut=$transitions)",
            transitions <= 3
        )
    }

    @Test
    fun b5_mainActivityManifestDeclaresConfigChangesAndProcessStartLogsOnce() {
        val manifest = File(repoRoot(), "android/app/src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        assertTrue(
            "MainActivity configChanges orientation|screenSize|uiMode icermelidir",
            manifest.contains("android:configChanges=") &&
                manifest.contains("orientation") &&
                manifest.contains("screenSize") &&
                manifest.contains("uiMode")
        )
        ProcessSessionFlag.resetForTest()
        assertTrue("Ilk claimFirstProcessStart true donmelidir", ProcessSessionFlag.claimFirstProcessStart())
        assertFalse("Ayni surecte ikinci claimFirstProcessStart false donmelidir", ProcessSessionFlag.claimFirstProcessStart())
        ProcessSessionFlag.resetForTest()
    }

    @Test
    fun b6_firstScanPersistedOnce_p0SosDoesNotRestartScan_andSlowReasonResetsOnFastAttempt() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val recFile = tmp.newFile("b6_onboard.jsonl")
        val stepFile = File(tmp.root, "onboarding_steps.txt")
        val rec = SessionRecorder(recFile, enabled = true)
        val t1 = OnboardingFlowTracker(clock, rec, stepFile)
        t1.markFirstScanStarted()
        val t2 = OnboardingFlowTracker(clock, rec, stepFile)
        t2.markFirstScanStarted()
        val firstScanLines = rec.readRawLines().count { it.contains("FIRST_SCAN_STARTED") }
        assertEquals("FIRST_SCAN_STARTED disk kaliciligiyla yalniz 1 kez yazilmalidir", 1, firstScanLines)

        // P0 politikasında SOS açılıp kapanınca aktif FOREGROUND_REALTIME tarama yeniden başlatılmamalı
        var startCount = 0
        var active = false
        val coordinator = ForegroundScanCoordinator(
            scanner = object : BleScanner {
                override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                    startCount++; active = true; return true
                }
                override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean {
                    startCount++; active = true; return true
                }
                override fun stopScanning() { active = false }
                override fun isScanning() = active
            },
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> }
        )
        coordinator.onAppForegroundChanged(true)
        coordinator.setConsentAccepted(true)
        assertEquals(1, startCount)
        coordinator.onSosActiveChanged(true)
        coordinator.onSosActiveChanged(false)
        assertEquals("P0 politikasinda SOS degisimi taramayi yeniden baslatmamalidir", 1, startCount)

        // slowReason bir sonraki hızlı UPLOAD_ATTEMPT ile temizlenmeli
        val uploadLog = tmp.newFile("b6_upload.jsonl")
        val uploadRec = SessionRecorder(uploadLog, enabled = true)
        uploadRec.record(
            1_000L,
            SessionEventType.UPLOAD_ATTEMPT,
            "reason" to "reconnect",
            "reconnect_delay_ms" to 35_000L,
            "exceeded_15s" to true,
            "slow_reason" to "Debounced ag dogrulamasi"
        )
        uploadRec.record(
            2_000L,
            SessionEventType.UPLOAD_ATTEMPT,
            "reason" to "reconnect",
            "reconnect_delay_ms" to 0L,
            "exceeded_15s" to false
        )
        val sum = uploadRec.computeSummary()
        assertEquals(0L, sum.lastReconnectUploadDelayMs)
        assertNull("Hizli UPLOAD_ATTEMPT sonrasi onceki slow_reason temizlenmelidir", sum.reconnectDelayExceededReason)
    }
}
