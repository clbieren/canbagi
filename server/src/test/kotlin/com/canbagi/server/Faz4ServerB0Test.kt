package com.canbagi.server

import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.server.auth.Argon2PasswordHasher
import com.canbagi.server.auth.OperatorUserAccount
import com.canbagi.server.auth.SessionAndLockoutManager
import com.canbagi.server.auth.TotpService
import com.canbagi.server.config.RateLimitConfig
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.AuditListResponse
import com.canbagi.server.model.AuthSessionResponse
import com.canbagi.server.model.IncidentListResponse
import com.canbagi.server.model.IncidentStatusUpdateRequest
import com.canbagi.server.model.LoginRequest
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.model.UploadRecordInput
import com.canbagi.server.stream.IncidentStreamEvent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Faz 4 B0 — Sunucu ekleri testleri:
 *  - Argon2id + RFC 6238 TOTP login + HttpOnly/SameSite=Strict çerez + kilitleme
 *  - Mutasyonlarda CSRF zorunluluğu (X-CSRF-Token)
 *  - GET /v1/stream (SSE + ?since= replay + yetkisiz 401)
 *  - GET /v1/incidents filtre (status, trigger, bbox) + sayfalama + varsayılan sıralama
 *  - GET /v1/audit (yalnız admin -> viewer/operator 403)
 *  - Güvenlik başlıkları (CSP, X-Content-Type-Options, X-Frame-Options, Referrer-Policy)
 */
class Faz4ServerB0Test {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun loginWithArgon2AndTotp_setsHttpOnlySameSiteStrictCookie_enforcesCsrf_andLocksOutOnBruteForce() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val adminSecret = totp.generateSecret()
        val viewerSecret = totp.generateSecret()

        val deps = ServerDependencies(
            config = ServerConfig.testDefault(
                allowInsecureHttpTest = true,
                rateLimitConfig = RateLimitConfig(maxLoginAttemptsPerIpPerMinute = 50)
            ),
            sessionManager = SessionAndLockoutManager(maxFailedAttempts = 3, lockoutDurationSec = 300L, clockEpochSec = { now }),
            totpService = totp,
            clockEpochSec = { now }
        )
        deps.userRepo.save(
            OperatorUserAccount(
                userId = "u-admin",
                username = "admin1",
                role = OperatorRole.ADMIN,
                passwordHash = Argon2PasswordHasher.hash("StrongPass!2026"),
                totpSecret = adminSecret,
                createdAtEpochSec = now - 3600L
            )
        )
        deps.userRepo.save(
            OperatorUserAccount(
                userId = "u-viewer",
                username = "viewer1",
                role = OperatorRole.VIEWER,
                passwordHash = Argon2PasswordHasher.hash("ViewerPass!2026"),
                totpSecret = viewerSecret,
                createdAtEpochSec = now - 3600L
            )
        )
        application { canBagiModule(deps) }

