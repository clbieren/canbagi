package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9 A2 — Gerçek yol eksik senaryoları JVM birim testleri.
 */
class RealPathScenariosTest {

    private class TestLocalStore : LocalStore {
        private val delegate = InMemoryMessageStore()
        private val acks = LinkedHashMap<String, Long>()
        private val sightings = LinkedHashMap<String, ByteArray>()
        override fun upsert(record: StoredMessageRecord, nowMs: Long) = delegate.upsert(record, nowMs)
        override fun findByKey(key: String) = delegate.findByKey(key)
        override fun allRecords() = delegate.allRecords()
        override fun pruneExpired(nowMs: Long) = delegate.pruneExpired(nowMs)
        override fun markUploaded(key: String) = delegate.markUploaded(key)
        override fun count() = delegate.count()
        override fun totalPayloadBytes() = delegate.totalPayloadBytes()
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {
            sightings[sightingId] = canonicalBytes
        }
        override fun pendingSightingIds(): List<String> = sightings.keys.filter { !acks.containsKey(it) }
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
        override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
    }

    private class MutableClock(var nowMs: Long = 10_000L) : Clock {
        override fun monotonicMs(): Long = nowMs
        override fun epochSecondsHint(): Long = 1_770_000_000L + (nowMs / 1000L)
    }

    private fun buildMiniBeaconBytes(deviceKey: ByteArray, msgId: ByteArray, seq: Int = 1): ByteArray {
        val beacon = MiniBeacon(
            isTest = true,
            peopleCount = 2,
            batteryPercent = 70,
            accuracyMeters = 25,
            kisaId = KisaIdDeriver.derive(deviceKey, msgId),
            seq = seq,
            ageMinutes = 1,
            location = null,
            fullPacketAvailable = true
        )
        return MiniBeaconCodec.encode(beacon, deviceKey, LocationPrivacyMode.PRECISE_PLAIN)
    }

