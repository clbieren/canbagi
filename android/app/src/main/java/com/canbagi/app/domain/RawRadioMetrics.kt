package com.canbagi.app.domain

import java.util.concurrent.ConcurrentHashMap

enum class ScanCallbackKind {
    SINGLE,
    BATCH
}

data class RawRadioSnapshot(
    val totalRawCallbacks: Int,
    val singleCallbackCount: Int,
    val batchCallbackCount: Int,
    val totalRawPackets: Int,
    val passedCompanyIdCount: Int,
    val droppedCompanyIdCount: Int,
    val passedMiniBeaconCount: Int,
    val droppedMiniBeaconCount: Int,
    val passedAggregatorCount: Int,
    val droppedAggregatorCount: Int,
    val listedCount: Int,
    val rawMedianIntervalMs: Long?,
    val rawP90IntervalMs: Long?,
    val rawLongestSilenceMs: Long,
    val rawPacketsPerSecMedian: Double,
    val rawPacketsPerSecP90: Double,
    val rawCountByKisaId: Map<String, Int>
) {
    fun formatSummaryLines(): List<String> {
        val cbKindLabel = "tekil=$singleCallbackCount, toplu=$batchCallbackCount (toplam_geri_cagri=$totalRawCallbacks)"
        val perKisa = if (rawCountByKisaId.isEmpty()) {
            "yok"
        } else {
            rawCountByKisaId.entries.joinToString(", ") { "${it.key}=${it.value}" }
        }
        return listOf(
            "Ham BLE geri cagri turu: $cbKindLabel",
            "Ham paket: toplam=$totalRawPackets, ortanca=${rawMedianIntervalMs ?: "NA"}ms, P90=${rawP90IntervalMs ?: "NA"}ms, maks_sessizlik=${rawLongestSilenceMs}ms",
            "Saniye basina ham paket: ortanca=${"%.1f".format(rawPacketsPerSecMedian)}, P90=${"%.1f".format(rawPacketsPerSecP90)}",
            "kisa_id basina ham paket: $perKisa",
            "Eleme hunisi: ham=$totalRawPackets -> sirket_kimligi=$passedCompanyIdCount (elenen=$droppedCompanyIdCount) -> mini_beacon=$passedMiniBeaconCount (elenen=$droppedMiniBeaconCount) -> aggregator=$passedAggregatorCount (elenen=$droppedAggregatorCount) -> liste=$listedCount"
        )
    }
}

/**
 * Faz 12 G1 — HİÇBİR süzme/debounce uygulanmadan önce BLE tarama geri çağrılarını ve katman elemesini sayar.
 */
