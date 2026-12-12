package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStoreConfig
import com.canbagi.core.SosLifecycle
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SignedServerAck
import com.canbagi.core.sync.SyncCodec
import com.canbagi.core.sync.SyncEngine
import com.canbagi.core.sync.SyncEngineConfig
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 14 G5 — Depo birleştirme (doğrudan > aktarılan), TTL source age, outbox + C sighting,
 * sunucu ACK yayılımı ve ADR-014 uyum testleri (kırmızı->yeşil).
 */
class RelayStoreMergeAndOutboxTest {

    private fun newLocalStore(config: MessageStoreConfig = MessageStoreConfig()): LocalStore =
        object : LocalStore, com.canbagi.core.MessageStore by InMemoryMessageStore(config) {
            private val acks = LinkedHashMap<String, Long>()
            private val sightings = LinkedHashMap<String, ByteArray>()
            override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) { sightings[sightingId] = canonicalBytes }
            override fun pendingSightingIds(): List<String> = sightings.keys.toList()
            override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
            override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
        }

    @Test
    fun g5_mergesRelayedAndDirectWithDirectWinning_appliesSourceAgeTtl_andKeepsAdr014Intact() {
        var nowMs = 1_000_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L + nowMs / 1_000L
        }
        val ttlMs = 72L * 3_600_000L
        val store = newLocalStore(MessageStoreConfig(ttlMs = ttlMs))
        val signerA = JvmEcdsaP256Signer()
        val keyA = ByteArray(32) { (0x20 + it).toByte() }
        val msgIdA = ByteArray(16) { (0x70 + it).toByte() }
        val emissionA = SosLifecycle(
            deviceKey = keyA,
            signer = signerA,
            isTestBuild = true,
            monotonicMsProvider = { clock.monotonicMs() },
            epochSecHintProvider = { clock.epochSecondsHint() }
        ).startSos(msgIdA, 3, 60, GeoPoint(39.9, 32.8), 12)
        val msgIdHex = emissionA.packet.messageId.joinToString("") { "%02x".format(it) }
        val kisaIdHex = emissionA.packet.kisaId.joinToString("") { "%02x".format(it) }

        val repo = NearbyCallsRepository(store = store, clock = clock)

        // 1) Önce aktarılan kayıt (hop=1, age=10 dk) eklenir
        val relayedRec = StoredMessageRecord(
            key = InMemoryMessageStore.keyForMessageId(msgIdHex),
            messageIdHex = msgIdHex,
            kisaIdHex = kisaIdHex,
            seq = emissionA.packet.seq,
            ageMinutes = 10,
            batteryPercent = 60,
            payloadBytes = emissionA.encodedBytes,
            trustLevel = TrustLevel.LOW_UNREGISTERED,
            isTombstone = false,
            firstSeenMs = nowMs,
            lastUpdatedMs = nowMs,
            hopCount = 1,
            carrierIdHash = "b1b2",
            relayedReceivedMs = nowMs
        )
        store.upsert(relayedRec, nowMs)
        repo.onStoreChanged()
        assertEquals("Baslangicta listede 1 aktarilan satir olmalidir", 1, repo.calls.value.size)
        assertTrue("Satir aktarilan olarak isaretlenmelidir", repo.calls.value[0].isRelayed)

        // 2) 5 dk geçince aktarılan yaş 10 + 5 = 15 dk görünmeli
        nowMs += 5 * 60_000L
        repo.onStoreChanged()
        assertEquals("Aktarilan cagri yasi age_min + gecen sure (15 dk) olmalidir", 15, repo.calls.value[0].ageMinutes)

        // 3) ADR-014 çözülmemiş başka bir çağrı mini-beacon ile çakışma olmamalı
        val otherMini = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 50,
                accuracyMeters = 15,
                kisaId = byteArrayOf(1, 2, 3, 4),
                seq = 1,
                ageMinutes = 0,
                location = GeoPoint(39.91, 32.81),
                fullPacketAvailable = true
            ),
            keyA
        )
        store.upsert(
            StoredMessageRecord("mini:01020304:1", null, "01020304", 1, 0, 50, otherMini, TrustLevel.LOW_UNREGISTERED, false, nowMs, nowMs),
            nowMs
        )
        repo.onStoreChanged()
        assertEquals("ADR-014 mini-beacon satiri ayri korunmalidir", 2, repo.calls.value.size)

        // 4) Aynı çağrı doğrudan da duyulunca TEK satıra birleşmeli ve doğrudan (hop=0) kazanmalı!
        val signerC = JvmEcdsaP256Signer()
        val relayCoord = VolunteerRelayCoordinator(signerC, store, clock, isTestBuild = true)
        relayCoord.onFullPacketCaptured(emissionA.encodedBytes, rssiAvgDbm = -68, rssiMaxDbm = -64, sampleCount = 3)
        repo.onStoreChanged()

        val mergedList = repo.calls.value.filter { it.kisaIdHex == kisaIdHex }
        assertEquals("Ayni cagri dogrudan duyulunca tek satira birlesmelidir", 1, mergedList.size)
        assertFalse("Birlestirme sonrasi dogrudan kazanmalidir (isRelayed=false)", mergedList[0].isRelayed)

        // 5) Relayed kaydın TTL hesabı source_age_min'i de içermeli (71sa 55dk sonra 10dk age eklenince 72sa 5dk > 72sa -> düşer)
        val ttlStore = newLocalStore(MessageStoreConfig(ttlMs = ttlMs))
        val ttlBaseMs = 2_000_000L
        ttlStore.upsert(
            relayedRec.copy(firstSeenMs = ttlBaseMs, lastUpdatedMs = ttlBaseMs, ageMinutes = 10),
            ttlBaseMs
        )
        val pruned = ttlStore.pruneExpired(ttlBaseMs + ttlMs - 5 * 60_000L)
        assertEquals("Source age (10 dk) eklendiginde 72 sa asildigi icin aktarilan kayit silinmelidir", 1, pruned)
        assertNull("TTL dolan aktarilan kayit depodan silinmelidir", ttlStore.findByKey(relayedRec.key))
    }

    @Test
    fun g5_ackPropagationStopsRelayOnBothCAndB() {
        val nowMs = 50_000L
        val serverSigner = JvmEcdsaP256Signer()
        val signerA = JvmEcdsaP256Signer()
        val signerB = JvmEcdsaP256Signer()
        val signerC = JvmEcdsaP256Signer()
        val keyA = ByteArray(32) { 0x33 }
        val msgIdA = ByteArray(16) { 0x44 }

        val emissionA = SosLifecycle(keyA, signerA, isTestBuild = true, monotonicMsProvider = { nowMs }, epochSecHintProvider = { 1_770_000_000L })
            .startSos(msgIdA, 1, 70, GeoPoint(39.9, 32.8), 10)

        val storeB = InMemoryMessageStore()
        val syncB = SyncEngine(signerB, serverSigner.publicKeyX509(), storeB, SyncEngineConfig(multiHopEnabled = false, ttlHop = 1))
        syncB.ingestDirectFullPacketUnverified(emissionA.encodedBytes, 70, false, nowMs)
        assertEquals("B baslangicta 1 aktarilabilir kayit tutmalidir", 1, syncB.relayableRecordCount())

        val storeC = newLocalStore()
        val syncC = SyncEngine(signerC, serverSigner.publicKeyX509(), storeC, SyncEngineConfig(multiHopEnabled = false, ttlHop = 1))
        val transferFromB = syncB.buildTransferFrameBytes(DeviceIdDeriver.derive(signerC.publicKeyX509()), syncC.buildSummaryVectorBytes(0), 1_770_000_000L)
        val repC = syncC.receiveTransferFrameBytes(transferFromB, nowMs, { null }, { null }, allowUnverifiedSource = true)
        assertEquals("C 1 kayit almalidir", 1, repC.acceptedRecords)

        // Sunucudan imzalı ACK gelince C ve (ACK yayılımıyla) B iletmeyi durdurmalı
        val ackTime = 1_770_000_100L
        val serverSig = serverSigner.sign(SyncCodec.ackSigningInput(emissionA.packet.messageId, ackTime))
        val signedAck = SignedServerAck(emissionA.packet.messageId, ackTime, serverSig)
        assertTrue("C sunucu ACK'sini dogrulayip kaydetmelidir", syncC.ingestServerAck(signedAck))
        assertEquals("ACK sonrasi C'de aktarilabilir kayit 0 olmalidir", 0, syncC.relayableRecordCount())

        // C'nin elindeki imzalı ACK çerçevesi B'ye aktarılır -> B de iletmeyi durdurur
        val ackOnlyTransfer = SyncCodec.encodeTransfer(
            com.canbagi.core.sync.TransferFrame(multiHopEnabled = false, records = emptyList(), serverAcks = syncC.exportServerAcks()),
            maxTransferBytes = 4096
        )
        val repB = syncB.receiveTransferFrameBytes(ackOnlyTransfer, nowMs + 1_000L, { null }, { null }, allowUnverifiedSource = true)
        assertEquals("B imzali ACK'yi kabul etmelidir", 1, repB.acceptedAcks)
        assertEquals("ACK yayilimi sonrasi B artik bu kaydi tasimamalidir", 0, syncB.relayableRecordCount())
    }
}
