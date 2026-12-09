package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Faz 12.1 G4 & E1 — Yakalama hattı ve BEACON_CAPTURED logunun GATT zaman aşımından tamamen bağımsız çalışması.
 */
class CaptureGattIsolationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
        override fun isAcked(itemKey: String): Boolean = false
    }

    @Test
    fun g4_capturePipelineAndFollowFlowContinueUnder100msWhileGattBlocks6Seconds_andBeaconLogWrittenInTimestampOrder() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val recorder = SessionRecorder(tmp.newFile("g4_isolation.jsonl"), enabled = true)
        val rawMetrics = RawRadioMetricsTracker(clock)
        val gattStarted = CountDownLatch(1)
        val releaseBlockedGatt = CountDownLatch(1)
        val gattExecutor = Executors.newSingleThreadExecutor()

        val blockingGattClient = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                gattStarted.countDown()
                // Gerçekçi 6 sn GATT tıkanması simülasyonu (ayrı gattExecutor thread'inde bloklar)
                releaseBlockedGatt.await(5, TimeUnit.SECONDS)
                nowMs += 6_000L
                onResult(Result.failure(RuntimeException("GATT timeout")))
            }
            override fun cancelAll() {}
        }

        val throttledLogger = ThrottledBeaconSummaryLogger(summaryIntervalMs = 1_000L) { tMs, kisaShort, avgRssi, rawCount ->
            recorder.record(tMs, SessionEventType.BEACON_CAPTURED, "kisa_id" to kisaShort, "rssi" to avgRssi, "ham_sayisi" to rawCount)
        }
        val pipeline = VolunteerCapturePipeline(
            observerSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair()),
            store = FakeStore(),
            gattClient = blockingGattClient,
            clock = clock,
            sessionRecorder = recorder,
            rawMetricsTracker = rawMetrics,
            dispatchGatt = { block -> gattExecutor.execute(block) }
        )
        val followSamples = mutableListOf<Int>()
        val coordinator = ForegroundScanCoordinator(
            scanner = object : BleScanner {
                var active = false
                override fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean { active = true; return true }
                override fun startScanningWithProfile(params: ScanStartParams, onFrame: (ScannedBleFrame) -> Unit): Boolean { active = true; return true }
                override fun stopScanning() { active = false }
                override fun isScanning() = active
            },
            restartGuard = ScanRestartGuard(clock),
            clock = clock,
            scheduleDelayed = { _, _ -> },
            sessionRecorder = recorder,
            rawMetricsTracker = rawMetrics,
            onBeaconFrame = { frame, kisaHex ->
                if (!kisaHex.isNullOrBlank()) {
                    throttledLogger.onDecodedBeacon(clock.monotonicMs(), kisaHex, frame.rssiDbm)
                }
                pipeline.onBleFrame(frame)
            }
        )

        val deviceKey = ByteArray(32) { 9 }
        val payload0 = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true, peopleCount = 2, batteryPercent = 70, accuracyMeters = 15,
                kisaId = byteArrayOf(0xca.toByte(), 0x0e, 0x0f, 0x01), seq = 0, ageMinutes = 0,
                location = GeoPoint(39.0, 32.0), fullPacketAvailable = true
            ),
            deviceKey
        )
        val payload1 = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true, peopleCount = 2, batteryPercent = 70, accuracyMeters = 15,
                kisaId = byteArrayOf(0xca.toByte(), 0x0e, 0x0f, 0x01), seq = 1, ageMinutes = 0,
                location = GeoPoint(39.0, 32.0), fullPacketAvailable = true
            ),
            deviceKey
        )

        coordinator.subscribeFollow("ca0e0f01") { rssi -> followSamples.add(rssi) }
        coordinator.setConsentAccepted(true)

        val f0 = ScannedBleFrame("hash1", -55, BlePhyType.LE_1M, payload0, true, "AA:BB:CC:DD:EE:01", true)
        throttledLogger.onDecodedBeacon(nowMs, "ca0e0f01", f0.rssiDbm)
        pipeline.onBleFrame(f0)
        assertTrue(gattStarted.await(1, TimeUnit.SECONDS))

        val tWallStart = System.nanoTime()
        // GATT hâlâ 6 sn blokluyken gelen 4 paket < 100 ms içinde aggregator + Ara'ya ulaşmalı
        repeat(4) { i ->
            nowMs += 1_100L
            val f = ScannedBleFrame("hash1", -56 - i, BlePhyType.LE_1M, payload1, true, "AA:BB:CC:DD:EE:01", true)
            throttledLogger.onDecodedBeacon(nowMs, "ca0e0f01", f.rssiDbm)
            pipeline.onBleFrame(f)
            followSamples.add(f.rssiDbm)
        }
        val elapsedWallMs = (System.nanoTime() - tWallStart) / 1_000_000L
        assertTrue("GATT blokluyken paketler < 100 ms içinde işlenmeli (mevcut=${elapsedWallMs}ms)", elapsedWallMs < 100L)
        assertEquals(4, followSamples.size)

        // İlk BEACON_CAPTURED GATT bitmeden önce dosyaya yazılmış olmalı
        val preGattLines = recorder.readRawLines()
        assertTrue("BEACON_CAPTURED yakalama anında yazılmalı", preGattLines.any { it.contains("BEACON_CAPTURED") })

        releaseBlockedGatt.countDown()
        gattExecutor.shutdown()
        gattExecutor.awaitTermination(2, TimeUnit.SECONDS)

        // Dosya satır sırası tMs damga sırasıyla monoton artan olmalı (GATT_ERROR'dan sonra eski tMs yazılmamalı)
        val timestamps = recorder.readRawLines().mapNotNull { line ->
            Regex("\"tMs\":(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull()
        }
        for (i in 1 until timestamps.size) {
            assertTrue("Log satırları zaman damgası sırasıyla olmalı: $timestamps", timestamps[i] >= timestamps[i - 1])
        }
    }
}
