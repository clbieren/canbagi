package com.canbagi.server

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.TlvEntry
import com.canbagi.protocol.ProtocolConstants
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTarget
import com.canbagi.server.auth.JwtTokenService
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.AckListResponse
import com.canbagi.server.model.DeviceRegisterRequest
import com.canbagi.server.model.DeviceRegisterResponse
import com.canbagi.server.model.IncidentDetailResponse
import com.canbagi.server.model.IncidentListResponse
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.model.UploadRecordInput
import com.canbagi.server.model.UploadEnvelopeResponse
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream

/**
 * Faz 8 A4 — Ana Kabul Testi (10 Adım, Cihazsız JVM):
 * Gerçek Ktor sunucusu + gerçek :protocol + gerçek :core + sahte BLE taşıyıcısı (FakeBleAirway) ile
 * A telefonu SOS -> B yakalar+saklar -> B internete bağlanır -> yükler -> sunucuda olay & ACK -> tombstone -> ret -> kayıtsız mod.
 */
class EndToEndDemoPipelineTest {

    private val json = Json { ignoreUnknownKeys = true }

    private class FakeBleAirway {
        var currentMiniBeacon: ByteArray? = null
        var currentFullPacket: ByteArray? = null
        fun advertise(mini: ByteArray, full: ByteArray) {
            currentMiniBeacon = mini.copyOf()
            currentFullPacket = full.copyOf()
        }
        fun scan(): Pair<ByteArray, ByteArray>? {
            val m = currentMiniBeacon ?: return null
            val f = currentFullPacket ?: return null
            return m.copyOf() to f.copyOf()
        }
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }

    @Test
    fun phase8_endToEndDemoAcceptance_all10Steps() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val config = ServerConfig.testDefault(allowInsecureHttpTest = true)
        val deps = ServerDependencies(config = config, clockEpochSec = { now })
        application { canBagiModule(deps) }

        val jwt = JwtTokenService(config, clockMs = { now * 1000L })
        val opToken = jwt.issueToken("op-demo", OperatorRole.OPERATOR, totpVerified = true)
        val b64 = Base64.getEncoder()
        val airway = FakeBleAirway()

        // ==================== ADIM 1: A (Afetzede) ve B (Gönüllü) sunucuya kaydolur ====================
        val signerA = JvmEcdsaP256Signer()
        val parsedA = P256KeyUtils.parsePublicKey(signerA.publicKeyX509())
        val devIdAHex = HexUtils.toHex(parsedA.deviceIdFromSpki)

        val signerB = JvmEcdsaP256Signer()
        val parsedB = P256KeyUtils.parsePublicKey(signerB.publicKeyX509())
        val devIdBHex = HexUtils.toHex(parsedB.deviceIdFromSpki)

