package com.canbagi.server

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.ObserverLocationFix
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTarget
import com.canbagi.protocol.SightingTempKey
import com.canbagi.server.auth.JwtTokenService
import com.canbagi.server.clustering.IncidentAggregator
import com.canbagi.server.clustering.UnverifiedSignalAggregator
import com.canbagi.server.config.AppEnv
import com.canbagi.server.config.RateLimitConfig
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.AesGcmKeyWrapper
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.DeviceRegisterRequest
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.TrustLevel
import com.canbagi.server.model.UnverifiedSignalsResponse
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.model.UploadEnvelopeResponse
import com.canbagi.server.model.UploadRecordInput
import com.canbagi.server.ratelimit.InMemorySlidingWindowRateLimiter
import com.canbagi.server.storage.InMemoryAckRepository
import com.canbagi.server.storage.InMemoryDeviceRepository
import com.canbagi.server.storage.InMemoryIncidentStatusRepository
import com.canbagi.server.storage.InMemorySightingRepository
import com.canbagi.server.storage.InMemorySosMessageRepository
import com.canbagi.server.storage.InMemoryUnresolvedSightingRepository
import com.canbagi.server.trust.TrustScoreEngine
import com.canbagi.server.trust.TrustScoreInput
import com.canbagi.server.validation.UploadValidationPipeline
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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.slf4j.LoggerFactory
import java.util.Base64

/**
 * Faz 3.1 (A1, A2, A3, A4, A5) tek sorumluluklu doğrulama ve sertleştirme testleri.
 */
