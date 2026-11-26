package com.canbagi.app.spike

import kotlin.math.min
import kotlin.math.roundToInt

data class GattTrialOutcome(
    val attemptIndex: Int,
    val success: Boolean,
    val gattStatus: Int,
    val durationMs: Long,
    val payloadBytes: Int
)

data class GattStatsSnapshot(
    val totalAttempts: Int,
    val successCount: Int,
    val err133Count: Int,
    val status8Count: Int,
    val otherErrorCount: Int,
    val successPercent: Int,
    val avgSuccessMs: Long
)

/**
 * Modül 6 GATT bağlantı başarı/hata istatistik ve üstel geri çekilme hesaplayıcısı (R-01).
 */
class GattStatsTracker {
    private val outcomes = mutableListOf<GattTrialOutcome>()

    fun record(outcome: GattTrialOutcome) {
        outcomes.add(outcome)
    }

    fun reset() {
        outcomes.clear()
    }

    fun snapshot(): GattStatsSnapshot {
        val total = outcomes.size
        val successes = outcomes.filter { it.success }
        val err133 = outcomes.count { !it.success && it.gattStatus == STATUS_GATT_ERROR_133 }
        val status8 = outcomes.count { !it.success && it.gattStatus == STATUS_CONN_TIMEOUT_8 }
        val otherErr = outcomes.count { !it.success && it.gattStatus != STATUS_GATT_ERROR_133 && it.gattStatus != STATUS_CONN_TIMEOUT_8 }
        val pct = if (total == 0) 0 else ((successes.size * 100.0) / total).roundToInt()
        val avgMs = if (successes.isEmpty()) 0L else successes.sumOf { it.durationMs } / successes.size

        return GattStatsSnapshot(
            totalAttempts = total,
            successCount = successes.size,
            err133Count = err133,
            status8Count = status8,
            otherErrorCount = otherErr,
            successPercent = pct,
            avgSuccessMs = avgMs
        )
    }

    companion object {
        const val STATUS_GATT_ERROR_133: Int = 133
        const val STATUS_CONN_TIMEOUT_8: Int = 8
        const val STATUS_APP_TIMEOUT: Int = -1

        /**
         * Üstel geri çekilme süresi (ms): 400ms, 800ms, 1600ms, 3200ms, tavan 5000ms.
         */
        fun backoffDelayMs(consecutiveFailures: Int): Long {
            if (consecutiveFailures <= 0) return 300L
            val shift = min(consecutiveFailures - 1, 4)
            return min(400L shl shift, 5_000L)
        }
    }
}
