package com.canbagi.core

import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.ObserverLocationFix
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingTarget
import com.canbagi.protocol.SightingTempKey
import kotlin.math.roundToInt

data class AggregatedSighting(
    val tempKey: SightingTempKey,
    val rssiAvgDbm: Int,
    val rssiMaxDbm: Int,
    val sampleCount: Int,
    val phy: BlePhyType,
    val firstSeenMonotonicMs: Long,
    val lastSeenMonotonicMs: Long
)

/**
 * Aynı (kisa_id, seq) için son 5 RSSI örneğini ort/maks özetler, PHY kaydeder,
 * duplicate/replay paketlere karşı monoton saat tabanlı pencere uygular.
 * RSSI'dan mesafe ASLA hesaplanmaz.
 */
class SightingAggregator(
    private val monotonicMsProvider: () -> Long,
    private val maxRssiWindow: Int = 5,
    private val replayDedupWindowMs: Long = 500L
) {
    private class Bucket(
        val tempKey: SightingTempKey,
        val firstSeenMs: Long,
        var lastAcceptedMs: Long,
        var phy: BlePhyType,
        val rssiWindow: ArrayDeque<Int> = ArrayDeque(),
        var totalSamples: Int = 0
    )

    private val buckets = LinkedHashMap<SightingTempKey, Bucket>()

    /**
     * Yeni gözlem örneği ekler. Replay penceresi içinde aynı (kisa_id, seq) gelirse
     * yinelenen/replay olarak yok sayılır (false döner).
     */
    fun recordObservation(tempKey: SightingTempKey, rssiDbm: Int, phy: BlePhyType): Boolean {
        val clampedRssi = rssiDbm.coerceIn(-127, 0)
        val nowMs = monotonicMsProvider()
        val existing = buckets[tempKey]
        if (existing != null) {
            if ((nowMs - existing.lastAcceptedMs) < replayDedupWindowMs) {
                return false
            }
            existing.lastAcceptedMs = nowMs
            existing.phy = phy
            if (existing.rssiWindow.size >= maxRssiWindow) {
                existing.rssiWindow.removeFirst()
            }
            existing.rssiWindow.addLast(clampedRssi)
            existing.totalSamples = (existing.totalSamples + 1).coerceAtMost(65_535)
            return true
        }

        val bucket = Bucket(
            tempKey = tempKey,
            firstSeenMs = nowMs,
            lastAcceptedMs = nowMs,
            phy = phy
        )
        bucket.rssiWindow.addLast(clampedRssi)
        bucket.totalSamples = 1
        buckets[tempKey] = bucket
        return true
    }

    fun getSummary(tempKey: SightingTempKey): AggregatedSighting? {
        val b = buckets[tempKey] ?: return null
        val maxRssi = b.rssiWindow.max()
        val avgRssi = b.rssiWindow.average().roundToInt().coerceAtMost(maxRssi)
        return AggregatedSighting(
            tempKey = b.tempKey,
            rssiAvgDbm = avgRssi,
            rssiMaxDbm = maxRssi,
            sampleCount = b.totalSamples,
            phy = b.phy,
            firstSeenMonotonicMs = b.firstSeenMs,
            lastSeenMonotonicMs = b.lastAcceptedMs
        )
    }

    fun toSightingRecord(
        tempKey: SightingTempKey,
        observerDeviceId: ByteArray,
        isTest: Boolean,
        observerLocation: ObserverLocationFix? = null,
        resolvedMessageId: ByteArray? = null
    ): SightingRecord? {
        val summary = getSummary(tempKey) ?: return null
        val elapsedMin = ((monotonicMsProvider() - summary.firstSeenMonotonicMs).coerceAtLeast(0L) / 60_000L)
            .coerceAtMost(65_535L).toInt()
        val target = if (resolvedMessageId != null) {
            SightingTarget.ByMessageId(resolvedMessageId)
        } else {
            SightingTarget.ByTempKey(tempKey)
        }
        return SightingRecord(
            isTest = isTest,
            observerDeviceId = observerDeviceId,
            target = target,
            rssiAvgDbm = summary.rssiAvgDbm,
            rssiMaxDbm = summary.rssiMaxDbm,
            rssiSampleCount = summary.sampleCount,
            phy = summary.phy,
            observerLocation = observerLocation,
            observationAgeMinutes = elapsedMin,
            carrierHopCount = 0
        )
    }
}