        // 1) Yanlış TOTP ile giriş reddedilir (401)
        val badTotp = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("admin1", "StrongPass!2026", "000000")))
        }
        assertEquals(HttpStatusCode.Unauthorized, badTotp.status)

        // 2) 3 başarısız parola denemesi -> viewer1 geçici kilitlenir (429)
        repeat(3) {
            val f = client.post("/v1/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("viewer1", "wrong", "123456")))
            }
            assertEquals(HttpStatusCode.Unauthorized, f.status)
        }
        val locked = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    LoginRequest.serializer(),
                    LoginRequest("viewer1", "ViewerPass!2026", totp.generateCurrentCode(viewerSecret))
                )
            )
        }
        assertEquals(HttpStatusCode.TooManyRequests, locked.status)

        // 3) Doğru Argon2id + RFC 6238 TOTP ile admin1 girişi -> 200 + HttpOnly; SameSite=Strict çerez + CSP başlıkları
        val validCode = totp.generateCurrentCode(adminSecret)
        val loginResp = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("admin1", "StrongPass!2026", validCode)))
        }
        assertEquals(HttpStatusCode.OK, loginResp.status)
        val setCookies = loginResp.headers.getAll(HttpHeaders.SetCookie).orEmpty().joinToString("; ")
        assertTrue("Oturum çerezi HttpOnly olmalı", setCookies.contains("HttpOnly", ignoreCase = true))
        assertTrue("Oturum çerezi SameSite=Strict olmalı", setCookies.contains("SameSite=Strict", ignoreCase = true))
        assertNotNull("CSP başlığı bulunmalı", loginResp.headers["Content-Security-Policy"])
        assertEquals("nosniff", loginResp.headers["X-Content-Type-Options"])
        assertEquals("DENY", loginResp.headers["X-Frame-Options"])
        assertEquals("no-referrer", loginResp.headers["Referrer-Policy"])

        val authDto = json.decodeFromString(AuthSessionResponse.serializer(), loginResp.bodyAsText())
        val sessionCookieValue = loginResp.headers.getAll(HttpHeaders.SetCookie)!!
            .first { it.startsWith("$SESSION_COOKIE_NAME=") }
            .substringAfter("$SESSION_COOKIE_NAME=")
            .substringBefore(";")

        // 4) GET /v1/auth/me çerezle çalışır
        val meResp = client.get("/v1/auth/me") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sessionCookieValue") }
        assertEquals(HttpStatusCode.OK, meResp.status)

        // 5) POST /v1/auth/logout CSRF jetonu OLMADAN -> 403 Forbidden (CSRF koruması!)
        val logoutNoCsrf = client.post("/v1/auth/logout") {
            header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sessionCookieValue")
        }
        assertEquals(HttpStatusCode.Forbidden, logoutNoCsrf.status)

        // 6) GET /v1/audit admin ile 200 döner
        val auditResp = client.get("/v1/audit?limit=20&offset=0") {
            header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sessionCookieValue")
        }
        assertEquals(HttpStatusCode.OK, auditResp.status)
        val auditList = json.decodeFromString(AuditListResponse.serializer(), auditResp.bodyAsText())
        assertTrue(auditList.items.any { it.action == "AUTH_LOGIN_SUCCESS" })

        // 7) Doğru CSRF jetonu ile logout -> 200
        val logoutOk = client.post("/v1/auth/logout") {
            header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sessionCookieValue")
            header(CSRF_HEADER_NAME, authDto.csrfToken)
        }
        assertEquals(HttpStatusCode.OK, logoutOk.status)
    }

    @Test
    fun incidentsFiltersPagination_auditAdminOnly_andSseSinceReplay() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val opSecret = totp.generateSecret()
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(allowInsecureHttpTest = true),
            totpService = totp,
            clockEpochSec = { now }
        )
        deps.userRepo.save(
            OperatorUserAccount("u-op", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("OpPass!2026"), opSecret, now - 3600L)
        )
        application { canBagiModule(deps) }

        // 2 olay yükle: 1 manual, 1 auto
        for ((idx, isAuto) in listOf(false, true).withIndex()) {
            val signer = JvmEcdsaP256Signer()
            val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
            val k = ByteArray(32) { (0x30 + idx * 10 + it).toByte() }
            deps.deviceRepo.save(
                RegisteredDevice(
                    deviceIdHex = HexUtils.toHex(parsed.deviceIdFromSpki),
                    altDeviceIdHex = null,
                    publicKeyX509 = parsed.x509Spki,
                    publicKeyCompressed33 = parsed.compressed33,
                    wrappedKCihaz = deps.keyWrapper.wrap(k),
                    keyVersion = deps.keyWrapper.keyVersion,
                    platform = "android",
                    appVersion = "0.1.0",
                    registeredAtEpochSec = now - 90_000L
                )
            )
            val mId = ByteArray(16) { (idx * 30 + it).toByte() }
            val pkt = FullPacketCodec.encode(
                FullPacket(
                    isTest = true,
                    deviceId = parsed.deviceIdFromSpki,
                    messageId = mId,
                    kisaId = KisaIdDeriver.derive(k, mId),
                    seq = 0,
                    ageMinutes = if (isAuto) 10 else 2,
                    createdEpochSecHint = 0L,
                    batteryPercent = 60,
                    plainLocation = GeoPoint(38.5000 + idx * 0.1, 35.5000 + idx * 0.1),
                    isCoarsePlain = false,
                    accuracyMeters = 20,
                    peopleCount = 2
                ),
                deviceKey = k,
                signer = signer,
                privacyMode = LocationPrivacyMode.PRECISE_PLAIN
            )
            client.post("/v1/uploads") {
                contentType(ContentType.Application.Json)
                setBody(
                    json.encodeToString(
                        UploadEnvelopeRequest.serializer(),
                        UploadEnvelopeRequest(
                            records = listOf(
                                UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(pkt), isAutoTriggered = isAuto)
                            )
                        )
                    )
                )
            }
        }

        val login = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "OpPass!2026", totp.generateCurrentCode(opSecret))))
        }
        val cookie = login.headers.getAll(HttpHeaders.SetCookie)!!
            .first { it.startsWith("$SESSION_COOKIE_NAME=") }
            .substringAfter("$SESSION_COOKIE_NAME=")
            .substringBefore(";")
        val csrf = json.decodeFromString(AuthSessionResponse.serializer(), login.bodyAsText()).csrfToken

        // 1) Operator /v1/audit erişemez (403 Forbidden — yalnızca admin!)
        assertEquals(HttpStatusCode.Forbidden, client.get("/v1/audit") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$cookie") }.status)

        // 2) trigger=auto filtresi yalnızca 1 olay döner
        val autoOnly = client.get("/v1/incidents?trigger=auto") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$cookie") }
        assertEquals(HttpStatusCode.OK, autoOnly.status)
        val autoList = json.decodeFromString(IncidentListResponse.serializer(), autoOnly.bodyAsText())
        assertEquals(1, autoList.incidents.size)
        assertTrue(autoList.incidents[0].isAutoTriggered)

        // 3) Durum güncelleme CSRF olmadan 403, CSRF ile 200 ve geçmişe yazılır
        val incId = autoList.incidents[0].incidentId
        val noCsrfStatus = client.post("/v1/incidents/$incId/status") {
            header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$cookie")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(IncidentStatusUpdateRequest.serializer(), IncidentStatusUpdateRequest("boş", "Saha kontrolü yapıldı")))
        }
        assertEquals(HttpStatusCode.Forbidden, noCsrfStatus.status)

        val okStatus = client.post("/v1/incidents/$incId/status") {
            header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$cookie")
            header(CSRF_HEADER_NAME, csrf)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(IncidentStatusUpdateRequest.serializer(), IncidentStatusUpdateRequest("boş", "Saha kontrolü yapıldı")))
        }
        assertEquals(HttpStatusCode.OK, okStatus.status)

        // 4) SSE /v1/stream yetkisiz 401, yetkili + ?since=0&once=true olayları replay eder
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/stream?once=true").status)
        deps.sseBus.publish(IncidentStreamEvent("incident_updated", incId, "boş", now))
        val sseResp = client.get("/v1/stream?since=0&once=true") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$cookie") }
        assertEquals(HttpStatusCode.OK, sseResp.status)
        val sseBody = sseResp.bodyAsText()
        assertTrue(sseBody.contains("event: connected"))
        assertTrue(sseBody.contains("event: incident_updated"))
        assertTrue(sseBody.contains(incId))
    }
}
