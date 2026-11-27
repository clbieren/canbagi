package com.canbagi.server.storage

import com.canbagi.server.model.AuditLogEntry
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.SignedAckDto
import com.canbagi.server.model.StoredSighting
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.UnresolvedSighting
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class InMemoryDeviceRepository : DeviceRepository {
    private val byId = ConcurrentHashMap<String, RegisteredDevice>()

    override fun save(device: RegisteredDevice) {
        byId[device.deviceIdHex.lowercase()] = device
        device.altDeviceIdHex?.let { byId[it.lowercase()] = device }
    }

    override fun findByDeviceId(deviceIdHex: String): RegisteredDevice? =
        byId[deviceIdHex.lowercase()]

    override fun count(): Int = byId.values.map { it.deviceIdHex }.toSet().size
}

class InMemorySosMessageRepository : SosMessageRepository {
    private val byId = ConcurrentHashMap<String, StoredSosMessage>()
    private val dedupKeys = ConcurrentHashMap.newKeySet<String>()

    private fun dedupKeyOf(m: StoredSosMessage): String =
        if (m.kind == "full_packet") "fp:${m.messageIdHex.lowercase()}:${m.seq}"
        else "mb:${m.kisaIdHex.lowercase()}:${m.seq}"

    override fun insertIfAbsent(message: StoredSosMessage): Boolean {
        val key = dedupKeyOf(message)
        if (!dedupKeys.add(key)) return false
        byId[message.id] = message
        return true
    }

    override fun findByMessageId(messageIdHex: String): List<StoredSosMessage> =
        byId.values.filter { it.messageIdHex.equals(messageIdHex, ignoreCase = true) }

    override fun findByKisaId(kisaIdHex: String): List<StoredSosMessage> =
        byId.values.filter { it.kisaIdHex.equals(kisaIdHex, ignoreCase = true) }

    override fun findAll(): List<StoredSosMessage> = byId.values.toList()

    override fun updateTrustAndFlags(
        id: String,
        hasInconsistentSighting: Boolean,
        trustScore: Int,
        trustLevel: String,
        trustReasons: List<String>
    ) {
        byId.computeIfPresent(id) { _, cur ->
            cur.copy(
                hasInconsistentSighting = hasInconsistentSighting,
                trustScore = trustScore,
                trustLevel = trustLevel,
                trustReasons = trustReasons
            )
        }
    }
}

class InMemorySightingRepository : SightingRepository {
    private val byDedup = ConcurrentHashMap<String, StoredSighting>()

    override fun insertIfAbsent(sighting: StoredSighting): Boolean =
        byDedup.putIfAbsent(sighting.dedupKey, sighting) == null

    override fun findForTarget(messageIdHex: String?, kisaIdHex: String?): List<StoredSighting> =
        byDedup.values.filter { s ->
            (messageIdHex != null && s.targetMessageIdHex.equals(messageIdHex, ignoreCase = true)) ||
                (kisaIdHex != null && s.targetKisaIdHex.equals(kisaIdHex, ignoreCase = true))
        }

    override fun findAll(): List<StoredSighting> = byDedup.values.toList()
}

class InMemoryIncidentStatusRepository : IncidentStatusRepository {
    private val statuses = ConcurrentHashMap<String, String>()
    private val history = ConcurrentHashMap<String, CopyOnWriteArrayList<com.canbagi.server.model.IncidentStatusHistoryItemDto>>()

    override fun getStatus(incidentId: String): String = statuses[incidentId] ?: "aranıyor"

    override fun setStatus(incidentId: String, status: String, updatedAtEpochSec: Long) {
        statuses[incidentId] = status
    }

    override fun recordHistory(incidentId: String, status: String, note: String, actorId: String, changedAtEpochSec: Long) {
        history.computeIfAbsent(incidentId) { CopyOnWriteArrayList() }
            .add(com.canbagi.server.model.IncidentStatusHistoryItemDto(status, note, actorId, changedAtEpochSec))
    }

    override fun getHistory(incidentId: String): List<com.canbagi.server.model.IncidentStatusHistoryItemDto> =
        history[incidentId]?.toList() ?: emptyList()
}

class InMemoryAckRepository : AckRepository {
    private val list = CopyOnWriteArrayList<SignedAckDto>()

    override fun save(ack: SignedAckDto) {
        list.add(ack)
    }

    override fun findSince(sinceEpochSec: Long): List<SignedAckDto> =
        list.filter { it.issuedAtEpochSec >= sinceEpochSec }
}

class InMemoryAuditLogRepository : AuditLogRepository {
    private val list = CopyOnWriteArrayList<AuditLogEntry>()

    override fun append(entry: AuditLogEntry) {
        list.add(entry)
    }

    override fun findAll(): List<AuditLogEntry> = list.toList()
}

class InMemoryUnresolvedSightingRepository : UnresolvedSightingRepository {
    private val byDedup = ConcurrentHashMap<String, UnresolvedSighting>()

    override fun insertIfAbsent(item: UnresolvedSighting): Boolean =
        byDedup.putIfAbsent(item.dedupKey, item) == null

    override fun findUnresolvedByKisaId(kisaIdHex: String): List<UnresolvedSighting> =
        byDedup.values.filter {
            it.resolvedToMessageId == null && it.targetKisaIdHex.equals(kisaIdHex, ignoreCase = true)
        }

    override fun findAllUnresolved(): List<UnresolvedSighting> =
        byDedup.values.filter { it.resolvedToMessageId == null }

    override fun markResolved(ids: List<String>, messageIdHex: String) {
        val idSet = ids.toSet()
        for ((k, v) in byDedup) {
            if (v.id in idSet) {
                byDedup[k] = v.copy(resolvedToMessageId = messageIdHex)
            }
        }
    }
}
