package com.canbagi.server

import com.canbagi.server.auth.ActiveSession
import com.canbagi.server.auth.Argon2PasswordHasher
import com.canbagi.server.auth.InMemoryOperatorUserRepository
import com.canbagi.server.auth.JwtTokenService
import com.canbagi.server.auth.OperatorPrincipal
import com.canbagi.server.auth.OperatorUserRepository
import com.canbagi.server.auth.SessionAndLockoutManager
import com.canbagi.server.auth.TotpService
import com.canbagi.server.clustering.IncidentAggregator
import com.canbagi.server.clustering.PointClusterer
import com.canbagi.server.clustering.PureKotlinDbscanClusterer
import com.canbagi.server.clustering.UnverifiedSignalAggregator
import com.canbagi.server.config.AppEnv
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.AckSigner
import com.canbagi.server.crypto.AesGcmKeyWrapper
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.KeyWrapper
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.AckListResponse
import com.canbagi.server.model.AuditListResponse
import com.canbagi.server.model.AuditLogEntry
import com.canbagi.server.model.AuditLogItemDto
import com.canbagi.server.model.AuthSessionResponse
import com.canbagi.server.model.DeviceRegisterRequest
import com.canbagi.server.model.DeviceRegisterResponse
import com.canbagi.server.model.ErrorResponse
import com.canbagi.server.model.IncidentListResponse
import com.canbagi.server.model.IncidentStatusUpdateRequest
import com.canbagi.server.model.IncidentStatusValues
import com.canbagi.server.model.LoginRequest
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.SystemHealthResponse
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
import com.canbagi.server.stream.IncidentStreamEvent
import com.canbagi.server.stream.SseEventBus
import com.canbagi.server.validation.UploadValidationPipeline
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.request.receiveStream
import io.ktor.server.response.cacheControl
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondTextWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream

private val log = LoggerFactory.getLogger("CanBagiServer")

class PayloadTooLargeException(message: String) : RuntimeException(message)

data class ResolvedAuth(
    val principal: OperatorPrincipal,
    val cookieSession: ActiveSession? = null
)

