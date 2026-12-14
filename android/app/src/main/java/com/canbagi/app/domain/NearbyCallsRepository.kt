package com.canbagi.app.domain

import com.canbagi.core.StoredMessageRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Faz 11 G6/G4 + Faz 12 G7 — Çevremde listesi canlı depo sarmalayıcısı.
 * - Aynı kisa_id veya bilinen aynı senderDeviceIdHex (FullPacket.device_id) kayıtları listede TEK satır olur.
 * - device_id bilinmiyorsa >2 dk duyulmayan çağrı "Duyulmuyor" olarak işaretlenir ve aktif çağrı/rozet sayısına GİRMEZ.
 */
class NearbyCallsRepository(
    private val store: LocalStore,
    private val postToMain: (() -> Unit) -> Unit = { it() },
    private val rssiProvider: (kisaIdHex: String) -> Int? = { null },
    private val rawMetricsTracker: RawRadioMetricsTracker? = null,
    private val clock: Clock? = null,
    private val notHeardThresholdMs: Long = 120_000L,
    private val sessionRecorder: SessionRecorder? = null
) {
    private var isTabOpen: Boolean = false
    private val seenActiveKeys = LinkedHashSet<String>()
    private val knownRelayedMessageIds = LinkedHashSet<String>()
    private val mergedDirectMessageIds = LinkedHashSet<String>()

    private val _calls = MutableStateFlow<List<NearbyCallItem>>(emptyList())
    val calls: StateFlow<List<NearbyCallItem>> = _calls.asStateFlow()

    private val _activeHeardCount = MutableStateFlow(0)
    val activeHeardCount: StateFlow<Int> = _activeHeardCount.asStateFlow()

    private val _pendingUploadCount = MutableStateFlow(0)
    val pendingUploadCount: StateFlow<Int> = _pendingUploadCount.asStateFlow()

    private val _unreadBadgeCount = MutableStateFlow(0)
    val unreadBadgeCount: StateFlow<Int> = _unreadBadgeCount.asStateFlow()

    private var activeBadgeKeys: Set<String> = emptySet()

    fun setNearbyTabOpen(open: Boolean) {
        isTabOpen = open
        if (open) {
            seenActiveKeys.addAll(activeBadgeKeys)
            postToMain { _unreadBadgeCount.value = 0 }
        }
    }

    fun onStoreChanged() {
        val rawRecords = store.allRecords()
        val displayable = rawRecords.filter { isDisplayableCallRecord(it) }

        val pendingCount = rawRecords.count {
            (isDisplayableCallRecord(it) || it.key.startsWith("self:")) &&
                !it.uploadedToServer &&
                !store.isAcked(it.key)
        }
        val metas = displayable.map { MiniBeaconMetadataExtractor.extract(it.payloadBytes) }

        val n = displayable.size
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) {
                parent[r] = parent[parent[r]]
                r = parent[r]
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val firstByKisa = HashMap<String, Int>()
        val firstBySenderDeviceId = HashMap<String, Int>()
        val firstByMessageId = HashMap<String, Int>()
        for (i in 0 until n) {
            val kisa = displayable[i].kisaIdHex
            if (kisa.isNotBlank()) {
                val prev = firstByKisa.putIfAbsent(kisa, i)
                if (prev != null) union(prev, i)
            }
            val msgId = displayable[i].messageIdHex?.takeIf { it.isNotBlank() }
            if (msgId != null) {
                val prev = firstByMessageId.putIfAbsent(msgId, i)
                if (prev != null) union(prev, i)
            }
            val senderId = metas[i].senderDeviceIdHex?.takeIf { it.isNotBlank() }
            if (senderId != null) {
                val prev = firstBySenderDeviceId.putIfAbsent(senderId, i)
                if (prev != null) union(prev, i)
            }
        }

        val groupedIndices = LinkedHashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            groupedIndices.getOrPut(find(i)) { mutableListOf() }.add(i)
        }

        val nowMs = clock?.monotonicMs()
        val items = mutableListOf<NearbyCallItem>()
        for (indices in groupedIndices.values) {
            val directIndices = indices.filter { displayable[it].hopCount == 0 }
            val relayedIndices = indices.filter { displayable[it].hopCount > 0 }
            val hasDirect = directIndices.isNotEmpty()
            val candidatePool = if (hasDirect) directIndices else indices

            val msgIdsInGroup = indices.mapNotNull { displayable[it].messageIdHex }.distinct()
            if (hasDirect && relayedIndices.isNotEmpty()) {
                val mergeTokens = if (msgIdsInGroup.isNotEmpty()) msgIdsInGroup else indices.map { displayable[it].kisaIdHex }.distinct()
                for (mId in mergeTokens) {
                    if (mergedDirectMessageIds.add(mId)) {
                        sessionRecorder?.record(
                            nowMs ?: 0L,
                            SessionEventType.RELAY_DIRECT_MERGE,
                            "msg_id" to mId.take(6)
                        )
                    }
                }
            } else if (!hasDirect) {
                knownRelayedMessageIds.addAll(msgIdsInGroup)
            } else {
                for (mId in msgIdsInGroup) {
                    if (knownRelayedMessageIds.contains(mId) && mergedDirectMessageIds.add(mId)) {
                        sessionRecorder?.record(
                            nowMs ?: 0L,
                            SessionEventType.RELAY_DIRECT_MERGE,
                            "msg_id" to mId.take(6)
                        )
                    }
                }
            }

            val newestIdx = candidatePool.maxWith(
                compareBy<Int> { displayable[it].lastUpdatedMs }
                    .thenBy { displayable[it].seq }
                    .thenBy { if (displayable[it].key.startsWith("msg:")) 1 else 0 }
            )
            val latestRec = displayable[newestIdx]
            val latestKisaHex = latestRec.kisaIdHex
            val sameKisaIndices = candidatePool.filter { displayable[it].kisaIdHex == latestKisaHex }
            val primaryIdx = sameKisaIndices.firstOrNull { displayable[it].key.startsWith("msg:") } ?: newestIdx
            val primary = displayable[primaryIdx]

            val directMeta = sameKisaIndices
                .map { metas[it] }
                .firstOrNull { it.peopleCount != null || it.batteryPercent != null || it.accuracyMeters != null || it.senderDeviceIdHex != null }
                ?: candidatePool.map { metas[it] }.firstOrNull { it.senderDeviceIdHex != null }
            val fallbackFullMeta = indices.map { metas[it] }.firstOrNull { it.senderDeviceIdHex != null }
            val miniMeta = MiniBeaconMetadata(
                peopleCount = directMeta?.peopleCount ?: fallbackFullMeta?.peopleCount,
                batteryPercent = directMeta?.batteryPercent ?: fallbackFullMeta?.batteryPercent,
                accuracyMeters = directMeta?.accuracyMeters ?: fallbackFullMeta?.accuracyMeters,
                senderDeviceIdHex = directMeta?.senderDeviceIdHex ?: fallbackFullMeta?.senderDeviceIdHex
            )

            val senderDeviceId = indices.firstNotNullOfOrNull { metas[it].senderDeviceIdHex }
            val distinctKisaIds = indices.map { displayable[it].kisaIdHex }.distinct()
            val maxSighting = indices.maxOf { displayable[it].sightingCount }
            val baseAge = sameKisaIndices.minOf { displayable[it].ageMinutes }
            val effectiveAge = if (!hasDirect && nowMs != null) {
                val refMs = primary.relayedReceivedMs ?: primary.firstSeenMs
                val elapsedMin = ((nowMs - refMs).coerceAtLeast(0L) / 60_000L).toInt()
                baseAge + elapsedMin
            } else {
                baseAge
            }
            val anyUploaded = indices.any { displayable[it].uploadedToServer || store.isAcked(displayable[it].key) }
            val maxUpdatedMs = candidatePool.maxOf { displayable[it].lastUpdatedMs }

            val isNotHeard = hasDirect && senderDeviceId == null &&
                nowMs != null &&
                (nowMs - maxUpdatedMs) > notHeardThresholdMs

            items.add(
                NearbyCallItem(
                    recordKey = primary.key,
                    kisaIdHex = latestKisaHex,
                    ageMinutes = effectiveAge,
                    sightingCount = maxSighting,
                    peopleCount = miniMeta.peopleCount,
                    batteryPercent = miniMeta.batteryPercent ?: primary.batteryPercent,
                    accuracyMeters = miniMeta.accuracyMeters,
                    rssiDbm = if (hasDirect) rssiProvider(latestKisaHex) else null,
                    uploadedToServer = anyUploaded,
                    senderDeviceIdHex = senderDeviceId,
                    isNotHeard = isNotHeard,
                    isRenewed = distinctKisaIds.size > 1,
                    isRelayed = !hasDirect,
                    carrierIdHash = if (hasDirect) null else primary.carrierIdHash
                )
            )
        }

        val activeItems = items.filter { !it.isNotHeard && !it.isRelayed }
        val activeKeys = activeItems.map { it.senderDeviceIdHex ?: it.kisaIdHex }.toSet()
        activeBadgeKeys = activeKeys
        rawMetricsTracker?.onListedCount(items.size)
        if (isTabOpen) {
            seenActiveKeys.addAll(activeKeys)
        }
        val badge = if (isTabOpen) 0 else activeKeys.count { it !in seenActiveKeys }

        postToMain {
            _calls.value = items
            _activeHeardCount.value = activeItems.size
            _pendingUploadCount.value = pendingCount
            _unreadBadgeCount.value = badge
        }
    }

    companion object {
        fun isDisplayableCallRecord(rec: StoredMessageRecord): Boolean =
            !rec.key.startsWith("sight:") && !rec.key.startsWith("self:") && !rec.isTombstone
    }
}
