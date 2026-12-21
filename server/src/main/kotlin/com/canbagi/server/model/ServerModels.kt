package com.canbagi.server.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ==================== API DTOs (docs/api/openapi.yaml ile 1:1) ====================

@Serializable
data class ErrorResponse(
    @SerialName("error_code") val errorCode: String,
    val message: String
)

@Serializable
data class DeviceRegisterRequest(
    @SerialName("public_key_b64") val publicKeyB64: String,
    @SerialName("device_id_hex") val deviceIdHex: String,
    val platform: String,
    @SerialName("app_version") val appVersion: String
)

@Serializable
data class DeviceRegisterResponse(
    @SerialName("device_id_hex") val deviceIdHex: String,
    @SerialName("k_cihaz_b64") val kCihazB64: String,
    @SerialName("registered_at_epoch_sec") val registeredAtEpochSec: Long
)

@Serializable
data class UploadRecordInput(
    val kind: String,
    @SerialName("payload_b64") val payloadB64: String,
    @SerialName("device_id_hex") val deviceIdHex: String? = null,
    @SerialName("is_mock_location") val isMockLocation: Boolean = false,
    @SerialName("is_auto_triggered") val isAutoTriggered: Boolean = false
)

@Serializable
data class UploadEnvelopeRequest(
    @SerialName("uploader_device_id_hex") val uploaderDeviceIdHex: String? = null,
    val records: List<UploadRecordInput>
)

@Serializable
data class UploadRecordResult(
    val index: Int,
    val status: String, // accepted | duplicate | rejected
    @SerialName("reason_code") val reasonCode: String,
    @SerialName("record_id") val recordId: String? = null,
    @SerialName("reconstructed_epoch_sec") val reconstructedEpochSec: Long? = null,
    @SerialName("trust_score") val trustScore: Int? = null,
    @SerialName("trust_level") val trustLevel: String? = null,
    @SerialName("trust_reasons") val trustReasons: List<String> = emptyList(),
    val flags: List<String> = emptyList()
)

@Serializable
data class SignedAckDto(
    @SerialName("ack_id") val ackId: String,
    @SerialName("target_id") val targetId: String,
    @SerialName("issued_at_epoch_sec") val issuedAtEpochSec: Long,
    @SerialName("signature_b64") val signatureB64: String
)

@Serializable
data class UploadEnvelopeResponse(
    val results: List<UploadRecordResult>,
    val acks: List<SignedAckDto>
)

@Serializable
data class AckListResponse(
    @SerialName("server_public_key_b64") val serverPublicKeyB64: String,
    val acks: List<SignedAckDto>
)

@Serializable
data class IncidentStatusHistoryItemDto(
    val status: String,
    val note: String,
    @SerialName("actor_id") val actorId: String,
    @SerialName("changed_at_epoch_sec") val changedAtEpochSec: Long
)

@Serializable
data class IncidentSummaryDto(
    @SerialName("incident_id") val incidentId: String,
    val status: String,
    @SerialName("device_count") val deviceCount: Int,
    @SerialName("people_count") val peopleCount: Int,
    @SerialName("min_battery_percent") val minBatteryPercent: Int? = null,
    @SerialName("oldest_signal_epoch_sec") val oldestSignalEpochSec: Long,
    @SerialName("newest_signal_epoch_sec") val newestSignalEpochSec: Long,
    @SerialName("independent_observer_count") val independentObserverCount: Int,
    @SerialName("trust_score") val trustScore: Int,
    @SerialName("trust_level") val trustLevel: String,
    @SerialName("trust_reasons") val trustReasons: List<String>,
    @SerialName("inconsistent_sighting") val inconsistentSighting: Boolean = false,
    @SerialName("unregistered_device") val unregisteredDevice: Boolean = false,
    @SerialName("is_auto_triggered") val isAutoTriggered: Boolean = false,
    @SerialName("approx_lat") val approxLat: Double? = null,
    @SerialName("approx_lon") val approxLon: Double? = null,
    @SerialName("accuracy_radius_meters") val accuracyRadiusMeters: Int? = null,
    @SerialName("status_history") val statusHistory: List<IncidentStatusHistoryItemDto> = emptyList(),
    @SerialName("low_trust_member_count") val lowTrustMemberCount: Int = 0,
    @SerialName("triage_tags") val triageTags: List<String> = emptyList()
)

