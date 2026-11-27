package com.canbagi.server.storage

import com.canbagi.server.model.AuditLogEntry
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.SignedAckDto
import com.canbagi.server.model.StoredSighting
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.UnresolvedSighting

interface DeviceRepository {
    fun save(device: RegisteredDevice)
    fun findByDeviceId(deviceIdHex: String): RegisteredDevice?
    fun count(): Int
}

interface SosMessageRepository {
    /**
     * (message_id, seq) veya mini-beacon için (kisa_id, seq) anahtarına göre idempotent kayıt.
     * Yeni kayıt eklendiyse true, zaten varsa false döner.
     */
    fun insertIfAbsent(message: StoredSosMessage): Boolean
    fun findByMessageId(messageIdHex: String): List<StoredSosMessage>
    fun findByKisaId(kisaIdHex: String): List<StoredSosMessage>
    fun findAll(): List<StoredSosMessage>
    fun updateTrustAndFlags(
        id: String,
        hasInconsistentSighting: Boolean,
        trustScore: Int,
        trustLevel: String,
        trustReasons: List<String>
    )
}

interface SightingRepository {
    /**
     * (observer_device_id, target, observation_age_window) dedupKey'e göre idempotent kayıt.
     */
    fun insertIfAbsent(sighting: StoredSighting): Boolean
    fun findForTarget(messageIdHex: String?, kisaIdHex: String?): List<StoredSighting>
    fun findAll(): List<StoredSighting>
}

interface IncidentStatusRepository {
    fun getStatus(incidentId: String): String
    fun setStatus(incidentId: String, status: String, updatedAtEpochSec: Long)
    fun recordHistory(incidentId: String, status: String, note: String, actorId: String, changedAtEpochSec: Long) {}
    fun getHistory(incidentId: String): List<com.canbagi.server.model.IncidentStatusHistoryItemDto> = emptyList()
}

interface AckRepository {
    fun save(ack: SignedAckDto)
    fun findSince(sinceEpochSec: Long): List<SignedAckDto>
}

interface AuditLogRepository {
    fun append(entry: AuditLogEntry)
    fun findAll(): List<AuditLogEntry>
}

interface UnresolvedSightingRepository {
    fun insertIfAbsent(item: UnresolvedSighting): Boolean
    fun findUnresolvedByKisaId(kisaIdHex: String): List<UnresolvedSighting>
    fun findAllUnresolved(): List<UnresolvedSighting>
    fun markResolved(ids: List<String>, messageIdHex: String)
}
