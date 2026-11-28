package com.canbagi.app.platform

import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.ConnectivityMonitor
import com.canbagi.app.domain.LocalStore
import com.canbagi.app.domain.ServerAckEnvelope
import com.canbagi.app.domain.VerifiedOutboxSyncer
import com.canbagi.app.domain.VerifiedUploadApi
import com.canbagi.app.domain.VerifiedUploadOutcome
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.JvmEcdsaP256Signer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * Faz 8 Bölüm C — 6 Tek Sorumluluklu Mutasyon Testi:
 * Her mutasyon (F8_M1..F8_M6) YALNIZCA kendi testi tarafından yakalanır.
 */
class Phase8WiringAndMutationTest {

    private class FakeKeystoreHmacStore(private val keystoreBacked: Boolean) : HmacKeyStore {
        var imported = false
        override fun importDeviceKey(rawKey32: ByteArray) { imported = true }
        override fun hasImportedKey(): Boolean = imported
        override fun isKeystoreBacked(): Boolean = keystoreBacked
        override fun computeHmacSha256(data: ByteArray): ByteArray = ByteArray(32)
    }

    private class InMemLocalStore : LocalStore {
        private val delegate = InMemoryMessageStore()
        private val acks = LinkedHashMap<String, Long>()
        private val sightings = LinkedHashMap<String, ByteArray>()
        override fun upsert(record: StoredMessageRecord, nowMs: Long) = delegate.upsert(record, nowMs)
        override fun findByKey(key: String) = delegate.findByKey(key)
        override fun allRecords() = delegate.allRecords()
        override fun pruneExpired(nowMs: Long) = delegate.pruneExpired(nowMs)
        override fun markUploaded(key: String) = delegate.markUploaded(key)
        override fun count() = delegate.count()
        override fun totalPayloadBytes() = delegate.totalPayloadBytes()
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) { sightings[sightingId] = canonicalBytes }
        override fun pendingSightingIds(): List<String> = sightings.keys.filter { !acks.containsKey(it) }
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
        override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
    }

    private val onlineConn = object : ConnectivityMonitor {
        override fun isInternetAvailable(): Boolean = true
        override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit = {}
    }

    private val fixedClock = object : Clock {
        override fun monotonicMs(): Long = 5_000L
        override fun epochSecondsHint(): Long = 1_764_300_000L
    }

    private fun sampleRecord(key: String = "msg:11"): StoredMessageRecord = StoredMessageRecord(
        key = key, messageIdHex = "11223344556677889900aabbccddeeff", kisaIdHex = "11223344",
        seq = 0, ageMinutes = 1, batteryPercent = 50, payloadBytes = ByteArray(140) { 1 },
        trustLevel = TrustLevel.HIGH_REGISTERED, isTombstone = false, firstSeenMs = 1_000L, lastUpdatedMs = 1_000L
    )

    @Test
    fun f8_m1_registrationRejectsMismatchedDeviceIdFromServer() {
        val signer = JvmEcdsaP256Signer()
        val kB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 7 })
        val fakeTransport = object : RegistrationHttpTransport {
            override fun postRegister(endpointUrl: String, jsonBody: String): Pair<Int, String> =
                201 to """{"device_id_hex":"0000000000000000","k_cihaz_b64":"$kB64","registered_at_epoch_sec":100}"""
        }
        val store = FakeKeystoreHmacStore(keystoreBacked = true)
        val client = DeviceRegistrationClient("https://example.invalid", requireKeystoreBacked = true, transport = fakeTransport)
        val res = client.register(signer, store)
        assertTrue("Sunucu yanlış device_id döndüğünde kayıt reddedilmeli: $res", res is RegistrationResult.InvalidResponse)
        assertFalse("Hatalı yanıtta anahtar içe aktarılmamalı", store.imported)
    }

    @Test
    fun f8_m2_registrationRefusesNonKeystoreInMemoryHmacStore() {
        val signer = JvmEcdsaP256Signer()
        val expectedId = DeviceIdDeriver.derive(signer.publicKeyX509()).joinToString("") { "%02x".format(it) }
        val kB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 9 })
        val fakeTransport = object : RegistrationHttpTransport {
            override fun postRegister(endpointUrl: String, jsonBody: String): Pair<Int, String> =
                201 to """{"device_id_hex":"$expectedId","k_cihaz_b64":"$kB64","registered_at_epoch_sec":100}"""
        }
        val nonKeystore = FakeKeystoreHmacStore(keystoreBacked = false)
        val client = DeviceRegistrationClient("https://example.invalid", requireKeystoreBacked = true, transport = fakeTransport)
        val res = client.register(signer, nonKeystore)
        assertTrue("Keystore destekli olmayan bellek içi depo reddedilmeli: $res", res is RegistrationResult.InvalidResponse)
    }

    @Test
    fun f8_m3_outboxRejectsInvalidServerAckSignature() {
        val serverSigner = JvmEcdsaP256Signer()
        val store = InMemLocalStore().apply { upsert(sampleRecord(), 1_000L) }
        val badSig = ByteArray(64) { 0x55 }
        val badAck = ServerAckEnvelope(
            ackId = "ack-1", targetId = "11223344556677889900aabbccddeeff", issuedAtEpochSec = 100L,
            signatureB64 = Base64.getEncoder().encodeToString(badSig),
            serverPublicKeyB64 = Base64.getEncoder().encodeToString(serverSigner.publicKeyX509())
        )
        val api = object : VerifiedUploadApi {
            override fun uploadWithAck(itemKey: String, payloadBytes: ByteArray) = VerifiedUploadOutcome.Accepted(badAck)
        }
        val syncer = VerifiedOutboxSyncer(store, api, onlineConn, fixedClock)
        val summary = syncer.syncOnce()
        assertEquals("Geçersiz ACK imzasında kayıt yüklendi sayılmamalı", 0, summary.uploadedCount)
        assertFalse("Outbox kaydı temizlenmemeli", store.findByKey("msg:11")!!.uploadedToServer)
    }

    @Test
    fun f8_m4_outboxDoesNotRetryPermanentlyRejectedRecord() {
        val store = InMemLocalStore().apply { upsert(sampleRecord(), 1_000L) }
        var callCount = 0
        val api = object : VerifiedUploadApi {
            override fun uploadWithAck(itemKey: String, payloadBytes: ByteArray): VerifiedUploadOutcome {
                callCount++
                return VerifiedUploadOutcome.PermanentRejected("ERR_CRYPTO_INVALID")
            }
        }
        val syncer = VerifiedOutboxSyncer(store, api, onlineConn, fixedClock)
        val s1 = syncer.syncOnce()
        val s2 = syncer.syncOnce()
        assertEquals("İlk denemede kalıcı ret sayılmalı", 1, s1.permanentRejectedCount)
        assertEquals("Kalıcı reddedilen kayıt 2. kez tekrar gönderilmemeli", 1, callCount)
        assertEquals(0, s2.pendingRemaining)
    }

    @Test
    fun f8_m5_releaseManifestAndNetworkConfigForbidCleartext() {
        val manifest = File("src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        val netCfg = File("src/main/res/xml/network_security_config.xml").readText(Charsets.UTF_8)
        assertTrue("Main manifest usesCleartextTraffic=\"false\" olmalı", manifest.contains("usesCleartextTraffic=\"false\""))
        assertFalse("Main manifest cleartext=true içeremez", manifest.contains("usesCleartextTraffic=\"true\""))
        assertTrue("Release network_security_config cleartextTrafficPermitted=\"false\" olmalı", netCfg.contains("cleartextTrafficPermitted=\"false\""))
        assertFalse("Release network_security_config cleartextTrafficPermitted=\"true\" içeremez", netCfg.contains("cleartextTrafficPermitted=\"true\""))
    }

    @Test
    fun f8_m6_outboxNotClearedWhenServerAckMissing() {
        val store = InMemLocalStore().apply { upsert(sampleRecord(), 1_000L) }
        val api = object : VerifiedUploadApi {
            override fun uploadWithAck(itemKey: String, payloadBytes: ByteArray) = VerifiedUploadOutcome.Accepted(null)
        }
        val syncer = VerifiedOutboxSyncer(store, api, onlineConn, fixedClock)
        val summary = syncer.syncOnce()
        assertEquals("ACK yoksa outbox yüklendi sayılmamalı", 0, summary.uploadedCount)
        assertFalse("ACK olmadan uploadedToServer=true olmamalı", store.findByKey("msg:11")!!.uploadedToServer)
        assertFalse("ACK olmadan isAcked=true olmamalı", store.isAcked("msg:11"))
    }
}
