package com.canbagi.server

import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.server.auth.JwtTokenService
import com.canbagi.server.config.RateLimitConfig
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.AckListResponse
import com.canbagi.server.model.DeviceRegisterRequest
import com.canbagi.server.model.DeviceRegisterResponse
import com.canbagi.server.model.IncidentDetailResponse
import com.canbagi.server.model.IncidentListResponse
import com.canbagi.server.model.IncidentStatusUpdateRequest
import com.canbagi.server.model.IncidentSummaryDto
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.RegisteredDevice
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
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.GZIPOutputStream

class ServerHttpApiTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun gzip(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }

    private fun locateGoldenVectorsFile(): File {
        val candidates = listOf(
            File("../docs/golden/golden_vectors.json"),
            File("docs/golden/golden_vectors.json"),
            File("../../docs/golden/golden_vectors.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("golden_vectors.json bulunamadı (cwd=${File(".").absolutePath})")
    }

    @Test
    fun all70GoldenVectorsOverHttp_validAcceptedAndInvalidRejected() = testApplication {
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(
                allowInsecureHttpTest = true,
                maxTtlMinutes = 65_535,
                rateLimitConfig = RateLimitConfig(maxUploadsPerDevicePerMinute = 1000, maxUploadsPerObserverPerMinute = 1000)
            ),
            clockEpochSec = { 1_760_000_000L }
        )
        application { canBagiModule(deps) }

        val root = json.parseToJsonElement(locateGoldenVectorsFile().readText(Charsets.UTF_8)).jsonObject
        val keys = root["test_only_keys"]!!.jsonObject
        val kCihaz = HexUtils.fromHex(keys["device_key_hex"]!!.jsonPrimitive.content)
        val pubX509 = HexUtils.fromHex(keys["ecdsa_p256_public_key_x509_hex"]!!.jsonPrimitive.content)
        val parsed = P256KeyUtils.parsePublicKey(pubX509)
        val devIdHex = HexUtils.toHex(parsed.deviceIdFromSpki)

        deps.deviceRepo.save(
            RegisteredDevice(
                deviceIdHex = devIdHex,
                altDeviceIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed),
                publicKeyX509 = parsed.x509Spki,
                publicKeyCompressed33 = parsed.compressed33,
                wrappedKCihaz = deps.keyWrapper.wrap(kCihaz),
                keyVersion = deps.keyWrapper.keyVersion,
                platform = "android",
                appVersion = "test",
                registeredAtEpochSec = 1_760_000_000L
            )
        )

        val vectors = root["vectors"]!!.jsonArray
        assertEquals("70 altın vektör bekleniyor", 70, vectors.size)

        var validChecked = 0
        var invalidChecked = 0
        for (vEl in vectors) {
            val v = vEl.jsonObject
            val id = v["id"]!!.jsonPrimitive.content
            val kind = v["kind"]!!.jsonPrimitive.content
            val expectValid = v["valid"]!!.jsonPrimitive.boolean
            val rawHex = v["hex"]!!.jsonPrimitive.content
            val rawBytes = HexUtils.fromHex(rawHex)

            val apiKind = when (kind) {
                "mini_beacon" -> "mini_beacon"
                "full_packet" -> "full_packet"
                "sighting_record" -> "sighting"
                else -> error("Bilinmeyen vektör türü: $kind")
            }

            val reqObj = UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput(
                        kind = apiKind,
                        payloadB64 = Base64.getEncoder().encodeToString(rawBytes),
                        deviceIdHex = if (apiKind == "mini_beacon") devIdHex else null
                    )
                )
            )
            val resp = client.post("/v1/uploads") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(UploadEnvelopeRequest.serializer(), reqObj))
            }
            assertEquals("Vektör $id HTTP 200 dönmeli", HttpStatusCode.OK, resp.status)
            val body = json.decodeFromString(UploadEnvelopeResponse.serializer(), resp.bodyAsText())
            val res = body.results.single()

            if (expectValid) {
                validChecked++
                assertTrue(
                    "Geçerli vektör $id kabul veya duplicate olmalı, gelen: ${res.status}/${res.reasonCode}",
                    res.status == "accepted" || res.status == "duplicate"
                )
            } else {
                invalidChecked++
                assertEquals(
                    "Geçersiz vektör $id reddedilmeli, gelen: ${res.status}/${res.reasonCode}",
                    "rejected",
                    res.status
                )
            }
        }
        assertEquals(35, validChecked)
        assertEquals(35, invalidChecked)
    }

    @Test
    fun registerDevice_tlsGuardAndCompressed33BKey() = testApplication {
        val deps = ServerDependencies(config = ServerConfig.testDefault(allowInsecureHttpTest = false))
        application { canBagiModule(deps) }

        val signer = JvmEcdsaP256Signer()
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val req = DeviceRegisterRequest(
            publicKeyB64 = Base64.getEncoder().encodeToString(parsed.compressed33),
            deviceIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed),
            platform = "android",
            appVersion = "0.1.0-spike"
        )

        // TLS olmadan -> 403 Forbidden
        val blocked = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), req))
        }
        assertEquals(HttpStatusCode.Forbidden, blocked.status)

        // X-Forwarded-Proto: https -> 201 Created + 32 B k_cihaz
        val ok = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            header("X-Forwarded-Proto", "https")
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), req))
        }
        assertEquals(HttpStatusCode.Created, ok.status)
        val regResp = json.decodeFromString(DeviceRegisterResponse.serializer(), ok.bodyAsText())
        assertEquals(32, Base64.getDecoder().decode(regResp.kCihazB64).size)

        // Uyuşmayan device_id -> 400 BadRequest
        val badReq = req.copy(deviceIdHex = "0000000000000000")
        val badResp = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            header("X-Forwarded-Proto", "https")
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), badReq))
        }
        assertEquals(HttpStatusCode.BadRequest, badResp.status)
    }

    @Test
    fun gzipUpload_idempotency3x_gzipBomb413_malformedJsonAndSqlInjection() = testApplication {
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(allowInsecureHttpTest = true, maxEnvelopeDecompressedBytes = 64 * 1024),
            clockEpochSec = { 1_760_000_000L }
        )
        application { canBagiModule(deps) }

        val signer = JvmEcdsaP256Signer()
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val regResp = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    DeviceRegisterRequest.serializer(),
                    DeviceRegisterRequest(
                        publicKeyB64 = Base64.getEncoder().encodeToString(parsed.compressed33),
                        deviceIdHex = HexUtils.toHex(parsed.deviceIdFromSpki),
                        platform = "android",
                        appVersion = "0.1.0"
                    )
                )
            )
        }
        val kCihaz = Base64.getDecoder().decode(
            json.decodeFromString(DeviceRegisterResponse.serializer(), regResp.bodyAsText()).kCihazB64
        )

        val msgId = ByteArray(16) { (0xAA + it).toByte() }
        val pktBytes = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = parsed.deviceIdFromSpki,
                messageId = msgId,
                kisaId = KisaIdDeriver.derive(kCihaz, msgId),
                seq = 0,
                ageMinutes = 3,
                createdEpochSecHint = 0L,
                batteryPercent = 55,
                plainLocation = GeoPoint(39.9207, 32.8541),
                isCoarsePlain = false,
                accuracyMeters = 10,
                peopleCount = 2,
                note = "'; DROP TABLE sos_messages; --\u0000"
            ),
            deviceKey = kCihaz,
            signer = signer,
            privacyMode = LocationPrivacyMode.PRECISE_PLAIN
        )

        val envJson = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(pktBytes))))
        )
        val gzBody = gzip(envJson.toByteArray(Charsets.UTF_8))

        // Aynı gzip yüklemesini 3 kez gönder -> 1 accepted + 2 duplicate, DB'de tek kayıt!
        val r1 = client.post("/v1/uploads") {
            header(HttpHeaders.ContentEncoding, "gzip")
            contentType(ContentType.Application.Json)
            setBody(gzBody)
        }
        val r2 = client.post("/v1/uploads") {
            header(HttpHeaders.ContentEncoding, "gzip")
            contentType(ContentType.Application.Json)
            setBody(gzBody)
        }
        val r3 = client.post("/v1/uploads") {
            header(HttpHeaders.ContentEncoding, "gzip")
            contentType(ContentType.Application.Json)
            setBody(gzBody)
        }
        assertEquals(HttpStatusCode.OK, r1.status)
        assertFalse("Yanıtta koordinat sızmamalı", r1.bodyAsText().contains("39.9207"))
        assertEquals("accepted", json.decodeFromString(UploadEnvelopeResponse.serializer(), r1.bodyAsText()).results[0].status)
        assertEquals("duplicate", json.decodeFromString(UploadEnvelopeResponse.serializer(), r2.bodyAsText()).results[0].status)
        assertEquals("duplicate", json.decodeFromString(UploadEnvelopeResponse.serializer(), r3.bodyAsText()).results[0].status)
        assertEquals(1, deps.messageRepo.findAll().size)

        // GET /v1/acks imza doğrulaması
        val acksResp = client.get("/v1/acks?since=0")
        assertEquals(HttpStatusCode.OK, acksResp.status)
        val ackList = json.decodeFromString(AckListResponse.serializer(), acksResp.bodyAsText())
        assertTrue(ackList.acks.isNotEmpty())
        val serverPub = Base64.getDecoder().decode(ackList.serverPublicKeyB64)
        val firstAck = ackList.acks.first()
        assertTrue(
            EcdsaAckSigner.verifyAck(
                firstAck.ackId,
                firstAck.targetId,
                firstAck.issuedAtEpochSec,
                Base64.getDecoder().decode(firstAck.signatureB64),
                serverPub
            )
        )

        // Gzip bombası: 512 KiB sıfır sıkıştırılınca ~600 B olur, açılınca 64 KiB sınırını aşar -> 413!
        val bombGz = gzip(ByteArray(512 * 1024))
        val bombResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentEncoding, "gzip")
            contentType(ContentType.Application.Json)
            setBody(bombGz)
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, bombResp.status)

        // Bozuk JSON -> 400 BadRequest
        val badJson = client.post("/v1/uploads") {
            contentType(ContentType.Application.Json)
            setBody("{not-valid-json")
        }
        assertEquals(HttpStatusCode.BadRequest, badJson.status)
    }

    @Test
    fun incidentsRbac_viewerForbiddenOnMutation_operatorSucceeds_andAuditLogRecorded() = testApplication {
        val nowSec = System.currentTimeMillis() / 1000L
        val deps = ServerDependencies(
            config = ServerConfig.testDefault(allowInsecureHttpTest = true),
            clockEpochSec = { nowSec }
        )
        application { canBagiModule(deps) }

        val jwt = JwtTokenService(deps.config, clockMs = { nowSec * 1000L })
        val viewerToken = jwt.issueToken("u-viewer", OperatorRole.VIEWER)
        val operatorToken = jwt.issueToken("u-op", OperatorRole.OPERATOR, totpVerified = true)

        // Yetkisiz erişim -> 401
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/incidents").status)

        // 2 ayrı cihaz (10 m arayla, toplam 5 kişi -> device_count=2, people_count=5!)
        val s1 = JvmEcdsaP256Signer()
        val s2 = JvmEcdsaP256Signer()
        for ((idx, pair) in listOf(s1 to Pair(2, GeoPoint(39.9207, 32.8541)), s2 to Pair(3, GeoPoint(39.92075, 32.85415))).withIndex()) {
            val (signer, info) = pair
            val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
            val k = ByteArray(32) { (0x10 * (idx + 1) + it).toByte() }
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
                    registeredAtEpochSec = 1_760_000_000L
                )
            )
            val mId = ByteArray(16) { (idx * 20 + it).toByte() }
            val pkt = FullPacketCodec.encode(
                FullPacket(
                    isTest = true,
                    deviceId = parsed.deviceIdFromSpki,
                    messageId = mId,
                    kisaId = KisaIdDeriver.derive(k, mId),
                    seq = 0,
                    ageMinutes = 5,
                    createdEpochSecHint = 0L,
                    batteryPercent = if (idx == 0) 22 else 65,
                    plainLocation = info.second,
                    isCoarsePlain = false,
                    accuracyMeters = 12,
                    peopleCount = info.first
                ),
                deviceKey = k,
                signer = signer,
                privacyMode = LocationPrivacyMode.PRECISE_PLAIN
            )
            client.post("/v1/uploads") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(UploadEnvelopeRequest.serializer(), UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(pkt))))))
            }
        }

        // Viewer listeler -> 200, tek küme, device_count=2, people_count=5, min_battery=22
        val listResp = client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $viewerToken") }
        assertEquals(HttpStatusCode.OK, listResp.status)
        val incList = json.decodeFromString(IncidentListResponse.serializer(), listResp.bodyAsText())
        assertEquals(1, incList.incidents.size)
        val inc = incList.incidents[0]
        assertEquals(2, inc.deviceCount)
        assertEquals(5, inc.peopleCount)
        assertEquals(22, inc.minBatteryPercent)

        // Viewer durum değiştiremez -> 403 Forbidden
        val denied = client.post("/v1/incidents/${inc.incidentId}/status") {
            header(HttpHeaders.Authorization, "Bearer $viewerToken")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(IncidentStatusUpdateRequest.serializer(), IncidentStatusUpdateRequest("kurtarıldı")))
        }
        assertEquals(HttpStatusCode.Forbidden, denied.status)

        // Operator durum değiştirebilir -> 200 OK
        val updated = client.post("/v1/incidents/${inc.incidentId}/status") {
            header(HttpHeaders.Authorization, "Bearer $operatorToken")
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(IncidentStatusUpdateRequest.serializer(), IncidentStatusUpdateRequest("kurtarıldı")))
        }
        assertEquals(HttpStatusCode.OK, updated.status)
        assertEquals("kurtarıldı", json.decodeFromString(IncidentSummaryDto.serializer(), updated.bodyAsText()).status)

        // Ayrıntı okuma
        val detail = client.get("/v1/incidents/${inc.incidentId}") {
            header(HttpHeaders.Authorization, "Bearer $operatorToken")
        }
        assertEquals(HttpStatusCode.OK, detail.status)
        assertEquals(2, json.decodeFromString(IncidentDetailResponse.serializer(), detail.bodyAsText()).members.size)

        // Denetim izi: okuma, reddedilen güncelleme ve başarılı güncelleme kaydedilmiş olmalı ve koordinat İÇERMEMELİ
        val audits = deps.auditRepo.findAll()
        assertTrue(audits.any { it.action == "LIST_INCIDENTS" && it.actorId == "u-viewer" })
        assertTrue(audits.any { it.action == "UPDATE_INCIDENT_STATUS_DENIED" && it.actorId == "u-viewer" })
        assertTrue(audits.any { it.action == "UPDATE_INCIDENT_STATUS" && it.actorId == "u-op" })
        assertTrue(audits.none { it.details.contains("39.92") || it.details.contains("32.85") })
    }
}
