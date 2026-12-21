package com.canbagi.app.domain

import java.io.File
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

enum class ScanCallbackKind {
    SINGLE,
    BATCH
}

/**
 * Faz 12.1 G5(b) — Mini-Beacon çözümleme eleme nedenleri (sayaçlı teşhis).
 */
enum class MiniBeaconDropReason {
    WRONG_LENGTH,
    UNSUPPORTED_VERSION,
    MISSING_TEST_FLAG,
    HMAC_TAG_FAILED,
    UNRECOGNIZED
}

data class ScanSettingsSnapshot(
    val mode: String,
    val reportDelayMs: Long,
    val filterKind: String,
    val callbackType: String,
    val matchMode: String,
    val numOfMatches: String,
    val legacyOnly: Boolean,
    val phy: String
) {
    fun formatLine(): String =
        "tarama_ayari: mode=$mode, reportDelayMs=$reportDelayMs, filter=$filterKind, callback=$callbackType, match=$matchMode, numMatches=$numOfMatches, legacyOnly=$legacyOnly, phy=$phy"
}

data class SourceHashStat(
    val count: Int,
    val medianIntervalMs: Long?
)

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
    val rawCountByKisaId: Map<String, Int>,
    val dropReasonCounts: Map<MiniBeaconDropReason, Int> = emptyMap(),
    val payloadLengthHistogram: Map<Int, Int> = emptyMap(),
    val firstTwoBytesDistribution: Map<String, Int> = emptyMap(),
    val sourceHashStats: Map<String, SourceHashStat> = emptyMap(),
    val rawIntervalHistogram: Map<String, Int> = emptyMap(),
    val validMiniIntervalHistogram: Map<String, Int> = emptyMap(),
    val scanSettingsSnapshot: ScanSettingsSnapshot? = null,
    val syncServicePacketCount: Int = 0
) {
    fun formatSummaryLines(): List<String> {
        val cbKindLabel = "tekil=$singleCallbackCount, toplu=$batchCallbackCount (toplam_geri_cagri=$totalRawCallbacks)"
        val perKisa = if (rawCountByKisaId.isEmpty()) "yok" else rawCountByKisaId.entries.joinToString(", ") { "${it.key}=${it.value}" }
        val dropStr = if (dropReasonCounts.isEmpty()) "yok" else dropReasonCounts.entries.joinToString(", ") { "${it.key.name}=${it.value}" }
        val lenStr = if (payloadLengthHistogram.isEmpty()) "yok" else payloadLengthHistogram.entries.sortedBy { it.key }.joinToString(", ") { "${it.key}B=${it.value}" }
        val headStr = if (firstTwoBytesDistribution.isEmpty()) "yok" else firstTwoBytesDistribution.entries.sortedByDescending { it.value }.take(8).joinToString(", ") { "${it.key}=${it.value}" }
        val srcStr = if (sourceHashStats.isEmpty()) "yok" else sourceHashStats.entries.joinToString(", ") { "${it.key}(n=${it.value.count}, med=${it.value.medianIntervalMs ?: "NA"}ms)" }
        val rawHistStr = formatHist(rawIntervalHistogram)
        val miniHistStr = formatHist(validMiniIntervalHistogram)
        return buildList {
            scanSettingsSnapshot?.let { add(it.formatLine()) }
            add("Ham BLE geri cagri turu: $cbKindLabel")
            add("Ham paket: toplam=$totalRawPackets, ortanca=${rawMedianIntervalMs ?: "NA"}ms, P90=${rawP90IntervalMs ?: "NA"}ms, maks_sessizlik=${rawLongestSilenceMs}ms")
            add("Saniye basina ham paket: ortanca=${String.format(java.util.Locale.US, "%.1f", rawPacketsPerSecMedian)}, P90=${String.format(java.util.Locale.US, "%.1f", rawPacketsPerSecP90)}")
            add("kisa_id basina ham paket: $perKisa")
            add("Eleme hunisi: ham=$totalRawPackets -> sirket_kimligi=$passedCompanyIdCount (elenen=$droppedCompanyIdCount) -> mini_beacon=$passedMiniBeaconCount (elenen=$droppedMiniBeaconCount) -> aggregator=$passedAggregatorCount (elenen=$droppedAggregatorCount) -> liste=$listedCount")
            add("Mini-beacon eleme nedenleri: $dropStr")
            add("Elenen payload uzunluk dagilimi: $lenStr | ilk2Bayt: $headStr")
            add("Kaynak kisa hash (4-hex): $srcStr")
            add("Ham aralik histogrami: $rawHistStr | Gecerli mini-beacon aralik: $miniHistStr")
            add("SYNC servisi (tasiyici varlik): paket=$syncServicePacketCount")
        }
    }

    private fun formatHist(m: Map<String, Int>): String =
        if (m.isEmpty()) "yok" else BUCKET_ORDER.filter { (m[it] ?: 0) > 0 }.joinToString(", ") { "$it=${m[it]}" }

    companion object {
        val BUCKET_ORDER = listOf("<200ms", "200-500ms", "500-1000ms", "1-2s", "2-3s", "3-6s", ">6s")
    }
}

