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
import com.canbagi.server.clustering.IncidentAggregator
import com.canbagi.server.config.AppEnv
import com.canbagi.server.config.RateLimitConfig
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.AckListResponse
import com.canbagi.server.model.AuditListResponse
import com.canbagi.server.model.AuthSessionResponse
import com.canbagi.server.model.IncidentListResponse
import com.canbagi.server.model.IncidentStatusUpdateRequest
import com.canbagi.server.model.LoginRequest
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.model.UploadRecordInput
import com.canbagi.server.storage.InMemoryIncidentStatusRepository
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.GZIPOutputStream

/**
 * Faz 4.1 A1 / E3 / E4 / A4 — Tek sorumluluklu sunucu güvenlik, kimlik doğrulama, SSE, RBAC,
 * boş olay (E3), pil tutarlılığı (E4) ve üretim profili (A4) testleri.
 */
class Faz4ServerB0Test {
    private val json = Json { ignoreUnknownKeys = true }

    private fun gzip(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }

    private fun extractCookie(setCookies: List<String>?, name: String): String =
        setCookies.orEmpty()
            .first { it.startsWith("$name=") }
            .substringAfter("$name=")
            .substringBefore(";")

    private fun seedIncident(deps: ServerDependencies, now: Long, lat: Double, lon: Double, bat: Int?, people: Int?, isAuto: Boolean = false): String {
        val signer = JvmEcdsaP256Signer()
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val devIdHex = HexUtils.toHex(parsed.deviceIdFromSpki)
        val k = ByteArray(32) { (0x10 + it).toByte() }
        deps.deviceRepo.save(
            RegisteredDevice(devIdHex, null, parsed.x509Spki, parsed.compressed33, deps.keyWrapper.wrap(k), deps.keyWrapper.keyVersion, "android", "0.4", now - 90_000L)
        )
        val mId = ByteArray(16) { (((lat * 100).toInt()) + it).toByte() }
        deps.messageRepo.insertIfAbsent(
            StoredSosMessage(
                id = "fp-$devIdHex-0", kind = "full_packet", deviceIdHex = devIdHex,
                messageIdHex = HexUtils.toHex(mId), kisaIdHex = HexUtils.toHex(KisaIdDeriver.derive(k, mId)),
                seq = 0, ageMinutes = 2, createdEpochHintSec = now, receivedAtEpochSec = now,
                reconstructedEpochSec = now - 120L, latitude = lat, longitude = lon,
                isCoarseLocation = false, peopleCount = people, batteryPercent = bat,
                accuracyMeters = 20, isTombstone = false, isUnregistered = false,
                isMockLocation = false, isAutoTriggered = isAuto, hasInconsistentSighting = false,
                signatureValid = true, trustScore = 55, trustLevel = "Orta",
                trustReasons = listOf("imza geçerli (+35)", "kayıtlı cihaz ≥24s (+20)"),
                rawBytes = ByteArray(129) { 1 }
            )
        )
        return "inc-$devIdHex"
    }

    // ==================== E3: Boş Olay Hatası ====================

    @Test
    fun e3_orphanTombstoneCreatesZeroIncidents_andNeverGetsTrustScore() {
        val statusRepo = InMemoryIncidentStatusRepository()
        val orphanTombstone = StoredSosMessage(
            id = "tomb-only", kind = "full_packet", deviceIdHex = "aaaaaaaaaaaaaaaa",
            messageIdHex = "00112233445566778899aabbccddeeff", kisaIdHex = "11223344",
            seq = 1, ageMinutes = 1, createdEpochHintSec = 0L, receivedAtEpochSec = 1_760_000_000L,
            reconstructedEpochSec = 1_759_999_940L, latitude = null, longitude = null,
            isCoarseLocation = false, peopleCount = null, batteryPercent = 50, accuracyMeters = null,
            isTombstone = true, isUnregistered = false, isMockLocation = false, isAutoTriggered = false,
            hasInconsistentSighting = false, signatureValid = true, trustScore = 55, trustLevel = "Orta",
            trustReasons = listOf("imza geçerli (+35)"), rawBytes = ByteArray(129) { 1 }
        )
        val incidents = IncidentAggregator().buildIncidents(listOf(orphanTombstone), emptyList(), statusRepo)
        assertEquals("Öncesinde aktif SOS olmayan tekil tombstone yeni olay OLUŞTURMAMALI", 0, incidents.size)
    }

