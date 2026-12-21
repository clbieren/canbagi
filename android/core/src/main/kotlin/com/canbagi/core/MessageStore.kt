package com.canbagi.core

import com.canbagi.protocol.SeqWrapHelper
import com.canbagi.protocol.SightingTempKey

enum class TrustLevel(val priority: Int) {
    LOW_UNREGISTERED(0),
    HIGH_REGISTERED(1)
}

data class StoredMessageRecord(
    val key: String, // "msg:<hex>" veya "tmp:<kisaIdHex>"
    val messageIdHex: String?,
    val kisaIdHex: String,
    val seq: Int,
    val ageMinutes: Int,
    val batteryPercent: Int?,
    val payloadBytes: ByteArray,
    val trustLevel: TrustLevel,
    val isTombstone: Boolean,
    val firstSeenMs: Long,
    val lastUpdatedMs: Long,
    val sightingCount: Int = 1,
    val uploadedToServer: Boolean = false,
    val hopCount: Int = 0,
    val carrierIdHash: String? = null,
    val relayedReceivedMs: Long? = null
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is StoredMessageRecord && key == other.key && seq == other.seq &&
            ageMinutes == other.ageMinutes && payloadBytes.contentEquals(other.payloadBytes) &&
            trustLevel == other.trustLevel && isTombstone == other.isTombstone &&
            uploadedToServer == other.uploadedToServer)

    override fun hashCode(): Int = 31 * key.hashCode() + seq
}

data class MessageStoreConfig(
    val ttlMs: Long = 72L * 3_600_000L, // 72 saat (config)
    val maxRecords: Int = 5_000,
    val maxTotalBytes: Long = 20L * 1024L * 1024L
)

enum class UpsertResult {
    INSERTED,
    UPDATED_NEWER_SEQ,
    IGNORED_STALE_OR_DUPLICATE,
    REJECTED_LOW_PRIORITY_FULL
}

interface MessageStore {
    fun upsert(record: StoredMessageRecord, nowMs: Long): UpsertResult
    fun findByKey(key: String): StoredMessageRecord?
    fun allRecords(): List<StoredMessageRecord>
    fun pruneExpired(nowMs: Long): Int
    fun markUploaded(key: String): Boolean
    fun remove(key: String): Boolean = false
    fun count(): Int
    fun totalPayloadBytes(): Long
}

/**
 * Bellek içi MessageStore uygulaması (Faz 2 saf Kotlin :core).
 * - message_id veya (kisa_id, seq) tekilleştirme
 * - Daha yüksek seq / yeni age güncellemesi (SeqWrapHelper)
 * - TTL 72 saat, 5000 kayıt / 20 MB tavanı
 * - Çıkarma sırası: düşük güven + eski önce; yeni/güncellenen en son; tombstone'lar en düşük çıkarma önceliğinde
 */
