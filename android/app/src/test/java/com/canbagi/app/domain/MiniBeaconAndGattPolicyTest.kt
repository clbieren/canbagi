package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.JvmEcdsaP256Signer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 11 G4 — Mini-Beacon kişi sayısı/pil/doğruluk çözümü + genişletilmiş GATT ipucu + 30 sn deneme sınırı testleri.
 */
class MiniBeaconAndGattPolicyTest {

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
        override fun isAcked(itemKey: String): Boolean = false
    }

    private fun buildMini(kisaHex: String = "a1b2c3d4", seq: Int = 1, people: Int = 2, battery: Int = 42, acc: Int = 25): ByteArray {
        val kisa = kisaHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = people,
                batteryPercent = battery,
                accuracyMeters = acc,
                kisaId = kisa,
                seq = seq,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            deviceKey = ByteArray(32) { 5 }
        )
    }

    @Test
    fun g4_miniBeaconPeopleCountShownInListWithoutGatt() {
        val store = FakeStore()
        val repo = NearbyCallsRepository(store)
        val signer: PacketSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val failingGatt = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                onResult(Result.failure(RuntimeException("GATT başarısız")))
            }
            override fun cancelAll() {}
        }
        val pipeline = VolunteerCapturePipeline(
            observerSigner = signer,
            store = store,
            gattClient = failingGatt,
            clock = clock,
            onStoreUpdated = { repo.onStoreChanged() }
        )

        pipeline.onBleFrame(
            ScannedBleFrame("h1", -60, BlePhyType.LE_1M, buildMini(people = 2, battery = 42, acc = 25), hasGattServiceHint = false, gattAddress = "00:11:22:33:44:55", companyIdMatched = true)
        )

        val items = repo.calls.value
        assertEquals(1, items.size)
        assertEquals("GATT başarısız olsa bile kişi sayısı mini-beacon'dan gösterilmeli", 2, items.first().peopleCount)
        assertEquals("0 dk önce duyuldu · 2 kişi", items.first().followSummaryLabel())
    }

    @Test
    fun g4_companyIdAndRepeatedSamplesTriggerGattEvenWithoutServiceUuid_andRespects30sAndConcurrencyCap() {
        val store = FakeStore()
        val signer: PacketSigner = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val pendingGattCallbacks = mutableListOf<(Result<ByteArray>) -> Unit>()
        val slowGatt = object : GattClientTransport {
            override fun fetchFullPacket(deviceHandle: String, timeoutMs: Long, onResult: (Result<ByteArray>) -> Unit) {
                pendingGattCallbacks.add(onResult)
            }
            override fun cancelAll() {}
        }
        val pipeline = VolunteerCapturePipeline(observerSigner = signer, store = store, gattClient = slowGatt, clock = clock, replayDedupWindowMs = 100L, gattMinRetryIntervalPerKisaIdMs = 30_000L, gattErrorBackoffBaseMs = 30_000L)

        // 1) Servis UUID yok ama companyIdMatched=true -> GATT tetiklenmeli!
        pipeline.onBleFrame(
            ScannedBleFrame("h1", -62, BlePhyType.LE_1M, buildMini("11223344", seq = 1), hasGattServiceHint = false, gattAddress = "AA:BB:CC:DD:EE:01", companyIdMatched = true)
        )
        assertEquals(1, pipeline.gattAttemptCount)

        // 2) GATT meşgulken (eşzamanlı 1 bağlantı sınırı) başka cihazdan bile yeni GATT başlamaz
        pipeline.onBleFrame(
            ScannedBleFrame("h2", -64, BlePhyType.LE_1M, buildMini("55667788", seq = 1), hasGattServiceHint = true, gattAddress = "AA:BB:CC:DD:EE:02", companyIdMatched = true)
        )
        assertEquals("Toplam eşzamanlı 1 GATT bağlantısı aşımamalı", 1, pipeline.gattAttemptCount)

        // Bağlantı tamamlansın (başarısız)
        pendingGattCallbacks.removeAt(0).invoke(Result.failure(RuntimeException("timeout")))

        // 3) Aynı kisa_id için 30 sn dolmadan yeni GATT denemesi engellenir
        nowMs += 5_000L
        pipeline.onBleFrame(
            ScannedBleFrame("h1", -60, BlePhyType.LE_1M, buildMini("11223344", seq = 2), hasGattServiceHint = true, gattAddress = "AA:BB:CC:DD:EE:01", companyIdMatched = true)
        )
        assertEquals("Aynı kisa_id için 30 sn'de en fazla 1 GATT denemesi", 1, pipeline.gattAttemptCount)

        // 4) 30 sn geçtikten sonra UUID yok + companyIdMatched=false olsa bile >= 3 örnek kuralıyla GATT tekrar tetiklenir!
        nowMs += 31_000L
        pipeline.onBleFrame(
            ScannedBleFrame("h1", -59, BlePhyType.LE_1M, buildMini("11223344", seq = 3), hasGattServiceHint = false, gattAddress = "AA:BB:CC:DD:EE:01", companyIdMatched = false)
        )
        assertTrue(pipeline.gattAttemptCount >= 2)
    }
}
