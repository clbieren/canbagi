package com.canbagi.app.domain

import com.canbagi.app.spike.SpikeConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 14 G2 — Tek BluetoothGattServer içindeki SYNC servisi oturum yöneticisi kırmızı->yeşil testleri.
 */
class RelayGattServerTest {

    @Test
    fun g2_handlesSummaryReadChunkedTransferAckWriteRejectsConcurrentSecondPeerAndLogsShortHashOnly() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val logs = mutableListOf<Triple<String, String, String>>()
        val ackPayloads = mutableListOf<ByteArray>()
        val fakeSummary = ByteArray(48) { (it + 1).toByte() }
        val fakeTransfer = ByteArray(500) { ((it * 9) and 0xFF).toByte() }

        val handler = RelayGattSessionHandler(
            clock = clock,
            onReadSummary = { fakeSummary },
            onSummaryWrittenComputeTransfer = { incomingSummary ->
                assertEquals("Gelen ozet boyutu 48 B olmalidir", 48, incomingSummary.size)
                fakeTransfer
            },
            onAckFrameWritten = { ackBytes -> ackPayloads.add(ackBytes) },
            onLogPeerEvent = { ev, hash, detail -> logs.add(Triple(ev, hash, detail)) },
            config = RelayGattServerConfig(
                sessionTimeoutMs = 6_000L,
                maxReadsPerPeerWindow = 20,
                maxWritesPerPeerWindow = 20,
                rateWindowMs = 60_000L,
                maxTransferResponseBytes = 4096
            )
        )

        val peer1 = "AA:BB:CC:11:22:33"
        val peer2 = "DD:EE:FF:44:55:66"
        handler.onConnectionStateChanged(peer1, connected = true)
        handler.onMtuChanged(peer1, 247)

        // 1) Özet okuma (SYNC_SUMMARY_CHAR_UUID)
        val sumRead = handler.onCharacteristicRead(peer1, SpikeConfig.SYNC_SUMMARY_CHAR_UUID)
        assertTrue("Ilk es SYNC_SUMMARY okuyabilmelidir", sumRead.success)
        val sumReassembler = RelayChunkReassembler()
        val assembledSummary = sumReassembler.acceptChunk(sumRead.payload)
        assertArrayEquals("Okunan ozet sunucunun urettigi ozetle ayni olmalidir", fakeSummary, assembledSummary)

        // 2) İkinci eş eşzamanlı bağlanıp okumaya çalışırsa BUSY ile reddedilir
        val busyRead = handler.onCharacteristicRead(peer2, SpikeConfig.SYNC_SUMMARY_CHAR_UUID)
        assertFalse("Es zamanli ikinci istemci BUSY ile reddedilmelidir", busyRead.success)
        assertEquals("Red sebebi BUSY olmalidir", "BUSY", busyRead.errorCode)

        // 3) Eş 1 kendi özetini parçalı olarak SYNC_TRANSFER'a yazar -> parçalı TRANSFER okur
        val clientSumChunks = RelayTransportChunker.split(ByteArray(48) { 0x11 }, sessionId = 7, maxChunkBytes = 32)
        assertTrue("Istemci ozeti birden fazla parcaya bolunmelidir", clientSumChunks.size >= 2)
        for (ch in clientSumChunks) {
            val wr = handler.onCharacteristicWrite(peer1, SpikeConfig.SYNC_TRANSFER_CHAR_UUID, ch)
            assertTrue("Gecerli parca yazimi basarili olmalidir: ${wr.errorCode}", wr.success)
        }
        val xferReassembler = RelayChunkReassembler()
        var assembledTransfer: ByteArray? = null
        var safety = 0
        while (assembledTransfer == null && safety++ < 10) {
            val rd = handler.onCharacteristicRead(peer1, SpikeConfig.SYNC_TRANSFER_CHAR_UUID)
            assertTrue("Hazirlanmis transfer parcasi okunabilmelidir", rd.success)
            assembledTransfer = xferReassembler.acceptChunk(rd.payload)
        }
        assertArrayEquals("Birlesen transfer cercevesi tam eslesmelidir", fakeTransfer, assembledTransfer)