@Serializable
data class IncidentMemberSummaryDto(
    @SerialName("device_id_hex") val deviceIdHex: String,
    @SerialName("message_id_hex") val messageIdHex: String,
    val seq: Int,
    val active: Boolean,
    @SerialName("people_count") val peopleCount: Int? = null,
    @SerialName("battery_percent") val batteryPercent: Int? = null,
    @SerialName("reconstructed_epoch_sec") val reconstructedEpochSec: Long,
    @SerialName("trust_score") val trustScore: Int,
    @SerialName("trust_level") val trustLevel: String,
    @SerialName("observer_count") val observerCount: Int = 0,
    @SerialName("trust_reasons") val trustReasons: List<String> = emptyList(),
    @SerialName("triage_tags") val triageTags: List<String> = emptyList()
)

@Serializable
data class SightingTimelineItemDto(
    @SerialName("observer_device_id_prefix") val observerDeviceIdPrefix: String,
    @SerialName("rssi_avg_dbm") val rssiAvgDbm: Int,
    @SerialName("sample_count") val sampleCount: Int,
    @SerialName("reconstructed_epoch_sec") val reconstructedEpochSec: Long,
    @SerialName("inconsistent") val inconsistent: Boolean,
    @SerialName("target_device_id_prefix") val targetDeviceIdPrefix: String? = null
)

@Serializable
data class IncidentDetailResponse(
    val incident: IncidentSummaryDto,
    val members: List<IncidentMemberSummaryDto>,
    val sightings: List<SightingTimelineItemDto> = emptyList()
)

@Serializable
data class IncidentListResponse(
    val incidents: List<IncidentSummaryDto>,
    val total: Int = incidents.size
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    @SerialName("totp_code") val totpCode: String
)

@Serializable
data class AuthSessionResponse(
    @SerialName("user_id") val userId: String,
    val username: String,
    val role: String,
    @SerialName("csrf_token") val csrfToken: String,
    @SerialName("expires_at_epoch_sec") val expiresAtEpochSec: Long
)

@Serializable
data class AuditLogItemDto(
    val id: String,
    @SerialName("actor_id") val actorId: String,
    @SerialName("actor_role") val actorRole: String,
    val action: String,
    @SerialName("target_id") val targetId: String,
    val details: String,
    @SerialName("ip_address") val ipAddress: String,
    @SerialName("created_at_epoch_sec") val createdAtEpochSec: Long
)

@Serializable
data class AuditListResponse(
    val items: List<AuditLogItemDto>,
    val total: Int
)

@Serializable
data class SystemHealthResponse(
    val status: String,
    val version: String,
    @SerialName("last_upload_epoch_sec") val lastUploadEpochSec: Long?,
    @SerialName("active_sse_clients") val activeSseClients: Int
)

@Serializable
data class IncidentStatusUpdateRequest(
    val status: String,
    val note: String? = null
)

@Serializable
data class UnverifiedSignalCandidateDto(
    @SerialName("signal_id") val signalId: String,
    val label: String = "Doğrulanmamış Sinyal",
    @SerialName("kisa_id_hex") val kisaIdHex: String,
    val seq: Int,
    @SerialName("independent_observer_count") val independentObserverCount: Int,
    @SerialName("claimed_lat") val claimedLat: Double? = null,
    @SerialName("claimed_lon") val claimedLon: Double? = null,
    @SerialName("first_seen_epoch_sec") val firstSeenEpochSec: Long,
    @SerialName("last_seen_epoch_sec") val lastSeenEpochSec: Long,
    @SerialName("trust_level") val trustLevel: String = "Doğrulanmamış"
)

@Serializable
data class UnverifiedSignalsResponse(
    val signals: List<UnverifiedSignalCandidateDto>
)

// ==================== Domain Modelleri ====================

object UploadReasonCode {
    const val OK = "OK"
    const val DUPLICATE = "DUPLICATE"
    const val ERR_SIZE_LIMIT = "ERR_SIZE_LIMIT"
    const val ERR_DECODE_FAILED = "ERR_DECODE_FAILED"
    const val ERR_DEVICE_UNREGISTERED = "ERR_DEVICE_UNREGISTERED"
    const val ERR_CRYPTO_INVALID = "ERR_CRYPTO_INVALID"
    const val ERR_ID_MISMATCH = "ERR_ID_MISMATCH"
    const val ERR_TTL_EXPIRED = "ERR_TTL_EXPIRED"
    const val ERR_RATE_LIMITED = "ERR_RATE_LIMITED"
    const val ERR_INVALID_KIND = "ERR_INVALID_KIND"
}

