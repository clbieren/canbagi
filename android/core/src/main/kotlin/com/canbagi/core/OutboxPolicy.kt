package com.canbagi.core

import kotlin.math.min

data class OutboxItem(
    val id: String,
    val isNewIdentity: Boolean,
    val batteryPercent: Int?, // null = bilinmiyor (orta öncelik)
    val sightingCount: Int,
    val createdMonotonicMs: Long,
    val retryCount: Int = 0,
    val nextAttemptMonotonicMs: Long = 0L
)

data class OutboxConfig(
    val baseBackoffMs: Long = 2_000L,
    val maxBackoffMs: Long = 300_000L, // 5 dk
    val maxRetries: Int = 10
)

/**
 * İnternet geldiğinde yükleme sırası ve üstel geri çekilme politikası.
 * Öncelik: yeni kimlik > güncelleme > düşük pil > az gözlenen > daha eski.
 * Sunucu ACK gelince temizler; ACK YAYILIMI yapmaz (Faz 7).
 */
class OutboxPolicy(
    private val config: OutboxConfig = OutboxConfig()
) {
    private val items = LinkedHashMap<String, OutboxItem>()

    fun enqueue(item: OutboxItem) {
        items[item.id] = item
    }

    fun pendingBatch(nowMs: Long, limit: Int = 50): List<OutboxItem> {
        return items.values
            .asSequence()
            .filter { it.retryCount < config.maxRetries && it.nextAttemptMonotonicMs <= nowMs }
            .sortedWith(PRIORITY_COMPARATOR)
            .take(limit)
            .toList()
    }

    fun onServerAck(itemId: String): Boolean = items.remove(itemId) != null

    fun onUploadFailure(itemId: String, nowMs: Long): OutboxItem? {
        val current = items[itemId] ?: return null
        val nextRetry = current.retryCount + 1
        val delay = backoffDelayMs(nextRetry)
        val updated = current.copy(
            retryCount = nextRetry,
            nextAttemptMonotonicMs = nowMs + delay
        )
        items[itemId] = updated
        return updated
    }

    fun backoffDelayMs(retryCount: Int): Long {
        if (retryCount <= 0) return 0L
        val shift = min(retryCount - 1, 10)
        return min(config.baseBackoffMs shl shift, config.maxBackoffMs)
    }

    fun size(): Int = items.size

    companion object {
        private val PRIORITY_COMPARATOR = Comparator<OutboxItem> { a, b ->
            // 1) Yeni kimlik > güncelleme
            if (a.isNewIdentity != b.isNewIdentity) {
                return@Comparator if (a.isNewIdentity) -1 else 1
            }
            // 2) Düşük pil önce (null = 50 varsayılır)
            val batA = a.batteryPercent ?: 50
            val batB = b.batteryPercent ?: 50
            if (batA != batB) return@Comparator batA.compareTo(batB)
            // 3) Az gözlenen önce
            if (a.sightingCount != b.sightingCount) return@Comparator a.sightingCount.compareTo(b.sightingCount)
            // 4) Daha eski önce
            a.createdMonotonicMs.compareTo(b.createdMonotonicMs)
        }
    }
}