        // 4) ACK yazımı
        val ackChunks = RelayTransportChunker.split(ByteArray(91) { 0x22 }, sessionId = 8, maxChunkBytes = 244)
        val ackWr = handler.onCharacteristicWrite(peer1, SpikeConfig.SYNC_ACK_CHAR_UUID, ackChunks[0])
        assertTrue("ACK cercevesi yazimi basarili olmalidir", ackWr.success)
        assertEquals("onAckFrameWritten cagrilmis olmalidir", 1, ackPayloads.size)

        // 5) Loglarda tam MAC asla yer almaz, yalnızca 4-hex kısa hash bulunur
        assertTrue("Loglarda en az bir olay bulunmalidir", logs.isNotEmpty())
        assertTrue("Loglarda ham peer MAC adresi ASLA olmamalidir", logs.none { it.second.contains(":") || it.third.contains(peer1) || it.third.contains(peer2) })
        assertTrue("Log hash'i 4 hex karakter olmalidir", logs.all { it.second.length == 4 && it.second.all { ch -> ch in '0'..'9' || ch in 'a'..'f' } })

        handler.onConnectionStateChanged(peer1, connected = false)
    }

    @Test
    fun g2_rejectsCorruptChunkOutOfOrderTimeoutAndRateBudgetExceeded() {
        var nowMs = 5_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val handler = RelayGattSessionHandler(
            clock = clock,
            onReadSummary = { ByteArray(20) },
            onSummaryWrittenComputeTransfer = { ByteArray(5000) }, // 4096 B tavanini asar
            onAckFrameWritten = {},
            config = RelayGattServerConfig(
                sessionTimeoutMs = 6_000L,
                maxReadsPerPeerWindow = 3,
                maxWritesPerPeerWindow = 10,
                maxTransferResponseBytes = 4096
            )
        )

        val peer = "11:22:33:44:55:66"
        handler.onConnectionStateChanged(peer, connected = true)

        // 1) Bozuk parça (sırasız chunk 1 önce) reddi
        val validTwo = RelayTransportChunker.split(ByteArray(300) { 0x05 }, sessionId = 12, maxChunkBytes = 200)
        val badOrder = handler.onCharacteristicWrite(peer, SpikeConfig.SYNC_TRANSFER_CHAR_UUID, validTwo[1])
        assertFalse("Sirasiz parca reddedilmelidir", badOrder.success)
        assertEquals("Hata kodu INVALID_CHUNK olmalidir", "INVALID_CHUNK", badOrder.errorCode)

        // 2) Bütçe aşımı (>4096 B transfer cevabı)
        val smallSum = RelayTransportChunker.split(ByteArray(16) { 0x01 }, sessionId = 13, maxChunkBytes = 244)
        val budgetWr = handler.onCharacteristicWrite(peer, SpikeConfig.SYNC_TRANSFER_CHAR_UUID, smallSum[0])
        assertFalse("4096 B ustu transfer cevabi BUDGET_EXCEEDED ile reddedilmelidir", budgetWr.success)
        assertEquals("Hata kodu BUDGET_EXCEEDED olmalidir", "BUDGET_EXCEEDED", budgetWr.errorCode)

        // 3) Hız sınırı aşımı (maxReadsPerPeerWindow = 3)
        repeat(3) {
            assertTrue("Ilk 3 okuma izinli olmalidir", handler.onCharacteristicRead(peer, SpikeConfig.SYNC_SUMMARY_CHAR_UUID).success)
        }
        val rateLimited = handler.onCharacteristicRead(peer, SpikeConfig.SYNC_SUMMARY_CHAR_UUID)
        assertFalse("4. okuma hiz sinirina takilmalidir", rateLimited.success)
        assertEquals("Hata kodu RATE_LIMITED olmalidir", "RATE_LIMITED", rateLimited.errorCode)

        // 4) Zaman aşımı sonrası başka eş kilidi devralabilmeli (6000 ms)
        nowMs += 6_500L
        val otherPeer = "99:88:77:66:55:44"
        val takeover = handler.onCharacteristicRead(otherPeer, SpikeConfig.SYNC_SUMMARY_CHAR_UUID)
        assertTrue("Ilk oturum zaman asimina ugrayinca diger es kilidi devralabilmelidir", takeover.success)
    }
}