/**
 * Faz 12 G1 + Faz 12.1 G5 — HİÇBİR süzme/debounce uygulanmadan önce ham BLE sayımı,
 * eleme teşhisi, aralık histogramları ve süreç arası kalıcı sayaç saklama.
 */
class RawRadioMetricsTracker(
    private val clock: Clock,
    private val maxStoredIntervals: Int = 500,
    private val persistenceFile: File? = null,
    private val saveIntervalMs: Long = 10_000L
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
    private val dropReasonCounts = LinkedHashMap<MiniBeaconDropReason, Int>()
    private val payloadLengthHistogram = LinkedHashMap<Int, Int>()
    private val firstTwoBytesDistribution = LinkedHashMap<String, Int>()
    private val rawIntervalHistogram = LinkedHashMap<String, Int>()
    private val validMiniIntervalHistogram = LinkedHashMap<String, Int>()
    private var lastValidMiniMs: Long? = null
    private val sourceHashLastMs = LinkedHashMap<String, Long>()
    private val sourceHashCounts = LinkedHashMap<String, Int>()
    private val sourceHashIntervals = LinkedHashMap<String, MutableList<Long>>()
    private var scanSettingsSnapshot: ScanSettingsSnapshot? = null
    private var lastSavedMs: Long = 0L
    private var syncServicePacketCount: Int = 0

    init {
        loadFromPersistence()
    }

    fun onSyncServiceCallback(sourceHash: String? = null, countSourceHash: Boolean = true) {
        synchronized(lock) {
            syncServicePacketCount++
            if (countSourceHash && !sourceHash.isNullOrBlank()) {
                val short4 = sourceHash.trim().lowercase().take(4)
                sourceHashCounts[short4] = (sourceHashCounts[short4] ?: 0) + 1
            }
            maybeAutoPersistLocked(clock.monotonicMs())
        }
    }

    fun recordScanSettingsSnapshot(snapshot: ScanSettingsSnapshot) {
        synchronized(lock) {
            scanSettingsSnapshot = snapshot
        }
    }

    fun onRawScanCallback(
        kind: ScanCallbackKind,
        packetCountInCallback: Int = 1,
        nowMs: Long = clock.monotonicMs(),
        sourceHash: String? = null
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
                val b = bucketForIntervalMs(gap)
                rawIntervalHistogram[b] = (rawIntervalHistogram[b] ?: 0) + 1
            }
            lastRawCallbackMs = nowMs

            if (!sourceHash.isNullOrBlank()) {
                val short4 = sourceHash.trim().lowercase().take(4)
                sourceHashCounts[short4] = (sourceHashCounts[short4] ?: 0) + safeCount
                val prevSrcMs = sourceHashLastMs[short4]
                if (prevSrcMs != null && nowMs >= prevSrcMs) {
                    val list = sourceHashIntervals.getOrPut(short4) { mutableListOf() }
                    list.add(nowMs - prevSrcMs)
                    if (list.size > maxStoredIntervals) list.removeAt(0)
                }
                sourceHashLastMs[short4] = nowMs
            }

            val secBucket = nowMs / 1_000L
            packetsPerSecBuckets[secBucket] = (packetsPerSecBuckets[secBucket] ?: 0) + safeCount
            maybeAutoPersistLocked(nowMs)
        }
    }

    fun onCompanyIdDecision(matched: Boolean) {
        synchronized(lock) {
            if (matched) passedCompanyIdCount++ else droppedCompanyIdCount++
        }
    }

    fun onMiniBeaconDecision(kisaIdHex: String?, nowMs: Long = clock.monotonicMs()) {
        synchronized(lock) {
            if (!kisaIdHex.isNullOrBlank()) {
                passedMiniBeaconCount++
                val shortId = kisaIdHex.trim().lowercase().take(6)
                rawCountByKisaId[shortId] = (rawCountByKisaId[shortId] ?: 0) + 1
                val prev = lastValidMiniMs
                if (prev != null && nowMs >= prev) {
                    val b = bucketForIntervalMs(nowMs - prev)
                    validMiniIntervalHistogram[b] = (validMiniIntervalHistogram[b] ?: 0) + 1
                }
                lastValidMiniMs = nowMs
            } else {
                droppedMiniBeaconCount++
            }
        }
    }

    fun onDroppedMiniBeaconPayload(payload: ByteArray, requireTestFlag: Boolean = true) {
        synchronized(lock) {
            payloadLengthHistogram[payload.size] = (payloadLengthHistogram[payload.size] ?: 0) + 1
            if (payload.isNotEmpty()) {
                val h = payload.take(2).joinToString("") { "%02x".format(it) }
                firstTwoBytesDistribution[h] = (firstTwoBytesDistribution[h] ?: 0) + 1
            }
            val reason = classifyMiniBeaconFailure(payload, requireTestFlag)
            dropReasonCounts[reason] = (dropReasonCounts[reason] ?: 0) + 1
        }
    }

    fun onAggregatorDecision(accepted: Boolean) {
        synchronized(lock) {
            if (accepted) passedAggregatorCount++ else droppedAggregatorCount++
        }
    }

    fun onListedCount(count: Int) {
        synchronized(lock) {
            val safe = count.coerceAtLeast(0)
            if (safe > listedCount) {
                listedCount = safe
                maybeAutoPersistLocked(clock.monotonicMs())
            }
        }
    }

    fun recentMedianIntervalMs(): Long? = snapshot().rawMedianIntervalMs

    fun rawCountFor(kisaIdHex: String): Int = synchronized(lock) {
        rawCountByKisaId[kisaIdHex.trim().lowercase().take(6)] ?: 0
    }

    fun saveToPersistence() {
        synchronized(lock) {
            persistLocked(clock.monotonicMs())
        }
    }

    fun resetSession() {
        synchronized(lock) {
            totalRawCallbacks = 0
            singleCallbackCount = 0
            batchCallbackCount = 0
            totalRawPackets = 0
            passedCompanyIdCount = 0
            droppedCompanyIdCount = 0
            passedMiniBeaconCount = 0
            droppedMiniBeaconCount = 0
            passedAggregatorCount = 0
            droppedAggregatorCount = 0
            listedCount = 0
            lastRawCallbackMs = null
            longestSilenceMs = 0L
            rawIntervalsMs.clear()
            packetsPerSecBuckets.clear()
            rawCountByKisaId.clear()
            dropReasonCounts.clear()
            payloadLengthHistogram.clear()
            firstTwoBytesDistribution.clear()
            rawIntervalHistogram.clear()
            validMiniIntervalHistogram.clear()
            lastValidMiniMs = null
            sourceHashLastMs.clear()
            sourceHashCounts.clear()
            sourceHashIntervals.clear()
            syncServicePacketCount = 0
            lastSavedMs = 0L
            persistenceFile?.let { if (it.exists()) it.delete() }
        }
    }

    fun snapshot(): RawRadioSnapshot = synchronized(lock) {
        val sortedIntervals = rawIntervalsMs.sorted()
        val medianInterval = medianOf(sortedIntervals)
        val p90Interval = if (sortedIntervals.isEmpty()) null else {
            val idx = (((sortedIntervals.size - 1) * 0.90).toInt()).coerceIn(0, sortedIntervals.lastIndex)
            sortedIntervals[idx]
        }

        val perSecValues = packetsPerSecBuckets.values.sorted()
        val secMedian = medianOf(perSecValues.map { it.toLong() })?.toDouble() ?: 0.0
        val secP90 = if (perSecValues.isEmpty()) 0.0 else {
            val idx = (((perSecValues.size - 1) * 0.90).toInt()).coerceIn(0, perSecValues.lastIndex)
            perSecValues[idx].toDouble()
        }

        val srcStats = LinkedHashMap<String, SourceHashStat>()
        for ((hash, cnt) in sourceHashCounts) {
            val ivs = sourceHashIntervals[hash]?.sorted().orEmpty()
            srcStats[hash] = SourceHashStat(cnt, medianOf(ivs))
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
            rawCountByKisaId = rawCountByKisaId.toMap(),
            dropReasonCounts = dropReasonCounts.toMap(),
            payloadLengthHistogram = payloadLengthHistogram.toMap(),
            firstTwoBytesDistribution = firstTwoBytesDistribution.toMap(),
            sourceHashStats = srcStats,
            rawIntervalHistogram = rawIntervalHistogram.toMap(),
            validMiniIntervalHistogram = validMiniIntervalHistogram.toMap(),
            scanSettingsSnapshot = scanSettingsSnapshot,
            syncServicePacketCount = syncServicePacketCount
        )
    }

    private fun maybeAutoPersistLocked(nowMs: Long) {
        if (persistenceFile == null) return
        if (lastSavedMs == 0L || (nowMs - lastSavedMs) >= saveIntervalMs) {
            persistLocked(nowMs)
        }
    }

    private fun persistLocked(nowMs: Long) {
        val f = persistenceFile ?: return
        lastSavedMs = nowMs
        runCatching {
            f.parentFile?.mkdirs()
            val props = Properties()
            props["totalRawCallbacks"] = totalRawCallbacks.toString()
            props["singleCallbackCount"] = singleCallbackCount.toString()
            props["batchCallbackCount"] = batchCallbackCount.toString()
            props["totalRawPackets"] = totalRawPackets.toString()
            props["passedCompanyIdCount"] = passedCompanyIdCount.toString()
            props["droppedCompanyIdCount"] = droppedCompanyIdCount.toString()
            props["passedMiniBeaconCount"] = passedMiniBeaconCount.toString()
            props["droppedMiniBeaconCount"] = droppedMiniBeaconCount.toString()
            props["passedAggregatorCount"] = passedAggregatorCount.toString()
            props["droppedAggregatorCount"] = droppedAggregatorCount.toString()
            props["listedCount"] = listedCount.toString()
            props["longestSilenceMs"] = longestSilenceMs.toString()
            props["rawCountByKisaId"] = rawCountByKisaId.entries.joinToString(",") { "${it.key}:${it.value}" }
            props["dropReasonCounts"] = dropReasonCounts.entries.joinToString(",") { "${it.key.name}:${it.value}" }
            props["payloadLengthHistogram"] = payloadLengthHistogram.entries.joinToString(",") { "${it.key}:${it.value}" }
            props["firstTwoBytesDistribution"] = firstTwoBytesDistribution.entries.joinToString(",") { "${it.key}:${it.value}" }
            props["rawIntervalHistogram"] = rawIntervalHistogram.entries.joinToString(",") { "${it.key}:${it.value}" }
            props["validMiniIntervalHistogram"] = validMiniIntervalHistogram.entries.joinToString(",") { "${it.key}:${it.value}" }
            props["sourceHashCounts"] = sourceHashCounts.entries.joinToString(",") { "${it.key}:${it.value}" }
            props["rawIntervals"] = rawIntervalsMs.joinToString(",")
            val recentPps = packetsPerSecBuckets.entries.toList().takeLast(300)
            props["packetsPerSecBuckets"] = recentPps.joinToString(",") { "${it.key}:${it.value}" }
            props["sourceHashIntervals"] = sourceHashIntervals.entries.joinToString(",") { (h, list) ->
                "$h=${list.takeLast(100).joinToString(";")}"
            }
            scanSettingsSnapshot?.let {
                props["scanSnapshot"] = listOf(it.mode, it.reportDelayMs, it.filterKind, it.callbackType, it.matchMode, it.numOfMatches, it.legacyOnly, it.phy).joinToString("|")
            }
            props["syncServicePacketCount"] = syncServicePacketCount.toString()
            f.outputStream().use { props.store(it, "canbagi-radio-metrics") }
        }
    }

    private fun loadFromPersistence() {
        val f = persistenceFile ?: return
        if (!f.exists() || f.length() == 0L) return
        runCatching {
            val props = Properties()
            f.inputStream().use { props.load(it) }
            totalRawCallbacks = props.getProperty("totalRawCallbacks")?.toIntOrNull() ?: 0
            singleCallbackCount = props.getProperty("singleCallbackCount")?.toIntOrNull() ?: 0
            batchCallbackCount = props.getProperty("batchCallbackCount")?.toIntOrNull() ?: 0
            totalRawPackets = props.getProperty("totalRawPackets")?.toIntOrNull() ?: 0
            passedCompanyIdCount = props.getProperty("passedCompanyIdCount")?.toIntOrNull() ?: 0
            droppedCompanyIdCount = props.getProperty("droppedCompanyIdCount")?.toIntOrNull() ?: 0
            passedMiniBeaconCount = props.getProperty("passedMiniBeaconCount")?.toIntOrNull() ?: 0
            droppedMiniBeaconCount = props.getProperty("droppedMiniBeaconCount")?.toIntOrNull() ?: 0
            passedAggregatorCount = props.getProperty("passedAggregatorCount")?.toIntOrNull() ?: 0
            droppedAggregatorCount = props.getProperty("droppedAggregatorCount")?.toIntOrNull() ?: 0
            listedCount = props.getProperty("listedCount")?.toIntOrNull() ?: 0
            longestSilenceMs = props.getProperty("longestSilenceMs")?.toLongOrNull() ?: 0L
            parseMapInt(props.getProperty("rawCountByKisaId")) { k, v -> rawCountByKisaId[k] = v }
            parseMapInt(props.getProperty("dropReasonCounts")) { k, v ->
                runCatching { MiniBeaconDropReason.valueOf(k) }.getOrNull()?.let { dropReasonCounts[it] = v }
            }
            parseMapInt(props.getProperty("payloadLengthHistogram")) { k, v ->
                k.toIntOrNull()?.let { payloadLengthHistogram[it] = v }
            }
            parseMapInt(props.getProperty("firstTwoBytesDistribution")) { k, v -> firstTwoBytesDistribution[k] = v }
            parseMapInt(props.getProperty("rawIntervalHistogram")) { k, v -> rawIntervalHistogram[k] = v }
            parseMapInt(props.getProperty("validMiniIntervalHistogram")) { k, v -> validMiniIntervalHistogram[k] = v }
            parseMapInt(props.getProperty("sourceHashCounts")) { k, v -> sourceHashCounts[k] = v }
            props.getProperty("rawIntervals")?.split(",")?.mapNotNull { it.toLongOrNull() }?.let { rawIntervalsMs.addAll(it) }
            props.getProperty("packetsPerSecBuckets")?.takeIf { it.isNotBlank() }?.split(",")?.forEach { entry ->
                val parts = entry.split(":", limit = 2)
                if (parts.size == 2) {
                    val sec = parts[0].toLongOrNull()
                    val cnt = parts[1].toIntOrNull()
                    if (sec != null && cnt != null) packetsPerSecBuckets[sec] = cnt
                }
            }
            props.getProperty("sourceHashIntervals")?.takeIf { it.isNotBlank() }?.split(",")?.forEach { entry ->
                val parts = entry.split("=", limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank()) {
                    val list = parts[1].split(";").mapNotNull { it.toLongOrNull() }.toMutableList()
                    if (list.isNotEmpty()) sourceHashIntervals[parts[0]] = list
                }
            }
            props.getProperty("scanSnapshot")?.split("|")?.takeIf { it.size == 8 }?.let { p ->
                scanSettingsSnapshot = ScanSettingsSnapshot(
                    mode = p[0],
                    reportDelayMs = p[1].toLongOrNull() ?: 0L,
                    filterKind = p[2],
                    callbackType = p[3],
                    matchMode = p[4],
                    numOfMatches = p[5],
                    legacyOnly = p[6].toBooleanStrictOrNull() ?: false,
                    phy = p[7]
                )
            }
            syncServicePacketCount = props.getProperty("syncServicePacketCount")?.toIntOrNull() ?: 0
        }
    }

    private inline fun parseMapInt(raw: String?, put: (String, Int) -> Unit) {
        if (raw.isNullOrBlank()) return
        for (entry in raw.split(",")) {
            val parts = entry.split(":", limit = 2)
            if (parts.size == 2) {
                parts[1].toIntOrNull()?.let { put(parts[0], it) }
            }
        }
    }

    private fun medianOf(sorted: List<Long>): Long? {
        if (sorted.isEmpty()) return null
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2L
    }

    companion object {
        fun bucketForIntervalMs(ms: Long): String = when {
            ms < 200L -> "<200ms"
            ms < 500L -> "200-500ms"
            ms < 1_000L -> "500-1000ms"
            ms < 2_000L -> "1-2s"
            ms < 3_000L -> "2-3s"
            ms < 6_000L -> "3-6s"
            else -> ">6s"
        }

        fun classifyMiniBeaconFailure(payload: ByteArray, requireTestFlag: Boolean = true): MiniBeaconDropReason {
            if (payload.size != 20) return MiniBeaconDropReason.WRONG_LENGTH
            val vf = payload[0].toInt() and 0xFF
            val version = (vf ushr 4) and 0x0F
            if (version != 1) return MiniBeaconDropReason.UNSUPPORTED_VERSION
            val flags = vf and 0x0F
            if (requireTestFlag && (flags and 0x01) == 0) return MiniBeaconDropReason.MISSING_TEST_FLAG
            return MiniBeaconDropReason.UNRECOGNIZED
        }
    }
}

