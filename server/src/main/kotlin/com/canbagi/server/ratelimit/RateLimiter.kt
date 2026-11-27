package com.canbagi.server.ratelimit

import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * Hız sınırlayıcı arayüzü (Redis uygulaması sonra bağlanabilir; Faz 3'te bellek-içi uygulama).
 */
interface RateLimiter {
    fun tryAcquire(bucketKey: String, limitPerMinute: Int, nowEpochSec: Long): Boolean
}

class InMemorySlidingWindowRateLimiter : RateLimiter {
    private val buckets = ConcurrentHashMap<String, ArrayDeque<Long>>()

    override fun tryAcquire(bucketKey: String, limitPerMinute: Int, nowEpochSec: Long): Boolean {
        if (limitPerMinute <= 0) return false
        val deque = buckets.computeIfAbsent(bucketKey) { ArrayDeque() }
        synchronized(deque) {
            val cutoff = nowEpochSec - 60L
            while (deque.isNotEmpty() && deque.peekFirst() <= cutoff) {
                deque.pollFirst()
            }
            if (deque.size >= limitPerMinute) {
                return false
            }
            deque.addLast(nowEpochSec)
            return true
        }
    }
}