class Faz31HardeningTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val keyWrapper = AesGcmKeyWrapper(ByteArray(32) { (0x15 + it).toByte() })

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun register(repo: InMemoryDeviceRepository, signer: JvmEcdsaP256Signer, k: ByteArray, regAt: Long): String {
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val id = HexUtils.toHex(parsed.deviceIdFromSpki)
        repo.save(
            RegisteredDevice(
                deviceIdHex = id,
                altDeviceIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed),
                publicKeyX509 = parsed.x509Spki,
                publicKeyCompressed33 = parsed.compressed33,
                wrappedKCihaz = keyWrapper.wrap(k),
                keyVersion = keyWrapper.keyVersion,
                platform = "android",
                appVersion = "0.1.0",
                registeredAtEpochSec = regAt
            )
        )
        return id
    }

    // ==================== A3: Cihaz Kaydı Kötüye Kullanımı ====================

    @Test
    fun a3_recentRegistrationScoresLowerThanMature24hRegistration() {
        val engine = TrustScoreEngine()
        val eventTime = 1_760_100_000L

        val mature = engine.evaluate(
            TrustScoreInput(
                signatureValid = true,
                isRegisteredDevice = true,
                registeredAtEpochSec = eventTime - (25L * 3600L), // 25 saat önce
                eventEpochSec = eventTime
            )
        )
        val recent = engine.evaluate(
            TrustScoreInput(
                signatureValid = true,
                isRegisteredDevice = true,
                registeredAtEpochSec = eventTime - 300L, // 5 dakika önce
                eventEpochSec = eventTime
            )
        )
        assertTrue("Yeni kayıtlı cihazın puanı (${recent.score}) ≥24s kayıtlıdan (${mature.score}) düşük olmalı", recent.score < mature.score)
        assertEquals(55, mature.score) // 35 + 20
        assertEquals(40, recent.score) // 35 + 5
    }

    @Test
    fun a3_registrationBurst1000Requests_rateLimitedAndEmitsBurstWarningAudit() = testApplication {
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(
                allowInsecureHttpTest = true,
                rateLimitConfig = RateLimitConfig(
                    maxRegistrationsPerIpPerMinute = 50,
                    maxRegistrationsGlobalPerMinute = 50,
                    registrationBurstWarningPerMinute = 20
                )
            ),
            clockEpochSec = { 1_760_000_000L }
        )
        application { canBagiModule(deps) }

        val signer = JvmEcdsaP256Signer()
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val body = json.encodeToString(
            DeviceRegisterRequest.serializer(),
            DeviceRegisterRequest(
                publicKeyB64 = b64(parsed.compressed33),
                deviceIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed),
                platform = "android",
                appVersion = "0.1.0"
            )
        )

        var createdCount = 0
        var rateLimitedCount = 0
        for (i in 1..1000) {
            val resp = client.post("/v1/devices/register") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            if (resp.status == HttpStatusCode.Created) createdCount++
            if (resp.status == HttpStatusCode.TooManyRequests) rateLimitedCount++
        }

        assertEquals(50, createdCount)
        assertEquals(950, rateLimitedCount)
        assertTrue(
            "Toplu kayıt patlamasında REGISTRATION_BURST_WARNING kaydı üretilmeli",
            deps.auditRepo.findAll().any { it.action == "REGISTRATION_BURST_WARNING" }
        )
    }

    // ==================== A4 (ADR-014): Mini-Beacon Unresolved Sightings ====================

    @Test
    fun a4_fakeBeaconOnlyFlood10000_neverRaisesTrustAndCreatesZeroIncidents() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val unrRepo = InMemoryUnresolvedSightingRepository()
        val ackRepo = InMemoryAckRepository()
        val statusRepo = InMemoryIncidentStatusRepository()

        val pipeline = UploadValidationPipeline(
            config = ServerConfig.testDefault(
                rateLimitConfig = RateLimitConfig(maxUploadsPerDevicePerMinute = 20_000, maxUploadsPerObserverPerMinute = 20_000)
            ),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            unresolvedSightingRepo = unrRepo,
            clockEpochSec = { 1_760_000_000L }
        )

        val fakeKey = ByteArray(32) { 0x42 }
        for (i in 0 until 10_000) {
            val kisa = byteArrayOf((i shr 24).toByte(), (i shr 16).toByte(), (i shr 8).toByte(), i.toByte())
            val mb = MiniBeaconCodec.encode(
                MiniBeacon(
                    isTest = true, peopleCount = 3, batteryPercent = 50, accuracyMeters = 15,
                    kisaId = kisa, seq = 0, ageMinutes = 1, location = GeoPoint(39.9207, 32.8541),
                    fullPacketAvailable = false
                ),
                deviceKey = fakeKey,
                privacyMode = LocationPrivacyMode.PRECISE_PLAIN
            )
            val (res, _) = pipeline.processSingleRecord(i, UploadRecordInput("mini_beacon", b64(mb)), 1_760_000_000L)
            assertEquals(0, res.trustScore)
            assertEquals(TrustLevel.UNVERIFIED.label, res.trustLevel)
        }

        val incidents = IncidentAggregator().buildIncidents(msgRepo.findAll(), sightRepo.findAll(), statusRepo)
        assertEquals("Sahte beacon-only flood tek başına olay oluşturmamalı", 0, incidents.size)
        val candidates = UnverifiedSignalAggregator().buildCandidates(unrRepo.findAllUnresolved())
        assertEquals(0, candidates.size)
    }

    @Test
    fun a4_twoIndependentObserversCreateCandidate_sameObserverNotCounted_fullPacketResolves_wrongKisaDoesNotMatch() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val unrRepo = InMemoryUnresolvedSightingRepository()
        val ackRepo = InMemoryAckRepository()

        val victimSigner = JvmEcdsaP256Signer()
        val victimKey = ByteArray(32) { (0x31 + it).toByte() }
        val obs1Signer = JvmEcdsaP256Signer()
        val obs2Signer = JvmEcdsaP256Signer()
        val oldTime = 1_759_000_000L
        register(devRepo, victimSigner, victimKey, oldTime)
        register(devRepo, obs1Signer, ByteArray(32) { 1 }, oldTime)
        register(devRepo, obs2Signer, ByteArray(32) { 2 }, oldTime)

        val pipeline = UploadValidationPipeline(
            config = ServerConfig.testDefault(),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            unresolvedSightingRepo = unrRepo,
            clockEpochSec = { 1_760_000_000L }
        )

        val msgId = ByteArray(16) { (0xA0 + it).toByte() }
        val kisaId = KisaIdDeriver.derive(victimKey, msgId)

        // 1) Gözlemci 1 aynı (kisa_id, seq)'i 2 kez (farklı age penceresinde) bildirir -> hâlâ 1 bağımsız gözlemci -> aday YOK!
        val s1a = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = DeviceIdDeriver.derive(obs1Signer.publicKeyX509()),
                target = SightingTarget.ByTempKey(SightingTempKey(kisaId, 0)),
                rssiAvgDbm = -70, rssiMaxDbm = -66, rssiSampleCount = 3, phy = BlePhyType.LE_1M,
                observerLocation = ObserverLocationFix(GeoPoint(39.9207, 32.8541), 10, 1), observationAgeMinutes = 1
            ),
            observerSigner = obs1Signer
        )
        val s1b = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = DeviceIdDeriver.derive(obs1Signer.publicKeyX509()),
                target = SightingTarget.ByTempKey(SightingTempKey(kisaId, 0)),
                rssiAvgDbm = -71, rssiMaxDbm = -67, rssiSampleCount = 2, phy = BlePhyType.LE_1M,
                observerLocation = ObserverLocationFix(GeoPoint(39.9207, 32.8541), 10, 1), observationAgeMinutes = 10
            ),
            observerSigner = obs1Signer
        )
        pipeline.processEnvelope(UploadEnvelopeRequest(records = listOf(UploadRecordInput("sighting", b64(s1a)), UploadRecordInput("sighting", b64(s1b)))))
        assertEquals("Aynı gözlemcinin tekrarı 2 bağımsız gözlemci sayılmamalı", 0, UnverifiedSignalAggregator().buildCandidates(unrRepo.findAllUnresolved()).size)

        // 2) Gözlemci 2 aynı bölgeden (30 m) aynı (kisa_id, seq)'i bildirir -> 2 bağımsız gözlemci -> "Doğrulanmamış Sinyal" adayı OLUŞUR!
        val s2 = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = DeviceIdDeriver.derive(obs2Signer.publicKeyX509()),
                target = SightingTarget.ByTempKey(SightingTempKey(kisaId, 0)),
                rssiAvgDbm = -68, rssiMaxDbm = -64, rssiSampleCount = 4, phy = BlePhyType.LE_1M,
                observerLocation = ObserverLocationFix(GeoPoint(39.9209, 32.8542), 10, 1), observationAgeMinutes = 2
            ),
            observerSigner = obs2Signer
        )
        pipeline.processEnvelope(UploadEnvelopeRequest(records = listOf(UploadRecordInput("sighting", b64(s2)))))
        val candidates = UnverifiedSignalAggregator().buildCandidates(unrRepo.findAllUnresolved())
        assertEquals(1, candidates.size)
        assertEquals("Doğrulanmamış Sinyal", candidates[0].label)
        assertEquals("Doğrulanmamış", candidates[0].trustLevel)
        assertEquals(2, candidates[0].independentObserverCount)

        // 3) Yanlış kisa_id'li farklı bir tam paket gelirse unresolved_sightings ÇÖZÜLMEZ!
        val otherMsgId = ByteArray(16) { (0xB0 + it).toByte() }
        val wrongFull = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
                messageId = otherMsgId, kisaId = KisaIdDeriver.derive(victimKey, otherMsgId),
                seq = 0, ageMinutes = 1, createdEpochSecHint = 0L, batteryPercent = 80,
                plainLocation = GeoPoint(39.9207, 32.8541), isCoarsePlain = false, accuracyMeters = 10, peopleCount = 1
            ),
            deviceKey = victimKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        pipeline.processEnvelope(UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64(wrongFull)))))
        assertEquals("Yanlış kisa_id unresolved_sightings'i çözmemeli", 1, UnverifiedSignalAggregator().buildCandidates(unrRepo.findAllUnresolved()).size)

        // 4) Doğru kisa_id'li tam paket gelince unresolved_sightings çözülür ve normal yola girer (2 bağımsız gözlemci bonusu +25)!
        val realFull = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
                messageId = msgId, kisaId = kisaId,
                seq = 0, ageMinutes = 1, createdEpochSecHint = 0L, batteryPercent = 80,
                plainLocation = GeoPoint(39.9207, 32.8541), isCoarsePlain = false, accuracyMeters = 10, peopleCount = 2
            ),
            deviceKey = victimKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val fullRes = pipeline.processEnvelope(UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64(realFull)))))
        assertEquals("accepted", fullRes.results[0].status)
        assertEquals("Çözülen 2 gözlemci güven skoruna yansımalı (35+20+25=80)", 80, fullRes.results[0].trustScore)
        assertEquals("Çözüldükten sonra unresolved boşalmalı", 0, unrRepo.findAllUnresolved().size)
    }

    // ==================== A5 & A1/A2: Güvenlik, JWT, ACK, Saat Sapması, Log Sızıntısı ====================

    @Test
    fun a5_prodEnvRefusesEmptyWeakSecretOrInsecureHttp() {
        try {
            ServerConfig(appEnv = AppEnv.PROD, jwtSecret = "").validateStartup()
            fail("Boş sır prod'da reddedilmeli")
        } catch (_: IllegalStateException) {}

        try {
            ServerConfig(appEnv = AppEnv.PROD, jwtSecret = "short").validateStartup()
            fail("Kısa sır prod'da reddedilmeli")
        } catch (_: IllegalStateException) {}

        try {
            ServerConfig(appEnv = AppEnv.PROD, jwtSecret = "replace_with_32_byte_example_secret_key_12345").validateStartup()
            fail("Örnek/zayıf sır prod'da reddedilmeli")
        } catch (_: IllegalStateException) {}

        try {
            ServerConfig(
                appEnv = AppEnv.PROD,
                allowInsecureHttpTest = true,
                jwtSecret = "a9f8c7b6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0"
            ).validateStartup()
            fail("ALLOW_INSECURE_HTTP_TEST prod'da reddedilmeli")
        } catch (_: IllegalStateException) {}

        val testWrapKeyB64 = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { (0x71 + it).toByte() })
        val testAckKeyB64 = java.util.Base64.getEncoder().encodeToString(
            com.canbagi.protocol.JvmEcdsaP256Signer.generateKeyPair().private.encoded
        )
        try {
            ServerConfig(
                appEnv = AppEnv.PROD,
                allowInsecureHttpTest = false,
                dbUrl = "jdbc:postgresql://localhost:5433/canbagi",
                hasSeedAdminEnv = false,
                jwtSecret = "a9f8c7b6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0",
                keyWrapMasterKeyB64 = null,
                ackSignerPrivateKeyPkcs8B64 = testAckKeyB64
            ).validateStartup()
            fail("Eksik KeyWrapper anahtarı prod'da reddedilmeli")
        } catch (_: IllegalStateException) {}

        try {
            ServerConfig(
                appEnv = AppEnv.PROD,
                allowInsecureHttpTest = false,
                dbUrl = "jdbc:postgresql://localhost:5433/canbagi",
                hasSeedAdminEnv = false,
                jwtSecret = "a9f8c7b6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0",
                keyWrapMasterKeyB64 = testWrapKeyB64,
                ackSignerPrivateKeyPkcs8B64 = null
            ).validateStartup()
            fail("Eksik AckSigner anahtarı prod'da reddedilmeli")
        } catch (_: IllegalStateException) {}

        // Geçerli prod yapılandırması geçer
        ServerConfig(
            appEnv = AppEnv.PROD,
            allowInsecureHttpTest = false,
            dbUrl = "jdbc:postgresql://localhost:5433/canbagi",
            hasSeedAdminEnv = false,
            jwtSecret = "a9f8c7b6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0",
            keyWrapMasterKeyB64 = testWrapKeyB64,
            ackSignerPrivateKeyPkcs8B64 = testAckKeyB64
        ).validateStartup()
    }

    @Test
    fun a5_jwtRejectsExpiredToken_futureNbf_andAlgNone() = testApplication {
        val nowSec = System.currentTimeMillis() / 1000L
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(allowInsecureHttpTest = true),
            clockEpochSec = { nowSec }
        )
        application { canBagiModule(deps) }

        val jwt = JwtTokenService(deps.config, clockMs = { nowSec * 1000L })

        // 1) Süresi dolmuş (exp geçmişte) token -> 401
        val expiredToken = jwt.issueToken("op1", OperatorRole.OPERATOR, ttlSeconds = -120L, notBeforeOffsetSeconds = -300L)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $expiredToken") }.status
        )

        // 2) alg:none sahte token -> 401
        val noneHeader = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"none","typ":"JWT"}""".toByteArray())
        val nonePayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"iss":"canbagi-server","aud":"canbagi-panel","sub":"admin","role":"admin","exp":${nowSec + 3600},"nbf":${nowSec - 10}}""".toByteArray()
        )
        val algNoneToken = "$noneHeader.$nonePayload."
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $algNoneToken") }.status
        )

        // 3) nbf gelecekte -> 401
        val futureNbf = jwt.issueToken("op1", OperatorRole.OPERATOR, ttlSeconds = 3600L, notBeforeOffsetSeconds = 120L)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $futureNbf") }.status
        )

        // 4) Geçerli token -> 200
        val validToken = jwt.issueToken("op1", OperatorRole.OPERATOR, ttlSeconds = 3600L)
        assertEquals(
            HttpStatusCode.OK,
            client.get("/v1/unverified-signals") { header(HttpHeaders.Authorization, "Bearer $validToken") }.status
        )
    }

    @Test
    fun a5_rejectedRecordReceivesNoAck_andServerLogsContainNoCoordinates() = testApplication {
        val logger = LoggerFactory.getLogger("CanBagiServer") as Logger
        val appender = ListAppender<ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)

        try {
            val deps = ServerDependencies(
                config = ServerConfig.testDefault(allowInsecureHttpTest = true),
                clockEpochSec = { 1_760_000_000L }
            )
            application { canBagiModule(deps) }

            // Reddedilen kayıt -> ACK listesi BOŞ olmalı!
            val badReq = UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64(ByteArray(129) { 0x55 }))))
            val resp = client.post("/v1/uploads") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(UploadEnvelopeRequest.serializer(), badReq))
            }
            assertEquals(HttpStatusCode.OK, resp.status)
            val parsed = json.decodeFromString(UploadEnvelopeResponse.serializer(), resp.bodyAsText())
            assertEquals("rejected", parsed.results[0].status)
            assertTrue("Reddedilen kayda ACK dönülmemeli", parsed.acks.isEmpty())

            // Gerçek log çıktısında koordinat bulunmadığını doğrula
            val allLogs = appender.list.joinToString("\n") { it.formattedMessage }
            assertFalse("Loglarda enlem/boylam bulunmamalı", allLogs.contains("39.92") || allLogs.contains("32.85"))
        } finally {
            logger.detachAppender(appender)
        }
    }

    @Test
    fun a1_sameObserverReportedTwiceInSameTarget_neverDoubleCountedInTrustScore() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()

        val victimSigner = JvmEcdsaP256Signer()
        val victimKey = ByteArray(32) { (0x11 + it).toByte() }
        val obsSigner = JvmEcdsaP256Signer()
        register(devRepo, victimSigner, victimKey, 1_759_000_000L)
        register(devRepo, obsSigner, ByteArray(32) { 7 }, 1_759_000_000L)

        val pipeline = UploadValidationPipeline(
            config = ServerConfig.testDefault(),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { 1_760_000_000L }
        )

        val msgId = ByteArray(16) { (0xC1 + it).toByte() }
        val sos = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
                messageId = msgId, kisaId = KisaIdDeriver.derive(victimKey, msgId),
                seq = 0, ageMinutes = 2, createdEpochSecHint = 0L, batteryPercent = 70,
                plainLocation = GeoPoint(39.9207, 32.8541), isCoarsePlain = false, accuracyMeters = 10, peopleCount = 1
            ),
            deviceKey = victimKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        // Aynı gözlemci 2 farklı zaman penceresinde (age=1 ve age=12) bildirim yapar -> yalnızca 1 bağımsız gözlemci (+15) sayılır!
        val s1 = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = DeviceIdDeriver.derive(obsSigner.publicKeyX509()),
                target = SightingTarget.ByMessageId(msgId), rssiAvgDbm = -70, rssiMaxDbm = -65,
                rssiSampleCount = 2, phy = BlePhyType.LE_1M, observerLocation = null, observationAgeMinutes = 1
            ),
            observerSigner = obsSigner
        )
        val s2 = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = DeviceIdDeriver.derive(obsSigner.publicKeyX509()),
                target = SightingTarget.ByMessageId(msgId), rssiAvgDbm = -70, rssiMaxDbm = -65,
                rssiSampleCount = 2, phy = BlePhyType.LE_1M, observerLocation = null, observationAgeMinutes = 12
            ),
            observerSigner = obsSigner
        )

        pipeline.processEnvelope(
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64(sos)),
                    UploadRecordInput("sighting", b64(s1)),
                    UploadRecordInput("sighting", b64(s2))
                )
            )
        )
        val stored = msgRepo.findAll().single()
        assertEquals("Aynı gözlemci 2 kez sayılmamalı (35+20+15=70, 80 DEĞİL)", 70, stored.trustScore)
    }

    @Test
    fun a2_deviceClockYearsAheadAndBehind_bothReconstructedFromServerTimeMinusAge() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()

        val signer = JvmEcdsaP256Signer()
        val k = ByteArray(32) { (0x25 + it).toByte() }
        register(devRepo, signer, k, 1_759_000_000L)

        val serverNow = 1_760_000_000L
        val pipeline = UploadValidationPipeline(
            config = ServerConfig.testDefault(),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { serverNow }
        )

        val m1 = ByteArray(16) { (0xD1 + it).toByte() }
        val m2 = ByteArray(16) { (0xE1 + it).toByte() }
        val pastClockPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = DeviceIdDeriver.derive(signer.publicKeyX509()),
                messageId = m1, kisaId = KisaIdDeriver.derive(k, m1), seq = 0, ageMinutes = 10,
                createdEpochSecHint = 946_684_800L, // 2000 yılı (26 yıl geri)
                batteryPercent = 80, plainLocation = null, isCoarsePlain = false, accuracyMeters = null, peopleCount = 1
            ),
            deviceKey = k, signer = signer, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val futureClockPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = DeviceIdDeriver.derive(signer.publicKeyX509()),
                messageId = m2, kisaId = KisaIdDeriver.derive(k, m2), seq = 0, ageMinutes = 20,
                createdEpochSecHint = 4_102_444_800L, // 2100 yılı (74 yıl ileri)
                batteryPercent = 80, plainLocation = null, isCoarsePlain = false, accuracyMeters = null, peopleCount = 1
            ),
            deviceKey = k, signer = signer, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        val resp = pipeline.processEnvelope(
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64(pastClockPkt)),
                    UploadRecordInput("full_packet", b64(futureClockPkt))
                )
            )
        )
        assertEquals(serverNow - 600L, resp.results[0].reconstructedEpochSec)
        assertEquals(serverNow - 1200L, resp.results[1].reconstructedEpochSec)
    }
}
