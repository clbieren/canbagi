package com.canbagi.app.domain

import com.canbagi.app.platform.ProtectionModeService
import com.canbagi.app.platform.ProtectionModeState
import com.canbagi.app.platform.ProtectionServiceMode
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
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
import java.io.File
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Faz 14.4 — 10-madde saha raporu sertleştirmesi kırmızı->yeşil testleri.
 */
@RunWith(RobolectricTestRunner::class)
class Faz144ReviewHardeningTest {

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
    fun m1_uploadErrorClassifierSeparatesDnsErrorFromConnectRefused() {
        assertEquals(
            "UnknownHostException DNS_ERROR donmelidir",
            UploadFailureReason.DNS_ERROR,
            UploadErrorClassifier.fromException(UnknownHostException("no host"), urlBlank = false)
        )
        assertEquals(
            "ConnectException CONNECT_REFUSED donmelidir",
            UploadFailureReason.CONNECT_REFUSED,
            UploadErrorClassifier.fromException(ConnectException("ECONNREFUSED"), urlBlank = false)
        )
    }

    @Test
    fun m2_directUploadLogsAttemptResultAndEnqueuesWorkManagerOnFailure() {
        val logFile = tmp.newFile("m2_upload.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)
        var wmEnqueued = 0
        DirectUploadOutcomeRecorder.recordOutcome(
            sessionRecorder = rec,
            nowMs = 5_000L,
            reason = "on_enqueue",
            pendingCount = 4,
            ok = false,
            failureReason = UploadFailureReason.CONNECT_REFUSED,
            detailNote = "Failed to connect",
            durationMs = 120L,
            isOnline = true,
            enqueueWorkManagerFallback = { wmEnqueued++ }
        )
        val lines = rec.readRawLines()
        assertTrue("UPLOAD_ATTEMPT kaydedilmelidir", lines.any { it.contains("UPLOAD_ATTEMPT") })
        assertTrue("UPLOAD_RESULT CONNECT_REFUSED ile kaydedilmelidir", lines.any { it.contains("UPLOAD_RESULT") && it.contains("CONNECT_REFUSED") })
        assertEquals("Cevrimici basarisiz yuklemede WorkManager fallback tetiklenmelidir", 1, wmEnqueued)
    }

    @Test
    fun m3_protectionServiceModeSupportsVolunteerListeningNotification() {
        val st = ProtectionModeState(isActive = true, mode = ProtectionServiceMode.VOLUNTEER_LISTENING)
        assertEquals(ProtectionServiceMode.VOLUNTEER_LISTENING, st.mode)
        assertEquals("canbagi_volunteer_listening", ProtectionModeService.ACTION_START_VOLUNTEER)
        val stringsXml = File(repoRoot(), "android/app/src/main/res/values/strings.xml").readText(Charsets.UTF_8)
        assertTrue(
            "strings.xml gonullu FGS bildirim metnini icermelidir",
            stringsXml.contains("notification_volunteer_listening")
        )
    }

    @Test
    fun m4_crashAndExitDiagnosticsPersistAndFormatInSessionReport() {
        val crashFile = File(tmp.root, "crash_evidence.txt")
        val crashStore = CrashEvidenceStore(crashFile)
        crashStore.saveCrash(IllegalStateException("Test lock failed at 39.9255, 32.8662"))
        val loaded = crashStore.readAndConsumeCrashSummary()!!
        assertTrue("Cokme ozeti sinif adini icermelidir", loaded.contains("IllegalStateException"))
        assertFalse("Cokme ozeti koordinat sizdirmamalidir", loaded.contains("39.9255"))

        val rec = SessionRecorder(tmp.newFile("m4_exit.jsonl"), enabled = true)
        val txt = rec.computeSummary(
            lastExitInfoLine = "REASON_ANR(status=0, age=42s)",
            lastCrashLine = loaded
        ).formatText()
        assertTrue("Raporda ExitInfo satiri gorunmelidir", txt.contains("Son cikis (ExitInfo): REASON_ANR"))
        assertTrue("Raporda Crash satiri gorunmelidir", txt.contains("Son cokme (Crash): IllegalStateException"))
    }

    @Test
    fun m5_gattRetriesEarlyOnStrongRssiImprovement_andServerEventsAppearInReport() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val recorder = SessionRecorder(tmp.newFile("m5_gatt.jsonl"), enabled = true)
        val attempts = AtomicInteger(0)
        val gattClient = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                attempts.incrementAndGet()
                onResult(Result.failure(RuntimeException("GATT status=8: timeout")))
            }
            override fun cancelAll() {}
        }
        val pipeline = VolunteerCapturePipeline(
            observerSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair()),
            store = FakeStore(),
            gattClient = gattClient,
            clock = clock,
            sessionRecorder = recorder,
            replayDedupWindowMs = 100L,
            gattErrorBackoffBaseMs = 60_000L
        )
        val key = ByteArray(32) { 5 }
        val payload = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true, peopleCount = 1, batteryPercent = 80, accuracyMeters = 10,
                kisaId = byteArrayOf(0x5e, 0xf5.toByte(), 0x24, 0x01), seq = 0, ageMinutes = 0,
                location = GeoPoint(39.0, 32.0), fullPacketAvailable = true
            ),
            key
        )
        pipeline.onBleFrame(ScannedBleFrame("h1", -84, BlePhyType.LE_1M, payload, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals(1, attempts.get())

        // 15 sn sonra (+30 dB yaklasma: -84 -> -54): 60 sn dolmadan erken retry tetiklenmeli!
        nowMs += 15_000L
        pipeline.onBleFrame(ScannedBleFrame("h1", -54, BlePhyType.LE_1M, payload, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("Guclu RSSI iyilesmesinde (+30 dB) erken GATT retry tetiklenmelidir", 2, attempts.get())

        // Sunucu tarafi GATT olaylari raporda gorunmeli
        recorder.record(11_000L, SessionEventType.GATT_SERVER_EVENT, "op" to "service_added", "uuid" to "cb01", "status" to 0)
        recorder.record(12_000L, SessionEventType.GATT_SERVER_EVENT, "op" to "connected", "peer" to "a1b2")
        recorder.record(13_000L, SessionEventType.GATT_SERVER_EVENT, "op" to "read", "peer" to "a1b2", "len" to 164)
        val txt = recorder.computeSummary().formatText()
        assertTrue("Raporda GATT sunucu olay ozeti gorunmelidir: $txt", txt.contains("GATT sunucu olaylari: servis=1, baglanti=1, okuma=1"))
    }

    @Test
    fun m6_scanRestartGuardPersistsWindowAcrossProcessRestarts() {
        var nowMs = 100_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val guardFile = File(tmp.root, "scan_starts.txt")
        val guard1 = ScanRestartGuard(clock, maxStartsPerWindow = 5, windowMs = 30_000L, persistenceFile = guardFile)
        repeat(5) {
            assertEquals(ScanStartDecision.Allowed, guard1.tryAcquireStart())
            nowMs += 1_000L
        }
        // Yeni surec: 10 sn sonra hala 30 sn penceresinde 5 kayit var -> 6. deneme RateLimited!
        nowMs += 10_000L
        val guard2 = ScanRestartGuard(clock, maxStartsPerWindow = 5, windowMs = 30_000L, persistenceFile = guardFile)
        val decision = guard2.tryAcquireStart()
        assertTrue("Kalici ScanRestartGuard surec yenilense bile 30 sn penceresini korumalidir", decision is ScanStartDecision.RateLimited)
    }

    @Test
    fun m7_manifestIncludesFullConfigChangesAndOnDisposePreservesBleOnConfigChange() {
        val manifest = File(repoRoot(), "android/app/src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        for (flag in listOf("orientation", "screenSize", "uiMode", "density", "fontScale", "locale", "layoutDirection", "colorMode")) {
            assertTrue("Manifest MainActivity configChanges '$flag' icermelidir", manifest.contains(flag))
        }
        assertFalse(
            "Konfig degisiminde BLE kaynaklari durdurulmamalidir",
            ActivityDisposePolicy.shouldStopBleResources(isChangingConfigurations = true, volunteerFgsActive = false)
        )
        assertFalse(
            "Gonullu FGS aktifken Activity kapanisinda BLE durdurulmamalidir",
            ActivityDisposePolicy.shouldStopBleResources(isChangingConfigurations = false, volunteerFgsActive = true)
        )
        assertTrue(
            "Gercek cikis + gonullu FGS kapalida BLE durdurulmalidir",
            ActivityDisposePolicy.shouldStopBleResources(isChangingConfigurations = false, volunteerFgsActive = false)
        )
    }

    @Test
    fun m8_samsungApproachTraceTriggersWarmingPromptlyWith2sDwell() {
        val est = TimeAwareSignalEstimator(TimeAwareEstimatorConfig())
        // Samsung 5ef524 gercek yaklasma izi: 4265019 (-79) -> 4282894 (-50 dBm)
        val trace = listOf(
            0L to -79,
            1_000L to -78,
            2_100L to -77,
            3_200L to -73,
            4_300L to -73,
            6_400L to -76,
            7_500L to -70,
            8_600L to -70,
            9_700L to -78,
            10_800L to -75,
            11_900L to -74,
            13_000L to -68,
            14_000L to -69,
            15_300L to -63,
            16_500L to -58,
            17_500L to -50
        )
        var firstWarmingMs: Long? = null
        var lastInd: FollowIndicatorState? = null
        var transitions = 0
        for ((t, rssi) in trace) {
            val res = est.addSample(t, rssi)
            if (lastInd != null && res.indicator != lastInd) transitions++
            if (res.indicator == FollowIndicatorState.WARMING && firstWarmingMs == null) {
                firstWarmingMs = t
            }
            lastInd = res.indicator
        }
        assertTrue("Samsung yaklasma izinde WARMING tetiklenmelidir", firstWarmingMs != null)
        assertTrue("WARMING <= 17 sn icinde (9.7sn -78 dibinden 6.8 sn sonra) yakalanmalidir (gercek=$firstWarmingMs)", firstWarmingMs!! <= 17_000L)
        assertTrue("Yaklasiyor gecisleri kararli kalmalidir (transitions=$transitions)", transitions <= 3)
    }

    @Test
    fun m9_sessionReportIncludesEpochAnchorAndBuildMetadata() {
        val rec = SessionRecorder(tmp.newFile("m9_meta.jsonl"), enabled = true)
        val summary = rec.computeSummary(
            buildInfoLine = "v0.1.0-spike (deadbeef)",
            anchorEpochMs = 1_770_000_123_000L,
            anchorMonotonicMs = 42_000L
        )
        val txt = summary.formatText()
        assertTrue("Raporda Derleme satiri yer almalidir", txt.contains("Derleme: v0.1.0-spike (deadbeef)"))
        assertTrue("Raporda epoch zaman cipasi yer almalidir", txt.contains("Zaman cipasi: epoch_ms=1770000123000, monotonic_ms=42000"))
    }
}