enum class TrustLevel(val label: String) {
    UNVERIFIED("Doğrulanmamış"),
    LOW("Düşük"),
    MEDIUM("Orta"),
    HIGH("Yüksek")
}

data class TrustEvaluation(
    val score: Int,
    val level: TrustLevel,
    val reasons: List<String>
)

enum class OperatorRole(val value: String) {
    VIEWER("viewer"),
    OPERATOR("operator"),
    ADMIN("admin");

    companion object {
        fun fromString(s: String): OperatorRole? = entries.firstOrNull { it.value.equals(s, ignoreCase = true) }
    }
}

object IncidentStatusValues {
    val ALLOWED = setOf("aranıyor", "boş", "kurtarıldı", "kapatıldı")
}

object TriageNoteParser {
    val CANONICAL_CODES: List<String> = listOf("YARALI", "COCUK_YASLI", "ILAC")
    private const val TRIAGE_PREFIX = "TR:"

    fun parseCodes(note: String): List<String> {
        val trimmed = note.trim()
        if (trimmed.isEmpty() || trimmed == "TEST-SOS") return emptyList()
        val idx = trimmed.indexOf(TRIAGE_PREFIX)
        if (idx < 0) return emptyList()
        val rawCodes = trimmed.substring(idx + TRIAGE_PREFIX.length)
        if (rawCodes.isBlank()) return emptyList()
        val present = rawCodes.split(',').map { it.trim() }.filter { it in CANONICAL_CODES }.toSet()
        return CANONICAL_CODES.filter { it in present }
    }
}

data class RegisteredDevice(
    val deviceIdHex: String,
    val altDeviceIdHex: String?, // 33B sıkıştırılmış anahtardan türetilen ikincil indeks
    val publicKeyX509: ByteArray,
    val publicKeyCompressed33: ByteArray,
    val wrappedKCihaz: ByteArray,
    val keyVersion: String,
    val platform: String,
    val appVersion: String,
    val registeredAtEpochSec: Long
)

data class StoredSosMessage(
    val id: String,
    val kind: String, // full_packet | mini_beacon
    val deviceIdHex: String,
    val messageIdHex: String,
    val kisaIdHex: String,
    val seq: Int,
    val ageMinutes: Int,
    val createdEpochHintSec: Long?,
    val receivedAtEpochSec: Long,
    val reconstructedEpochSec: Long,
    val latitude: Double?,
    val longitude: Double?,
    val isCoarseLocation: Boolean,
    val peopleCount: Int?,
    val batteryPercent: Int?,
    val accuracyMeters: Int?,
    val isTombstone: Boolean,
    val isUnregistered: Boolean,
    val isMockLocation: Boolean,
    val isAutoTriggered: Boolean,
    val hasInconsistentSighting: Boolean,
    val signatureValid: Boolean,
    val trustScore: Int,
    val trustLevel: String,
    val trustReasons: List<String>,
    val rawBytes: ByteArray
)

data class StoredSighting(
    val id: String,
    val dedupKey: String,
    val observerDeviceIdHex: String,
    val targetMessageIdHex: String?,
    val targetKisaIdHex: String?,
    val targetSeq: Int?,
    val rssiAvgDbm: Int,
    val rssiMaxDbm: Int,
    val sampleCount: Int,
    val observerLat: Double?,
    val observerLon: Double?,
    val observationAgeMin: Int,
    val receivedAtEpochSec: Long,
    val reconstructedEpochSec: Long,
    val inconsistentWithTarget: Boolean,
    val rawBytes: ByteArray
)

data class AuditLogEntry(
    val id: String,
    val actorId: String,
    val actorRole: String,
    val action: String,
    val targetId: String,
    val details: String,
    val ipAddress: String,
    val createdAtEpochSec: Long
)

data class UnresolvedSighting(
    val id: String,
    val dedupKey: String,
    val observerDeviceIdHex: String,
    val targetKisaIdHex: String,
    val targetSeq: Int,
    val rssiAvgDbm: Int,
    val rssiMaxDbm: Int,
    val sampleCount: Int,
    val observerLat: Double?,
    val observerLon: Double?,
    val claimedLat: Double?,
    val claimedLon: Double?,
    val observationAgeMin: Int,
    val receivedAtEpochSec: Long,
    val reconstructedEpochSec: Long,
    val resolvedToMessageId: String? = null,
    val rawBytes: ByteArray
)