class RawRadioMetricsTracker(
    private val clock: Clock,
    private val maxStoredIntervals: Int = 500
) {
    private val lock = Any()
    private var totalRawCallbacks = 0
    private var singleCallbackCount = 0
    private var batchCallbackCount = 0
    private var totalRawPackets = 0
    private var passedCompanyIdCount = 0
    private var droppedCompanyIdCount = 0
    private var passedMiniBeaconCount = 0
    private var droppedMiniBeaconCount = 0
    private var passedAggregatorCount = 0
    private var droppedAggregatorCount = 0
    private var listedCount = 0

    private var lastRawCallbackMs: Long? = null
    private var longestSilenceMs = 0L
    private val rawIntervalsMs = mutableListOf<Long>()
    private val packetsPerSecBuckets = LinkedHashMap<Long, Int>()
    private val rawCountByKisaId = LinkedHashMap<String, Int>()

    fun onRawScanCallback(
        kind: ScanCallbackKind,
        packetCountInCallback: Int = 1,
        nowMs: Long = clock.monotonicMs()
    ) {
        synchronized(lock) {
            totalRawCallbacks++
            if (kind == ScanCallbackKind.SINGLE) singleCallbackCount++ else batchCallbackCount++
            val safeCount = packetCountInCallback.coerceAtLeast(1)
            totalRawPackets += safeCount

            val prev = lastRawCallbackMs
            if (prev != null && nowMs >= prev) {
                val gap = nowMs - prev
                if (gap > longestSilenceMs) longestSilenceMs = gap
                rawIntervalsMs.add(gap)
                if (rawIntervalsMs.size > maxStoredIntervals) rawIntervalsMs.removeAt(0)
            }
            lastRawCallbackMs = nowMs

            val secBucket = nowMs / 1_000L
            packetsPerSecBuckets[secBucket] = (packetsPerSecBuckets[secBucket] ?: 0) + safeCount
        }
    }

    fun onCompanyIdDecision(matched: Boolean) {
        synchronized(lock) {
            if (matched) passedCompanyIdCount++ else droppedCompanyIdCount++
        }
    }

    fun onMiniBeaconDecision(kisaIdHex: String?) {
        synchronized(lock) {
            if (!kisaIdHex.isNullOrBlank()) {
                passedMiniBeaconCount++
                val shortId = kisaIdHex.trim().lowercase().take(6)
                rawCountByKisaId[shortId] = (rawCountByKisaId[shortId] ?: 0) + 1
            } else {
                droppedMiniBeaconCount++
            }
        }
    }

    fun onAggregatorDecision(accepted: Boolean) {
        synchronized(lock) {
            if (accepted) passedAggregatorCount++ else droppedAggregatorCount++
        }
    }

    fun onListedCount(count: Int) {
        synchronized(lock) {
            listedCount = count.coerceAtLeast(0)
        }
    }

    fun recentMedianIntervalMs(): Long? = snapshot().rawMedianIntervalMs

    fun rawCountFor(kisaIdHex: String): Int = synchronized(lock) {
        rawCountByKisaId[kisaIdHex.trim().lowercase().take(6)] ?: 0
    }

    fun snapshot(): RawRadioSnapshot = synchronized(lock) {
        val sortedIntervals = rawIntervalsMs.sorted()
        val medianInterval = if (sortedIntervals.isEmpty()) null else {
            val mid = sortedIntervals.size / 2
            if (sortedIntervals.size % 2 == 1) sortedIntervals[mid] else (sortedIntervals[mid - 1] + sortedIntervals[mid]) / 2L
        }
        val p90Interval = if (sortedIntervals.isEmpty()) null else {
            val idx = (((sortedIntervals.size - 1) * 0.90).toInt()).coerceIn(0, sortedIntervals.lastIndex)
            sortedIntervals[idx]
        }

        val perSecValues = packetsPerSecBuckets.values.sorted()
        val secMedian = if (perSecValues.isEmpty()) 0.0 else {
            val mid = perSecValues.size / 2
            if (perSecValues.size % 2 == 1) perSecValues[mid].toDouble() else (perSecValues[mid - 1] + perSecValues[mid]) / 2.0
        }
        val secP90 = if (perSecValues.isEmpty()) 0.0 else {
            val idx = (((perSecValues.size - 1) * 0.90).toInt()).coerceIn(0, perSecValues.lastIndex)
            perSecValues[idx].toDouble()
        }

        RawRadioSnapshot(
            totalRawCallbacks = totalRawCallbacks,
            singleCallbackCount = singleCallbackCount,
            batchCallbackCount = batchCallbackCount,
            totalRawPackets = totalRawPackets,
            passedCompanyIdCount = passedCompanyIdCount,
            droppedCompanyIdCount = droppedCompanyIdCount,
            passedMiniBeaconCount = passedMiniBeaconCount,
            droppedMiniBeaconCount = droppedMiniBeaconCount,
            passedAggregatorCount = passedAggregatorCount,
            droppedAggregatorCount = droppedAggregatorCount,
            listedCount = listedCount,
            rawMedianIntervalMs = medianInterval,
            rawP90IntervalMs = p90Interval,
            rawLongestSilenceMs = longestSilenceMs,
            rawPacketsPerSecMedian = secMedian,
            rawPacketsPerSecP90 = secP90,
            rawCountByKisaId = rawCountByKisaId.toMap()
        )
    }
}

/**
 * Faz 12 G1 — Çözümlenmiş BEACON_CAPTURED olayını her ham pakette değil, kisa_id başına en fazla
 * [summaryIntervalMs] (varsayılan 1 sn) aralıkla özet olarak loglar.
 */
class ThrottledBeaconSummaryLogger(
    private val summaryIntervalMs: Long = 1_000L,
    private val onEmit: (monotonicMs: Long, kisaIdShort: String, avgRssiDbm: Int, rawCount: Int) -> Unit
) {
    private data class Bucket(
        val windowStartMs: Long,
        var lastTimestampMs: Long,
        var rssiSum: Long,
        var count: Int
    )

    private val lock = Any()
    private val buckets = ConcurrentHashMap<String, Bucket>()

    fun onDecodedBeacon(monotonicMs: Long, kisaIdHex: String, rssiDbm: Int) {
        val shortId = kisaIdHex.trim().lowercase().take(6)
        if (shortId.isEmpty()) return
        var emitPair: Bucket? = null
        synchronized(lock) {
            val cur = buckets[shortId]
            if (cur == null) {
                buckets[shortId] = Bucket(monotonicMs, monotonicMs, rssiDbm.toLong(), 1)
            } else if ((monotonicMs - cur.windowStartMs) >= summaryIntervalMs) {
                emitPair = cur.copy()
                buckets[shortId] = Bucket(monotonicMs, monotonicMs, rssiDbm.toLong(), 1)
            } else {
                cur.lastTimestampMs = monotonicMs
                cur.rssiSum += rssiDbm
                cur.count++
            }
        }
        emitPair?.let { b ->
            val avg = (b.rssiSum.toDouble() / b.count).toInt()
            onEmit(b.lastTimestampMs, shortId, avg, b.count)
        }
    }

    fun flush() {
        val toEmit = mutableListOf<Pair<String, Bucket>>()
        synchronized(lock) {
            for ((k, b) in buckets) {
                if (b.count > 0) toEmit.add(k to b.copy())
            }
            buckets.clear()
        }
        for ((k, b) in toEmit) {
            val avg = (b.rssiSum.toDouble() / b.count).toInt()
            onEmit(b.lastTimestampMs, k, avg, b.count)
        }
    }
}
