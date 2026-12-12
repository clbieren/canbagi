package com.canbagi.server

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.SosLifecycle
import com.canbagi.core.sync.SyncCodec
import com.canbagi.core.sync.SyncEngine
import com.canbagi.core.sync.SyncEngineConfig
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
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
 * Faz 14 G7 — Sunucu Uctan Uca (JVM) 10 Adimli A -> B -> C -> Sunucu Testi:
 * (1) A/B/C kaydolur -> (2) A SOS yayinlar -> (3) B hop=0 yakalar -> (4) C SYNC ile hop=1 alir ->
 * (5) C yukler -> (6) /v1/incidents olay kaynak imzali gorunur, C/B sighting ayri ->
 * (7) B de yuklerse tek olay (idempotency) -> (8) sahte kaynak imzali red & ACK yok ->
 * (9) kotu niyetli tasiyici hop>1 / bozuk parca reddi -> (10) A Guvendeyim tombstone relay ile C'den kapanir.
 */
class RelayEndToEndServerTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun gzip(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }

    private suspend fun registerDevice(
        client: io.ktor.client.HttpClient,
        signer: JvmEcdsaP256Signer
    ): Pair<ByteArray, ByteArray> {
        val parsed = P256KeyUtils.parsePublicKey(signer.publicKeyX509())
        val req = DeviceRegisterRequest(
            publicKeyB64 = Base64.getEncoder().encodeToString(parsed.compressed33),
            deviceIdHex = HexUtils.toHex(parsed.deviceIdFromSpki),
            platform = "android",
            appVersion = "0.14.0-e2e"
        )
        val resp = client.post("/v1/devices/register") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(DeviceRegisterRequest.serializer(), req))
        }
        assertEquals("Cihaz kaydi 201 donmelidir", HttpStatusCode.Created, resp.status)
        val body = json.decodeFromString(DeviceRegisterResponse.serializer(), resp.bodyAsText())
        return parsed.deviceIdFromSpki to Base64.getDecoder().decode(body.kCihazB64)
    }

    @Test
    fun g7_tenStepRelayEndToEndFromAToBToCToServerIncludingMaliciousAndTombstoneClosure() = testApplication {
        val now = System.currentTimeMillis() / 1000L
        val config = ServerConfig.testDefault(allowInsecureHttpTest = true)
        val deps = ServerDependencies(config = config, clockEpochSec = { now })
        application { canBagiModule(deps) }

        val jwt = JwtTokenService(config, clockMs = { now * 1000L })
        val opToken = jwt.issueToken("op-relay-e2e", OperatorRole.OPERATOR, totpVerified = true)

        // 1) A, B, C sunucuya kaydolur
        val signerA = JvmEcdsaP256Signer()
        val signerB = JvmEcdsaP256Signer()
        val signerC = JvmEcdsaP256Signer()
        val (devIdA, keyA) = registerDevice(client, signerA)
        val (devIdB, _) = registerDevice(client, signerB)
        val (devIdC, _) = registerDevice(client, signerC)

        val ackResp = client.get("/v1/acks?since=0")
        assertEquals(HttpStatusCode.OK, ackResp.status)
        val serverPubX509 = deps.ackSigner.publicKeyX509()

        // 2) A SOS yayınlar
        val lifecycleA = SosLifecycle(
            deviceKey = keyA,
            signer = signerA,
            isTestBuild = true,
            monotonicMsProvider = { 10_000L },
            epochSecHintProvider = { now },
            includeUnregisteredPubKeyTlv = false
        )
        val msgIdA = ByteArray(16) { (0x90 + it).toByte() }
        val emissionA = lifecycleA.startSos(
            messageId = msgIdA,
            peopleCount = 3,
            batteryPercent = 64,
            location = GeoPoint(39.92077, 32.85411),
            accuracyMeters = 15,
            note = "TEST-SOS"
        )

        // 3) B (A menzilinde) hop=0 tam paketi alır + B sighting üretir
        val syncB = SyncEngine(
            localSigner = signerB,
            serverPublicKeyX509 = serverPubX509,
            store = InMemoryMessageStore(),
            config = SyncEngineConfig(multiHopEnabled = false, ttlHop = 1, maxTransferRecords = 5, maxTransferBytes = 4096)
        )
        syncB.ingestDirectFullPacket(
            sourcePayload = emissionA.encodedBytes,
            sourcePublicKeyX509 = signerA.publicKeyX509(),
            batteryPercent = 64,
            isTombstone = false,
            nowMs = 11_000L
        )
        val sightingB = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true,
                observerDeviceId = devIdB,
                target = SightingTarget.ByMessageId(msgIdA),
                rssiAvgDbm = -60,
                rssiMaxDbm = -58,
                rssiSampleCount = 4,
                phy = com.canbagi.protocol.BlePhyType.LE_1M,
                observationAgeMinutes = 0,
                observerLocation = null,
                carrierHopCount = 0
            ),
            observerSigner = signerB
        )

        // 4) C (A menzili dışı) B ile SYNC yapar, A'nın kaydını hop=1 olarak alır + C sighting üretir
        val storeC = InMemoryMessageStore()
        val syncC = SyncEngine(
            localSigner = signerC,
            serverPublicKeyX509 = serverPubX509,
            store = storeC,
            config = SyncEngineConfig(multiHopEnabled = false, ttlHop = 1, maxTransferRecords = 5, maxTransferBytes = 4096)
        )
        val transferBtoC = syncB.buildTransferFrameBytes(devIdC, syncC.buildSummaryVectorBytes(0), now)
        val repC = syncC.receiveTransferFrameBytes(
            frameBytes = transferBtoC,
            nowMs = 13_000L,
            resolveSourcePublicKey = { null },
            resolveCarrierPublicKey = { hex -> if (hex == HexUtils.toHex(devIdB)) signerB.publicKeyX509() else null },
            allowUnverifiedSource = true
        )
        assertEquals("C SYNC ile 1 kayit almalidir", 1, repC.acceptedRecords)
        val msgIdHex = HexUtils.toHex(msgIdA)
        val recOnC = syncC.findRecord(msgIdHex)!!
        assertEquals("C'deki kayit hop=1 olmalidir", 1, recOnC.hopCount)
        val sightingC = SightingRecordCodec.encode(
            SightingRecord(
                isTest = true,
                observerDeviceId = devIdC,
                target = SightingTarget.ByMessageId(msgIdA),
                rssiAvgDbm = -76,
                rssiMaxDbm = -74,
                rssiSampleCount = 1,
                phy = com.canbagi.protocol.BlePhyType.LE_1M,
                observationAgeMinutes = 0,
                observerLocation = null,
                carrierHopCount = 1
            ),
            observerSigner = signerC
        )

        // 5) C internete bağlanır -> aktarılan full_packet + C sighting yükler
        val uploadCEnv = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(recOnC.payloadBytes)),
                    UploadRecordInput("sighting", Base64.getEncoder().encodeToString(sightingC))
                )
            )
        )
        val upCResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header(HttpHeaders.ContentEncoding, "gzip")
            setBody(gzip(uploadCEnv.toByteArray(Charsets.UTF_8)))
        }
        assertEquals(HttpStatusCode.OK, upCResp.status)
        val upCBody = json.decodeFromString(UploadEnvelopeResponse.serializer(), upCResp.bodyAsText())
        assertEquals("C'nin aktardigi kaynak paket sunucuda accepted olmalidir", "accepted", upCBody.results[0].status)
        assertEquals("C sighting accepted olmalidir", "accepted", upCBody.results[1].status)
        assertTrue("Sunucu ACK uretilmelidir", upCBody.acks.isNotEmpty())

        // 6 & 7) B de yüklerse -> tek olay (idempotency), B ve C sighting'leri ayrı
        val uploadBEnv = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(
                records = listOf(
                    UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(emissionA.encodedBytes)),
                    UploadRecordInput("sighting", Base64.getEncoder().encodeToString(sightingB))
                )
            )
        )
        val upBResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header(HttpHeaders.ContentEncoding, "gzip")
            setBody(gzip(uploadBEnv.toByteArray(Charsets.UTF_8)))
        }
        assertEquals(HttpStatusCode.OK, upBResp.status)
        val upBBody = json.decodeFromString(UploadEnvelopeResponse.serializer(), upBResp.bodyAsText())
        assertEquals("B ayni paketi yukleyince duplicate donmelidir (idempotency)", "duplicate", upBBody.results[0].status)

        val incResp = client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $opToken") }
        val incidents = json.decodeFromString(IncidentListResponse.serializer(), incResp.bodyAsText())
        assertEquals("Idempotency geregi panelde TEK olay gorunmelidir", 1, incidents.total)
        val inc = incidents.incidents.first()
        assertEquals("Olayda 3 kisi bilgisi korunmalidir", 3, inc.peopleCount)
        assertEquals("Hem B hem C ayri gozlemci olarak sayilmalidir (2)", 2, inc.independentObserverCount)
        assertEquals("Olay baslangicta 'aranıyor' olmalidir", "aranıyor", inc.status)

        // 8) Sahte kaynak imzalı aktarılan kayıt reddedilir ve ACK dönmez
        val forgedBytes = emissionA.encodedBytes.copyOf()
        forgedBytes[forgedBytes.size - 1] = (forgedBytes.last().toInt() xor 0xFF).toByte()
        val forgedEnv = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(forgedBytes))))
        )
        val forgedResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header(HttpHeaders.ContentEncoding, "gzip")
            setBody(gzip(forgedEnv.toByteArray(Charsets.UTF_8)))
        }
        val forgedBody = json.decodeFromString(UploadEnvelopeResponse.serializer(), forgedResp.bodyAsText())
        assertEquals("Sahte kaynak imzali paket sunucuda rejected olmalidir", "rejected", forgedBody.results[0].status)
        assertEquals("Sahte imza icin ACK donmemelidir", 0, forgedBody.acks.size)

        // 9) Kötü niyetli taşıyıcı hop > 1 (hop=2) SYNC çerçevesi reddedilir
        val evilHopBytes = transferBtoC.copyOf()
        // Frame Header (7 B) sonrasındaki ilk kaydın ilk baytı hop_count -> 2 yap
        evilHopBytes[7] = 0x02
        var hopRejected = false
        try {
            syncC.receiveTransferFrameBytes(evilHopBytes, 15_000L, { null }, { signerB.publicKeyX509() }, allowUnverifiedSource = true)
        } catch (_: Exception) {
            hopRejected = true
        }
        assertTrue("hop>1 manipule tasiyici cercevesi reddedilmelidir", hopRejected)

        // 10) Tombstone (A Güvendeyim) B -> C relay yoluyla sunucuya ulaşıp olayı kapatır
        val tombEmission = lifecycleA.markSafeAndClose(batteryPercent = 62)
        syncB.ingestDirectFullPacket(tombEmission.encodedBytes, signerA.publicKeyX509(), 62, isTombstone = true, nowMs = 20_000L)
        val tombTransfer = syncB.buildTransferFrameBytes(devIdC, syncC.buildSummaryVectorBytes(0), now + 10)
        val repTombC = syncC.receiveTransferFrameBytes(tombTransfer, 21_000L, { null }, { signerB.publicKeyX509() }, allowUnverifiedSource = true)
        assertEquals("Tombstone SYNC ile C'ye ulasmalidir", 1, repTombC.acceptedRecords)
        val tombOnC = syncC.findRecord(msgIdHex)!!
        assertTrue("C'deki guncellenen kayit tombstone olmalidir", tombOnC.isTombstone)

        val tombEnv = json.encodeToString(
            UploadEnvelopeRequest.serializer(),
            UploadEnvelopeRequest(records = listOf(UploadRecordInput("full_packet", Base64.getEncoder().encodeToString(tombOnC.payloadBytes))))
        )
        val tombResp = client.post("/v1/uploads") {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            header(HttpHeaders.ContentEncoding, "gzip")
            setBody(gzip(tombEnv.toByteArray(Charsets.UTF_8)))
        }
        val tombBody = json.decodeFromString(UploadEnvelopeResponse.serializer(), tombResp.bodyAsText())
        assertEquals("Tombstone sunucuda accepted olmalidir", "accepted", tombBody.results[0].status)

        val closedIncResp = client.get("/v1/incidents") { header(HttpHeaders.Authorization, "Bearer $opToken") }
        val closedList = json.decodeFromString(IncidentListResponse.serializer(), closedIncResp.bodyAsText())
        val closedMatch = closedList.incidents.first()
        assertFalse("Tombstone sonrası olay 'aranıyor' kalmamalıdır", closedMatch.status == "aranıyor")
        assertTrue("Tombstone sonrası olay durumu 'kurtarıldı' / 'yanlış ihbar' vb. olmalıdır", closedMatch.status != "aranıyor")
    }
}
