package com.canbagi.server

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
import com.canbagi.protocol.ProtocolConstants
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTarget
import com.canbagi.protocol.TlvEntry
import com.canbagi.server.clustering.IncidentAggregator
import com.canbagi.server.config.RateLimitConfig
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.AesGcmKeyWrapper
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.TrustLevel
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.model.UploadReasonCode
import com.canbagi.server.model.UploadRecordInput
import com.canbagi.server.ratelimit.InMemorySlidingWindowRateLimiter
import com.canbagi.server.storage.InMemoryAckRepository
import com.canbagi.server.storage.InMemoryDeviceRepository
import com.canbagi.server.storage.InMemoryIncidentStatusRepository
import com.canbagi.server.storage.InMemorySightingRepository
import com.canbagi.server.storage.InMemorySosMessageRepository
import com.canbagi.server.trust.TrustScoreEngine
import com.canbagi.server.trust.TrustScoreInput
import com.canbagi.server.validation.UploadValidationPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class TrustAndValidationUnitTest {

    private val masterKey = ByteArray(32) { (0x11 + it).toByte() }
    private val keyWrapper = AesGcmKeyWrapper(masterKey)

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun registerHelper(
        repo: InMemoryDeviceRepository,
        signer: JvmEcdsaP256Signer,
        kCihaz: ByteArray
    ): String {
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val devIdHex = HexUtils.toHex(parsed.deviceIdFromSpki)
        repo.save(
            RegisteredDevice(
                deviceIdHex = devIdHex,
                altDeviceIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed),
                publicKeyX509 = parsed.x509Spki,
                publicKeyCompressed33 = parsed.compressed33,
                wrappedKCihaz = keyWrapper.wrap(kCihaz),
                keyVersion = keyWrapper.keyVersion,
                platform = "android",
                appVersion = "0.1.0",
                registeredAtEpochSec = 1_760_000_000L
            )
        )
        return devIdHex
    }

    @Test
    fun trustScoreEngine_allFactorsAndLevelsAndCaps() {
        val engine = TrustScoreEngine()

        // Kayıtlı (≥24s) + imza geçerli + 3 bağımsız gözlemci => Yüksek (>=75)
        val high = engine.evaluate(
            TrustScoreInput(
                signatureValid = true,
                isRegisteredDevice = true,
                independentObserverIds = setOf("obs1", "obs2", "obs3")
            )
        )
        assertEquals(TrustLevel.HIGH, high.level)
        assertEquals(87, high.score) // 35 + 20 + (15+10+7)
        assertTrue(high.reasons.any { it.contains("imza geçerli") })
        assertTrue(high.reasons.any { it.contains("kayıtlı cihaz") })
        assertTrue(high.reasons.any { it.contains("bağımsız gözlemci sayısı=3") })

        // 20 gözlemci -> maxObserverBonus (40) tavanını ve 100 üst sınırını aşmaz
        val capped = engine.evaluate(
            TrustScoreInput(
                signatureValid = true,
                isRegisteredDevice = true,
                independentObserverIds = (1..20).map { "o$it" }.toSet()
            )
        )
        assertEquals(95, capped.score) // 35 + 20 + 40
        assertEquals(TrustLevel.HIGH, capped.level)

        // Kayıtsız + imza geçerli, gözlemci yok -> 35 - 20 = 15 (Doğrulanmamış)
        val unreg = engine.evaluate(
            TrustScoreInput(signatureValid = true, isRegisteredDevice = false)
        )
        assertEquals(15, unreg.score)
        assertEquals(TrustLevel.UNVERIFIED, unreg.level)
        assertTrue(unreg.reasons.any { it.contains("kayıtsız") })

        // Orta seviye: 35 + 20 = 55
        val med = engine.evaluate(
            TrustScoreInput(signatureValid = true, isRegisteredDevice = true)
        )
        assertEquals(55, med.score)
        assertEquals(TrustLevel.MEDIUM, med.level)

        // Düşük seviye: 35 + 20 - 25 (tutarsız) = 30
        val low = engine.evaluate(
            TrustScoreInput(
                signatureValid = true,
                isRegisteredDevice = true,
                hasInconsistentSighting = true
            )
        )
        assertEquals(30, low.score)
        assertEquals(TrustLevel.LOW, low.level)
        assertTrue(low.reasons.any { it.contains("tutarsız") })

        // Mock + auto + çok eski -> 0 tabanında kırpılır (negatif olmaz)
        val floorClamped = engine.evaluate(
            TrustScoreInput(
                signatureValid = false,
                isRegisteredDevice = false,
                hasInconsistentSighting = true,
                isMockLocation = true,
                isAutoTriggered = true,
                ageMinutes = 2000
            )
        )
        assertEquals(0, floorClamped.score)
        assertEquals(TrustLevel.UNVERIFIED, floorClamped.level)
        assertTrue(floorClamped.reasons.any { it.contains("mock") })
        assertTrue(floorClamped.reasons.any { it.contains("otomatik") })
        assertTrue(floorClamped.reasons.any { it.contains("çok eski") })

        // Orta-eski (age > 360 ama <= 1440) -> oldAgePenalty (-15)
        val oldAge = engine.evaluate(
            TrustScoreInput(signatureValid = true, isRegisteredDevice = true, ageMinutes = 400)
        )
        assertEquals(40, oldAge.score) // 55 - 15
        assertEquals(TrustLevel.LOW, oldAge.level)
    }

    @Test
    fun pipeline_timeReconstructionIgnoresSkewedDeviceClock_andTtlRejectsExpired() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()
        val signer = JvmEcdsaP256Signer()
        val kCihaz = ByteArray(32) { (0x21 + it).toByte() }
        registerHelper(devRepo, signer, kCihaz)

        val serverNow = 1_760_000_000L
        val pipeline = UploadValidationPipeline(
            config = ServerConfig(maxTtlMinutes = 120),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { serverNow }
        )

        // Cihaz saati 10 yıl yanlış (year 2000), ageMinutes = 15 -> sunucu serverNow - 900 kurar!
        val msgId = ByteArray(16) { (0x01 + it).toByte() }
        val validPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = DeviceIdDeriver.derive(signer.publicKeyX509()),
                messageId = msgId,
                kisaId = KisaIdDeriver.derive(kCihaz, msgId),
                seq = 1,
                ageMinutes = 15,
                createdEpochSecHint = 946_684_800L, // 2000-01-01 (yıllarca yanlış cihaz saati!)
                batteryPercent = 70,
                plainLocation = GeoPoint(39.9207, 32.8541),
                isCoarsePlain = false,
                accuracyMeters = 10,
                peopleCount = 2
            ),
            deviceKey = kCihaz,
            signer = signer,
            privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        // TTL aşan paket (ageMinutes = 500 > 120)
        val expiredPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = DeviceIdDeriver.derive(signer.publicKeyX509()),
                messageId = ByteArray(16) { (0x10 + it).toByte() },
                kisaId = KisaIdDeriver.derive(kCihaz, ByteArray(16) { (0x10 + it).toByte() }),
                seq = 0,
                ageMinutes = 500,
                createdEpochSecHint = serverNow,
                batteryPercent = 50,
                plainLocation = null,
                isCoarsePlain = false,
                accuracyMeters = null,
                peopleCount = null
            ),
            deviceKey = kCihaz,
            signer = signer,
            privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        val resp = pipeline.processEnvelope(
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64(validPkt)),
                    UploadRecordInput("full_packet", b64(expiredPkt))
                )
            )
        )
        assertEquals("accepted", resp.results[0].status)
        assertEquals(serverNow - 15 * 60L, resp.results[0].reconstructedEpochSec)
        assertEquals("rejected", resp.results[1].status)
        assertEquals(UploadReasonCode.ERR_TTL_EXPIRED, resp.results[1].reasonCode)
    }

    @Test
    fun pipeline_unregisteredDeviceWithTlv05AcceptedAsLowTrust_andWithoutTlv05Rejected() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()
        val pipeline = UploadValidationPipeline(
            config = ServerConfig(),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { 1_760_000_000L }
        )

        val unregSigner = JvmEcdsaP256Signer()
        val parsed = P256KeyUtils.parsePublicKey(unregSigner.publicKeyX509())
        val localKey = ByteArray(32) { (0x77 + it).toByte() }
        val msgId1 = ByteArray(16) { (0x31 + it).toByte() }
        val msgId2 = ByteArray(16) { (0x41 + it).toByte() }

        // TLV 0x05 OLMADAN kayıtsız cihaz -> RED (ERR_DEVICE_UNREGISTERED)
        val noTlvPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = parsed.deviceIdFromSpki,
                messageId = msgId1,
                kisaId = KisaIdDeriver.derive(localKey, msgId1),
                seq = 0,
                ageMinutes = 2,
                createdEpochSecHint = 0L,
                batteryPercent = 60,
                plainLocation = GeoPoint(39.92, 32.85),
                isCoarsePlain = false,
                accuracyMeters = 20,
                peopleCount = 1
            ),
            deviceKey = localKey,
            signer = unregSigner,
            privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        // TLV 0x05 İLE kayıtsız cihaz -> KABUL + "kayıtsız/düşük güven" bayrağı
        val withTlvPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = parsed.deviceIdFromSpki,
                messageId = msgId2,
                kisaId = KisaIdDeriver.derive(localKey, msgId2),
                seq = 0,
                ageMinutes = 2,
                createdEpochSecHint = 0L,
                batteryPercent = 60,
                plainLocation = GeoPoint(39.92, 32.85),
                isCoarsePlain = false,
                accuracyMeters = 20,
                peopleCount = 1,
                tlvs = listOf(TlvEntry(ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY, parsed.compressed33))
            ),
            deviceKey = localKey,
            signer = unregSigner,
            privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        val resp = pipeline.processEnvelope(
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64(noTlvPkt)),
                    UploadRecordInput("full_packet", b64(withTlvPkt))
                )
            )
        )
        assertEquals("rejected", resp.results[0].status)
        assertEquals(UploadReasonCode.ERR_DEVICE_UNREGISTERED, resp.results[0].reasonCode)

        assertEquals("accepted", resp.results[1].status)
        assertTrue(resp.results[1].flags.contains("kayıtsız/düşük güven"))
        assertEquals(TrustLevel.UNVERIFIED.label, resp.results[1].trustLevel)
    }

    @Test
    fun observerConsistencyFlag_flagsFarObserverOver250m_andNotNullLocationObserver() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()

        val victimSigner = JvmEcdsaP256Signer()
        val victimKey = ByteArray(32) { (0x51 + it).toByte() }
        val obs1Signer = JvmEcdsaP256Signer()
        val obs2Signer = JvmEcdsaP256Signer()
        registerHelper(devRepo, victimSigner, victimKey)
        registerHelper(devRepo, obs1Signer, ByteArray(32) { (0x61 + it).toByte() })
        registerHelper(devRepo, obs2Signer, ByteArray(32) { (0x71 + it).toByte() })

        val pipeline = UploadValidationPipeline(
            config = ServerConfig.testDefault(observerConsistencyThresholdMeters = 250.0),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { 1_760_000_000L }
        )

        val msgId = ByteArray(16) { (0x81 + it).toByte() }
        val kisaId = KisaIdDeriver.derive(victimKey, msgId)
        val sosBytes = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
                messageId = msgId,
                kisaId = kisaId,
                seq = 0,
                ageMinutes = 5,
                createdEpochSecHint = 0L,
                batteryPercent = 40,
                plainLocation = GeoPoint(39.9207, 32.8541),
                isCoarsePlain = false,
                accuracyMeters = 10,
                peopleCount = 3
            ),
            deviceKey = victimKey,
            signer = victimSigner,
            privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val sNoLoc = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true,
                observerDeviceId = DeviceIdDeriver.derive(obs1Signer.publicKeyX509()),
                target = SightingTarget.ByMessageId(msgId),
                rssiAvgDbm = -72, rssiMaxDbm = -68, rssiSampleCount = 4,
                phy = BlePhyType.LE_1M, observerLocation = null, observationAgeMinutes = 2
            ),
            observerSigner = obs1Signer
        )
        val sFar = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true,
                observerDeviceId = DeviceIdDeriver.derive(obs2Signer.publicKeyX509()),
                target = SightingTarget.ByMessageId(msgId),
                rssiAvgDbm = -80, rssiMaxDbm = -75, rssiSampleCount = 2,
                phy = BlePhyType.LE_1M,
                observerLocation = ObserverLocationFix(GeoPoint(39.9350, 32.8541), 15, 3),
                observationAgeMinutes = 1
            ),
            observerSigner = obs2Signer
        )

        val r1 = pipeline.processEnvelope(
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64(sosBytes)),
                    UploadRecordInput("sighting", b64(sNoLoc)),
                    UploadRecordInput("sighting", b64(sFar))
                )
            )
        )
        assertEquals("accepted", r1.results[0].status)
        assertFalse("Konumu olmayan gözlemci tutarsız bayrağı üretmemeli", r1.results[1].flags.contains("tutarsız"))
        assertTrue(">250 m uzaktaki gözlemci tutarsız bayrağı üretmeli", r1.results[2].flags.contains("tutarsız"))
    }

    @Test
    fun tombstoneWithHigherSeq_closesRecordAndIncidentMembership() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()
        val statusRepo = InMemoryIncidentStatusRepository()

        val victimSigner = JvmEcdsaP256Signer()
        val victimKey = ByteArray(32) { (0x51 + it).toByte() }
        registerHelper(devRepo, victimSigner, victimKey)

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

        val msgId = ByteArray(16) { (0x81 + it).toByte() }
        val kisaId = KisaIdDeriver.derive(victimKey, msgId)
        val sosBytes = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
                messageId = msgId, kisaId = kisaId, seq = 0, ageMinutes = 5,
                createdEpochSecHint = 0L, batteryPercent = 40,
                plainLocation = GeoPoint(39.9207, 32.8541), isCoarsePlain = false,
                accuracyMeters = 10, peopleCount = 3
            ),
            deviceKey = victimKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val tombBytes = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
                messageId = msgId, kisaId = kisaId, seq = 1, ageMinutes = 1,
                createdEpochSecHint = 0L, batteryPercent = 39,
                plainLocation = null, isCoarsePlain = false,
                accuracyMeters = null, peopleCount = null,
                note = "TOMBSTONE:SAFE"
            ),
            deviceKey = victimKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        pipeline.processEnvelope(UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64(sosBytes)))))
        val r2 = pipeline.processEnvelope(UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64(tombBytes)))))
        assertEquals("accepted", r2.results[0].status)
        assertTrue("Tombstone bayrağı set edilmeli", r2.results[0].flags.contains("tombstone"))

        val incidents = IncidentAggregator().buildIncidents(msgRepo.findAll(), sightRepo.findAll(), statusRepo)
        assertEquals(1, incidents.size)
        assertEquals("kapatıldı", incidents[0].incident.status)
        assertEquals(1, incidents[0].incident.deviceCount)
        assertEquals(39, incidents[0].incident.minBatteryPercent)
        assertFalse(incidents[0].members[0].active)
    }

    @Test
    fun deviceRateLimit_rejectsRequestsBeyondPerMinuteLimit() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()

        val victimSigner = JvmEcdsaP256Signer()
        val victimKey = ByteArray(32) { (0x51 + it).toByte() }
        registerHelper(devRepo, victimSigner, victimKey)

        val pipeline = UploadValidationPipeline(
            config = ServerConfig.testDefault(
                rateLimitConfig = RateLimitConfig(maxUploadsPerDevicePerMinute = 2, maxUploadsPerObserverPerMinute = 5)
            ),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { 1_760_000_000L }
        )

        val msgId = ByteArray(16) { (0x81 + it).toByte() }
        val sosBytes = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()),
                messageId = msgId, kisaId = KisaIdDeriver.derive(victimKey, msgId),
                seq = 0, ageMinutes = 5, createdEpochSecHint = 0L, batteryPercent = 40,
                plainLocation = GeoPoint(39.9207, 32.8541), isCoarsePlain = false,
                accuracyMeters = 10, peopleCount = 1
            ),
            deviceKey = victimKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        val r = pipeline.processEnvelope(
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64(sosBytes)),
                    UploadRecordInput("full_packet", b64(sosBytes)),
                    UploadRecordInput("full_packet", b64(sosBytes))
                )
            )
        )
        assertEquals("accepted", r.results[0].status)
        assertEquals("duplicate", r.results[1].status)
        assertEquals("rejected", r.results[2].status)
        assertEquals(UploadReasonCode.ERR_RATE_LIMITED, r.results[2].reasonCode)
    }

    @Test
    fun pipeline_10kFakeIdentityFloodRejectedWithoutCrash() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()
        val pipeline = UploadValidationPipeline(
            config = ServerConfig(),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { 1_760_000_000L }
        )

        var rejectedCount = 0
        for (i in 0 until 10_000) {
            val fake = ByteArray(122) { ((i + it) and 0xFF).toByte() }
            fake[0] = 1
            fake[1] = 0x01
            val (res, _) = pipeline.processSingleRecord(i, UploadRecordInput("full_packet", b64(fake)), 1_760_000_000L)
            if (res.status == "rejected") rejectedCount++
        }
        assertEquals(10_000, rejectedCount)
        assertEquals(0, msgRepo.findAll().size)
    }

    @Test
    fun pipeline_coversAllValidationEdgeCasesAndBranches() {
        val devRepo = InMemoryDeviceRepository()
        val msgRepo = InMemorySosMessageRepository()
        val sightRepo = InMemorySightingRepository()
        val ackRepo = InMemoryAckRepository()

        val victimSigner = JvmEcdsaP256Signer()
        val victimKey = ByteArray(32) { (0x22 + it).toByte() }
        val victimIdHex = registerHelper(devRepo, victimSigner, victimKey)

        val obsSigner = JvmEcdsaP256Signer()
        val obsKey = ByteArray(32) { (0x33 + it).toByte() }
        registerHelper(devRepo, obsSigner, obsKey)

        val pipeline = UploadValidationPipeline(
            config = ServerConfig(
                maxTtlMinutes = 120,
                observerConsistencyThresholdMeters = 250.0,
                rateLimitConfig = RateLimitConfig(maxUploadsPerDevicePerMinute = 50, maxUploadsPerObserverPerMinute = 2)
            ),
            deviceRepo = devRepo,
            messageRepo = msgRepo,
            sightingRepo = sightRepo,
            ackRepo = ackRepo,
            keyWrapper = keyWrapper,
            ackSigner = EcdsaAckSigner(),
            rateLimiter = InMemorySlidingWindowRateLimiter(),
            clockEpochSec = { 1_760_000_000L }
        )

        // 1) Bozuk Base64, boş bayt, 201 B taşma, bilinmeyen kind
        assertEquals(UploadReasonCode.ERR_DECODE_FAILED, pipeline.processSingleRecord(0, UploadRecordInput("full_packet", "!!!not-base64!!!"), 1_760_000_000L).first.reasonCode)
        assertEquals(UploadReasonCode.ERR_SIZE_LIMIT, pipeline.processSingleRecord(0, UploadRecordInput("full_packet", ""), 1_760_000_000L).first.reasonCode)
        assertEquals(UploadReasonCode.ERR_SIZE_LIMIT, pipeline.processSingleRecord(0, UploadRecordInput("full_packet", b64(ByteArray(201))), 1_760_000_000L).first.reasonCode)
        assertEquals(UploadReasonCode.ERR_INVALID_KIND, pipeline.processSingleRecord(0, UploadRecordInput("unknown_kind", b64(ByteArray(20))), 1_760_000_000L).first.reasonCode)

        // 2) TLV 0x05 bozuk uzunluk (10 B), bozuk eğri noktası (33 B 0x04...), uyuşmayan device_id
        val unregSigner = JvmEcdsaP256Signer()
        val unregParsed = P256KeyUtils.parsePublicKey(unregSigner.publicKeyX509())
        val localKey = ByteArray(32) { (0x44 + it).toByte() }
        val m1 = ByteArray(16) { (0x01 + it).toByte() }
        val badLenTlvPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = unregParsed.deviceIdFromSpki, messageId = m1,
                kisaId = KisaIdDeriver.derive(localKey, m1), seq = 0, ageMinutes = 1,
                createdEpochSecHint = 0L, batteryPercent = 50, plainLocation = null, isCoarsePlain = false,
                accuracyMeters = null, peopleCount = null,
                tlvs = listOf(TlvEntry(ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY, ByteArray(10) { 1 }))
            ),
            deviceKey = localKey, signer = unregSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        assertEquals(UploadReasonCode.ERR_CRYPTO_INVALID, pipeline.processSingleRecord(0, UploadRecordInput("full_packet", b64(badLenTlvPkt)), 1_760_000_000L).first.reasonCode)

        val badCurveTlvPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = unregParsed.deviceIdFromSpki, messageId = m1,
                kisaId = KisaIdDeriver.derive(localKey, m1), seq = 0, ageMinutes = 1,
                createdEpochSecHint = 0L, batteryPercent = 50, plainLocation = null, isCoarsePlain = false,
                accuracyMeters = null, peopleCount = null,
                tlvs = listOf(TlvEntry(ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY, ByteArray(33) { 0x04 }))
            ),
            deviceKey = localKey, signer = unregSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        assertEquals(UploadReasonCode.ERR_CRYPTO_INVALID, pipeline.processSingleRecord(0, UploadRecordInput("full_packet", b64(badCurveTlvPkt)), 1_760_000_000L).first.reasonCode)

        val otherSigner = JvmEcdsaP256Signer()
        val otherParsed = P256KeyUtils.parsePublicKey(otherSigner.publicKeyX509())
        val mismatchDevTlvPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = unregParsed.deviceIdFromSpki, messageId = m1,
                kisaId = KisaIdDeriver.derive(localKey, m1), seq = 0, ageMinutes = 1,
                createdEpochSecHint = 0L, batteryPercent = 50, plainLocation = null, isCoarsePlain = false,
                accuracyMeters = null, peopleCount = null,
                tlvs = listOf(TlvEntry(ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY, otherParsed.compressed33))
            ),
            deviceKey = localKey, signer = unregSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        assertEquals(UploadReasonCode.ERR_CRYPTO_INVALID, pipeline.processSingleRecord(0, UploadRecordInput("full_packet", b64(mismatchDevTlvPkt)), 1_760_000_000L).first.reasonCode)

        // 3) Kayıtlı cihazda sahte kisa_id -> ERR_ID_MISMATCH; mock_location bayrağı
        val m2 = ByteArray(16) { (0x11 + it).toByte() }
        val wrongKey = ByteArray(32) { (0x99 + it).toByte() }
        val wrongKisaPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()), messageId = m2,
                kisaId = KisaIdDeriver.derive(wrongKey, m2), seq = 0, ageMinutes = 1,
                createdEpochSecHint = 0L, batteryPercent = 50, plainLocation = GeoPoint(39.9207, 32.8541),
                isCoarsePlain = false, accuracyMeters = 10, peopleCount = 1
            ),
            deviceKey = wrongKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        assertEquals(UploadReasonCode.ERR_ID_MISMATCH, pipeline.processSingleRecord(0, UploadRecordInput("full_packet", b64(wrongKisaPkt)), 1_760_000_000L).first.reasonCode)

        val mockPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = DeviceIdDeriver.derive(victimSigner.publicKeyX509()), messageId = m2,
                kisaId = KisaIdDeriver.derive(victimKey, m2), seq = 0, ageMinutes = 1,
                createdEpochSecHint = 0L, batteryPercent = 50, plainLocation = GeoPoint(39.9207, 32.8541),
                isCoarsePlain = false, accuracyMeters = 10, peopleCount = 1
            ),
            deviceKey = victimKey, signer = victimSigner, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val mockRes = pipeline.processSingleRecord(0, UploadRecordInput("full_packet", b64(mockPkt), isMockLocation = true), 1_760_000_000L).first
        assertEquals("accepted", mockRes.status)
        assertTrue(mockRes.flags.contains("mock_location"))

        // 4) Mini-beacon: yanlış boyut, kayıtsız (HMAC yok -> düşük güven + duplicate), TTL aşımı, mock_location
        assertEquals(UploadReasonCode.ERR_DECODE_FAILED, pipeline.processSingleRecord(0, UploadRecordInput("mini_beacon", b64(ByteArray(19))), 1_760_000_000L).first.reasonCode)
        val mbUnregBytes = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true, peopleCount = 2, batteryPercent = 49, accuracyMeters = 15,
                kisaId = KisaIdDeriver.derive(victimKey, m2), seq = 1, ageMinutes = 5,
                location = GeoPoint(39.9207, 32.8541), fullPacketAvailable = true
            ),
            deviceKey = victimKey, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val mbUnregRes = pipeline.processSingleRecord(0, UploadRecordInput("mini_beacon", b64(mbUnregBytes), isMockLocation = true), 1_760_000_000L).first
        assertEquals("accepted", mbUnregRes.status)
        assertTrue(mbUnregRes.flags.contains("kayıtsız/düşük güven"))
        assertTrue(mbUnregRes.flags.contains("mock_location"))
        assertEquals("duplicate", pipeline.processSingleRecord(0, UploadRecordInput("mini_beacon", b64(mbUnregBytes)), 1_760_000_000L).first.status)

        val mbExpiredBytes = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true, peopleCount = 1, batteryPercent = 49, accuracyMeters = 15,
                kisaId = KisaIdDeriver.derive(victimKey, m2), seq = 2, ageMinutes = 500,
                location = null, fullPacketAvailable = false
            ),
            deviceKey = victimKey, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        assertEquals(UploadReasonCode.ERR_TTL_EXPIRED, pipeline.processSingleRecord(0, UploadRecordInput("mini_beacon", b64(mbExpiredBytes), deviceIdHex = victimIdHex), 1_760_000_000L).first.reasonCode)

        // 5) Sighting: kayıtsız gözlemci, TTL aşımı, ByTempKey hedef + tutarlı konum (<250m) + duplicate + gözlemci hız sınırı
        val unregSightBytes = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = unregParsed.deviceIdFromSpki,
                target = SightingTarget.ByMessageId(m2), rssiAvgDbm = -70, rssiMaxDbm = -65,
                rssiSampleCount = 2, phy = BlePhyType.LE_1M, observerLocation = null, observationAgeMinutes = 1
            ),
            observerSigner = unregSigner
        )
        assertEquals(UploadReasonCode.ERR_DEVICE_UNREGISTERED, pipeline.processSingleRecord(0, UploadRecordInput("sighting", b64(unregSightBytes)), 1_760_000_000L).first.reasonCode)

        val nearSightBytes = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = DeviceIdDeriver.derive(obsSigner.publicKeyX509()),
                target = SightingTarget.ByTempKey(com.canbagi.protocol.SightingTempKey(KisaIdDeriver.derive(victimKey, m2), 1)),
                rssiAvgDbm = -65, rssiMaxDbm = -60, rssiSampleCount = 3, phy = BlePhyType.LE_1M,
                observerLocation = ObserverLocationFix(GeoPoint(39.9208, 32.8542), 10, 1),
                observationAgeMinutes = 2
            ),
            observerSigner = obsSigner
        )
        val sOk = pipeline.processSingleRecord(0, UploadRecordInput("sighting", b64(nearSightBytes)), 1_760_000_000L).first
        assertEquals("accepted", sOk.status)
        assertFalse(sOk.flags.contains("tutarsız"))

        // Aynı gözlemci 2. kez -> duplicate; 3. kez -> maxUploadsPerObserverPerMinute=2 aşıldı -> ERR_RATE_LIMITED
        assertEquals("duplicate", pipeline.processSingleRecord(0, UploadRecordInput("sighting", b64(nearSightBytes)), 1_760_000_000L).first.status)
        assertEquals(UploadReasonCode.ERR_RATE_LIMITED, pipeline.processSingleRecord(0, UploadRecordInput("sighting", b64(nearSightBytes)), 1_760_000_000L).first.reasonCode)
    }
}
