package com.canbagi.server.validation

import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.JvmEcdsaP256Verifier
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.ProtocolConstants
import com.canbagi.protocol.ProtocolException
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTarget
import com.canbagi.server.clustering.GeoDistance
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.AckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.KeyWrapper
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.SignedAckDto
import com.canbagi.server.model.StoredSighting
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.TrustLevel
import com.canbagi.server.model.UnresolvedSighting
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.model.UploadEnvelopeResponse
import com.canbagi.server.model.UploadReasonCode
import com.canbagi.server.model.UploadRecordInput
import com.canbagi.server.model.UploadRecordResult
import com.canbagi.server.ratelimit.RateLimiter
import com.canbagi.server.storage.AckRepository
import com.canbagi.server.storage.DeviceRepository
import com.canbagi.server.storage.InMemoryUnresolvedSightingRepository
import com.canbagi.server.storage.SightingRepository
import com.canbagi.server.storage.SosMessageRepository
import com.canbagi.server.storage.UnresolvedSightingRepository
import com.canbagi.server.trust.TrustScoreEngine
import com.canbagi.server.trust.TrustScoreInput
import java.util.Base64
import java.util.UUID

/**
 * Faz 3 B2 — 12 Adımlı Sunucu Doğrulama Hattı:
 *  1) Boyut sınırları (zarf kayıt sayısı, ham paket boyutu)
 *  2) Kodek çözme (v1.1: MiniBeacon / FullPacket / SightingRecord)
 *  3) device_id -> kayıtlı açık anahtar; yoksa ve TLV 0x05 varsa onunla doğrulayıp "kayıtsız/düşük güven" işaretle; yoksa reddet
 *  4) ECDSA & HMAC doğrulama (kripto kahini vermeyen genel ERR_CRYPTO_INVALID)
 *  5) kisa_id / message_id tutarlılığı
 *  6) Mini-beacon HMAC doğrulama (k_cihaz biliniyorsa)
 *  7) Zaman kurma: mutlak_zaman = ALIM_ZAMANI - age (cihaz saatine GÜVENİLMEZ; created_epoch_hint yalnızca iz)
 *  8) TTL kontrolü
 *  9) SightingRecord imza ve observer_device_id çözümleme
 * 10) Tutarlılık: gözlemci konumu ile paket konumu (kaba/hassas) arası > eşik (varsayılan 250 m) -> "tutarsız"; gözlemci konumu yoksa bayrak yok
 * 11) Hız sınırlama (cihaz başı / dk N, gözlemci başı / dk N)
 * 12) Mock-location (ve auto-trigger) bayrağı güven skorunu düşürür
 */
