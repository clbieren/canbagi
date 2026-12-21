package com.canbagi.server

import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.server.clustering.IncidentAggregator
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.TriageNoteParser
import com.canbagi.server.ratelimit.InMemorySlidingWindowRateLimiter
import com.canbagi.server.storage.InMemoryIncidentStatusRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class TriageAndRateLimiterHardeningTest {

    @Test
    fun triageTagsExtractedInCanonicalOrderFromFullPacketNote() {
        assertEquals(listOf("YARALI", "ILAC"), TriageNoteParser.parseCodes("TEST|TR:ILAC,YARALI"))
        assertEquals(listOf("YARALI", "COCUK_YASLI", "ILAC"), TriageNoteParser.parseCodes("TR:YARALI,COCUK_YASLI,ILAC,UNKNOWN"))
        assertEquals(emptyList<String>(), TriageNoteParser.parseCodes("TEST-SOS"))

        val signer = JvmEcdsaP256Signer()
        val devKey = ByteArray(32) { (0x10 + it).toByte() }
        val devId = DeviceIdDeriver.derive(signer.publicKeyX509())
        val msgId = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val kisaId = KisaIdDeriver.derive(msgId)
        val raw = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                peopleCount = 2,
                batteryPercent = 42,
                seq = 1,
                ageMinutes = 3,
                messageId = msgId,
                kisaId = kisaId,
                deviceId = devId,
                plainLocation = GeoPoint(38.5001, 35.5002),
                isCoarsePlain = false,
                accuracyMeters = 15,
                createdEpochSecHint = 1_760_000_000L,
                note = "TR:ILAC,YARALI"
            ),
            deviceKey = devKey,
            signer = signer
        )
        val devHex = HexUtils.toHex(devId)
        val msg = StoredSosMessage(
            id = "fp-${HexUtils.toHex(msgId)}-1",
            kind = "full_packet",
            deviceIdHex = devHex,
            messageIdHex = HexUtils.toHex(msgId),
            kisaIdHex = HexUtils.toHex(kisaId),
            seq = 1,
            ageMinutes = 3,
            createdEpochHintSec = 1_760_000_000L,
            receivedAtEpochSec = 1_760_000_180L,
            reconstructedEpochSec = 1_760_000_000L,
            latitude = 38.5001,
            longitude = 35.5002,
            isCoarseLocation = false,
            peopleCount = 2,
            batteryPercent = 42,
            accuracyMeters = 15,
            isTombstone = false,
            isUnregistered = false,
            isMockLocation = false,
            isAutoTriggered = false,
            hasInconsistentSighting = false,
            signatureValid = true,
            trustScore = 75,
            trustLevel = "Yüksek",
            trustReasons = emptyList(),
            rawBytes = raw
        )

        val incidents = IncidentAggregator(config = ServerConfig.testDefault().clusteringConfig)
            .buildIncidents(listOf(msg), emptyList(), InMemoryIncidentStatusRepository())
        assertEquals(1, incidents.size)
        assertEquals(listOf("YARALI", "ILAC"), incidents[0].incident.triageTags)
        assertEquals(listOf("YARALI", "ILAC"), incidents[0].members[0].triageTags)
    }

    @Test
    fun inMemoryRateLimiterSweepsExpiredBuckets() {
        val rl = InMemorySlidingWindowRateLimiter()
        val t0 = 1_000L
        for (i in 1..300) {
            assertTrue(rl.tryAcquire("ip:$i", limitPerMinute = 5, nowEpochSec = t0))
        }
        assertTrue(rl.activeBucketCount() > 0)
        // 61 sn sonra yeni çağrı geldiğinde süresi dolmuş eski kovalar temizlenmeli
        assertTrue(rl.tryAcquire("ip:fresh", limitPerMinute = 5, nowEpochSec = t0 + 61L))
        rl.sweepExpiredBuckets(cutoffEpochSec = t0)
        assertEquals(1, rl.activeBucketCount())
    }
}
