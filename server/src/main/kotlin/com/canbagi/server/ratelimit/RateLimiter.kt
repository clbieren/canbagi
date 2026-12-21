package com.canbagi.server.ratelimit

import org.slf4j.LoggerFactory
import redis.clients.jedis.JedisPool
import redis.clients.jedis.JedisPoolConfig
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Hız sınırlayıcı arayüzü (Redis ve bellek-içi kayan pencere uygulamaları).
 */
interface RateLimiter {
    fun tryAcquire(bucketKey: String, limitPerMinute: Int, nowEpochSec: Long): Boolean
}

class InMemorySlidingWindowRateLimiter : RateLimiter {
    private val buckets = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val callCounter = AtomicLong(0L)

    override fun tryAcquire(bucketKey: String, limitPerMinute: Int, nowEpochSec: Long): Boolean {
        if (limitPerMinute <= 0) return false
        val cutoff = nowEpochSec - 60L
        val calls = callCounter.incrementAndGet()
        if (calls % 256L == 0L || buckets.size > 1024) {
            sweepExpiredBuckets(cutoff)
        }
        val deque = buckets.computeIfAbsent(bucketKey) { ArrayDeque() }
        synchronized(deque) {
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

    internal fun sweepExpiredBuckets(cutoffEpochSec: Long) {
        for ((key, deque) in buckets) {
            synchronized(deque) {
                while (deque.isNotEmpty() && deque.peekFirst() <= cutoffEpochSec) {
                    deque.pollFirst()
                }
                if (deque.isEmpty()) {
                    buckets.remove(key, deque)
                }
            }
        }
    }

    internal fun activeBucketCount(): Int = buckets.size
}

class RedisSlidingWindowRateLimiter(
    host: String,
    port: Int = 6379,
    private val fallback: RateLimiter = InMemorySlidingWindowRateLimiter()
) : RateLimiter, AutoCloseable {
    private val log = LoggerFactory.getLogger(RedisSlidingWindowRateLimiter::class.java)
    private val pool = JedisPool(
        JedisPoolConfig().apply {
            maxTotal = 16
            maxIdle = 4
            testOnBorrow = true
        },
        host,
        port,
        2_000
    )

    override fun tryAcquire(bucketKey: String, limitPerMinute: Int, nowEpochSec: Long): Boolean {
        if (limitPerMinute <= 0) return false
        return try {
            val redisKey = "canbagi:rl:$bucketKey"
            val cutoff = (nowEpochSec - 60L).toDouble()
            pool.resource.use { jedis ->
                jedis.zremrangeByScore(redisKey, Double.NEGATIVE_INFINITY, cutoff)
                val current = jedis.zcard(redisKey)
                if (current >= limitPerMinute.toLong()) {
                    return false
                }
                val member = "$nowEpochSec-${UUID.randomUUID()}"
                jedis.zadd(redisKey, nowEpochSec.toDouble(), member)
                jedis.expire(redisKey, 120L)
                true
            }
        } catch (e: Exception) {
            log.warn("Redis rate limiter unavailable ({}); falling back to in-memory limiter", e.javaClass.simpleName)
            fallback.tryAcquire(bucketKey, limitPerMinute, nowEpochSec)
        }
    }

    override fun close() {
        runCatching { pool.close() }
    }
}