        val regAResp = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), DeviceRegisterRequest(b64.encodeToString(parsedA.compressed33), devIdAHex, "android", "0.8.0")))
        }
        assertEquals("Adım 1a: A kaydı 201 dönmeli", HttpStatusCode.Created, regAResp.status)
        val regA = json.decodeFromString(DeviceRegisterResponse.serializer(), regAResp.bodyAsText())
        assertEquals("Adım 1a: A device_id eşleşmeli", devIdAHex, regA.deviceIdHex)
        val kCihazA = Base64.getDecoder().decode(regA.kCihazB64)
        assertEquals("Adım 1a: k_cihaz 32 B olmalı", 32, kCihazA.size)

        val regBResp = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), DeviceRegisterRequest(b64.encodeToString(parsedB.compressed33), devIdBHex, "android", "0.8.0")))
        }
        assertEquals("Adım 1b: B kaydı 201 dönmeli", HttpStatusCode.Created, regBResp.status)

        // ==================== ADIM 2: A SOS üretir ve Fake BLE üzerinden yayınlar ====================
        val msgIdA = ByteArray(16) { (0xA0 + it).toByte() }
        val kisaIdA = KisaIdDeriver.derive(kCihazA, msgIdA)
        val fullPktA = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = parsedA.deviceIdFromSpki, messageId = msgIdA, kisaId = kisaIdA,
                seq = 0, ageMinutes = 2, createdEpochSecHint = now - 120L, batteryPercent = 42,
                plainLocation = GeoPoint(38.5010, 35.5010), isCoarsePlain = false,
                accuracyMeters = 25, peopleCount = 2, note = "DEMO-SOS-A"
            ),
            deviceKey = kCihazA, signer = signerA, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val miniBeaconA = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true, peopleCount = 2, batteryPercent = 42, accuracyMeters = 25,
                kisaId = kisaIdA, seq = 0, ageMinutes = 2, location = GeoPoint(38.5010, 35.5010),
                fullPacketAvailable = true
            ),
            deviceKey = kCihazA, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        airway.advertise(miniBeaconA, fullPktA)
        assertNotNull("Adım 2: BLE yayını aktif olmalı", airway.scan())

        // ==================== ADIM 3: B yakalar, imzalı sighting üretir, "Cihazda Saklandı" olur ====================
        val storeB = InMemoryMessageStore()
        val (capturedMini, capturedFull) = airway.scan()!!
        assertEquals(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, capturedMini.size)
        val decodedFull = FullPacketCodec.decode(capturedFull)
        val msgIdAHex = HexUtils.toHex(decodedFull.messageId)
        val keyFull = InMemoryMessageStore.keyForMessageId(msgIdAHex)
        storeB.upsert(
            StoredMessageRecord(keyFull, msgIdAHex, HexUtils.toHex(decodedFull.kisaId), 0, 2, 42, capturedFull, TrustLevel.HIGH_REGISTERED, false, 1_000L, 1_000L),
            1_000L
        )
        val sightingB = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true, observerDeviceId = parsedB.deviceIdFromSpki,
                target = SightingTarget.ByMessageId(decodedFull.messageId),
                rssiAvgDbm = -68, rssiMaxDbm = -63, rssiSampleCount = 4,
                phy = com.canbagi.protocol.BlePhyType.LE_1M, observationAgeMinutes = 1,
                observerLocation = com.canbagi.protocol.ObserverLocationFix(GeoPoint(38.5011, 35.5011), 15, 60),
                carrierHopCount = 0
            ),
            observerSigner = signerB
        )
        assertFalse("Adım 3: Yüklenmeden önce rozet 'Cihazda Saklandı' (uploaded=false) olmalı", storeB.findByKey(keyFull)!!.uploadedToServer)

        // ==================== ADIM 4: B'ye internet gelir, gzip zarfla sunucuya yükler ====================
        val uploadPayload = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64.encodeToString(capturedFull)),
                    UploadRecordInput("sighting", b64.encodeToString(sightingB))
                )
            )
        )
        val upResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentEncoding, "gzip")
            contentType(ContentType.Application.Json)
            setBody(gzip(uploadPayload.toByteArray(Charsets.UTF_8)))
        }
        assertEquals("Adım 4: Yükleme 200 dönmeli", HttpStatusCode.OK, upResp.status)
        val upBody = json.decodeFromString(UploadEnvelopeResponse.serializer(), upResp.bodyAsText())
        assertEquals("Adım 4: Hem tam paket hem sighting kabul edilmeli", listOf("accepted", "accepted"), upBody.results.map { it.status })

        // ==================== ADIM 5: Sunucuda olay görünür (GET /v1/incidents) + gözlem kaydı doğru ====================
        val listResp = client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $opToken") }
        assertEquals(HttpStatusCode.OK, listResp.status)
        val incList = json.decodeFromString(IncidentListResponse.serializer(), listResp.bodyAsText())
        assertEquals("Adım 5: 1 açık olay görünmeli", 1, incList.incidents.size)
        val incId = incList.incidents.single().incidentId
        assertEquals("aranıyor", incList.incidents.single().status)
        assertEquals(1, incList.incidents.single().independentObserverCount)

        val detailResp = client.get("/v1/incidents/$incId") { header(HttpHeaders.Authorization, "Bearer $opToken") }
        val detail = json.decodeFromString(IncidentDetailResponse.serializer(), detailResp.bodyAsText())
        assertEquals("Adım 5: Gözlem kaydında B görünmeli", devIdBHex.take(6), detail.sightings.single().observerDeviceIdPrefix)

        // ==================== ADIM 6: İmzalı ACK B'ye döner -> rozet "Sunucuya İletildi" ====================
        val ackResp = client.get("/v1/acks?since=0")
        val ackList = json.decodeFromString(AckListResponse.serializer(), ackResp.bodyAsText())
        val ackForA = ackList.acks.firstOrNull { it.targetId.contains(msgIdAHex, ignoreCase = true) }
        assertNotNull("Adım 6: A için ACK dönmeli", ackForA)
        assertTrue(
            "Adım 6: Sunucu ACK ECDSA imzası geçerli olmalı",
            EcdsaAckSigner.verifyAck(
                ackForA!!.ackId, ackForA.targetId, ackForA.issuedAtEpochSec,
                Base64.getDecoder().decode(ackForA.signatureB64),
                Base64.getDecoder().decode(ackList.serverPublicKeyB64)
            )
        )
        storeB.markUploaded(keyFull)
        assertTrue("Adım 6: ACK sonrası rozet 'Sunucuya İletildi' (uploaded=true) olmalı", storeB.findByKey(keyFull)!!.uploadedToServer)

        // ==================== ADIM 7: Aynı yükleme tekrar edilince mükerrer oluşmaz ====================
        val dupResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentEncoding, "gzip")
            contentType(ContentType.Application.Json)
            setBody(gzip(uploadPayload.toByteArray(Charsets.UTF_8)))
        }
        val dupBody = json.decodeFromString(UploadEnvelopeResponse.serializer(), dupResp.bodyAsText())
        assertEquals("Adım 7: Tekrar yükleme duplicate dönmeli", listOf("duplicate", "duplicate"), dupBody.results.map { it.status })
        val incListAfterDup = json.decodeFromString(
            IncidentListResponse.serializer(),
            client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $opToken") }.bodyAsText()
        )
        assertEquals("Adım 7: Mükerrer olay oluşmamalı", 1, incListAfterDup.incidents.size)

        // ==================== ADIM 8: A "Güvendeyim" tombstone'u olayı kapatır ====================
        val tombA = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = parsedA.deviceIdFromSpki, messageId = msgIdA, kisaId = kisaIdA,
                seq = 1, ageMinutes = 0, createdEpochSecHint = now, batteryPercent = 40,
                plainLocation = null, isCoarsePlain = false, accuracyMeters = null, peopleCount = null,
                note = "TOMBSTONE:SAFE"
            ),
            deviceKey = kCihazA, signer = signerA, privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )
        val tombResp = client.post("/v1/uploads") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UploadEnvelopeRequest.serializer(), UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64.encodeToString(tombA))))))
        }
        assertEquals("accepted", json.decodeFromString(UploadEnvelopeResponse.serializer(), tombResp.bodyAsText()).results.single().status)
        val closedDetail = json.decodeFromString(
            IncidentDetailResponse.serializer(),
            client.get("/v1/incidents/$incId") { header(HttpHeaders.Authorization, "Bearer $opToken") }.bodyAsText()
        )
        assertEquals("Adım 8: Tombstone olayı 'kapatıldı' yapmalı", "kapatıldı", closedDetail.incident.status)

        // ==================== ADIM 9: Sahte imzalı paket reddedilir ve ACK dönmez ====================
        val forgedMsgId = ByteArray(16) { (0xF0 + it).toByte() }
        val forgedPkt = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = parsedA.deviceIdFromSpki, messageId = forgedMsgId,
                kisaId = KisaIdDeriver.derive(kCihazA, forgedMsgId), seq = 0, ageMinutes = 1,
                createdEpochSecHint = now, batteryPercent = 50, plainLocation = GeoPoint(38.52, 35.52),
                isCoarsePlain = false, accuracyMeters = 20, peopleCount = 1, note = "FORGED"
            ),
            deviceKey = kCihazA, signer = signerA
        ).apply { this[size - 1] = (this[size - 1].toInt() xor 0xFF).toByte() }

        val forgedResp = client.post("/v1/uploads") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UploadEnvelopeRequest.serializer(), UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64.encodeToString(forgedPkt))))))
        }
        assertEquals("Adım 9: Sahte imza reddedilmeli", "rejected", json.decodeFromString(UploadEnvelopeResponse.serializer(), forgedResp.bodyAsText()).results.single().status)
        val acksAfterForged = json.decodeFromString(AckListResponse.serializer(), client.get("/v1/acks?since=0").bodyAsText())
        assertFalse("Adım 9: Reddedilen kayda ACK dönmemeli", acksAfterForged.acks.any { it.targetId.contains(HexUtils.toHex(forgedMsgId), ignoreCase = true) })

        // ==================== ADIM 10: Kayıtsız cihaz (TLV 0x05) düşük güven / doğrulanmamış etiketi alır ====================
        val signerC = JvmEcdsaP256Signer()
        val parsedC = P256KeyUtils.parsePublicKey(signerC.publicKeyX509())
        val localKeyC = ByteArray(32) { (0xC0 + it).toByte() }
        val msgIdC = ByteArray(16) { (0xC1 + it).toByte() }
        val unregPktC = FullPacketCodec.encode(
            FullPacket(
                isTest = true, deviceId = parsedC.deviceIdFromSpki, messageId = msgIdC,
                kisaId = KisaIdDeriver.derive(localKeyC, msgIdC), seq = 0, ageMinutes = 1,
                createdEpochSecHint = now, batteryPercent = 55, plainLocation = GeoPoint(38.55, 35.55),
                isCoarsePlain = false, accuracyMeters = 30, peopleCount = 1, note = "UNREG-SOS",
                tlvs = listOf(TlvEntry(0x05, parsedC.compressed33))
            ),
            deviceKey = localKeyC, signer = signerC
        )
        val unregResp = client.post("/v1/uploads") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UploadEnvelopeRequest.serializer(), UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", b64.encodeToString(unregPktC))))))
        }
        assertEquals("Adım 10: Kayıtsız TLV 0x05 kabul edilmeli", "accepted", json.decodeFromString(UploadEnvelopeResponse.serializer(), unregResp.bodyAsText()).results.single().status)
        val finalList = json.decodeFromString(
            IncidentListResponse.serializer(),
            client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $opToken") }.bodyAsText()
        )
        val unregInc = finalList.incidents.first { it.unregisteredDevice }
        assertTrue("Adım 10: Kayıtsız cihaz düşük/doğrulanmamış güven almalı", unregInc.trustLevel == "Doğrulanmamış" || unregInc.trustLevel == "Düşük")
        assertTrue("Adım 10: Gerekçede 'kayıtsız' bulunmalı", unregInc.trustReasons.any { it.contains("kayıtsız", ignoreCase = true) })
    }
}
