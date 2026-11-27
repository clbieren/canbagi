package com.canbagi.server

import com.canbagi.server.auth.JwtTokenService
import com.canbagi.server.auth.OperatorPrincipal
import com.canbagi.server.clustering.IncidentAggregator
import com.canbagi.server.clustering.PointClusterer
import com.canbagi.server.clustering.PureKotlinDbscanClusterer
import com.canbagi.server.clustering.UnverifiedSignalAggregator
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.AckSigner
import com.canbagi.server.crypto.AesGcmKeyWrapper
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.KeyWrapper
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.AckListResponse
import com.canbagi.server.model.AuditLogEntry
import com.canbagi.server.model.DeviceRegisterRequest
import com.canbagi.server.model.DeviceRegisterResponse
import com.canbagi.server.model.ErrorResponse
import com.canbagi.server.model.IncidentListResponse
import com.canbagi.server.model.IncidentStatusUpdateRequest
import com.canbagi.server.model.IncidentStatusValues
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.UnverifiedSignalsResponse
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.ratelimit.InMemorySlidingWindowRateLimiter
import com.canbagi.server.ratelimit.RateLimiter
import com.canbagi.server.storage.AckRepository
import com.canbagi.server.storage.AuditLogRepository
import com.canbagi.server.storage.DeviceRepository
import com.canbagi.server.storage.InMemoryAckRepository
import com.canbagi.server.storage.InMemoryAuditLogRepository
import com.canbagi.server.storage.InMemoryDeviceRepository
import com.canbagi.server.storage.InMemoryIncidentStatusRepository
import com.canbagi.server.storage.InMemorySightingRepository
import com.canbagi.server.storage.InMemorySosMessageRepository
import com.canbagi.server.storage.InMemoryUnresolvedSightingRepository
import com.canbagi.server.storage.IncidentStatusRepository
import com.canbagi.server.storage.SightingRepository
import com.canbagi.server.storage.SosMessageRepository
import com.canbagi.server.storage.UnresolvedSightingRepository
import com.canbagi.server.validation.UploadValidationPipeline
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.principal
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.request.receiveStream
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPInputStream

private val log = LoggerFactory.getLogger("CanBagiServer")

class PayloadTooLargeException(message: String) : RuntimeException(message)

data class ServerDependencies(
    val config: ServerConfig = ServerConfig.testDefault(),
    val deviceRepo: DeviceRepository = InMemoryDeviceRepository(),
    val messageRepo: SosMessageRepository = InMemorySosMessageRepository(),
    val sightingRepo: SightingRepository = InMemorySightingRepository(),
    val unresolvedSightingRepo: UnresolvedSightingRepository = InMemoryUnresolvedSightingRepository(),
    val incidentStatusRepo: IncidentStatusRepository = InMemoryIncidentStatusRepository(),
    val ackRepo: AckRepository = InMemoryAckRepository(),
    val auditRepo: AuditLogRepository = InMemoryAuditLogRepository(),
    val keyWrapper: KeyWrapper = AesGcmKeyWrapper(ByteArray(32) { (0x33 + it).toByte() }),
    val ackSigner: AckSigner = EcdsaAckSigner(),
    val rateLimiter: RateLimiter = InMemorySlidingWindowRateLimiter(),
    val clusterer: PointClusterer = PureKotlinDbscanClusterer(),
    val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L }
)

private val apiJson = Json {
    ignoreUnknownKeys = false
    encodeDefaults = true
    isLenient = false
}