    // ==================== E4: Pil Tutarlılığı ====================

    @Test
    fun e4_incidentSummaryMinBatteryMatchesLowestMemberBatteryOrNull() {
        val statusRepo = InMemoryIncidentStatusRepository()
        val now = 1_760_000_000L
        fun mk(dev: String, bat: Int?) = StoredSosMessage(
            id = "m-$dev", kind = "full_packet", deviceIdHex = dev,
            messageIdHex = "0000000000000000000000000000$dev".take(32), kisaIdHex = dev.take(8),
            seq = 0, ageMinutes = 1, createdEpochHintSec = now, receivedAtEpochSec = now,
            reconstructedEpochSec = now, latitude = 38.5000, longitude = 35.5000,
            isCoarseLocation = false, peopleCount = 1, batteryPercent = bat, accuracyMeters = 15,
            isTombstone = false, isUnregistered = false, isMockLocation = false, isAutoTriggered = false,
            hasInconsistentSighting = false, signatureValid = true, trustScore = 55, trustLevel = "Orta",
            trustReasons = emptyList(), rawBytes = ByteArray(129) { 1 }
        )
        // 3 üye: %65, %18, null -> özet en düşük pil = 18
        val withBat = IncidentAggregator().buildIncidents(listOf(mk("0001", 65), mk("0002", 18), mk("0003", null)), emptyList(), statusRepo)
        assertEquals(1, withBat.size)
        assertEquals(18, withBat[0].incident.minBatteryPercent)

        // Hiçbir üyede pil bilinmiyorsa -> null ("Bilinmiyor")
        val noBat = IncidentAggregator().buildIncidents(listOf(mk("0004", null), mk("0005", null)), emptyList(), statusRepo)
        assertEquals(1, noBat.size)
        assertNull(noBat[0].incident.minBatteryPercent)
    }

    // ==================== A4: Prod Kablolama ve Sır Taraması ====================

