package com.canbagi.app.domain

import com.canbagi.core.StoredMessageRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Faz 11 G6 + G4 — Çevremde listesi canlı depo sarmalayıcısı.
 * - StateFlow ile ana thread'de otomatik güncellenir.
 * - "sight:..." gibi iç/yardımcı kayıtları ve tombstone'ları listeden süzer.
 * - Kişi sayısı, pil ve doğruluk bilgisini doğrudan Mini-Beacon / FullPacket içinden çözer (GATT beklenmez).
 * - Outbox senkronu sonrası listeyi korur, yalnızca uploadedToServer durumunu günceller.
 */
class NearbyCallsRepository(
    private val store: LocalStore,
    private val postToMain: (() -> Unit) -> Unit = { it() },
    private val rssiProvider: (kisaIdHex: String) -> Int? = { null },
    private val rawMetricsTracker: RawRadioMetricsTracker? = null
) {
    private val badgeTracker = NearbyBadgeTracker()
    private var isTabOpen: Boolean = false

    private val _calls = MutableStateFlow<List<NearbyCallItem>>(emptyList())
    val calls: StateFlow<List<NearbyCallItem>> = _calls.asStateFlow()

    private val _pendingUploadCount = MutableStateFlow(0)
    val pendingUploadCount: StateFlow<Int> = _pendingUploadCount.asStateFlow()

    private val _unreadBadgeCount = MutableStateFlow(0)
    val unreadBadgeCount: StateFlow<Int> = _unreadBadgeCount.asStateFlow()

    fun setNearbyTabOpen(open: Boolean) {
        isTabOpen = open
        val keys = _calls.value.map { it.kisaIdHex }.toSet()
        if (open) {
            badgeTracker.onNearbyTabOpened(keys)
            postToMain { _unreadBadgeCount.value = 0 }
        }
    }

    fun onStoreChanged() {
        val rawRecords = store.allRecords()
        val displayable = rawRecords.filter { isDisplayableCallRecord(it) }

        val pendingCount = displayable.count { !it.uploadedToServer && !store.isAcked(it.key) }

        // Aynı kisa_id için tam paket ("msg:") + çözümsüz mini-beacon ("mini:") varsa tek satırda birleştir
        val grouped = LinkedHashMap<String, MutableList<StoredMessageRecord>>()
        for (rec in displayable) {
            grouped.getOrPut(rec.kisaIdHex) { mutableListOf() }.add(rec)
        }

        val items = grouped.entries.map { (kisaHex, group) ->
            val primary = group.firstOrNull { it.key.startsWith("msg:") } ?: group.last()
            val miniMeta = group
                .map { MiniBeaconMetadataExtractor.extract(it.payloadBytes) }
                .firstOrNull { it.peopleCount != null || it.batteryPercent != null || it.accuracyMeters != null }
                ?: MiniBeaconMetadata()
            val maxSighting = group.maxOf { it.sightingCount }
            val minAge = group.minOf { it.ageMinutes }
            val anyUploaded = group.any { it.uploadedToServer || store.isAcked(it.key) }
            NearbyCallItem(
                recordKey = primary.key,
                kisaIdHex = kisaHex,
                ageMinutes = minAge,
                sightingCount = maxSighting,
                peopleCount = miniMeta.peopleCount,
                batteryPercent = miniMeta.batteryPercent ?: primary.batteryPercent,
                accuracyMeters = miniMeta.accuracyMeters,
                rssiDbm = rssiProvider(kisaHex),
                uploadedToServer = anyUploaded
            )
        }

        val keys = items.map { it.kisaIdHex }.toSet()
        rawMetricsTracker?.onListedCount(items.size)
        badgeTracker.onCallsUpdated(keys, isNearbyTabOpen = isTabOpen)
        val badge = badgeTracker.unreadCount

        postToMain {
            _calls.value = items
            _pendingUploadCount.value = pendingCount
            _unreadBadgeCount.value = badge
        }
    }

    companion object {
        fun isDisplayableCallRecord(rec: StoredMessageRecord): Boolean =
            !rec.key.startsWith("sight:") && !rec.isTombstone
    }
}
