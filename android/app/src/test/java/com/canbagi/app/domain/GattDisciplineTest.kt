package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12 G3 — GATT disiplini: 10 dk çözülmüş blokajı, seq artışı 60 sn kuralı, Ara+seyrek blokajı,
 * 6 sn timeout + 60s/120s üstel bekleme, GATT sürerken tarama akışı ve süre dağılımı raporu.
 */
class GattDisciplineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
        override fun isAcked(itemKey: String): Boolean = false
    }

    private fun buildFull(signer: PacketSigner, deviceKey: ByteArray, messageId: ByteArray, seq: Int): Pair<ByteArray, ByteArray> {
        val kisaId = KisaIdDeriver.derive(deviceKey, messageId)
        val full = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = com.canbagi.protocol.DeviceIdDeriver.derive(signer.publicKeyX509()),
                messageId = messageId,
                kisaId = kisaId,
                seq = seq,
                ageMinutes = 0,
                createdEpochSecHint = 1_770_000_000L,
                batteryPercent = 70,
                peopleCount = 2,
                plainLocation = GeoPoint(39.0, 32.0),
                accuracyMeters = 15,
                isCoarsePlain = false,
                sealedPreciseLocation = ByteArray(0),
                sealedKeyId = 255,
                note = "TEST"
            ),
            deviceKey = deviceKey,
            signer = signer
        )
        val mini = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 2,
                batteryPercent = 70,
                accuracyMeters = 15,
                kisaId = kisaId,
                seq = seq,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            deviceKey = deviceKey
        )
        return mini to full
    }

    @Test
    fun g3_resolvedKisaSeqBlocksReGattFor10Min_butSeqIncreaseAllowsOncePer60s() {
        val store = FakeStore()
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val devKey = ByteArray(32) { 9 }
        val msgId = ByteArray(16) { 2 }
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val (miniSeq1, fullSeq1) = buildFull(signer, devKey, msgId, seq = 1)
        val (miniSeq2, fullSeq2) = buildFull(signer, devKey, msgId, seq = 2)
        var nextFullToReturn = fullSeq1

        val gatt = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                assertTrue("Zaman aşımı en fazla 6000 ms olmalı (mevcut=$timeoutMs)", timeoutMs <= 6_000L)
                nowMs += 400L
                onResult(Result.success(nextFullToReturn))
            }
            override fun cancelAll() {}
        }

        val logFile = tmp.newFile("g3_resolved.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)
        val pipeline = VolunteerCapturePipeline(
            observerSigner = signer,
            store = store,
            gattClient = gatt,
            clock = clock,
            replayDedupWindowMs = 50L,
            gattTimeoutMs = 6_000L,
            sessionRecorder = rec
        )

        // İlk deneme başarılı
        pipeline.onBleFrame(ScannedBleFrame("h1", -55, BlePhyType.LE_1M, miniSeq1, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals(1, pipeline.gattAttemptCount)
        assertEquals(1, pipeline.gattSuccessCount)

        // Aynı (kisa_id, seq=1) 5 dk sonra tekrar gelirse GATT AÇILMAMALI
        nowMs += 300_000L
        pipeline.onBleFrame(ScannedBleFrame("h1", -54, BlePhyType.LE_1M, miniSeq1, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("Çözülmüş (kisa_id, seq) için 10 dk içinde yeniden GATT olmamalı", 1, pipeline.gattAttemptCount)

        // 10 dk (toplam > 600 sn) dolunca tekrar izinli olur
        nowMs += 350_000L
        pipeline.onBleFrame(ScannedBleFrame("h1", -54, BlePhyType.LE_1M, miniSeq1, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals(2, pipeline.gattAttemptCount)

        // seq arttı ama 60 sn dolmadan önce bloklanmalı, 61 sn sonra yeni deneme açılmalı
        nowMs += 10_000L
        nextFullToReturn = fullSeq2
        pipeline.onBleFrame(ScannedBleFrame("h1", -52, BlePhyType.LE_1M, miniSeq2, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("seq artışında 60 sn cooldown korunmalı", 2, pipeline.gattAttemptCount)

        nowMs += 55_000L
        pipeline.onBleFrame(ScannedBleFrame("h1", -52, BlePhyType.LE_1M, miniSeq2, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("seq artışında 60 sn sonra yeni GATT açılmalı", 3, pipeline.gattAttemptCount)

        val summary = rec.computeSummary()
        assertEquals(3, summary.gattDurationStatsCount)
        assertTrue(summary.formatText().contains("GATT sure"))
    }

    @Test
    fun g3_followScreenSparseStreamBlocksGatt_errorBackoffExponential60s120s_andScanContinuesDuringInFlightGatt() {
        val store = FakeStore()
        val signer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val metrics = RawRadioMetricsTracker(clock)
        val inFlightCallbacks = mutableListOf<(Result<ByteArray>) -> Unit>()
        val gatt = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                inFlightCallbacks.add(onResult)
            }
            override fun cancelAll() {}
        }
        val pipeline = VolunteerCapturePipeline(
            observerSigner = signer,
            store = store,
            gattClient = gatt,
            clock = clock,
            replayDedupWindowMs = 50L,
            gattTimeoutMs = 6_000L,
            rawMetricsTracker = metrics
        )

        val mini = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 70,
                accuracyMeters = 20,
                kisaId = byteArrayOf(1, 2, 3, 4),
                seq = 1,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            ByteArray(32) { 4 }
        )
        val miniOther = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 70,
                accuracyMeters = 20,
                kisaId = byteArrayOf(5, 6, 7, 8),
                seq = 1,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            ByteArray(32) { 4 }
        )

        // Ara açık + seyrek akış (4 sn aralık) -> GATT başlatılmamalı
        metrics.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = nowMs)
        nowMs += 4_000L
        metrics.onRawScanCallback(ScanCallbackKind.SINGLE, 1, nowMs = nowMs)
        pipeline.isFollowScreenOpen = true
        pipeline.onBleFrame(ScannedBleFrame("h1", -60, BlePhyType.LE_1M, mini, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("Ara açık ve akış seyrekken GATT başlatılmamalı", 0, pipeline.gattAttemptCount)

        // Ara kapanınca (debounce penceresi sonrasında) GATT açılır; GATT in-flight iken gelen yeni tarama çerçeveleri işlenmeye devam eder
        pipeline.isFollowScreenOpen = false
        nowMs += 100L
        pipeline.onBleFrame(ScannedBleFrame("h1", -60, BlePhyType.LE_1M, mini, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals(1, pipeline.gattAttemptCount)
        pipeline.onBleFrame(ScannedBleFrame("h2", -58, BlePhyType.LE_1M, miniOther, true, "AA:BB:CC:DD:EE:02", true))
        assertTrue("GATT açıkken diğer tarama çerçeveleri işlenmeye devam etmeli", store.allRecords().any { it.kisaIdHex == "05060708" })

        // Timeout sonrası 1. bekleme = 60 sn (50 sn'de bloklu, 61 sn'de açılır)
        nowMs += 6_000L
        inFlightCallbacks.removeAt(0).invoke(Result.failure(RuntimeException("timeout")))
        nowMs += 50_000L
        pipeline.onBleFrame(ScannedBleFrame("h1", -59, BlePhyType.LE_1M, mini, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("1. hata sonrası 60 sn dolmadan yeni deneme olmamalı", 1, pipeline.gattAttemptCount)

        nowMs += 15_000L
        pipeline.onBleFrame(ScannedBleFrame("h1", -59, BlePhyType.LE_1M, mini, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("60 sn sonrası 2. deneme açılmalı", 2, pipeline.gattAttemptCount)

        // 2. timeout sonrası üstel bekleme = 120 sn (90 sn'de bloklu)
        nowMs += 6_000L
        inFlightCallbacks.removeAt(0).invoke(Result.failure(RuntimeException("timeout")))
        nowMs += 90_000L
        pipeline.onBleFrame(ScannedBleFrame("h1", -58, BlePhyType.LE_1M, mini, true, "AA:BB:CC:DD:EE:01", true))
        assertEquals("2. hata sonrası üstel bekleme 120 sn olmalı", 2, pipeline.gattAttemptCount)
    }
}