    @Test
    fun a4_prodEnvRefusesMissingDbUrl_andSeedAdminEnv_andNoHardcodedSecretsInMainSources() {
        try {
            ServerConfig(appEnv = AppEnv.PROD, dbUrl = null, jwtSecret = "a9f8c7b6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0").validateStartup()
            fail("APP_ENV=prod iken CANBAGI_DB_URL boşsa sunucu başlamamalı")
        } catch (_: IllegalStateException) {}

        try {
            ServerConfig(
                appEnv = AppEnv.PROD,
                dbUrl = "jdbc:postgresql://localhost:5433/canbagi",
                hasSeedAdminEnv = true,
                jwtSecret = "a9f8c7b6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0"
            ).validateStartup()
            fail("APP_ENV=prod iken CANBAGI_SEED_ADMIN_* varsa sunucu başlamamalı")
        } catch (_: IllegalStateException) {}

        // Kodda gömülü varsayılan sır taraması (src/main)
        val mainDir = listOf(File("../server/src/main"), File("server/src/main"), File("src/main")).first { it.exists() }
        val secretRegex = Regex("(AdminPass!|ViewerPass!|JBSWY3DPEHPK3PXP|canbagi-dev-only-jwt-secret)")
        val hits = mainDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
            secretRegex.findAll(f.readText()).map { "${f.name}:${it.value}" }
        }.toList()
        assertTrue("Üretim kaynak kodunda gömülü sır bulunmamalı: $hits", hits.isEmpty())
    }

    // ==================== A1: Tek Sorumluluklu Auth/TOTP/CSRF/Refresh/SSE/Audit/Limit Testleri ====================

    @Test
    fun a1_loginWithArgon2AndTotp_rejectsWrongPasswordAndWrongTotp() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val secret = totp.generateSecret()
        val deps = ServerDependencies(config = ServerConfig.testDefault(allowInsecureHttpTest = true), totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("u1", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("GoodPass!2026"), secret, now - 100))
        application { canBagiModule(deps) }

        val badPass = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "WrongPass", totp.generateCurrentCode(secret))))
        }
        assertEquals(HttpStatusCode.Unauthorized, badPass.status)

        val badTotp = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "GoodPass!2026", "000000")))
        }
        assertEquals(HttpStatusCode.Unauthorized, badTotp.status)

        val ok = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "GoodPass!2026", totp.generateCurrentCode(secret))))
        }
        assertEquals(HttpStatusCode.OK, ok.status)
    }

    @Test
    fun a1_loginLockout_blocksAfterThreshold() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val secret = totp.generateSecret()
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(allowInsecureHttpTest = true, rateLimitConfig = RateLimitConfig(maxLoginAttemptsPerIpPerMinute = 50)),
            sessionManager = SessionAndLockoutManager(maxFailedAttempts = 3, lockoutDurationSec = 300L, clockEpochSec = { now }),
            totpService = totp,
            clockEpochSec = { now }
        )
        deps.userRepo.save(OperatorUserAccount("u1", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("GoodPass!2026"), secret, now - 100))
        application { canBagiModule(deps) }

        repeat(3) {
            assertEquals(
                HttpStatusCode.Unauthorized,
                client.post("/v1/auth/login") {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "bad", "111111")))
                }.status
            )
        }
        val locked = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "GoodPass!2026", totp.generateCurrentCode(secret))))
        }
        assertEquals(HttpStatusCode.TooManyRequests, locked.status)
    }

    @Test
    fun a1_refreshTokenIsSingleUse_reuseIsRejected() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val secret = totp.generateSecret()
        val deps = ServerDependencies(config = ServerConfig.testDefault(allowInsecureHttpTest = true), totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("u1", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("GoodPass!2026"), secret, now - 100))
        application { canBagiModule(deps) }

        val login = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "GoodPass!2026", totp.generateCurrentCode(secret))))
        }
        val cookies = login.headers.getAll(HttpHeaders.SetCookie)
        val sess1 = extractCookie(cookies, SESSION_COOKIE_NAME)
        val ref1 = extractCookie(cookies, REFRESH_COOKIE_NAME)
        val csrf1 = json.decodeFromString(AuthSessionResponse.serializer(), login.bodyAsText()).csrfToken

        // İlk yenileme başarılı (200)
        val r1 = client.post("/v1/auth/refresh") {
            header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sess1; $REFRESH_COOKIE_NAME=$ref1")
            header(CSRF_HEADER_NAME, csrf1)
        }
        assertEquals(HttpStatusCode.OK, r1.status)

        // Aynı refresh token'ın yeniden kullanımı reddedilmeli (401)!
        val r2 = client.post("/v1/auth/refresh") {
            header(HttpHeaders.Cookie, "$REFRESH_COOKIE_NAME=$ref1")
        }
        assertEquals("Refresh token tek kullanımlık olmalıdır", HttpStatusCode.Unauthorized, r2.status)
    }

    @Test
    fun a1_csrfRequiredOnCookieMutations_statusAndLogout() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val secret = totp.generateSecret()
        val deps = ServerDependencies(config = ServerConfig.testDefault(allowInsecureHttpTest = true), totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("u1", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("GoodPass!2026"), secret, now - 100))
        val incId = seedIncident(deps, now, 38.5, 35.5, 50, 2)
        application { canBagiModule(deps) }

        val login = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "GoodPass!2026", totp.generateCurrentCode(secret))))
        }
        val sess = extractCookie(login.headers.getAll(HttpHeaders.SetCookie), SESSION_COOKIE_NAME)
        val csrf = json.decodeFromString(AuthSessionResponse.serializer(), login.bodyAsText()).csrfToken

        // CSRF eksik -> 403
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/v1/incidents/$incId/status") {
                header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sess")
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(IncidentStatusUpdateRequest.serializer(), IncidentStatusUpdateRequest("boş", "not")))
            }.status
        )
        // CSRF yanlış -> 403
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/v1/auth/logout") {
                header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sess")
                header(CSRF_HEADER_NAME, "wrong-csrf")
            }.status
        )
        // CSRF doğru -> 200
        assertEquals(
            HttpStatusCode.OK,
            client.post("/v1/incidents/$incId/status") {
                header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$sess")
                header(CSRF_HEADER_NAME, csrf)
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(IncidentStatusUpdateRequest.serializer(), IncidentStatusUpdateRequest("boş", "doğrulandı")))
            }.status
        )
    }

    @Test
    fun a1_sseRedactsCoordinatesForViewer_andIncludesForOperator_andReplaysSince() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val vSec = totp.generateSecret()
        val oSec = totp.generateSecret()
        val deps = ServerDependencies(config = ServerConfig.testDefault(allowInsecureHttpTest = true), totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("uv", "v1", OperatorRole.VIEWER, Argon2PasswordHasher.hash("P!2026"), vSec, now - 100))
        deps.userRepo.save(OperatorUserAccount("uo", "o1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("P!2026"), oSec, now - 100))
        application { canBagiModule(deps) }

        deps.sseBus.publish(IncidentStreamEvent("incident_updated", "inc-1", "aranıyor", now, approxLat = 38.5123, approxLon = 35.5456))

        val vLogin = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("v1", "P!2026", totp.generateCurrentCode(vSec))))
        }
        val vCookie = extractCookie(vLogin.headers.getAll(HttpHeaders.SetCookie), SESSION_COOKIE_NAME)
        val vStream = client.get("/v1/stream?since=0&once=true") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$vCookie") }
        assertEquals(HttpStatusCode.OK, vStream.status)
        assertFalse("SSE'de viewer rolü koordinat ALMAMALI", vStream.bodyAsText().contains("38.5123"))

        val oLogin = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("o1", "P!2026", totp.generateCurrentCode(oSec))))
        }
        val oCookie = extractCookie(oLogin.headers.getAll(HttpHeaders.SetCookie), SESSION_COOKIE_NAME)
        val oStream = client.get("/v1/stream?since=0&once=true") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$oCookie") }
        assertEquals(HttpStatusCode.OK, oStream.status)
        assertTrue("SSE'de operator rolü yaklaşık koordinat alabilmeli", oStream.bodyAsText().contains("38.5123"))
    }

    @Test
    fun a1_paginationLimitUpperBoundClampedToConfigMax() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val secret = totp.generateSecret()
        val cfg = ServerConfig.testDefault(allowInsecureHttpTest = true).copy(maxPageLimit = 2)
        val deps = ServerDependencies(config = cfg, totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("u1", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("P!2026"), secret, now - 100))
        seedIncident(deps, now, 38.1, 35.1, 50, 1)
        seedIncident(deps, now, 38.3, 35.3, 50, 1)
        seedIncident(deps, now, 38.5, 35.5, 50, 1)
        application { canBagiModule(deps) }

        val login = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "P!2026", totp.generateCurrentCode(secret))))
        }
        val cookie = extractCookie(login.headers.getAll(HttpHeaders.SetCookie), SESSION_COOKIE_NAME)

        val resp = client.get("/v1/incidents?limit=999") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$cookie") }
        assertEquals(HttpStatusCode.OK, resp.status)
        val list = json.decodeFromString(IncidentListResponse.serializer(), resp.bodyAsText())
        assertEquals("Sayfalama üst sınırı (maxPageLimit=2) aşılmamalı", 2, list.incidents.size)
        assertEquals(3, list.total)
    }

    @Test
    fun c1_s28_prodCookiesHaveSecureHttpOnlyAndSameSiteStrictFlags() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val opSec = totp.generateSecret()
        val prodWrapKeyB64 = Base64.getEncoder().encodeToString(ByteArray(32) { (0x71 + it).toByte() })
        val prodAckKeyB64 = Base64.getEncoder().encodeToString(
            com.canbagi.protocol.JvmEcdsaP256Signer.generateKeyPair().private.encoded
        )
        val prodCfg = ServerConfig(
            appEnv = AppEnv.PROD,
            allowInsecureHttpTest = false,
            dbUrl = "jdbc:postgresql://localhost:5433/canbagi",
            jwtSecret = "a9f8c7b6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0",
            keyWrapMasterKeyB64 = prodWrapKeyB64,
            ackSignerPrivateKeyPkcs8B64 = prodAckKeyB64
        )
        val deps = ServerDependencies(config = prodCfg, totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("uop", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("P!2026"), opSec, now - 100))
        application { canBagiModule(deps) }

        val opLogin = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "P!2026", totp.generateCurrentCode(opSec))))
        }
        val rawCookies = opLogin.headers.getAll(HttpHeaders.SetCookie).orEmpty().joinToString("; ")
        assertTrue("Prod ortamında oturum çerezi Secure bayrağı taşımalı", rawCookies.contains("Secure", ignoreCase = true))
        assertTrue("Oturum çerezi HttpOnly olmalı", rawCookies.contains("HttpOnly", ignoreCase = true))
        assertTrue("Oturum çerezi SameSite=Strict olmalı", rawCookies.contains("SameSite=Strict", ignoreCase = true))
    }

    @Test
    fun c1_s27_auditEndpointAllowedOnlyForAdmin() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val opSec = totp.generateSecret()
        val admSec = totp.generateSecret()
        val deps = ServerDependencies(config = ServerConfig.testDefault(allowInsecureHttpTest = true), totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("uop", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("P!2026"), opSec, now - 100))
        deps.userRepo.save(OperatorUserAccount("uadm", "adm1", OperatorRole.ADMIN, Argon2PasswordHasher.hash("P!2026"), admSec, now - 100))
        application { canBagiModule(deps) }

        val opLogin = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "P!2026", totp.generateCurrentCode(opSec))))
        }
        val opCookie = extractCookie(opLogin.headers.getAll(HttpHeaders.SetCookie), SESSION_COOKIE_NAME)
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/v1/audit") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$opCookie") }.status
        )

        val admLogin = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("adm1", "P!2026", totp.generateCurrentCode(admSec))))
        }
        val admCookie = extractCookie(admLogin.headers.getAll(HttpHeaders.SetCookie), SESSION_COOKIE_NAME)
        val auditOk = client.get("/v1/audit") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$admCookie") }
        assertEquals(HttpStatusCode.OK, auditOk.status)
        assertTrue(json.decodeFromString(AuditListResponse.serializer(), auditOk.bodyAsText()).items.isNotEmpty())
    }

    @Test
    fun c1_s24_forgedUnsignedRoleCookieIgnoredByServer() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val totp = TotpService { now }
        val opSec = totp.generateSecret()
        val deps = ServerDependencies(config = ServerConfig.testDefault(allowInsecureHttpTest = true), totpService = totp, clockEpochSec = { now })
        deps.userRepo.save(OperatorUserAccount("uop", "op1", OperatorRole.OPERATOR, Argon2PasswordHasher.hash("P!2026"), opSec, now - 100))
        application { canBagiModule(deps) }

        val opLogin = client.post("/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest("op1", "P!2026", totp.generateCurrentCode(opSec))))
        }
        val opCookie = extractCookie(opLogin.headers.getAll(HttpHeaders.SetCookie), SESSION_COOKIE_NAME)
        // İstemci çereze imzasız role=admin eklese bile sunucu bunu yok sayıp 403 dönmeli!
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/v1/audit") { header(HttpHeaders.Cookie, "$SESSION_COOKIE_NAME=$opCookie; role=admin") }.status
        )
    }

    @Test
    fun a1_ackSignatureVerifiedWithServerPublicKey_andGzipBomb413() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(allowInsecureHttpTest = true, maxEnvelopeDecompressedBytes = 32 * 1024),
            clockEpochSec = { now }
        )
        application { canBagiModule(deps) }

        val signer = JvmEcdsaP256Signer()
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val k = ByteArray(32) { (0x44 + it).toByte() }
        deps.deviceRepo.save(RegisteredDevice(HexUtils.toHex(parsed.deviceIdFromSpki), null, parsed.x509Spki, parsed.compressed33, deps.keyWrapper.wrap(k), deps.keyWrapper.keyVersion, "android", "0.4", now - 90_000L))
        val mId = ByteArray(16) { (0x55 + it).toByte() }
        val pkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = parsed.deviceIdFromSpki, messageId = mId,
                kisaId = KisaIdDeriver.derive(k, mId), seq = 0, ageMinutes = 1,
                createdEpochSecHint = 0L, batteryPercent = 60,
                plainLocation = GeoPoint(38.5, 35.5), isCoarsePlain = false,
                accuracyMeters = 15, peopleCount = 1
            ),
            deviceKey = k, signer = signer, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        client.post("/v1/uploads") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UploadEnvelopeRequest.serializer(), UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(pkt))))))
        }

        val ackResp = client.get("/v1/acks?since=0")
        val ackList = json.decodeFromString(AckListResponse.serializer(), ackResp.bodyAsText())
        assertTrue("En az 1 ACK dönmeli", ackList.acks.isNotEmpty())
        val ack = ackList.acks.first()
        val sigOk = EcdsaAckSigner.verifyAck(
            ack.ackId, ack.targetId, ack.issuedAtEpochSec,
            Base64.getDecoder().decode(ack.signatureB64),
            Base64.getDecoder().decode(ackList.serverPublicKeyB64)
        )
        assertTrue("Sunucu ACK ECDSA imzası geçerli olmalı", sigOk)

        // Gzip bombası -> 413 Payload Too Large
        val bomb = gzip(ByteArray(256 * 1024))
        val bombResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentEncoding, "gzip")
            contentType(ContentType.Application.Json)
            setBody(bomb)
        }
        assertEquals("Gzip bombası 413 ile reddedilmeli", HttpStatusCode.PayloadTooLarge, bombResp.status)
    }

    @Test
    fun b3_responderCertEndpoint_viewerForbidden_operatorIssuedAndAuditedAndOfflineVerifiable() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(allowInsecureHttpTest = true),
            clockEpochSec = { now }
        )
        application { canBagiModule(deps) }

        val responderSigner = JvmEcdsaP256Signer()
        val pubStdB64 = Base64.getEncoder().encodeToString(responderSigner.publicKeyX509())
        val encodedParam = java.net.URLEncoder.encode(pubStdB64, "UTF-8")

        val jwt = com.canbagi.server.auth.JwtTokenService(deps.config, clockMs = { now * 1000L })
        // 1) Viewer -> 403
        val viewerToken = jwt.issueToken("viewer-1", OperatorRole.VIEWER, totpVerified = true)
        val viewerResp = client.get("/v1/responder/cert?responder_pub_b64=$encodedParam") {
            header(HttpHeaders.Authorization, "Bearer $viewerToken")
        }
        assertEquals(HttpStatusCode.Forbidden, viewerResp.status)

        // 2) Operator -> 200 + audit_log + offline COMMAND_V1 verify succeeds
        val opToken = jwt.issueToken("op-1", OperatorRole.OPERATOR, totpVerified = true)
        val opResp = client.get("/v1/responder/cert?responder_pub_b64=$encodedParam&scope_mask=3&ttl_seconds=43200") {
            header(HttpHeaders.Authorization, "Bearer $opToken")
        }
        assertEquals(HttpStatusCode.OK, opResp.status)
        val bodyMap = json.decodeFromString<Map<String, String>>(opResp.bodyAsText())
        val certBytes = Base64.getDecoder().decode(bodyMap.getValue("cert_b64"))
        val serverPubBytes = Base64.getDecoder().decode(bodyMap.getValue("server_public_key_b64"))
        val responderId = com.canbagi.protocol.DeviceIdDeriver.derive(responderSigner.publicKeyX509())
        val cmdBytes = com.canbagi.protocol.CommandPacketCodec.encodeAndSignCommand(
            commandType = com.canbagi.protocol.CommandType.BEEP,
            targetKisaId = byteArrayOf(1, 2, 3, 4),
            nonce = ByteArray(8) { it.toByte() },
            ageSeconds = 10,
            responderId = responderId,
            responderSigner = responderSigner
        )
        val offlineVerifier = com.canbagi.protocol.OfflineCommandVerifier(serverPubBytes)
        assertEquals(
            com.canbagi.protocol.CommandVerifyStatus.ACCEPTED,
            offlineVerifier.verify(certBytes, cmdBytes, nowMonoMs = 1_000L, isLastBreathMode = false)
        )
        assertTrue(deps.auditRepo.findAll().any { it.action == "RESPONDER_CERT_ISSUED" && it.actorId == "op-1" })
    }
}
