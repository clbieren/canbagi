package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 11 G6 — Çevremde canlı liste deposu (iç kayıt filtresi, canlı güncelleme, outbox kararlılığı, rozet) testleri.
 */
class NearbyCallsRepositoryTest {

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
        override fun isAcked(itemKey: String): Boolean = false
    }

    private fun miniBytes(kisaHex: String, people: Int): ByteArray {
        val kisa = kisaHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = people,
                batteryPercent = 60,
                accuracyMeters = 20,
                kisaId = kisa,
                seq = 1,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            deviceKey = ByteArray(32) { 4 }
        )
    }

    @Test
    fun g6_internalSightingRecordsAreFilteredOut() {
        val store = FakeStore()
        val repo = NearbyCallsRepository(store)

        val payload = miniBytes("a1b2c3d4", people = 3)
        store.upsert(
            StoredMessageRecord("mini:a1b2c3d4:1", null, "a1b2c3d4", 1, 0, 60, payload, TrustLevel.LOW_UNREGISTERED, false, 1_000L, 1_000L),
            1_000L
        )
        store.upsert(
            StoredMessageRecord("sight:mini:a1b2c3d4:1", null, "a1b2c3d4", 1, 0, null, byteArrayOf(1, 2), TrustLevel.LOW_UNREGISTERED, false, 1_000L, 1_000L),
            1_000L
        )
        repo.onStoreChanged()

        assertEquals("İç sight: kayıtları listede görünmemeli", 1, repo.calls.value.size)
        assertFalse(repo.calls.value.first().recordKey.startsWith("sight:"))
        assertEquals(3, repo.calls.value.first().peopleCount)
    }

    @Test
    fun g6_liveBadgeUpdatesWhenIdleTabActiveAndListStaysStableWhenOutboxSynced() {
        val store = FakeStore()
        val repo = NearbyCallsRepository(store)
        repo.setNearbyTabOpen(false)

        store.upsert(
            StoredMessageRecord("mini:11112222:1", null, "11112222", 1, 0, 70, miniBytes("11112222", 1), TrustLevel.LOW_UNREGISTERED, false, 1_000L, 1_000L),
            1_000L
        )
        repo.onStoreChanged()
        assertEquals(1, repo.unreadBadgeCount.value)
        assertEquals(1, repo.pendingUploadCount.value)

        // İnternet gelip outbox yüklendiğinde liste silinmez/kaybolmaz; yalnızca uploadedToServer=true olur
        store.markUploaded("mini:11112222:1")
        repo.onStoreChanged()
        assertEquals(1, repo.calls.value.size)
        assertTrue(repo.calls.value.first().uploadedToServer)
        assertEquals(0, repo.pendingUploadCount.value)

        // Çevremde sekmesi açılınca rozet sıfırlanır
        repo.setNearbyTabOpen(true)
        assertEquals(0, repo.unreadBadgeCount.value)
    }
}
