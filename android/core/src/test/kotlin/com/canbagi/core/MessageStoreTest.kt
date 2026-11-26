package com.canbagi.core

import com.canbagi.protocol.SightingTempKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageStoreTest {

    private fun rec(
        key: String,
        seq: Int = 1,
        age: Int = 0,
        trust: TrustLevel = TrustLevel.HIGH_REGISTERED,
        tombstone: Boolean = false,
        payloadSize: Int = 140
    ) = StoredMessageRecord(
        key = key,
        messageIdHex = key,
        kisaIdHex = "01020304",
        seq = seq,
        ageMinutes = age,
        batteryPercent = 50,
        payloadBytes = ByteArray(payloadSize) { 1 },
        trustLevel = trust,
        isTombstone = tombstone,
        firstSeenMs = 0L,
        lastUpdatedMs = 0L
    )

    @Test
    fun dedupNewerSeqUpdateAndTtlExpiryPreservesTombstones() {
        val ttlMs = 72L * 3_600_000L
        val store = InMemoryMessageStore(MessageStoreConfig(ttlMs = ttlMs))
        val key = InMemoryMessageStore.keyForMessageId("aabbcc")
        val tmpKey = InMemoryMessageStore.keyForTempKey(SightingTempKey(byteArrayOf(1, 2, 3, 4), 1))

        assertEquals(UpsertResult.INSERTED, store.upsert(rec(key, seq = 1, age = 1), nowMs = 1_000L))
        assertEquals(UpsertResult.IGNORED_STALE_OR_DUPLICATE, store.upsert(rec(key, seq = 1, age = 1), nowMs = 2_000L))
        assertEquals(2, store.findByKey(key)!!.sightingCount)

        // Daha yüksek seq günceller
        assertEquals(UpsertResult.UPDATED_NEWER_SEQ, store.upsert(rec(key, seq = 2, age = 2), nowMs = 3_000L))
        assertEquals(2, store.findByKey(key)!!.seq)

        // Tombstone ekle
        assertEquals(UpsertResult.INSERTED, store.upsert(rec(tmpKey, seq = 5, tombstone = true), nowMs = 3_000L))

        // 72 sa + 1 ms sonra normal kayıt silinir, tombstone korunur
        val pruned = store.pruneExpired(3_000L + ttlMs + 1L)
        assertEquals(1, pruned)
        assertNull(store.findByKey(key))
        assertNotNull(store.findByKey(tmpKey))
        assertTrue(store.markUploaded(tmpKey))
        assertTrue(store.findByKey(tmpKey)!!.uploadedToServer)
    }

    @Test
    fun maliciousFlood_10000FakeLowTrustIdentities_respectsCapAndProtectsValidAndTombstone() {
        val store = InMemoryMessageStore(MessageStoreConfig(maxRecords = 5_000, maxTotalBytes = 20L * 1024 * 1024))

        // Önce 10 geçerli yüksek güven kaydı ve 2 tombstone ekle
        val validKeys = (1..10).map { "msg:valid_$it" }
        validKeys.forEach { store.upsert(rec(it, trust = TrustLevel.HIGH_REGISTERED), nowMs = 1_000L) }
        val tombKeys = listOf("msg:tomb_1", "msg:tomb_2")
        tombKeys.forEach { store.upsert(rec(it, trust = TrustLevel.LOW_UNREGISTERED, tombstone = true), nowMs = 1_000L) }

        // 10.000 sahte düşük güvenli kimlik saldırısı
        for (i in 1..10_000) {
            store.upsert(rec("msg:fake_$i", trust = TrustLevel.LOW_UNREGISTERED), nowMs = 2_000L + i)
        }

        // Üst sınır asla aşılmaz
        assertEquals(5_000, store.count())
        // Tüm geçerli yüksek güven kayıtları ve tombstone'lar korunmuş olmalı!
        validKeys.forEach { assertNotNull("Geçerli kayıt korunmalı: $it", store.findByKey(it)) }
        tombKeys.forEach { assertNotNull("Tombstone korunmalı: $it", store.findByKey(it)) }
    }

    @Test
    fun byteCapEviction_evictsOldestLowTrustFirst() {
        val store = InMemoryMessageStore(MessageStoreConfig(maxRecords = 100, maxTotalBytes = 300L))
        store.upsert(rec("low_old", trust = TrustLevel.LOW_UNREGISTERED, payloadSize = 150), nowMs = 1_000L)
        store.upsert(rec("high_old", trust = TrustLevel.HIGH_REGISTERED, payloadSize = 150), nowMs = 1_000L)
        assertEquals(300L, store.totalPayloadBytes())

        // Yeni yüksek güven kaydı gelince low_old çıkarılmalı
        assertEquals(UpsertResult.INSERTED, store.upsert(rec("high_new", trust = TrustLevel.HIGH_REGISTERED, payloadSize = 150), nowMs = 2_000L))
        assertNull(store.findByKey("low_old"))
        assertNotNull(store.findByKey("high_old"))
        assertNotNull(store.findByKey("high_new"))
        assertEquals(300L, store.totalPayloadBytes())
    }
}