data class ServerDependencies(
    val config: ServerConfig = ServerConfig.testDefault(),
    val deviceRepo: DeviceRepository = InMemoryDeviceRepository(),
    val messageRepo: SosMessageRepository = InMemorySosMessageRepository(),
    val sightingRepo: SightingRepository = InMemorySightingRepository(),
    val unresolvedSightingRepo: UnresolvedSightingRepository = InMemoryUnresolvedSightingRepository(),
    val incidentStatusRepo: IncidentStatusRepository = InMemoryIncidentStatusRepository(),
    val ackRepo: AckRepository = InMemoryAckRepository(),
    val auditRepo: AuditLogRepository = InMemoryAuditLogRepository(),
    val userRepo: OperatorUserRepository = InMemoryOperatorUserRepository(),
    val sessionManager: SessionAndLockoutManager = SessionAndLockoutManager(),
    val totpService: TotpService = TotpService(),
    val sseBus: SseEventBus = SseEventBus(),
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

const val SESSION_COOKIE_NAME = "canbagi_session"
const val REFRESH_COOKIE_NAME = "canbagi_refresh"
const val CSRF_HEADER_NAME = "X-CSRF-Token"

private const val STRICT_CSP =
    "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; " +
        "img-src 'self' data: blob: https://tile.openstreetmap.org https://*.tile.openstreetmap.org; " +
        "connect-src 'self' https://tile.openstreetmap.org https://*.tile.openstreetmap.org; " +
        "frame-ancestors 'none'; base-uri 'self'; form-action 'self'"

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
    val lastUploadEpoch = AtomicLong(0L)

    install(ContentNegotiation) {
        json(apiJson)
    }

    // Faz 4 B5: Sıkı güvenlik başlıkları (CSP, nosniff, frame-ancestors none, referrer policy)
    intercept(ApplicationCallPipeline.Plugins) {
        call.response.header("Content-Security-Policy", STRICT_CSP)
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header("X-Frame-Options", "DENY")
        call.response.header("Referrer-Policy", "no-referrer")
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
            log.error("Unhandled server error: {}", cause.javaClass.simpleName)
            call.respond(
                HttpStatusCode.InternalServerError,
                ErrorResponse("ERR_INTERNAL", "Sunucu hatası")
            )
        }
    }

    fun resolveAuth(call: ApplicationCall): ResolvedAuth? {
        // 1) HttpOnly oturum çerezi
        val sessionId = call.request.cookies[SESSION_COOKIE_NAME]
        val activeSession = deps.sessionManager.validateSession(sessionId)
        if (activeSession != null) {
            return ResolvedAuth(
                principal = OperatorPrincipal(activeSession.userId, activeSession.role, totpVerified = true),
                cookieSession = activeSession
            )
        }
        // 2) Bearer JWT (strict alg=HS256, exp, nbf)
        val authHeader = call.request.header(HttpHeaders.Authorization) ?: return null
        if (!authHeader.startsWith("Bearer ")) return null
        val token = authHeader.removePrefix("Bearer ").trim()
        return try {
            val decoded = jwtService.verifyStrict(token)
            val sub = decoded.subject ?: return null
            val role = OperatorRole.fromString(decoded.getClaim("role").asString() ?: "") ?: return null
            val totp = decoded.getClaim("totp_verified").asBoolean() ?: false
            ResolvedAuth(OperatorPrincipal(sub, role, totp), cookieSession = null)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun requireAuth(call: ApplicationCall, requireCsrfOnCookie: Boolean = false): ResolvedAuth? {
        val resolved = resolveAuth(call)
        if (resolved == null) {
            call.respond(HttpStatusCode.Unauthorized, ErrorResponse("ERR_UNAUTHORIZED", "Geçerli oturum gerekli"))
            return null
        }
        if (requireCsrfOnCookie && resolved.cookieSession != null) {
            val headerCsrf = call.request.header(CSRF_HEADER_NAME)
            if (headerCsrf.isNullOrBlank() || headerCsrf != resolved.cookieSession.csrfToken) {
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("ERR_CSRF_INVALID", "Geçersiz CSRF jetonu"))
                return null
            }
        }
        return resolved
    }

    fun setSessionCookies(call: ApplicationCall, session: ActiveSession) {
        val secureCookie = config.appEnv == AppEnv.PROD || !config.allowInsecureHttpTest
        call.response.cookies.append(
            Cookie(
                name = SESSION_COOKIE_NAME,
                value = session.sessionId,
                httpOnly = true,
                secure = secureCookie,
                path = "/",
                extensions = mapOf("SameSite" to "Strict")
            )
        )
        call.response.cookies.append(
            Cookie(
                name = REFRESH_COOKIE_NAME,
                value = session.refreshToken,
                httpOnly = true,
                secure = secureCookie,
                path = "/v1/auth",
                extensions = mapOf("SameSite" to "Strict")
            )
        )
    }

    fun clearSessionCookies(call: ApplicationCall) {
        call.response.cookies.append(Cookie(name = SESSION_COOKIE_NAME, value = "", maxAge = 0, path = "/", httpOnly = true))
        call.response.cookies.append(Cookie(name = REFRESH_COOKIE_NAME, value = "", maxAge = 0, path = "/v1/auth", httpOnly = true))
    }

    routing {
        get("/health") {
            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        route("/v1") {
            // Faz 4 B0: Sistem sağlığı
            get("/system/health") {
                val last = lastUploadEpoch.get().let { if (it == 0L) null else it }
                call.respond(
                    HttpStatusCode.OK,
                    SystemHealthResponse(
                        status = "ok",
                        version = "0.4.0-faz4",
                        lastUploadEpochSec = last,
                        activeSseClients = deps.sseBus.activeClientCount()
                    )
                )
            }

            // Faz 4 B0: Kimlik doğrulama (Argon2id + RFC 6238 TOTP + HttpOnly SameSite=Strict çerez + CSRF)
            route("/auth") {
                post("/login") {
                    val clientIp = call.clientIp()
                    val now = deps.clockEpochSec()
                    if (!deps.rateLimiter.tryAcquire("login:ip:$clientIp", config.rateLimitConfig.maxLoginAttemptsPerIpPerMinute, now)) {
                        call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("ERR_RATE_LIMITED", "Çok fazla giriş denemesi"))
                        return@post
                    }

                    val req = call.receive<LoginRequest>()
                    val lockKey = "user:${req.username.trim().lowercase()}"
                    if (deps.sessionManager.isLockedOut(lockKey)) {
                        call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("ERR_RATE_LIMITED", "Hesap geçici olarak kilitlendi"))
                        return@post
                    }

                    val user = deps.userRepo.findByUsername(req.username.trim())
                    val passwordOk = user != null && Argon2PasswordHasher.verify(req.password, user.passwordHash)
                    val totpOk = user != null && passwordOk && deps.totpService.verifyCode(user.totpSecret, req.totpCode.trim())

                    if (user == null || !passwordOk || !totpOk) {
                        deps.sessionManager.recordFailedLogin(lockKey)
                        deps.auditRepo.append(
                            AuditLogEntry(
                                id = UUID.randomUUID().toString(),
                                actorId = req.username.trim().take(32).ifBlank { "unknown" },
                                actorRole = "anonymous",
                                action = "AUTH_LOGIN_FAILED",
                                targetId = "auth",
                                details = "authentication_failed",
                                ipAddress = clientIp,
                                createdAtEpochSec = now
                            )
                        )
                        // Ayrıntı sızdırmayan genel hata mesajı
                        call.respond(HttpStatusCode.Unauthorized, ErrorResponse("ERR_UNAUTHORIZED", "Kimlik doğrulama başarısız"))
                        return@post
                    }

                    deps.sessionManager.clearFailedLogins(lockKey)
                    val session = deps.sessionManager.createSession(user)
                    setSessionCookies(call, session)
                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = user.userId,
                            actorRole = user.role.value,
                            action = "AUTH_LOGIN_SUCCESS",
                            targetId = "auth",
                            details = "totp_verified=true",
                            ipAddress = clientIp,
                            createdAtEpochSec = now
                        )
                    )
                    call.respond(
                        HttpStatusCode.OK,
                        AuthSessionResponse(
                            userId = user.userId,
                            username = user.username,
                            role = user.role.value,
                            csrfToken = session.csrfToken,
                            expiresAtEpochSec = session.expiresAtEpochSec
                        )
                    )
                }

                post("/refresh") {
                    val refreshCookie = call.request.cookies[REFRESH_COOKIE_NAME]
                    val currentSession = deps.sessionManager.validateSession(call.request.cookies[SESSION_COOKIE_NAME])
                    val headerCsrf = call.request.header(CSRF_HEADER_NAME)
                    if (currentSession != null && (headerCsrf.isNullOrBlank() || headerCsrf != currentSession.csrfToken)) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponse("ERR_CSRF_INVALID", "Geçersiz CSRF jetonu"))
                        return@post
                    }
                    val renewed = deps.sessionManager.refreshSession(refreshCookie)
                    if (renewed == null) {
                        clearSessionCookies(call)
                        call.respond(HttpStatusCode.Unauthorized, ErrorResponse("ERR_UNAUTHORIZED", "Oturum yenilenemedi"))
                        return@post
                    }
                    setSessionCookies(call, renewed)
                    call.respond(
                        HttpStatusCode.OK,
                        AuthSessionResponse(
                            userId = renewed.userId,
                            username = renewed.username,
                            role = renewed.role.value,
                            csrfToken = renewed.csrfToken,
                            expiresAtEpochSec = renewed.expiresAtEpochSec
                        )
                    )
                }

                post("/logout") {
                    val auth = requireAuth(call, requireCsrfOnCookie = true) ?: return@post
                    auth.cookieSession?.let { deps.sessionManager.revokeSession(it.sessionId) }
                    clearSessionCookies(call)
                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = auth.principal.userId,
                            actorRole = auth.principal.role.value,
                            action = "AUTH_LOGOUT",
                            targetId = "auth",
                            details = "session_revoked",
                            ipAddress = call.clientIp(),
                            createdAtEpochSec = deps.clockEpochSec()
                        )
                    )
                    call.respond(HttpStatusCode.OK, mapOf("status" to "logged_out"))
                }

                get("/me") {
                    val auth = requireAuth(call) ?: return@get
                    val session = auth.cookieSession
                    call.respond(
                        HttpStatusCode.OK,
                        AuthSessionResponse(
                            userId = auth.principal.userId,
                            username = session?.username ?: auth.principal.userId,
                            role = auth.principal.role.value,
                            csrfToken = session?.csrfToken ?: "",
                            expiresAtEpochSec = session?.expiresAtEpochSec ?: (deps.clockEpochSec() + 3600L)
                        )
                    )
                }
            }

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
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_BAD_REQUEST", "Geçersiz platform veya uygulama sürümü"))
                    return@post
                }
                if (!Regex("^[0-9a-fA-F]{16}$").matches(req.deviceIdHex)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_INVALID_DEVICE_KEY", "Geçersiz device_id biçimi"))
                    return@post
                }

                val pubBytes = try {
                    Base64.getDecoder().decode(req.publicKeyB64)
                } catch (_: IllegalArgumentException) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_INVALID_DEVICE_KEY", "Geçersiz açık anahtar kodlaması"))
                    return@post
                }

                val parsed = try {
                    P256KeyUtils.parsePublicKey(pubBytes)
                } catch (_: Exception) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_INVALID_DEVICE_KEY", "Geçersiz P-256 açık anahtarı"))
                    return@post
                }

                val spkiIdHex = HexUtils.toHex(parsed.deviceIdFromSpki)
                val compIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed)
                val claimedHex = req.deviceIdHex.lowercase()
                if (claimedHex != spkiIdHex && claimedHex != compIdHex) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_INVALID_DEVICE_KEY", "device_id açık anahtarla uyuşmuyor"))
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

            // B1: POST /v1/uploads
            post("/uploads") {
                val encoding = call.request.header(HttpHeaders.ContentEncoding)?.lowercase()
                val rawBodyBytes = withContext(Dispatchers.IO) {
                    readBoundedStream(call.receiveStream(), config.maxEnvelopeCompressedBytes)
                }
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
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_BAD_REQUEST", "En az 1 kayıt gönderilmelidir"))
                    return@post
                }
                if (envelope.records.size > config.maxRecordsPerEnvelope) {
                    call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("ERR_PAYLOAD_TOO_LARGE", "Zarf kayıt sayısı sınırı aşıldı"))
                    return@post
                }

                val response = pipeline.processEnvelope(envelope)
                val now = deps.clockEpochSec()
                if (response.results.any { it.status == "accepted" }) {
                    lastUploadEpoch.set(now)
                    // Kabul edilen kayıtlar için SSE olay bildirimi yayınla
                    val currentIncidents = aggregator.buildIncidents(
                        deps.messageRepo.findAll(),
                        deps.sightingRepo.findAll(),
                        deps.incidentStatusRepo
                    )
                    for (inc in currentIncidents) {
                        val evType = if (inc.incident.status == "kapatıldı") "incident_closed" else "incident_updated"
                        deps.sseBus.publish(
                            IncidentStreamEvent(
                                eventType = evType,
                                incidentId = inc.incident.incidentId,
                                status = inc.incident.status,
                                timestampEpochSec = now,
                                approxLat = inc.incident.approxLat,
                                approxLon = inc.incident.approxLon
                            )
                        )
                    }
                }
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

            // Faz 4 B0: GET /v1/stream (SSE — yetkili oturum gerekli, ?since= ile kaçırılan olaylar)
            get("/stream") {
                val auth = requireAuth(call) ?: return@get
                val since = call.request.queryParameters["since"]?.toLongOrNull()
                val snapshotOnly = call.request.queryParameters["once"] == "true"

                call.response.cacheControl(CacheControl.NoCache(null))
                deps.sseBus.onClientConnected()
                try {
                    call.respondTextWriter(contentType = ContentType.Text.EventStream) {
                        write("event: connected\ndata: {\"role\":\"${auth.principal.role.value}\"}\n\n")
                        flush()

                        if (since != null) {
                            for (ev in deps.sseBus.eventsSince(since)) {
                                val safeEv = ev.redactForRole(auth.principal.role)
                                val payload = apiJson.encodeToString(IncidentStreamEvent.serializer(), safeEv)
                                write("event: ${safeEv.eventType}\ndata: $payload\n\n")
                            }
                            flush()
                        }

                        if (!snapshotOnly) {
                            // Canlı olayları dinle (test/bağlantı güvenliği için zaman aşımı kontrollü)
                            withTimeoutOrNull(30_000L) {
                                deps.sseBus.flow.collect { ev ->
                                    val safeEv = ev.redactForRole(auth.principal.role)
                                    val payload = apiJson.encodeToString(IncidentStreamEvent.serializer(), safeEv)
                                    write("event: ${safeEv.eventType}\ndata: $payload\n\n")
                                    flush()
                                }
                            }
                        }
                    }
                } finally {
                    deps.sseBus.onClientDisconnected()
                }
            }

            // Faz 4 B0: GET /v1/audit (YALNIZ ADMIN, sayfalı ve filtreli)
            get("/audit") {
                val auth = requireAuth(call) ?: return@get
                if (auth.principal.role != OperatorRole.ADMIN) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponse("ERR_FORBIDDEN", "Denetim kayıtları yalnızca admin rolüne açıktır"))
                    return@get
                }
                val actionFilter = call.request.queryParameters["action"]?.takeIf { it.isNotBlank() }
                val actorFilter = call.request.queryParameters["actor_id"]?.takeIf { it.isNotBlank() }
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 50).coerceIn(1, 200)
                val offset = (call.request.queryParameters["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)

                val all = deps.auditRepo.findAll()
                    .filter { e ->
                        (actionFilter == null || e.action.equals(actionFilter, ignoreCase = true)) &&
                            (actorFilter == null || e.actorId.equals(actorFilter, ignoreCase = true))
                    }
                    .sortedByDescending { it.createdAtEpochSec }

                val page = all.drop(offset).take(limit).map { e ->
                    AuditLogItemDto(
                        id = e.id,
                        actorId = e.actorId,
                        actorRole = e.actorRole,
                        action = e.action,
                        targetId = e.targetId,
                        details = e.details,
                        ipAddress = e.ipAddress,
                        createdAtEpochSec = e.createdAtEpochSec
                    )
                }
                call.respond(HttpStatusCode.OK, AuditListResponse(items = page, total = all.size))
            }

            // A4: GET /v1/unverified-signals
            get("/unverified-signals") {
                val auth = requireAuth(call) ?: return@get
                val signals = unverifiedAggregator.buildCandidates(deps.unresolvedSightingRepo.findAllUnresolved())
                deps.auditRepo.append(
                    AuditLogEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = auth.principal.userId,
                        actorRole = auth.principal.role.value,
                        action = "LIST_UNVERIFIED_SIGNALS",
                        targetId = "all",
                        details = "count=${signals.size}",
                        ipAddress = call.clientIp(),
                        createdAtEpochSec = deps.clockEpochSec()
                    )
                )
                call.respond(HttpStatusCode.OK, UnverifiedSignalsResponse(signals))
            }

            // B1 + Faz 4 B0: GET /v1/incidents (filtre + sayfalama + sıralama; varsayılan en yeni güncelleme)
            get("/incidents") {
                val auth = requireAuth(call) ?: return@get
                val statusFilter = call.request.queryParameters["status"]?.takeIf { it.isNotBlank() }
                val trustFilter = call.request.queryParameters["trust_level"]?.takeIf { it.isNotBlank() }
                val sinceFilter = call.request.queryParameters["since"]?.toLongOrNull()
                val untilFilter = call.request.queryParameters["until"]?.toLongOrNull()
                val triggerFilter = call.request.queryParameters["trigger"]?.lowercase()?.takeIf { it.isNotBlank() }
                val bboxParts = call.request.queryParameters["bbox"]?.split(",")?.mapNotNull { it.toDoubleOrNull() }
                val sort = call.request.queryParameters["sort"] ?: "newest_update"
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 100).coerceIn(1, config.maxPageLimit)
                val offset = (call.request.queryParameters["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)

                val all = aggregator.buildIncidents(
                    deps.messageRepo.findAll(),
                    deps.sightingRepo.findAll(),
                    deps.incidentStatusRepo
                ).map { it.incident }

                val filtered = all.filter { inc ->
                    (statusFilter == null || inc.status == statusFilter) &&
                        (trustFilter == null || inc.trustLevel == trustFilter) &&
                        (sinceFilter == null || inc.newestSignalEpochSec >= sinceFilter) &&
                        (untilFilter == null || inc.oldestSignalEpochSec <= untilFilter) &&
                        (triggerFilter == null || (triggerFilter == "auto" && inc.isAutoTriggered) || (triggerFilter == "manual" && !inc.isAutoTriggered)) &&
                        (bboxParts == null || bboxParts.size != 4 || (
                            inc.approxLon != null && inc.approxLat != null &&
                                inc.approxLon >= bboxParts[0] && inc.approxLat >= bboxParts[1] &&
                                inc.approxLon <= bboxParts[2] && inc.approxLat <= bboxParts[3]
                            ))
                }

                // Varsayılan sıralama: en yeni güncelleme (güven skoruna göre otomatik SIRALAMA varsayılan DEĞİL!)
                val sorted = when (sort) {
                    "oldest_signal" -> filtered.sortedBy { it.oldestSignalEpochSec }
                    else -> filtered.sortedByDescending { it.newestSignalEpochSec }
                }
                val page = sorted.drop(offset).take(limit)

                deps.auditRepo.append(
                    AuditLogEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = auth.principal.userId,
                        actorRole = auth.principal.role.value,
                        action = "LIST_INCIDENTS",
                        targetId = "all",
                        details = "count=${page.size}",
                        ipAddress = call.clientIp(),
                        createdAtEpochSec = deps.clockEpochSec()
                    )
                )
                call.respond(HttpStatusCode.OK, IncidentListResponse(incidents = page, total = sorted.size))
            }

            get("/incidents/{id}") {
                val auth = requireAuth(call) ?: return@get
                val id = call.parameters["id"] ?: ""
                val found = aggregator.buildIncidents(
                    deps.messageRepo.findAll(),
                    deps.sightingRepo.findAll(),
                    deps.incidentStatusRepo
                ).firstOrNull { it.incident.incidentId == id }

                deps.auditRepo.append(
                    AuditLogEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = auth.principal.userId,
                        actorRole = auth.principal.role.value,
                        action = "GET_INCIDENT",
                        targetId = id,
                        details = if (found != null) "found=true" else "found=false",
                        ipAddress = call.clientIp(),
                        createdAtEpochSec = deps.clockEpochSec()
                    )
                )

                if (found == null) {
                    call.respond(HttpStatusCode.NotFound, ErrorResponse("ERR_NOT_FOUND", "Olay bulunamadı"))
                    return@get
                }
                call.respond(HttpStatusCode.OK, found)
            }

            post("/incidents/{id}/status") {
                val auth = requireAuth(call, requireCsrfOnCookie = true) ?: return@post
                val id = call.parameters["id"] ?: ""

                // RBAC: viewer durum değiştiremez! Yalnızca operator veya admin
                if (auth.principal.role != OperatorRole.OPERATOR && auth.principal.role != OperatorRole.ADMIN) {
                    deps.auditRepo.append(
                        AuditLogEntry(
                            id = UUID.randomUUID().toString(),
                            actorId = auth.principal.userId,
                            actorRole = auth.principal.role.value,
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

                if (config.require2faForMutations && !auth.principal.totpVerified) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponse("ERR_FORBIDDEN", "2FA doğrulaması gerekli"))
                    return@post
                }

                val req = call.receive<IncidentStatusUpdateRequest>()
                if (req.status !in IncidentStatusValues.ALLOWED) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_BAD_REQUEST", "Geçersiz olay durumu"))
                    return@post
                }

                val all = aggregator.buildIncidents(
                    deps.messageRepo.findAll(),
                    deps.sightingRepo.findAll(),
                    deps.incidentStatusRepo
                )
                if (all.none { it.incident.incidentId == id }) {
                    call.respond(HttpStatusCode.NotFound, ErrorResponse("ERR_NOT_FOUND", "Olay bulunamadı"))
                    return@post
                }

                val now = deps.clockEpochSec()
                val cleanNote = (req.note ?: "").trim().take(256)
                deps.incidentStatusRepo.setStatus(id, req.status, now)
                deps.incidentStatusRepo.recordHistory(id, req.status, cleanNote, auth.principal.userId, now)
                deps.auditRepo.append(
                    AuditLogEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = auth.principal.userId,
                        actorRole = auth.principal.role.value,
                        action = "UPDATE_INCIDENT_STATUS",
                        targetId = id,
                        details = "new_status=${req.status}",
                        ipAddress = call.clientIp(),
                        createdAtEpochSec = now
                    )
                )
                deps.sseBus.publish(
                    IncidentStreamEvent(
                        eventType = if (req.status == "kapatıldı") "incident_closed" else "incident_updated",
                        incidentId = id,
                        status = req.status,
                        timestampEpochSec = now
                    )
                )

                val updated = aggregator.buildIncidents(
                    deps.messageRepo.findAll(),
                    deps.sightingRepo.findAll(),
                    deps.incidentStatusRepo
                ).first { it.incident.incidentId == id }
                call.respond(HttpStatusCode.OK, updated.incident)
            }

            // Faz 5 B3: GET /v1/responder/cert (yalnizca operator/admin; her sertifika audit_log'a; en fazla 12 saat)
            get("/responder/cert") {
                val auth = requireAuth(call) ?: return@get
                if (auth.principal.role == OperatorRole.VIEWER) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponse("ERR_FORBIDDEN", "Kurtarıcı sertifikası yalnızca operator veya admin tarafından alınabilir"))
                    return@get
                }
                val pubB64 = call.request.queryParameters["responder_pub_b64"]?.trim().orEmpty()
                if (pubB64.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_BAD_REQUEST", "responder_pub_b64 parametresi zorunludur"))
                    return@get
                }
                val pubBytes = runCatching { Base64.getDecoder().decode(pubB64) }.getOrNull()
                if (pubBytes == null || pubBytes.size !in 32..256) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_BAD_REQUEST", "Geçersiz responder_pub_b64"))
                    return@get
                }
                val scopeMask = (call.request.queryParameters["scope_mask"]?.toIntOrNull() ?: 0x0F) and 0x0F
                if (scopeMask == 0) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ERR_BAD_REQUEST", "scope_mask en az 1 komut içermelidir"))
                    return@get
                }
                val ttlSeconds = (call.request.queryParameters["ttl_seconds"]?.toLongOrNull() ?: 43_200L).coerceIn(60L, 43_200L)
                val now = deps.clockEpochSec()
                val responderId = com.canbagi.protocol.DeviceIdDeriver.derive(pubBytes)
                val serverPacketSigner = object : com.canbagi.protocol.PacketSigner {
                    override fun sign(payload: ByteArray): ByteArray = deps.ackSigner.signRaw(payload)
                    override fun publicKeyX509(): ByteArray = deps.ackSigner.publicKeyX509()
                }
                val certBytes = com.canbagi.protocol.CommandPacketCodec.encodeAndSignCert(
                    responderId = responderId,
                    scopeMask = scopeMask,
                    issuedAtEpochSec = now,
                    ttlSeconds = ttlSeconds,
                    responderPublicKeyX509 = pubBytes,
                    serverSigner = serverPacketSigner
                )
                val responderIdHex = responderId.joinToString("") { "%02x".format(it) }
                deps.auditRepo.append(
                    AuditLogEntry(
                        id = UUID.randomUUID().toString(),
                        actorId = auth.principal.userId,
                        actorRole = auth.principal.role.value,
                        action = "RESPONDER_CERT_ISSUED",
                        targetId = responderIdHex,
                        details = "ttl=${ttlSeconds}s,scope=0x${scopeMask.toString(16)}",
                        ipAddress = call.clientIp(),
                        createdAtEpochSec = now
                    )
                )
                call.respond(
                    HttpStatusCode.OK,
                    mapOf(
                        "cert_b64" to Base64.getEncoder().encodeToString(certBytes),
                        "server_public_key_b64" to Base64.getEncoder().encodeToString(deps.ackSigner.publicKeyX509()),
                        "responder_id_hex" to responderIdHex,
                        "ttl_seconds" to ttlSeconds.toString(),
                        "issued_at_epoch_sec" to now.toString()
                    )
                )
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
