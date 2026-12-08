package com.canbagi.app.domain

import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Faz 12 G8 — Gönderici tarafı: iptal sonrası 30 dk içinde AYNI message_id + seq+1,
 * Güvendeyim ve 30 dk sonrası YENİ message_id, SOS_LIFECYCLE olayları testleri.
 */
class SosMessageReuseTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g8_cancelWithin30MinReusesMessageIdWithSeqIncrement_safeOrOver30MinGeneratesNewMessageId() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val advertiser = object : BleAdvertiser {
            var active = false
            override fun startAdvertising(miniBeaconBytes: ByteArray, fullPacketBytes: ByteArray?, intervalMs: Long, mode: AdvertisingTransportMode): Boolean {
                active = true; return true
            }
            override fun stopAdvertising() { active = false }
            override fun isAdvertising() = active
        }
        val gattServer = object : GattServerTransport {
            override fun startServer(fullPacketProvider: () -> ByteArray?) = true
            override fun stopServer() {}
            override fun isRunning() = true
        }
        val locSource = object : LocationSource {
            override fun lastKnownLocation() = LocationSnapshot(GeoPoint(39.0, 32.0), 15, 5, false, false)
        }
        val dialer = object : EmergencyDialer { override fun open112Dialer() = true }
        val logFile = tmp.newFile("g8_reuse.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)

        val ctrl = VictimSosController(
            deviceKey = ByteArray(32) { 4 },
            signerProvider = object : SignerProvider {
                val s = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
                override fun getSigner() = s
            },
            advertiser = advertiser,
            gattServer = gattServer,
            locationSource = locSource,
            clock = clock,
            emergencyDialer = dialer,
            hardwareProfile = BleHardwareProfile(true, false, false, 31),
            sessionRecorder = rec
        )

        // 1) İlk başlatma -> seq=0, msgId1
        ctrl.triggerSos()
        val pkt1 = FullPacketCodec.decode(ctrl.latestFullPacketBytes!!)
        assertEquals(0, pkt1.seq)

        // 2) İptal -> 10 dk sonra (<30 dk) yeniden başlat -> AYNI messageId ve seq+1 (seq=2: 1 iptal tombstone'u, 2 yeni aktif!)
        nowMs += 60_000L
        ctrl.cancelSosAndStop()
        nowMs += 10L * 60_000L
        ctrl.triggerSos()
        val pkt2 = FullPacketCodec.decode(ctrl.latestFullPacketBytes!!)
        assertTrue("30 dk içinde iptal sonrası yeniden başlatmada message_id korunmalı", pkt1.messageId.contentEquals(pkt2.messageId))
        assertTrue("seq artmış olmalı", pkt2.seq > pkt1.seq)

        // 3) İptal -> 31 dk sonra (>30 dk) yeniden başlat -> YENİ messageId ve seq=0
        nowMs += 10_000L
        ctrl.cancelSosAndStop()
        nowMs += 31L * 60_000L
        ctrl.triggerSos()
        val pkt3 = FullPacketCodec.decode(ctrl.latestFullPacketBytes!!)
        assertFalse("30 dk sonrasında YENİ message_id üretilmeli", pkt2.messageId.contentEquals(pkt3.messageId))
        assertEquals(0, pkt3.seq)

        // 4) Güvendeyim -> 1 dk sonra (<30 dk bile olsa) -> YENİ messageId ve seq=0
        nowMs += 10_000L
        ctrl.markSafeAndStop()
        nowMs += 60_000L
        ctrl.triggerSos()
        val pkt4 = FullPacketCodec.decode(ctrl.latestFullPacketBytes!!)
        assertFalse("Güvendeyim sonrasında her zaman YENİ message_id üretilmeli", pkt3.messageId.contentEquals(pkt4.messageId))
        assertEquals(0, pkt4.seq)

        val lines = rec.readRawLines()
        assertTrue(lines.any { it.contains("SOS_LIFECYCLE") && it.contains("restart_same_id") })
        assertTrue(lines.any { it.contains("SOS_LIFECYCLE") && it.contains("\"action\":\"safe\"") })
    }
}