fun Application.canBagiModule(deps: ServerDependencies = ServerDependencies()) {
    val config = deps.config
    // Faz 3.1 A5: Eksik/zayıf sır veya prod'da ALLOW_INSECURE_HTTP_TEST varsa sunucu BAŞLAMAZ!
    config.validateStartup()

    val jwtService = JwtTokenService(config, clockMs = { deps.clockEpochSec() * 1000L })
    val pipeline = UploadValidationPipeline(
        config = config,
        deviceRepo = deps.deviceRepo,
        messageRepo = deps.messageRepo,
        sightingRepo = deps.sightingRepo,
        ackRepo = deps.ackRepo,
        keyWrapper = deps.keyWrapper,
        ackSigner = deps.ackSigner,
        rateLimiter = deps.rateLimiter,
        unresolvedSightingRepo = deps.unresolvedSightingRepo,
        clockEpochSec = deps.clockEpochSec
    )
    val aggregator = IncidentAggregator(deps.clusterer, config.clusteringConfig)
    val unverifiedAggregator = UnverifiedSignalAggregator(config.clusteringConfig)
    val csprng = SecureRandom()

    install(ContentNegotiation) {
        json(apiJson)
    }

    install(StatusPages) {
        exception<PayloadTooLargeException> { call, _ ->
            call.respond(
                HttpStatusCode.PayloadTooLarge,
                ErrorResponse("ERR_PAYLOAD_TOO_LARGE", "İstek veya açılmış gövde boyut sınırını aşıyor")
            )
        }
        exception<SerializationException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("ERR_BAD_REQUEST", "Geçersiz JSON gövdesi")
            )
        }
        exception<IllegalArgumentException> { call, _ ->
            call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("ERR_BAD_REQUEST", "Geçersiz istek parametresi")
            )
        }
        exception<Throwable> { call, cause ->
            // Günlüğe yalnızca hata sınıfı yazılır; ham istek gövdesi veya koordinat ASLA yazılmaz
            log.error("Unhandled server error: {}", cause.javaClass.simpleName)
            call.respond(
                HttpStatusCode.InternalServerError,
                ErrorResponse("ERR_INTERNAL", "Sunucu hatası")
            )
        }
    }

    install(Authentication) {
        jwt("panel-jwt") {
            verifier(jwtService.verifier)
            validate { cred ->
                val rawHeader = request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")?.trim()
                    ?: return@validate null
                try {
                    jwtService.verifyStrict(rawHeader)
                } catch (_: Exception) {
                    return@validate null
                }
                val sub = cred.payload.subject ?: return@validate null
                val roleStr = cred.payload.getClaim("role").asString() ?: return@validate null
                val role = OperatorRole.fromString(roleStr) ?: return@validate null
                val totp = cred.payload.getClaim("totp_verified").asBoolean() ?: false
                OperatorPrincipal(userId = sub, role = role, totpVerified = totp)
            }
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ErrorResponse("ERR_UNAUTHORIZED", "Geçerli JWT oturumu gerekli")
                )
            }
        }
    }

    routing {
        get("/health") {
            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        route("/v1") {
            // B1: POST /v1/devices/register
            post("/devices/register") {
                val isTls = call.request.origin.scheme.equals("https", ignoreCase = true) ||
                    call.request.header("X-Forwarded-Proto").equals("https", ignoreCase = true)
                if (!isTls && !config.allowInsecureHttpTest) {
                    call.respond(
                        HttpStatusCode.Forbidden,
                        ErrorResponse("ERR_TLS_REQUIRED", "Cihaz kaydı için TLS (HTTPS) zorunludur")
                    )
                    return@post
                }

                val clientIp = call.clientIp()
                val now = deps.clockEpochSec()
                // Faz 3.1 A3: Toplu kayıt patlaması uyarı kaydı + IP ve genel hız sınırı
                if (!deps.rateLimiter.tryAcquire("reg:burst", config.rateLimitConfig.registrationBurstWarningPerMinute, now)) {
                    log.warn("REGISTRATION_BURST_WARNING: threshold={} exceeded", config.rateLimitConfig.registrationBurstWarningPerMinute)
                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = "system",
                            actorRole = "system",
                            action = "REGISTRATION_BURST_WARNING",
                            targetId = "register",
                            details = "threshold=${config.rateLimitConfig.registrationBurstWarningPerMinute}",
                            ipAddress = clientIp,
                            createdAtEpochSec = now
                        )
                    )
                }
                if (!deps.rateLimiter.tryAcquire("reg:ip:$clientIp", config.rateLimitConfig.maxRegistrationsPerIpPerMinute, now) ||
                    !deps.rateLimiter.tryAcquire("reg:global", config.rateLimitConfig.maxRegistrationsGlobalPerMinute, now)
                ) {
                    call.respond(
                        HttpStatusCode.TooManyRequests,
                        ErrorResponse("ERR_RATE_LIMITED", "Kayıt hız sınırı aşıldı")
                    )
                    return@post
                }

                val req = call.receive<DeviceRegisterRequest>()
                if (req.platform.isBlank() || req.platform.length > 32 || req.appVersion.isBlank() || req.appVersion.length > 32) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("ERR_BAD_REQUEST", "Geçersiz platform veya uygulama sürümü")
                    )
                    return@post
                }
                if (!Regex("^[0-9a-fA-F]{16}$").matches(req.deviceIdHex)) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("ERR_INVALID_DEVICE_KEY", "Geçersiz device_id biçimi")
                    )
                    return@post
                }

                val pubBytes = try {
                    Base64.getDecoder().decode(req.publicKeyB64)
                } catch (_: IllegalArgumentException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("ERR_INVALID_DEVICE_KEY", "Geçersiz açık anahtar kodlaması")
                    )
                    return@post
                }

                val parsed = try {
                    P256KeyUtils.parsePublicKey(pubBytes)
                } catch (_: Exception) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("ERR_INVALID_DEVICE_KEY", "Geçersiz P-256 açık anahtarı")
                    )
                    return@post
                }

                val spkiIdHex = HexUtils.toHex(parsed.deviceIdFromSpki)
                val compIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed)
                val claimedHex = req.deviceIdHex.lowercase()
                if (claimedHex != spkiIdHex && claimedHex != compIdHex) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("ERR_INVALID_DEVICE_KEY", "device_id açık anahtarla uyuşmuyor")
                    )
                    return@post
                }

                val kCihaz = ByteArray(32).also { csprng.nextBytes(it) }
                val wrapped = deps.keyWrapper.wrap(kCihaz)
                val reg = RegisteredDevice(
                    deviceIdHex = spkiIdHex,
                    altDeviceIdHex = if (compIdHex != spkiIdHex) compIdHex else null,
                    publicKeyX509 = parsed.x509Spki,
                    publicKeyCompressed33 = parsed.compressed33,
                    wrappedKCihaz = wrapped,
                    keyVersion = deps.keyWrapper.keyVersion,
                    platform = req.platform.trim(),
                    appVersion = req.appVersion.trim(),
                    registeredAtEpochSec = now
                )
                deps.deviceRepo.save(reg)
                log.info("Device registered: idPrefix={} platform={}", spkiIdHex.take(6), reg.platform)

                call.respond(
                    HttpStatusCode.Created,
                    DeviceRegisterResponse(
                        deviceIdHex = claimedHex,
                        kCihazB64 = Base64.getEncoder().encodeToString(kCihaz),
                        registeredAtEpochSec = now
                    )
                )
            }

            // B1: POST /v1/uploads (gzip destekli, gzip bombası korumalı)
            post("/uploads") {
                val encoding = call.request.header(HttpHeaders.ContentEncoding)?.lowercase()
                val rawBodyBytes = readBoundedStream(call.receiveStream(), config.maxEnvelopeCompressedBytes)
                val jsonBytes = if (encoding == "gzip") {
                    decompressBoundedGzip(rawBodyBytes, config.maxEnvelopeDecompressedBytes)
                } else {
                    if (rawBodyBytes.size > config.maxEnvelopeDecompressedBytes) {
                        throw PayloadTooLargeException("Zarf boyut sınırı aşıldı")
                    }
                    rawBodyBytes
                }

                val envelope = apiJson.decodeFromString(
                    UploadEnvelopeRequest.serializer(),
                    jsonBytes.toString(Charsets.UTF_8)
                )
                if (envelope.records.isEmpty()) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("ERR_BAD_REQUEST", "En az 1 kayıt gönderilmelidir")
                    )
                    return@post
                }
                if (envelope.records.size > config.maxRecordsPerEnvelope) {
                    call.respond(
                        HttpStatusCode.PayloadTooLarge,
                        ErrorResponse("ERR_PAYLOAD_TOO_LARGE", "Zarf kayıt sayısı sınırı aşıldı")
                    )
                    return@post
                }

                val response = pipeline.processEnvelope(envelope)
                log.info(
                    "Upload processed: records={} accepted={} rejected={}",
                    response.results.size,
                    response.results.count { it.status == "accepted" },
                    response.results.count { it.status == "rejected" }
                )
                call.respond(HttpStatusCode.OK, response)
            }

            // B1: GET /v1/acks?since=
            get("/acks") {
                val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
                val acks = deps.ackRepo.findSince(since)
                call.respond(
                    HttpStatusCode.OK,
                    AckListResponse(
                        serverPublicKeyB64 = Base64.getEncoder().encodeToString(deps.ackSigner.publicKeyX509()),
                        acks = acks
                    )
                )
            }

            // B1: Panel uç noktaları (JWT + RBAC + Denetim İzi)
            authenticate("panel-jwt") {
                get("/unverified-signals") {
                    val principal = call.principal<OperatorPrincipal>()!!
                    val signals = unverifiedAggregator.buildCandidates(deps.unresolvedSightingRepo.findAllUnresolved())
                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = principal.userId,
                            actorRole = principal.role.value,
                            action = "LIST_UNVERIFIED_SIGNALS",
                            targetId = "all",
                            details = "count=${signals.size}",
                            ipAddress = call.clientIp(),
                            createdAtEpochSec = deps.clockEpochSec()
                        )
                    )
                    call.respond(HttpStatusCode.OK, UnverifiedSignalsResponse(signals))
                }

                get("/incidents") {
                    val principal = call.principal<OperatorPrincipal>()!!
                    val statusFilter = call.request.queryParameters["status"]
                    val all = aggregator.buildIncidents(
                        deps.messageRepo.findAll(),
                        deps.sightingRepo.findAll(),
                        deps.incidentStatusRepo
                    )
                    val filtered = if (statusFilter != null) {
                        all.filter { it.incident.status == statusFilter }
                    } else {
                        all
                    }
                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = principal.userId,
                            actorRole = principal.role.value,
                            action = "LIST_INCIDENTS",
                            targetId = "all",
                            details = "count=${filtered.size}",
                            ipAddress = call.clientIp(),
                            createdAtEpochSec = deps.clockEpochSec()
                        )
                    )
                    call.respond(HttpStatusCode.OK, IncidentListResponse(filtered.map { it.incident }))
                }

                get("/incidents/{id}") {
                    val principal = call.principal<OperatorPrincipal>()!!
                    val id = call.parameters["id"] ?: ""
                    val found = aggregator.buildIncidents(
                        deps.messageRepo.findAll(),
                        deps.sightingRepo.findAll(),
                        deps.incidentStatusRepo
                    ).firstOrNull { it.incident.incidentId == id }

                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = principal.userId,
                            actorRole = principal.role.value,
                            action = "GET_INCIDENT",
                            targetId = id,
                            details = if (found != null) "found=true" else "found=false",
                            ipAddress = call.clientIp(),
                            createdAtEpochSec = deps.clockEpochSec()
                        )
                    )

                    if (found == null) {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ErrorResponse("ERR_NOT_FOUND", "Olay bulunamadı")
                        )
                        return@get
                    }
                    call.respond(HttpStatusCode.OK, found)
                }

                post("/incidents/{id}/status") {
                    val principal = call.principal<OperatorPrincipal>()!!
                    val id = call.parameters["id"] ?: ""

                    // RBAC: viewer durum değiştiremez! Yalnızca operator veya admin
                    if (principal.role != OperatorRole.OPERATOR && principal.role != OperatorRole.ADMIN) {
                        deps.auditRepo.append(
                            AuditLogEntry(
                                id = UUID.randomUUID().toString(),
                                actorId = principal.userId,
                                actorRole = principal.role.value,
                                action = "UPDATE_INCIDENT_STATUS_DENIED",
                                targetId = id,
                                details = "reason=insufficient_role",
                                ipAddress = call.clientIp(),
                                createdAtEpochSec = deps.clockEpochSec()
                            )
                        )
                        call.respond(
                            HttpStatusCode.Forbidden,
                            ErrorResponse("ERR_FORBIDDEN", "Bu işlem için operator veya admin rolü gerekir")
                        )
                        return@post
                    }

                    if (config.require2faForMutations && !principal.totpVerified) {
                        call.respond(
                            HttpStatusCode.Forbidden,
                            ErrorResponse("ERR_FORBIDDEN", "2FA doğrulaması gerekli")
                        )
                        return@post
                    }

                    val req = call.receive<IncidentStatusUpdateRequest>()
                    if (req.status !in IncidentStatusValues.ALLOWED) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            ErrorResponse("ERR_BAD_REQUEST", "Geçersiz olay durumu")
                        )
                        return@post
                    }

                    val all = aggregator.buildIncidents(
                        deps.messageRepo.findAll(),
                        deps.sightingRepo.findAll(),
                        deps.incidentStatusRepo
                    )
                    if (all.none { it.incident.incidentId == id }) {
                        call.respond(
                            HttpStatusCode.NotFound,
                            ErrorResponse("ERR_NOT_FOUND", "Olay bulunamadı")
                        )
                        return@post
                    }

                    val now = deps.clockEpochSec()
                    deps.incidentStatusRepo.setStatus(id, req.status, now)
                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = principal.userId,
                            actorRole = principal.role.value,
                            action = "UPDATE_INCIDENT_STATUS",
                            targetId = id,
                            details = "new_status=${req.status}",
                            ipAddress = call.clientIp(),
                            createdAtEpochSec = now
                        )
                    )

                    val updated = aggregator.buildIncidents(
                        deps.messageRepo.findAll(),
                        deps.sightingRepo.findAll(),
                        deps.incidentStatusRepo
                    ).first { it.incident.incidentId == id }
                    call.respond(HttpStatusCode.OK, updated.incident)
                }
            }
        }
    }
}

private fun ApplicationCall.clientIp(): String =
    request.header("X-Forwarded-For")?.substringBefore(",")?.trim()?.take(64)
        ?: request.origin.remoteHost

internal fun readBoundedStream(input: InputStream, maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val read = input.read(buf)
        if (read == -1) break
        total += read
        if (total > maxBytes) {
            throw PayloadTooLargeException("Akış boyut sınırı aşıldı ($maxBytes B)")
        }
        out.write(buf, 0, read)
    }
    return out.toByteArray()
}

internal fun decompressBoundedGzip(compressed: ByteArray, maxDecompressedBytes: Int): ByteArray {
    return try {
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gz ->
            readBoundedStream(gz, maxDecompressedBytes)
        }
    } catch (e: PayloadTooLargeException) {
        throw e
    } catch (_: Exception) {
        throw IllegalArgumentException("Bozuk gzip akışı")
    }
}