    @Test
    fun a2a_miniBeaconTriggersGattAndFallsBackToUnresolvedWhenGattFails() {
        val observer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val store = TestLocalStore()
        val clock = MutableClock()
        val failingGatt = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                onResult(Result.failure(RuntimeException("GATT status=133")))
            }
            override fun cancelAll() {}
        }

        val pipeline = VolunteerCapturePipeline(observer, store, failingGatt, clock)
        val mini = buildMiniBeaconBytes(ByteArray(32) { 7 }, ByteArray(16) { 9 }, seq = 3)
        var outcome: CaptureOutcome? = null
        pipeline.onBleFrame(
            ScannedBleFrame("aabbccddeeff", -68, BlePhyType.LE_1M, mini, hasGattServiceHint = true, gattAddress = "00:11:22:33:44:55")
        ) { outcome = it }

        assertEquals(CaptureOutcome.UNRESOLVED_MINI_BEACON_STORED, outcome)
        assertEquals(1, pipeline.gattAttemptCount)
        assertEquals(0, pipeline.gattSuccessCount)
        assertTrue(store.allRecords().any { it.key.startsWith("mini:") && it.seq == 3 })
        assertTrue(store.pendingSightingIds().any { it.startsWith("sight:mini:") })
    }

    @Test
    fun a2a_miniBeaconResolvesFullPacketOverGattWhenAvailable() {
        val victimSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val observer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val deviceKey = ByteArray(32) { 3 }
        val msgId = ByteArray(16) { 5 }
        val fullPacket = FullPacket(
            isTest = true,
            deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
            messageId = msgId,
            kisaId = KisaIdDeriver.derive(deviceKey, msgId),
            seq = 2,
            ageMinutes = 1,
            createdEpochSecHint = 1_770_000_000L,
            batteryPercent = 84,
            plainLocation = null,
            isCoarsePlain = false,
            accuracyMeters = null,
            peopleCount = 1,
            note = "TEST-GATT"
        )
        val encodedFull = FullPacketCodec.encode(fullPacket, deviceKey, victimSigner)
        val store = TestLocalStore()
        val clock = MutableClock()
        val okGatt = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                onResult(Result.success(encodedFull))
            }
            override fun cancelAll() {}
        }

        val pipeline = VolunteerCapturePipeline(observer, store, okGatt, clock)
        val mini = buildMiniBeaconBytes(deviceKey, msgId, seq = 2)
        var outcome: CaptureOutcome? = null
        pipeline.onBleFrame(
            ScannedBleFrame("112233445566", -62, BlePhyType.LE_1M, mini, hasGattServiceHint = true, gattAddress = "AA:BB:CC:DD:EE:FF")
        ) { outcome = it }

        assertEquals(CaptureOutcome.FULL_PACKET_RESOLVED, outcome)
        assertEquals(1, pipeline.gattSuccessCount)
        assertTrue(store.allRecords().any { it.key.startsWith("msg:") })
        assertTrue(store.allRecords().any { it.key.startsWith("sight:") })
    }

    @Test
    fun a2b_highFrequencyBurstIsDebouncedAndAveragesLast5Rssi() {
        val observer = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val store = TestLocalStore()
        val clock = MutableClock(1_000L)
        val noGatt = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                onResult(Result.failure(RuntimeException("unused")))
            }
            override fun cancelAll() {}
        }

        val pipeline = VolunteerCapturePipeline(observer, store, noGatt, clock, replayDedupWindowMs = 500L)
        val deviceKey = ByteArray(32) { 2 }
        val msgId = ByteArray(16) { 4 }
        val mini = buildMiniBeaconBytes(deviceKey, msgId, seq = 1)

        // 100 ms arayla 10 paket -> sadece 0, 500, 1000, ... kabul edilmeli (DB yazımı sınırlı kalır)
        var debounced = 0
        for (i in 0 until 10) {
            clock.nowMs = 1_000L + i * 100L
            pipeline.onBleFrame(
                ScannedBleFrame("hash1", -70 - i, BlePhyType.LE_1M, mini, hasGattServiceHint = false)
            ) { if (it == CaptureOutcome.DEBOUNCED_DUPLICATE) debounced++ }
        }
        assertTrue("Yüksek frekanslı patlamada çoğu paket debounce edilmeli", debounced >= 7)
        assertTrue("DB yazım sayısı patlamamalı", pipeline.dbWriteCount <= 4)

        // 7 farklı geçerli örnek gönder -> yalnızca son 5 RSSI ortalanmalı
        val rssis = listOf(-90, -85, -70, -68, -66, -64, -62)
        for ((idx, rssi) in rssis.withIndex()) {
            clock.nowMs = 5_000L + idx * 600L
            pipeline.onBleFrame(ScannedBleFrame("hash1", rssi, BlePhyType.LE_1M, mini, hasGattServiceHint = false))
        }
        val summary = pipeline.aggregator.getSummary(
            com.canbagi.protocol.SightingTempKey(KisaIdDeriver.derive(deviceKey, msgId), 1)
        )
        assertNotNull(summary)
        // Son 5: -70, -68, -66, -64, -62 -> ort = -66, maks = -62
        assertEquals(-66, summary!!.rssiAvgDbm)
        assertEquals(-62, summary.rssiMaxDbm)
    }

    @Test
    fun a2c_strategySelectionFallsBackToLegacyOnOlderHardware() {
        val legacyOnly = BleHardwareProfile(
            multiAdvSupported = true,
            extendedAdvSupported = false,
            codedPhySupported = false,
            maxAdvDataLen = 31
        )
        val selected = AdvertisingStrategySelector.select(legacyOnly)
        assertEquals(AdvertisingTransportMode.LEGACY_1M_ONLY, selected)
        assertTrue(AdvertisingStrategyLabel.describe(selected).contains("Legacy 1M"))

        val extCoded = BleHardwareProfile(
            multiAdvSupported = true,
            extendedAdvSupported = true,
            codedPhySupported = true,
            maxAdvDataLen = 251
        )
        assertEquals(AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_CODED, AdvertisingStrategySelector.select(extCoded))
    }

    @Test
    fun a2d_prerequisiteCheckerReportsBluetoothPermissionsLocationClearly() {
        val btOff = PrerequisiteChecker.evaluate(false, emptyList(), true, true)
        assertEquals(PrerequisiteAction.ENABLE_BLUETOOTH, btOff.action)
        assertTrue(btOff.message.contains("Bluetooth kapalı"))

        val permMissing = PrerequisiteChecker.evaluate(true, listOf("android.permission.BLUETOOTH_SCAN"), true, true)
        assertEquals(PrerequisiteAction.REQUEST_PERMISSIONS, permMissing.action)

        val locOff = PrerequisiteChecker.evaluate(true, emptyList(), false, true)
        assertEquals(PrerequisiteAction.ENABLE_LOCATION, locOff.action)

        val ready = PrerequisiteChecker.evaluate(true, emptyList(), true, true)
        assertEquals(PrerequisiteAction.READY, ready.action)
    }

    @Test
    fun a2f_protectionWatchdogWarnsWhenDesiredButServiceStopped() {
        val stopped = ProtectionWatchdog.evaluate(protectionDesired = true, serviceRunning = false)
        assertTrue(stopped.stoppedUnexpectedly)
        assertTrue(stopped.warningMessage!!.contains("Koruma Modu durdu"))

        val running = ProtectionWatchdog.evaluate(protectionDesired = true, serviceRunning = true)
        assertFalse(running.stoppedUnexpectedly)

        val notDesired = ProtectionWatchdog.evaluate(protectionDesired = false, serviceRunning = false)
        assertFalse(notDesired.stoppedUnexpectedly)
    }
}
