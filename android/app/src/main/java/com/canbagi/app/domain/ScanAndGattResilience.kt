package com.canbagi.app.domain

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

sealed class ScanStartDecision {
    object Allowed : ScanStartDecision()
    data class RateLimited(val retryAfterMs: Long) : ScanStartDecision()
}

/**
 * Faz 9.5 G6(a) — Android 30 sn'de 5 tarama başlatma sınırını aşmayan koruma sınıfı ve üstel bekleme.
 */
class ScanRestartGuard(
    private val clock: Clock,
    val maxStartsPerWindow: Int = 5,
    val windowMs: Long = 30_000L,
    val baseBackoffMs: Long = 1_000L,
    val maxBackoffMs: Long = 30_000L,
    private val persistenceFile: java.io.File? = null
) {
    private val startTimestamps = ArrayDeque<Long>()

    init {
        loadFromDisk()
    }

    @Synchronized
    fun tryAcquireStart(): ScanStartDecision {
        val now = clock.monotonicMs()
        pruneLocked(now)
        if (startTimestamps.size >= maxStartsPerWindow) {
            val oldest = startTimestamps.first()
            val retryAfter = (windowMs - (now - oldest)).coerceAtLeast(1L)
            return ScanStartDecision.RateLimited(retryAfter)
        }
        startTimestamps.addLast(now)
        saveToDiskLocked()
        return ScanStartDecision.Allowed
    }

    fun failureBackoffMs(consecutiveFailures: Int): Long {
        val shift = (consecutiveFailures - 1).coerceIn(0, 5)
        return (baseBackoffMs * (1L shl shift)).coerceAtMost(maxBackoffMs)
    }

    @Synchronized
    fun recentStartCount(): Int {
        val now = clock.monotonicMs()
        pruneLocked(now)
        return startTimestamps.size
    }

    private fun pruneLocked(now: Long) {
        while (startTimestamps.isNotEmpty() &&
            (startTimestamps.first() > now || (now - startTimestamps.first()) >= windowMs)
        ) {
            startTimestamps.removeFirst()
        }
    }

    private fun loadFromDisk() {
        val f = persistenceFile ?: return
        if (!f.exists() || f.length() == 0L) return
        val now = clock.monotonicMs()
        runCatching {
            f.readLines(Charsets.UTF_8)
                .mapNotNull { it.trim().toLongOrNull() }
                .filter { ts -> ts <= now && (now - ts) < windowMs }
                .sorted()
                .forEach { startTimestamps.addLast(it) }
        }
    }

    private fun saveToDiskLocked() {
        val f = persistenceFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(startTimestamps.joinToString("\n"), Charsets.UTF_8)
        }
    }
}

/**
 * Faz 9.5 G6(c) & G9(a) — Kullanıcıya gösterilmeyen ama Seans Raporu'na kaydedilen BLE hata kodları sayacı.
 */
object BleErrorTracker {
    private val advertiseFailures = ConcurrentHashMap<Int, AtomicInteger>()
    private val scanFailures = ConcurrentHashMap<Int, AtomicInteger>()
    private val scanGuardRejections = AtomicInteger(0)

    fun recordAdvertiseFailure(code: Int) {
        advertiseFailures.computeIfAbsent(code) { AtomicInteger(0) }.incrementAndGet()
    }

    fun recordScanFailure(code: Int) {
        scanFailures.computeIfAbsent(code) { AtomicInteger(0) }.incrementAndGet()
    }

    fun recordScanGuardRejection() {
        scanGuardRejections.incrementAndGet()
    }

    fun advertiseFailureCounts(): Map<Int, Int> =
        advertiseFailures.entries.associate { it.key to it.value.get() }

    fun scanFailureCounts(): Map<Int, Int> =
        scanFailures.entries.associate { it.key to it.value.get() }

    fun scanGuardRejectionCount(): Int = scanGuardRejections.get()

    fun reset() {
        advertiseFailures.clear()
        scanFailures.clear()
        scanGuardRejections.set(0)
    }
}

sealed class GattAttemptOutcome {
    data class Success(val payload: ByteArray) : GattAttemptOutcome()
    data class Failure(val statusCode: Int, val reason: String) : GattAttemptOutcome()
}

/**
 * Faz 9.5 G6(d) — GATT hata 133 / status 8 sonrası close(), 300-1000 ms bekleme,
 * tek eşzamanlı bağlantı ve en fazla 3 deneme koordinatörü.
 */
class GattRetryCoordinator(
    private val connectAndRead: (
        deviceHandle: String,
        attempt: Int,
        onOutcome: (GattAttemptOutcome) -> Unit
    ) -> Unit,
    private val closeGatt: () -> Unit,
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit,
    val maxAttempts: Int = 3
) {
    private var busy = false

    fun isBusy(): Boolean = busy

    fun fetchWithRetry(deviceHandle: String, onResult: (Result<ByteArray>) -> Unit) {
        if (busy) {
            onResult(Result.failure(IllegalStateException("GATT tek eşzamanlı bağlantı dolu")))
            return
        }
        busy = true
        runAttempt(deviceHandle, attempt = 1, onResult = onResult)
    }

    private fun runAttempt(deviceHandle: String, attempt: Int, onResult: (Result<ByteArray>) -> Unit) {
        connectAndRead(deviceHandle, attempt) { outcome ->
            when (outcome) {
                is GattAttemptOutcome.Success -> {
                    closeGatt()
                    busy = false
                    onResult(Result.success(outcome.payload))
                }
                is GattAttemptOutcome.Failure -> {
                    // Hata 133 veya status 8 (ve her hata) sonrası mutlaka close() çağrılır
                    closeGatt()
                    val retryable = outcome.statusCode == 133 || outcome.statusCode == 8
                    if (retryable && attempt < maxAttempts) {
                        val backoffMs = (300L * attempt).coerceIn(300L, 1_000L)
                        scheduleDelayed(backoffMs) {
                            runAttempt(deviceHandle, attempt + 1, onResult)
                        }
                    } else {
                        busy = false
                        val msg = if (outcome.reason.startsWith("GATT status=")) {
                            outcome.reason
                        } else {
                            "GATT status=${outcome.statusCode}: ${outcome.reason}"
                        }
                        onResult(Result.failure(RuntimeException(msg)))
                    }
                }
            }
        }
    }
}

/**
 * Faz 14.5 — Android 15 otomatik MTU + explicit requestMtu çift onMtuChanged/onServicesDiscovered
 * tetiklemesinde ikinci discoverServices/readCharacteristic çağrısının status=-3 üretmesini engeller.
 */
class GattClientOperationGuard {
    private val discoverStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    private val readStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    fun tryBeginDiscoverServices(): Boolean = discoverStarted.compareAndSet(false, true)
    fun tryBeginRead(): Boolean = readStarted.compareAndSet(false, true)
}
