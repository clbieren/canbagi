package com.canbagi.core

import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.SightingTempKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CoreEdgeAndBranchTest {

    @Test
    fun powerStateMachine_allConfigValidationAndBoundaryBranches() {
        assertThrowsIllegal { PowerPolicyConfig(hysteresisPercent = -1) }
        assertThrowsIllegal { PowerPolicyConfig(hysteresisPercent = 16) }
        assertThrowsIllegal { PowerPolicyConfig(criticalThreshold = 0) }
        assertThrowsIllegal { PowerPolicyConfig(mediumThreshold = 10, lowThreshold = 15) }
        assertThrowsIllegal { PowerPolicyConfig(lowThreshold = 4, veryLowThreshold = 5) }
        assertThrowsIllegal { PowerPolicyConfig(veryLowThreshold = 2, criticalThreshold = 3) }

        val sm = PowerStateMachine(PowerPolicyConfig(hysteresisPercent = 2), initialBatteryPercent = 1)
        assertEquals(PowerTier.TIER_EMERGENCY_UNDER_3, sm.currentTier)
        // Aynı kademe (değişim yok)
        assertEquals(PowerTier.TIER_EMERGENCY_UNDER_3, sm.updateBattery(2).tier)
        // 3 + 2 = 5 -> TIER_CRITICAL_3_5'e çıkar
        assertEquals(PowerTier.TIER_CRITICAL_3_5, sm.updateBattery(5).tier)
        // 5 + 2 = 7 -> TIER_VERY_LOW_5_15'e çıkar
        assertEquals(PowerTier.TIER_VERY_LOW_5_15, sm.updateBattery(7).tier)
    }

    @Test
    fun sosLifecycle_invalidTransitionsAndEmissionEquality() {
        val key = ByteArray(32) { 5 }
        val signer = JvmEcdsaP256Signer()
        val msgId = ByteArray(16) { 7 }
        val lc = SosLifecycle(key, signer, monotonicMsProvider = { 1_000L }, epochSecHintProvider = { 100L })

        assertThrowsIllegal { lc.markPendingSend() }
        assertThrowsIllegal { lc.updateActiveSos(1, 50, null) }
        assertThrowsIllegal { lc.markSafeAndClose(50) }

        val e1 = lc.startSos(msgId, 2, 80, null)
        val e2 = e1.copy()
        assertEquals(e1, e2)
        assertEquals(e1, e1)
        assertEquals(e1.hashCode(), e2.hashCode())
        assertNotEquals(e1, "other")
        assertNotEquals(e1, e1.copy(isTombstone = true))
        assertNotEquals(e1, e1.copy(state = SosState.CLOSED))
        assertNotEquals(e1, e1.copy(encodedBytes = byteArrayOf(1, 2, 3)))

        lc.markPendingSend()
        assertThrowsIllegal { lc.markPendingSend() }
        val u = lc.updateActiveSos(2, 75, null)
        assertEquals(SosState.PENDING_SEND, u.state)
        val safe = lc.markSafeAndClose(74)
        assertEquals(SosState.CLOSED, safe.state)
        assertThrowsIllegal { lc.cancelSos(70) }
    }

    @Test
    fun messageStore_tombstoneOverrideMissingKeysAndRecordEquality() {
        val store = InMemoryMessageStore(MessageStoreConfig(maxRecords = 2, maxTotalBytes = 10_000L))
        val r1 = StoredMessageRecord("k1", "m1", "01020304", 1, 1, 50, ByteArray(10) { 1 }, TrustLevel.LOW_UNREGISTERED, false, 0, 0)
        val r1Copy = r1.copy()
        assertEquals(r1, r1Copy)
        assertEquals(r1, r1)
        assertEquals(r1.hashCode(), r1Copy.hashCode())
        assertNotEquals(r1, "other")
        assertNotEquals(r1, r1.copy(seq = 2))
        assertNotEquals(r1, r1.copy(isTombstone = true))
        assertNotEquals(r1, r1.copy(uploadedToServer = true))
        assertNotEquals(r1, r1.copy(payloadBytes = ByteArray(10) { 2 }))

        assertEquals(UpsertResult.INSERTED, store.upsert(r1, 100L))
        // Aynı seq olsa bile tombstone non-tombstone'u ezmeli ve trust yükselmeli
        val r1Tomb = r1.copy(isTombstone = true, trustLevel = TrustLevel.HIGH_REGISTERED)
        assertEquals(UpsertResult.UPDATED_NEWER_SEQ, store.upsert(r1Tomb, 200L))
        assertTrue(store.findByKey("k1")!!.isTombstone)
        assertEquals(TrustLevel.HIGH_REGISTERED, store.findByKey("k1")!!.trustLevel)

        // Daha düşük güvenle yeni seq geldiğinde yüksek güven korunmalı
        val r1NewLow = r1.copy(seq = 2, ageMinutes = 2, trustLevel = TrustLevel.LOW_UNREGISTERED, isTombstone = true)
        assertEquals(UpsertResult.UPDATED_NEWER_SEQ, store.upsert(r1NewLow, 300L))
        assertEquals(TrustLevel.HIGH_REGISTERED, store.findByKey("k1")!!.trustLevel)

        assertFalse(store.markUploaded("non_existent"))
        assertEquals(1, store.allRecords().size)

        // Dolu kapasitede eşit/düşük öncelikli yeni kayıt reddedilir
        store.upsert(r1.copy(key = "k2", isTombstone = true, trustLevel = TrustLevel.HIGH_REGISTERED), 400L)
        assertEquals(
            UpsertResult.REJECTED_LOW_PRIORITY_FULL,
            store.upsert(r1.copy(key = "k3", isTombstone = false, trustLevel = TrustLevel.LOW_UNREGISTERED), 500L)
        )
    }

    @Test
    fun outboxAndAggregator_edgeBranches() {
        val policy = OutboxPolicy(OutboxConfig(baseBackoffMs = 100L, maxBackoffMs = 500L, maxRetries = 1))
        assertNull(policy.onUploadFailure("missing", 100L))
        policy.enqueue(OutboxItem("a", isNewIdentity = true, batteryPercent = 20, sightingCount = 2, createdMonotonicMs = 10L))
        policy.enqueue(OutboxItem("b", isNewIdentity = true, batteryPercent = 20, sightingCount = 2, createdMonotonicMs = 20L))
        assertEquals(listOf("a", "b"), policy.pendingBatch(100L).map { it.id })
        // maxRetries=1 aşılınca pendingBatch'ten düşer
        policy.onUploadFailure("a", 100L)
        assertEquals(listOf("b"), policy.pendingBatch(10_000L).map { it.id })

        val agg = SightingAggregator(monotonicMsProvider = { 1000L })
        val key = SightingTempKey(byteArrayOf(1, 2, 3, 4), 1)
        assertNull(agg.toSightingRecord(key, ByteArray(8), isTest = true))
        assertTrue(agg.recordObservation(key, -200, BlePhyType.LE_1M)) // clamp -127
        assertEquals(-127, agg.getSummary(key)!!.rssiAvgDbm)
    }

    private fun assertThrowsIllegal(block: () -> Unit) {
        try {
            block()
            fail("IllegalArgumentException bekleniyordu")
        } catch (_: IllegalArgumentException) {
            // beklenen
        }
    }
}