class UploadValidationPipeline(
    private val config: ServerConfig,
    private val deviceRepo: DeviceRepository,
    private val messageRepo: SosMessageRepository,
    private val sightingRepo: SightingRepository,
    private val ackRepo: AckRepository,
    private val keyWrapper: KeyWrapper,
    private val ackSigner: AckSigner,
    private val rateLimiter: RateLimiter,
    private val unresolvedSightingRepo: UnresolvedSightingRepository = InMemoryUnresolvedSightingRepository(),
    private val trustEngine: TrustScoreEngine = TrustScoreEngine(config.trustConfig),
    private val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    fun processEnvelope(envelope: UploadEnvelopeRequest): UploadEnvelopeResponse {
        val now = clockEpochSec()
        val results = mutableListOf<UploadRecordResult>()
        val acks = mutableListOf<SignedAckDto>()

        for ((idx, record) in envelope.records.withIndex()) {
            val (res, ack) = processSingleRecord(idx, record, now)
            results.add(res)
            if (ack != null) acks.add(ack)
        }
        return UploadEnvelopeResponse(results = results, acks = acks)
    }

    internal fun processSingleRecord(
        index: Int,
        input: UploadRecordInput,
        receivedEpochSec: Long
    ): Pair<UploadRecordResult, SignedAckDto?> {
        // Adım 1: Base64 çözme ve boyut sınırı
        val rawBytes = try {
            Base64.getDecoder().decode(input.payloadB64)
        } catch (_: IllegalArgumentException) {
            return rejected(index, UploadReasonCode.ERR_DECODE_FAILED) to null
        }

        if (rawBytes.isEmpty() || rawBytes.size > ProtocolConstants.FULL_PACKET_MAX_BYTES) {
            return rejected(index, UploadReasonCode.ERR_SIZE_LIMIT) to null
        }

        return when (input.kind) {
            "full_packet" -> processFullPacket(index, input, rawBytes, receivedEpochSec)
            "mini_beacon" -> processMiniBeacon(index, input, rawBytes, receivedEpochSec)
            "sighting" -> processSighting(index, rawBytes, receivedEpochSec)
            else -> rejected(index, UploadReasonCode.ERR_INVALID_KIND) to null
        }
    }

    private fun processFullPacket(
        index: Int,
        input: UploadRecordInput,
        rawBytes: ByteArray,
        receivedEpochSec: Long
    ): Pair<UploadRecordResult, SignedAckDto?> {
        // Adım 2: Yapısal kodek çözme (kripto doğrulama öncesi device_id ve TLV 0x05'i okumak için)
        val structural: FullPacket = try {
            FullPacketCodec.decode(rawBytes, deviceKey = null, verifier = null, publicKeyX509 = null)
        } catch (_: ProtocolException) {
            return rejected(index, UploadReasonCode.ERR_DECODE_FAILED) to null
        }

        val deviceIdHex = HexUtils.toHex(structural.deviceId)

        // Adım 11: Cihaz başı hız sınırlama
        if (!rateLimiter.tryAcquire("dev:$deviceIdHex", config.rateLimitConfig.maxUploadsPerDevicePerMinute, receivedEpochSec)) {
            return rejected(index, UploadReasonCode.ERR_RATE_LIMITED) to null
        }

        // Adım 8: TTL kontrolü
        if (structural.ageMinutes > config.maxTtlMinutes) {
            return rejected(index, UploadReasonCode.ERR_TTL_EXPIRED) to null
        }

        // Adım 3: Kayıtlı cihaz arama; yoksa TLV 0x05 (33 B sıkıştırılmış P-256) ile doğrula ve "kayıtsız/düşük güven" işaretle
        val registered = deviceRepo.findByDeviceId(deviceIdHex)
        val isUnregistered: Boolean
        val pubKeyX509: ByteArray
        val kCihaz: ByteArray?

        if (registered != null) {
            isUnregistered = false
            pubKeyX509 = registered.publicKeyX509
            kCihaz = keyWrapper.unwrap(registered.wrappedKCihaz)
        } else {
            val tlvPub = structural.tlvs.firstOrNull { it.type == ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY }
                ?: return rejected(index, UploadReasonCode.ERR_DEVICE_UNREGISTERED) to null
            if (tlvPub.value.size != 33) {
                return rejected(index, UploadReasonCode.ERR_CRYPTO_INVALID) to null
            }
            pubKeyX509 = try {
                P256KeyUtils.decompress33ToX509(tlvPub.value)
            } catch (_: Exception) {
                return rejected(index, UploadReasonCode.ERR_CRYPTO_INVALID) to null
            }
            // device_id hem SPKI hem de 33B sıkıştırılmış anahtardan kontrol edilir
            val derivedSpki = DeviceIdDeriver.derive(pubKeyX509)
            val derivedComp = DeviceIdDeriver.derive(tlvPub.value)
            if (!structural.deviceId.contentEquals(derivedSpki) && !structural.deviceId.contentEquals(derivedComp)) {
                return rejected(index, UploadReasonCode.ERR_CRYPTO_INVALID) to null
            }
            isUnregistered = true
            kCihaz = null
        }

        // Adım 4 & 5: ECDSA, HMAC, device_id ve kisa_id/message_id tutarlılığı
        // Kripto kahini (oracle) vermemek için tüm imza/HMAC/anahtar hataları genel ERR_CRYPTO_INVALID döner.
        val verified: FullPacket = try {
            if (kCihaz != null) {
                // Önce kisa_id tutarlılığını kontrol et (Adım 5)
                val expectedKisa = KisaIdDeriver.derive(kCihaz, structural.messageId)
                if (!structural.kisaId.contentEquals(expectedKisa)) {
                    return rejected(index, UploadReasonCode.ERR_ID_MISMATCH) to null
                }
            }
            // ECDSA + (varsa) HMAC doğrulaması
            // Not: TLV 0x05 ile kayıtsız cihazda device_id 33B sıkıştırılmış anahtardan türetilmişse
            // FullPacketCodec.decode içindeki SPKI-bazlı device_id kontrolü yerine açık ECDSA imza doğrulaması yapılır.
            val spkiDerivedMatches = structural.deviceId.contentEquals(DeviceIdDeriver.derive(pubKeyX509))
            if (spkiDerivedMatches) {
                FullPacketCodec.decode(
                    bytes = rawBytes,
                    deviceKey = kCihaz,
                    verifier = JvmEcdsaP256Verifier,
                    publicKeyX509 = pubKeyX509
                )
            } else {
                val sigOffset = rawBytes.size - ProtocolConstants.ECDSA_RAW_SIG_BYTES
                val signedPart = rawBytes.copyOfRange(0, sigOffset)
                val sigBytes = rawBytes.copyOfRange(sigOffset, rawBytes.size)
                if (!JvmEcdsaP256Verifier.verify(signedPart, sigBytes, pubKeyX509)) {
                    return rejected(index, UploadReasonCode.ERR_CRYPTO_INVALID) to null
                }
                structural
            }
        } catch (_: ProtocolException) {
            return rejected(index, UploadReasonCode.ERR_CRYPTO_INVALID) to null
        }

        // Adım 7: Mutlak zaman kurma — cihaz saatine GÜVENİLMEZ; ALIM_ZAMANI - age
        val reconstructedEpochSec = receivedEpochSec - (verified.ageMinutes.toLong() * 60L)
        val messageIdHex = HexUtils.toHex(verified.messageId)
        val kisaIdHex = HexUtils.toHex(verified.kisaId)
        val isTombstone = verified.note.startsWith("TOMBSTONE:")

        // ADR-014 (A4): Önceden Mini-Beacon (kisa_id, seq) ile gelmiş çözülmemiş sighting'leri bu tam paketle çöz!
        val pendingUnresolved = unresolvedSightingRepo.findUnresolvedByKisaId(kisaIdHex)
        if (pendingUnresolved.isNotEmpty()) {
            val resolvedIds = mutableListOf<String>()
            for (u in pendingUnresolved) {
                val obsInconsistent = if (u.observerLat != null && u.observerLon != null &&
                    verified.plainLocation != null
                ) {
                    GeoDistance.haversineMeters(
                        u.observerLat, u.observerLon,
                        verified.plainLocation!!.latitude, verified.plainLocation!!.longitude
                    ) > config.observerConsistencyThresholdMeters
                } else {
                    false
                }
                val promoted = StoredSighting(
                    id = "sg-res-${u.id}",
                    dedupKey = "${u.observerDeviceIdHex}|$messageIdHex|${u.observationAgeMin / config.sightingDedupWindowMinutes.coerceAtLeast(1)}",
                    observerDeviceIdHex = u.observerDeviceIdHex,
                    targetMessageIdHex = messageIdHex,
                    targetKisaIdHex = u.targetKisaIdHex,
                    targetSeq = u.targetSeq,
                    rssiAvgDbm = u.rssiAvgDbm,
                    rssiMaxDbm = u.rssiMaxDbm,
                    sampleCount = u.sampleCount,
                    observerLat = u.observerLat,
                    observerLon = u.observerLon,
                    observationAgeMin = u.observationAgeMin,
                    receivedAtEpochSec = u.receivedAtEpochSec,
                    reconstructedEpochSec = u.reconstructedEpochSec,
                    inconsistentWithTarget = obsInconsistent,
                    rawBytes = u.rawBytes
                )
                sightingRepo.insertIfAbsent(promoted)
                resolvedIds.add(u.id)
            }
            unresolvedSightingRepo.markResolved(resolvedIds, messageIdHex)
        }

        // Adım 10 & 12: Mevcut gözlemlerle tutarlılık + Güven skoru hesaplama (kayıt yaşı ≥24s kontrolü dahil)
        val existingSightings = sightingRepo.findForTarget(messageIdHex, kisaIdHex)
        val inconsistent = checkSightingsConsistency(
            targetLat = verified.plainLocation?.latitude,
            targetLon = verified.plainLocation?.longitude,
            sightings = existingSightings
        )
        val observerIds = existingSightings.map { it.observerDeviceIdHex }.toSet()

        val trust = trustEngine.evaluate(
            TrustScoreInput(
                signatureValid = true,
                isRegisteredDevice = !isUnregistered,
                registeredAtEpochSec = registered?.registeredAtEpochSec,
                eventEpochSec = reconstructedEpochSec,
                independentObserverIds = observerIds,
                hasInconsistentSighting = inconsistent,
                isMockLocation = input.isMockLocation,
                isAutoTriggered = input.isAutoTriggered,
                ageMinutes = verified.ageMinutes
            )
        )

        val recordId = "fp-$messageIdHex-${verified.seq}"
        val stored = StoredSosMessage(
            id = recordId,
            kind = "full_packet",
            deviceIdHex = deviceIdHex,
            messageIdHex = messageIdHex,
            kisaIdHex = kisaIdHex,
            seq = verified.seq,
            ageMinutes = verified.ageMinutes,
            createdEpochHintSec = verified.createdEpochSecHint,
            receivedAtEpochSec = receivedEpochSec,
            reconstructedEpochSec = reconstructedEpochSec,
            latitude = verified.plainLocation?.latitude,
            longitude = verified.plainLocation?.longitude,
            isCoarseLocation = verified.isCoarsePlain,
            peopleCount = verified.peopleCount,
            batteryPercent = verified.batteryPercent,
            accuracyMeters = verified.accuracyMeters,
            isTombstone = isTombstone,
            isUnregistered = isUnregistered,
            isMockLocation = input.isMockLocation,
            isAutoTriggered = input.isAutoTriggered,
            hasInconsistentSighting = inconsistent,
            signatureValid = true,
            trustScore = trust.score,
            trustLevel = trust.level.label,
            trustReasons = trust.reasons,
            rawBytes = rawBytes
        )

        val inserted = messageRepo.insertIfAbsent(stored)
        val flags = buildList {
            if (isUnregistered) add("kayıtsız/düşük güven")
            if (inconsistent) add("tutarsız")
            if (input.isMockLocation) add("mock_location")
            if (isTombstone) add("tombstone")
        }

        val ack = issueSignedAck("$messageIdHex:${verified.seq}", receivedEpochSec)
        val status = if (inserted) "accepted" else "duplicate"
        val reason = if (inserted) UploadReasonCode.OK else UploadReasonCode.DUPLICATE
        return UploadRecordResult(
            index = index,
            status = status,
            reasonCode = reason,
            recordId = recordId,
            reconstructedEpochSec = reconstructedEpochSec,
            trustScore = trust.score,
            trustLevel = trust.level.label,
            trustReasons = trust.reasons,
            flags = flags
        ) to ack
    }

    private fun processMiniBeacon(
        index: Int,
        input: UploadRecordInput,
        rawBytes: ByteArray,
        receivedEpochSec: Long
    ): Pair<UploadRecordResult, SignedAckDto?> {
        if (rawBytes.size != ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES) {
            return rejected(index, UploadReasonCode.ERR_DECODE_FAILED) to null
        }

        // Adım 6: Bilinen cihaz varsa k_cihaz ile HMAC doğrula
        val registered = input.deviceIdHex?.let { deviceRepo.findByDeviceId(it) }
        val kCihaz = registered?.let { keyWrapper.unwrap(it.wrappedKCihaz) }

        val beacon: MiniBeacon = try {
            MiniBeaconCodec.decode(rawBytes, deviceKey = kCihaz)
        } catch (e: ProtocolException) {
            val code = if (kCihaz != null && e.message?.contains("HMAC", ignoreCase = true) == true) {
                UploadReasonCode.ERR_CRYPTO_INVALID
            } else {
                UploadReasonCode.ERR_DECODE_FAILED
            }
            return rejected(index, code) to null
        }

        val kisaIdHex = HexUtils.toHex(beacon.kisaId)
        val rateKey = registered?.deviceIdHex ?: "mb:$kisaIdHex"

        // Adım 11: Hız sınırlama
        if (!rateLimiter.tryAcquire("dev:$rateKey", config.rateLimitConfig.maxUploadsPerDevicePerMinute, receivedEpochSec)) {
            return rejected(index, UploadReasonCode.ERR_RATE_LIMITED) to null
        }

        // Adım 8: TTL kontrolü
        if (beacon.ageMinutes > config.maxTtlMinutes) {
            return rejected(index, UploadReasonCode.ERR_TTL_EXPIRED) to null
        }

        // Adım 7: Zaman kurma
        val reconstructedEpochSec = receivedEpochSec - (beacon.ageMinutes.toLong() * 60L)
        val isRegistered = registered != null
        val hmacVerified = kCihaz != null
        val existingSightings = sightingRepo.findForTarget(null, kisaIdHex)
        val inconsistent = checkSightingsConsistency(
            targetLat = beacon.location?.latitude,
            targetLon = beacon.location?.longitude,
            sightings = existingSightings
        )

        val trust = if (isRegistered) {
            trustEngine.evaluate(
                TrustScoreInput(
                    signatureValid = hmacVerified,
                    isRegisteredDevice = true,
                    registeredAtEpochSec = registered?.registeredAtEpochSec,
                    eventEpochSec = reconstructedEpochSec,
                    independentObserverIds = existingSightings.map { it.observerDeviceIdHex }.toSet(),
                    hasInconsistentSighting = inconsistent,
                    isMockLocation = input.isMockLocation,
                    isAutoTriggered = input.isAutoTriggered,
                    ageMinutes = beacon.ageMinutes
                )
            )
        } else {
            // ADR-014: Doğrulanamayan mini-beacon hiçbir zaman Düşük veya üstü güven almaz
            com.canbagi.server.model.TrustEvaluation(
                score = 0,
                level = TrustLevel.UNVERIFIED,
                reasons = listOf("doğrulanmamış mini-beacon (tam paket yok)")
            )
        }

        val recordId = "mb-$kisaIdHex-${beacon.seq}"
        val stored = StoredSosMessage(
            id = recordId,
            kind = "mini_beacon",
            deviceIdHex = registered?.deviceIdHex ?: "unreg-$kisaIdHex",
            messageIdHex = "mb-$kisaIdHex",
            kisaIdHex = kisaIdHex,
            seq = beacon.seq,
            ageMinutes = beacon.ageMinutes,
            createdEpochHintSec = null,
            receivedAtEpochSec = receivedEpochSec,
            reconstructedEpochSec = reconstructedEpochSec,
            latitude = beacon.location?.latitude,
            longitude = beacon.location?.longitude,
            isCoarseLocation = beacon.isCoarseLocation,
            peopleCount = beacon.peopleCount,
            batteryPercent = beacon.batteryPercent,
            accuracyMeters = beacon.accuracyMeters,
            isTombstone = false,
            isUnregistered = !isRegistered,
            isMockLocation = input.isMockLocation,
            isAutoTriggered = input.isAutoTriggered,
            hasInconsistentSighting = inconsistent,
            signatureValid = hmacVerified,
            trustScore = trust.score,
            trustLevel = trust.level.label,
            trustReasons = trust.reasons,
            rawBytes = rawBytes
        )

        val inserted = messageRepo.insertIfAbsent(stored)
        val flags = buildList {
            if (!isRegistered) add("kayıtsız/düşük güven")
            if (inconsistent) add("tutarsız")
            if (input.isMockLocation) add("mock_location")
        }
        val ack = issueSignedAck("mb:$kisaIdHex:${beacon.seq}", receivedEpochSec)
        return UploadRecordResult(
            index = index,
            status = if (inserted) "accepted" else "duplicate",
            reasonCode = if (inserted) UploadReasonCode.OK else UploadReasonCode.DUPLICATE,
            recordId = recordId,
            reconstructedEpochSec = reconstructedEpochSec,
            trustScore = trust.score,
            trustLevel = trust.level.label,
            trustReasons = trust.reasons,
            flags = flags
        ) to ack
    }

    private fun processSighting(
        index: Int,
        rawBytes: ByteArray,
        receivedEpochSec: Long
    ): Pair<UploadRecordResult, SignedAckDto?> {
        // Adım 2: Yapısal çözümleme
        val structural: SightingRecord = try {
            SightingRecordCodec.decode(rawBytes, verifier = null, observerPublicKeyX509 = null)
        } catch (_: ProtocolException) {
            return rejected(index, UploadReasonCode.ERR_DECODE_FAILED) to null
        }

        val observerIdHex = HexUtils.toHex(structural.observerDeviceId)

        // Adım 11: Gözlemci başı hız sınırlama
        if (!rateLimiter.tryAcquire("obs:$observerIdHex", config.rateLimitConfig.maxUploadsPerObserverPerMinute, receivedEpochSec)) {
            return rejected(index, UploadReasonCode.ERR_RATE_LIMITED) to null
        }

        // Adım 8: TTL kontrolü
        if (structural.observationAgeMinutes > config.maxTtlMinutes) {
            return rejected(index, UploadReasonCode.ERR_TTL_EXPIRED) to null
        }

        // Adım 9: observer_device_id çözümleme ve ECDSA imza doğrulama
        val observer = deviceRepo.findByDeviceId(observerIdHex)
            ?: return rejected(index, UploadReasonCode.ERR_DEVICE_UNREGISTERED) to null

        val verified: SightingRecord = try {
            SightingRecordCodec.decode(
                bytes = rawBytes,
                verifier = JvmEcdsaP256Verifier,
                observerPublicKeyX509 = observer.publicKeyX509
            )
        } catch (_: ProtocolException) {
            return rejected(index, UploadReasonCode.ERR_CRYPTO_INVALID) to null
        }

        // Adım 7: Mutlak zaman kurma
        val reconstructedEpochSec = receivedEpochSec - (verified.observationAgeMinutes.toLong() * 60L)
        val targetMsgIdHex: String?
        val targetKisaIdHex: String?
        val targetSeq: Int?
        when (val tgt = verified.target) {
            is SightingTarget.ByMessageId -> {
                targetMsgIdHex = HexUtils.toHex(tgt.messageId)
                targetKisaIdHex = null
                targetSeq = null
            }
            is SightingTarget.ByTempKey -> {
                targetMsgIdHex = null
                targetKisaIdHex = HexUtils.toHex(tgt.tempKey.kisaId)
                targetSeq = tgt.tempKey.seq
            }
        }
        val targetKey = targetMsgIdHex ?: "${targetKisaIdHex}:${targetSeq}"
        val ageWindow = verified.observationAgeMinutes / config.sightingDedupWindowMinutes.coerceAtLeast(1)
        val dedupKey = "$observerIdHex|$targetKey|$ageWindow"

        // Adım 10: Gözlemci konumu vs hedef paket konumu tutarlılık kontrolü
        val targetMessages = buildList {
            if (targetMsgIdHex != null) addAll(messageRepo.findByMessageId(targetMsgIdHex))
            if (targetKisaIdHex != null) addAll(messageRepo.findByKisaId(targetKisaIdHex))
        }.distinctBy { it.id }

        val fullTargets = targetMessages.filter { it.kind == "full_packet" }
        val obsPoint = verified.observerLocation?.location

        // ADR-014 (A4): ByTempKey (mini-beacon) sighting'i için henüz tam paket yoksa unresolved_sightings'e yaz!
        if (targetMsgIdHex == null && targetKisaIdHex != null && fullTargets.isEmpty()) {
            val claimedBeacon = targetMessages.firstOrNull { it.kind == "mini_beacon" }
            val unresolvedId = "unr-${UUID.nameUUIDFromBytes(dedupKey.toByteArray(Charsets.UTF_8))}"
            val insertedUnresolved = unresolvedSightingRepo.insertIfAbsent(
                UnresolvedSighting(
                    id = unresolvedId,
                    dedupKey = dedupKey,
                    observerDeviceIdHex = observerIdHex,
                    targetKisaIdHex = targetKisaIdHex,
                    targetSeq = targetSeq ?: 0,
                    rssiAvgDbm = verified.rssiAvgDbm,
                    rssiMaxDbm = verified.rssiMaxDbm,
                    sampleCount = verified.rssiSampleCount,
                    observerLat = obsPoint?.latitude,
                    observerLon = obsPoint?.longitude,
                    claimedLat = claimedBeacon?.latitude,
                    claimedLon = claimedBeacon?.longitude,
                    observationAgeMin = verified.observationAgeMinutes,
                    receivedAtEpochSec = receivedEpochSec,
                    reconstructedEpochSec = reconstructedEpochSec,
                    resolvedToMessageId = null,
                    rawBytes = rawBytes
                )
            )
            val ack = issueSignedAck(unresolvedId, receivedEpochSec)
            return UploadRecordResult(
                index = index,
                status = if (insertedUnresolved) "accepted" else "duplicate",
                reasonCode = if (insertedUnresolved) UploadReasonCode.OK else UploadReasonCode.DUPLICATE,
                recordId = unresolvedId,
                reconstructedEpochSec = reconstructedEpochSec,
                trustScore = 0,
                trustLevel = TrustLevel.UNVERIFIED.label,
                trustReasons = listOf("çözülmemiş mini-beacon sighting (tam paket bekleniyor)"),
                flags = listOf("çözülmemiş_sighting")
            ) to ack
        }

        var sightingInconsistent = false
        if (obsPoint != null) {
            for (target in targetMessages) {
                if (target.latitude != null && target.longitude != null) {
                    val dist = GeoDistance.haversineMeters(
                        obsPoint.latitude, obsPoint.longitude,
                        target.latitude, target.longitude
                    )
                    if (dist > config.observerConsistencyThresholdMeters) {
                        sightingInconsistent = true
                    }
                }
            }
        }

        val sightingId = "sg-${UUID.nameUUIDFromBytes(dedupKey.toByteArray(Charsets.UTF_8))}"
        val stored = StoredSighting(
            id = sightingId,
            dedupKey = dedupKey,
            observerDeviceIdHex = observerIdHex,
            targetMessageIdHex = targetMsgIdHex,
            targetKisaIdHex = targetKisaIdHex,
            targetSeq = targetSeq,
            rssiAvgDbm = verified.rssiAvgDbm,
            rssiMaxDbm = verified.rssiMaxDbm,
            sampleCount = verified.rssiSampleCount,
            observerLat = obsPoint?.latitude,
            observerLon = obsPoint?.longitude,
            observationAgeMin = verified.observationAgeMinutes,
            receivedAtEpochSec = receivedEpochSec,
            reconstructedEpochSec = reconstructedEpochSec,
            inconsistentWithTarget = sightingInconsistent,
            rawBytes = rawBytes
        )

        val inserted = sightingRepo.insertIfAbsent(stored)

        // Hedef mesajların güven skorunu yeni bağımsız gözlemci / tutarsızlıkla yeniden hesapla
        if (inserted) {
            for (target in targetMessages) {
                val allSightings = sightingRepo.findForTarget(target.messageIdHex, target.kisaIdHex)
                val nowInconsistent = target.hasInconsistentSighting || checkSightingsConsistency(
                    target.latitude, target.longitude, allSightings
                )
                val updatedTrust = trustEngine.evaluate(
                    TrustScoreInput(
                        signatureValid = target.signatureValid,
                        isRegisteredDevice = !target.isUnregistered,
                        independentObserverIds = allSightings.map { it.observerDeviceIdHex }.toSet(),
                        hasInconsistentSighting = nowInconsistent,
                        isMockLocation = target.isMockLocation,
                        isAutoTriggered = target.isAutoTriggered,
                        ageMinutes = target.ageMinutes
                    )
                )
                messageRepo.updateTrustAndFlags(
                    id = target.id,
                    hasInconsistentSighting = nowInconsistent,
                    trustScore = updatedTrust.score,
                    trustLevel = updatedTrust.level.label,
                    trustReasons = updatedTrust.reasons
                )
            }
        }

        val flags = if (sightingInconsistent) listOf("tutarsız") else emptyList()
        val ack = issueSignedAck(sightingId, receivedEpochSec)
        return UploadRecordResult(
            index = index,
            status = if (inserted) "accepted" else "duplicate",
            reasonCode = if (inserted) UploadReasonCode.OK else UploadReasonCode.DUPLICATE,
            recordId = sightingId,
            reconstructedEpochSec = reconstructedEpochSec,
            flags = flags
        ) to ack
    }

    private fun checkSightingsConsistency(
        targetLat: Double?,
        targetLon: Double?,
        sightings: List<StoredSighting>
    ): Boolean {
        if (targetLat == null || targetLon == null) return false
        for (s in sightings) {
            if (s.observerLat != null && s.observerLon != null) {
                val dist = GeoDistance.haversineMeters(s.observerLat, s.observerLon, targetLat, targetLon)
                if (dist > config.observerConsistencyThresholdMeters) {
                    return true
                }
            }
        }
        return false
    }

    private fun issueSignedAck(targetId: String, nowEpochSec: Long): SignedAckDto {
        val ackId = "ack-${UUID.nameUUIDFromBytes("$targetId:$nowEpochSec".toByteArray(Charsets.UTF_8))}"
        val sig = ackSigner.signAck(ackId, targetId, nowEpochSec)
        val dto = SignedAckDto(
            ackId = ackId,
            targetId = targetId,
            issuedAtEpochSec = nowEpochSec,
            signatureB64 = Base64.getEncoder().encodeToString(sig)
        )
        ackRepo.save(dto)
        return dto
    }

    private fun rejected(index: Int, reasonCode: String): UploadRecordResult =
        UploadRecordResult(index = index, status = "rejected", reasonCode = reasonCode)
}