/**
 * Faz 12 G1 + Faz 12.1 G4 — BEACON_CAPTURED olayını yakalama anında hemen yazar;
 * aynı kisa_id için [summaryIntervalMs] (1 sn) penceresi içinde gelen fazlaları sayaçta tutup
 * sonraki yayında veya flush'ta özetler (GATT sonucunu asla beklemez, damga sırası korunur).
 */
class ThrottledBeaconSummaryLogger(
    private val summaryIntervalMs: Long = 1_000L,
    private val onEmit: (monotonicMs: Long, kisaIdShort: String, avgRssiDbm: Int, rawCount: Int) -> Unit
) {
    private data class State(
        var lastEmitMs: Long? = null,
        var suppressedRssiSum: Long = 0L,
        var suppressedCount: Int = 0,
        var lastSuppressedMs: Long = 0L
    )

    private val lock = Any()
    private val states = ConcurrentHashMap<String, State>()

    fun onDecodedBeacon(monotonicMs: Long, kisaIdHex: String, rssiDbm: Int) {
        val shortId = kisaIdHex.trim().lowercase().take(6)
        if (shortId.isEmpty()) return
        var emitRssi: Int? = null
        var emitCount = 0
        synchronized(lock) {
            val st = states.getOrPut(shortId) { State() }
            val last = st.lastEmitMs
            if (last == null || (monotonicMs - last) >= summaryIntervalMs) {
                val totalRssi = st.suppressedRssiSum + rssiDbm
                val totalCnt = st.suppressedCount + 1
                emitRssi = (totalRssi.toDouble() / totalCnt).toInt()
                emitCount = totalCnt
                st.lastEmitMs = monotonicMs
                st.suppressedRssiSum = 0L
                st.suppressedCount = 0
            } else {
                st.suppressedRssiSum += rssiDbm
                st.suppressedCount++
                st.lastSuppressedMs = monotonicMs
            }
        }
        val rssiToEmit = emitRssi
        if (rssiToEmit != null && emitCount > 0) {
            onEmit(monotonicMs, shortId, rssiToEmit, emitCount)
        }
    }

    fun flush() {
        val toEmit = mutableListOf<Triple<Long, String, Pair<Int, Int>>>()
        synchronized(lock) {
            for ((k, st) in states) {
                if (st.suppressedCount > 0) {
                    val avg = (st.suppressedRssiSum.toDouble() / st.suppressedCount).toInt()
                    toEmit.add(Triple(st.lastSuppressedMs, k, avg to st.suppressedCount))
                    st.suppressedRssiSum = 0L
                    st.suppressedCount = 0
                }
            }
        }
        for ((ts, k, pair) in toEmit) {
            onEmit(ts, k, pair.first, pair.second)
        }
    }
}
