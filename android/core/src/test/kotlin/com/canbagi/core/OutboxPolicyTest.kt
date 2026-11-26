package com.canbagi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxPolicyTest {

    @Test
    fun priorityOrdering_newIdentityThenLowerBatteryThenFewerSightingsThenOlder() {
        val policy = OutboxPolicy()
        policy.enqueue(OutboxItem("upd_low_bat", isNewIdentity = false, batteryPercent = 5, sightingCount = 1, createdMonotonicMs = 100L))
        policy.enqueue(OutboxItem("new_high_bat", isNewIdentity = true, batteryPercent = 80, sightingCount = 1, createdMonotonicMs = 100L))
        policy.enqueue(OutboxItem("new_low_bat_many", isNewIdentity = true, batteryPercent = 10, sightingCount = 5, createdMonotonicMs = 100L))
        policy.enqueue(OutboxItem("new_low_bat_rare_new", isNewIdentity = true, batteryPercent = 10, sightingCount = 1, createdMonotonicMs = 200L))
        policy.enqueue(OutboxItem("new_low_bat_rare_old", isNewIdentity = true, batteryPercent = 10, sightingCount = 1, createdMonotonicMs = 50L))

        val order = policy.pendingBatch(nowMs = 1_000L).map { it.id }
        assertEquals(
            listOf(
                "new_low_bat_rare_old",
                "new_low_bat_rare_new",
                "new_low_bat_many",
                "new_high_bat",
                "upd_low_bat"
            ),
            order
        )
    }

    @Test
    fun retryBackoffAndServerAckRemoval() {
        val policy = OutboxPolicy(OutboxConfig(baseBackoffMs = 1_000L, maxBackoffMs = 5_000L, maxRetries = 3))
        policy.enqueue(OutboxItem("item1", isNewIdentity = true, batteryPercent = null, sightingCount = 1, createdMonotonicMs = 0L))

        assertEquals(0L, policy.backoffDelayMs(0))
        assertEquals(1_000L, policy.backoffDelayMs(1))
        assertEquals(2_000L, policy.backoffDelayMs(2))
        assertEquals(4_000L, policy.backoffDelayMs(3))
        assertEquals(5_000L, policy.backoffDelayMs(4))

        // 1. hata -> 1000ms bekleme
        policy.onUploadFailure("item1", nowMs = 10_000L)
        assertTrue(policy.pendingBatch(nowMs = 10_500L).isEmpty())
        assertEquals(1, policy.pendingBatch(nowMs = 11_000L).size)

        // Sunucu ACK -> silinir
        assertTrue(policy.onServerAck("item1"))
        assertFalse(policy.onServerAck("item1"))
        assertEquals(0, policy.size())
    }
}