class InMemoryMessageStore(
    private val config: MessageStoreConfig = MessageStoreConfig()
) : MessageStore {

    private val records = LinkedHashMap<String, StoredMessageRecord>()
    private var currentBytes: Long = 0L

    override fun upsert(record: StoredMessageRecord, nowMs: Long): UpsertResult {
        pruneExpired(nowMs)

        // G5(a): Ayni message_id farkli anahtarlar altinda (orn. msg:<id> aktarilan vs msg:<id>:<seq> dogrudan) tutuluyorsa tekillestir
        val sameMsgOtherKeys = if (!record.messageIdHex.isNullOrBlank()) {
            records.values.filter { it.key != record.key && it.messageIdHex == record.messageIdHex }
        } else {
            emptyList()
        }
        val directSibling = sameMsgOtherKeys.firstOrNull { it.hopCount == 0 }
        if (directSibling != null && record.hopCount > 0) {
            val fSibling = SeqWrapHelper.compareFreshness(
                currentSeq = directSibling.seq,
                currentAgeMinutes = directSibling.ageMinutes,
                candidateSeq = record.seq,
                candidateAgeMinutes = record.ageMinutes
            )
            if (fSibling <= 0 && !(record.isTombstone && !directSibling.isTombstone)) {
                return UpsertResult.IGNORED_STALE_OR_DUPLICATE
            }
        }

        val existing = records[record.key]
        if (existing != null) {
            val freshness = SeqWrapHelper.compareFreshness(
                currentSeq = existing.seq,
                currentAgeMinutes = existing.ageMinutes,
                candidateSeq = record.seq,
                candidateAgeMinutes = record.ageMinutes
            )
            val directWinsRelayed = existing.hopCount > 0 && record.hopCount == 0
            val relayedAfterDirectIgnored = existing.hopCount == 0 && record.hopCount > 0 &&
                freshness <= 0 && !(record.isTombstone && !existing.isTombstone)
            if (relayedAfterDirectIgnored) {
                return UpsertResult.IGNORED_STALE_OR_DUPLICATE
            }
            // Aynı seq/age veya daha eski ise (dogrudan kazanma haric) yalnızca gözlem sayısını artır
            if (!directWinsRelayed && freshness <= 0 && !(record.isTombstone && !existing.isTombstone)) {
                records[record.key] = existing.copy(
                    sightingCount = existing.sightingCount + 1,
                    lastUpdatedMs = maxOf(existing.lastUpdatedMs, nowMs)
                )
                return UpsertResult.IGNORED_STALE_OR_DUPLICATE
            }
            currentBytes -= existing.payloadBytes.size.toLong()
            val merged = record.copy(
                firstSeenMs = existing.firstSeenMs,
                lastUpdatedMs = nowMs,
                sightingCount = existing.sightingCount + 1,
                trustLevel = if (existing.trustLevel.priority > record.trustLevel.priority) existing.trustLevel else record.trustLevel,
                hopCount = if (directWinsRelayed) 0 else record.hopCount,
                carrierIdHash = if (directWinsRelayed) null else record.carrierIdHash,
                relayedReceivedMs = if (directWinsRelayed) null else record.relayedReceivedMs
            )
            records[record.key] = merged
            currentBytes += merged.payloadBytes.size.toLong()
            evictIfNeeded(protectedKey = record.key)
            return UpsertResult.UPDATED_NEWER_SEQ
        }

        if (record.hopCount == 0 && sameMsgOtherKeys.isNotEmpty()) {
            sameMsgOtherKeys
                .filter { it.hopCount > 0 || (record.key.startsWith("msg:") && it.key.startsWith("msg:")) }
                .forEach { removeInternal(it.key) }
        }

        // Yeni kayıt eklenmeden önce kapasite doluysa en düşük öncelikli kurbanı bul
        if (needsEvictionFor(record.payloadBytes.size.toLong())) {
            val victim = findEvictionCandidate(protectedKey = null)
            if (victim == null || compareRetentionPriority(record, victim) <= 0) {
                // Gelen kayıt mevcut kurbandan daha düşük/eşit öncelikli (ör. sahte flood) -> reddet
                return UpsertResult.REJECTED_LOW_PRIORITY_FULL
            }
            removeInternal(victim.key)
        }

        val toInsert = record.copy(firstSeenMs = nowMs, lastUpdatedMs = nowMs)
        records[toInsert.key] = toInsert
        currentBytes += toInsert.payloadBytes.size.toLong()
        evictIfNeeded(protectedKey = toInsert.key)
        return UpsertResult.INSERTED
    }

    override fun findByKey(key: String): StoredMessageRecord? = records[key]

    override fun allRecords(): List<StoredMessageRecord> = records.values.toList()

    override fun pruneExpired(nowMs: Long): Int {
        val expiredKeys = records.values
            .filter {
                if (it.isTombstone) return@filter false
                val sourceAgeMs = if (it.hopCount > 0) it.ageMinutes.toLong() * 60_000L else 0L
                val effectiveAgeMs = sourceAgeMs + (nowMs - it.lastUpdatedMs)
                effectiveAgeMs > config.ttlMs
            }
            .map { it.key }
        for (k in expiredKeys) {
            removeInternal(k)
        }
        return expiredKeys.size
    }

    override fun markUploaded(key: String): Boolean {
        val existing = records[key] ?: return false
        records[key] = existing.copy(uploadedToServer = true)
        return true
    }

    override fun remove(key: String): Boolean {
        if (!records.containsKey(key)) return false
        removeInternal(key)
        return true
    }

    override fun count(): Int = records.size

    override fun totalPayloadBytes(): Long = currentBytes

    private fun needsEvictionFor(additionalBytes: Long): Boolean {
        return records.size >= config.maxRecords || (currentBytes + additionalBytes) > config.maxTotalBytes
    }

    private fun evictIfNeeded(protectedKey: String?) {
        while (records.size > config.maxRecords || currentBytes > config.maxTotalBytes) {
            val victim = findEvictionCandidate(protectedKey) ?: break
            removeInternal(victim.key)
        }
    }

    private fun findEvictionCandidate(protectedKey: String?): StoredMessageRecord? {
        return records.values
            .asSequence()
            .filter { it.key != protectedKey }
            .minWithOrNull(::compareRetentionPriority)
    }

    /**
     * Saklama önceliği (küçük olan İLK çıkarılır):
     * 1) Tombstone olmayan < Tombstone (tombstone'lar en son çıkarılır)
     * 2) Düşük güven < Yüksek güven
     * 3) Eski son güncelleme < Yeni son güncelleme
     */
    private fun compareRetentionPriority(a: StoredMessageRecord, b: StoredMessageRecord): Int {
        if (a.isTombstone != b.isTombstone) {
            return if (a.isTombstone) 1 else -1
        }
        val trustCmp = a.trustLevel.priority.compareTo(b.trustLevel.priority)
        if (trustCmp != 0) return trustCmp
        return a.lastUpdatedMs.compareTo(b.lastUpdatedMs)
    }

    private fun removeInternal(key: String) {
        val removed = records.remove(key) ?: return
        currentBytes -= removed.payloadBytes.size.toLong()
    }

    companion object {
        fun keyForMessageId(messageIdHex: String): String = "msg:${messageIdHex.lowercase()}"
        fun keyForTempKey(tempKey: SightingTempKey): String = "tmp:${tempKey.kisaIdHex()}"
    }
}
