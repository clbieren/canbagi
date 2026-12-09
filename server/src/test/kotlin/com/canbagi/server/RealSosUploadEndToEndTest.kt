package com.canbagi.server

import com.canbagi.core.SosLifecycle
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.SightingRecord
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTarget
import com.canbagi.server.auth.JwtTokenService
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.DeviceRegisterRequest
import com.canbagi.server.model.DeviceRegisterResponse
import com.canbagi.server.model.IncidentListResponse
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.UploadEnvelopeRequest
import com.canbagi.server.model.UploadEnvelopeResponse
import com.canbagi.server.model.UploadRecordInput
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
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream

/**
 * Gerçek SosLifecycle -> HttpUploadApi zarf formatı -> canBagiModule -> /v1/incidents E2E testleri.
 * - Çevrimdışı/kayıtsız cihazdan üretilen SOS (TLV 0x05 ile) sunucuda kabul edilip panelde görünmeli.
 * - Kayıtlı cihaz + gözlemci akışı da panelde doğrulanmış olay olarak görünmeli.
 */
class RealSosUploadEndToEndTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun gzip(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }

    @Test
    fun offlineUnregisteredSosLifecyclePacket_isAcceptedViaTlv05AndAppearsOnPanel() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val config = ServerConfig.testDefault(allowInsecureHttpTest = true)
        val deps = ServerDependencies(config = config, clockEpochSec = { now })
        application { canBagiModule(deps) }

        val jwt = JwtTokenService(config, clockMs = { now * 1000L })
        val opToken = jwt.issueToken("op-e2e", OperatorRole.OPERATOR, totpVerified = true)

        // Wi-Fi kapalıyken hiç /v1/devices/register yapmadan SosLifecycle ile gerçek SOS üretilir
        val syntheticKey = ByteArray(32) { (0x40 + it).toByte() }
        val victimSigner = JvmEcdsaP256Signer()
        val lifecycle = SosLifecycle(
            deviceKey = syntheticKey,
            signer = victimSigner,
            isTestBuild = true,
            monotonicMsProvider = { 10_000L },
            epochSecHintProvider = { now }
        )
        val msgId = ByteArray(16) { (it + 1).toByte() }
        val emission = lifecycle.startSos(
            messageId = msgId,
            peopleCount = 3,
            batteryPercent = 72,
            location = GeoPoint(39.92077, 32.85411),
            accuracyMeters = 18,
            note = "TEST-SOS"
        )

        val envJson = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput(
                        kind = "full_packet",
                        payloadB64 = Base64.getEncoder().encodeToString(emission.encodedBytes)
                    )
                )
            )
        )
        val uploadResp = client.post("/v1/uploads") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.ContentEncoding, "gzip")
            setBody(gzip(envJson.toByteArray(Charsets.UTF_8)))
        }
        assertEquals(HttpStatusCode.OK, uploadResp.status)
        val uploadBody = json.decodeFromString(UploadEnvelopeResponse.serializer(), uploadResp.bodyAsText())
        assertEquals(1, uploadBody.results.size)
        assertEquals("TLV 0x05 ile kayıtsız SOS paketi accepted olmalı", "accepted", uploadBody.results.first().status)

        val incResp = client.get("/v1/incidents") {
            header(HttpHeaders.Authorization, "Bearer $opToken")
        }
        assertEquals(HttpStatusCode.OK, incResp.status)
        val incidents = json.decodeFromString(IncidentListResponse.serializer(), incResp.bodyAsText())
        assertEquals("Panelde 1 açık olay görünmeli", 1, incidents.total)
        assertEquals(3, incidents.incidents.first().peopleCount)
        assertTrue(incidents.incidents.first().unregisteredDevice)
    }

    @Test
    fun registeredVictimAndObserverSighting_bothAcceptedAndAppearOnPanel() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val config = ServerConfig.testDefault(allowInsecureHttpTest = true)
        val deps = ServerDependencies(config = config, clockEpochSec = { now })
        application { canBagiModule(deps) }

        val jwt = JwtTokenService(config, clockMs = { now * 1000L })
        val opToken = jwt.issueToken("op-e2e2", OperatorRole.OPERATOR, totpVerified = true)
        val b64 = Base64.getEncoder()

        val victimSigner = JvmEcdsaP256Signer()
        val parsedV = P256KeyUtils.parsePublicKey(victimSigner.publicKeyX509())
        val devIdVHex = HexUtils.toHex(parsedV.deviceIdFromSpki)

        val regVResp = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), DeviceRegisterRequest(b64.encodeToString(parsedV.compressed33), devIdVHex, "android", "0.8.0")))
        }
        assertEquals(HttpStatusCode.Created, regVResp.status)
        val regV = json.decodeFromString(DeviceRegisterResponse.serializer(), regVResp.bodyAsText())
        val kCihazVictim = Base64.getDecoder().decode(regV.kCihazB64)

        val observerSigner = JvmEcdsaP256Signer()
        val parsedO = P256KeyUtils.parsePublicKey(observerSigner.publicKeyX509())
        val devIdOHex = HexUtils.toHex(parsedO.deviceIdFromSpki)
        val regOResp = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), DeviceRegisterRequest(b64.encodeToString(parsedO.compressed33), devIdOHex, "android", "0.8.0")))
        }
        assertEquals(HttpStatusCode.Created, regOResp.status)

        val lifecycle = SosLifecycle(
            deviceKey = kCihazVictim,
            signer = victimSigner,
            isTestBuild = true,
            monotonicMsProvider = { 20_000L },
            epochSecHintProvider = { now }
        )
        val msgId = ByteArray(16) { (0x20 + it).toByte() }
        val emission = lifecycle.startSos(
            messageId = msgId,
            peopleCount = 2,
            batteryPercent = 65,
            location = GeoPoint(39.921, 32.855),
            accuracyMeters = 12,
            note = "TEST-SOS"
        )
        val sighting = SightingRecord(
            isTest = true,
            observerDeviceId = DeviceIdDeriver.derive(observerSigner.publicKeyX509()),
            target = SightingTarget.ByMessageId(msgId),
            rssiAvgDbm = -58,
            rssiMaxDbm = -54,
            rssiSampleCount = 4,
            phy = com.canbagi.protocol.BlePhyType.LE_1M,
            observationAgeMinutes = 0,
            observerLocation = null,
            carrierHopCount = 0
        )
        val sightingBytes = SightingRecordCodec.encode(sighting, observerSigner)

        val envJson = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", b64.encodeToString(emission.encodedBytes)),
                    UploadRecordInput("sighting", b64.encodeToString(sightingBytes))
                )
            )
        )
        val uploadResp = client.post("/v1/uploads") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.ContentEncoding, "gzip")
            setBody(gzip(envJson.toByteArray(Charsets.UTF_8)))
        }
        assertEquals(HttpStatusCode.OK, uploadResp.status)
        val parsedUpload = json.decodeFromString(UploadEnvelopeResponse.serializer(), uploadResp.bodyAsText())
        assertEquals("accepted", parsedUpload.results[0].status)
        assertEquals("accepted", parsedUpload.results[1].status)

        val incResp = client.get("/v1/incidents") {
            header(HttpHeaders.Authorization, "Bearer $opToken")
        }
        val incidents = json.decodeFromString(IncidentListResponse.serializer(), incResp.bodyAsText())
        assertEquals(1, incidents.total)
        val inc = incidents.incidents.first()
        assertFalse(inc.unregisteredDevice)
        assertEquals(2, inc.peopleCount)
        assertEquals(1, inc.independentObserverCount)
    }
}
