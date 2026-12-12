package com.canbagi.app.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Faz 14 G1 — SYNC_V1 altındaki 8 B taşıma parçalama (chunking) kırmızı->yeşil testleri + altın vektör doğrulayıcı.
 */
class RelayTransportChunkerTest {

    @Test
    fun g1_splitsAndReassemblesPayloadWithoutModifyingSyncBytes() {
        val original = ByteArray(1050) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        val chunks = RelayTransportChunker.split(
            payload = original,
            sessionId = 0x1234,
            maxChunkBytes = 244 // MTU 247 -> 236 B payload dilimi
        )
        assertEquals("1050 B yuk 236 B dilimlerle 5 parcaya bolunmelidir", 5, chunks.size)
        for ((idx, chunk) in chunks.withIndex()) {
            assertTrue("Her parca ATT siniri 244 B icinde olmalidir", chunk.size <= 244)
            val hdr = RelayTransportChunker.parseHeader(chunk)
            assertEquals("Session ID korunmalidir", 0x1234, hdr.sessionId)
            assertEquals("Parca indeksi sirali olmalidir", idx, hdr.chunkIndex)
            assertEquals("Toplam parca sayisi 5 olmalidir", 5, hdr.totalChunks)
        }

        val reassembler = RelayChunkReassembler()
        var completed: ByteArray? = null
        for ((idx, chunk) in chunks.withIndex()) {
            val out = reassembler.acceptChunk(chunk)
            if (idx < chunks.lastIndex) {
                assertNull("Son parca gelmeden cikti uretilmemelidir", out)
            } else {
                completed = out
            }
        }
        assertArrayEquals("Birlesen baytlar orijinal SYNC_V1 cercevesiyle birebir eslesmelidir", original, completed)
    }

    @Test
    fun g1_rejectsOutOfOrderCorruptHeaderSessionMismatchAndOversizedFrames() {
        val sample = ByteArray(400) { it.toByte() }
        val chunks = RelayTransportChunker.split(sample, sessionId = 42, maxChunkBytes = 208) // 200 B slice -> 2 chunks
        assertEquals("400 B yuk 200 B dilimle 2 parcaya bolunmelidir", 2, chunks.size)

        // 1) Sırasız parça (0 olmadan 1 geldi + 3 parçalı akışta 0'dan sonra 2 geldi)
        val r1 = RelayChunkReassembler()
        assertThrows("Ilk parca 0 degilse RelayTransportException atilmalidir", RelayTransportException::class.java) {
            r1.acceptChunk(chunks[1])
        }
        val threeChunks = RelayTransportChunker.split(ByteArray(500) { 0x33 }, sessionId = 43, maxChunkBytes = 208)
        assertEquals("500 B yuk 200 B dilimlerle 3 parca olmalidir", 3, threeChunks.size)
        val r1Mid = RelayChunkReassembler()
        assertNull("Ilk parca 0 kabul edilmelidir", r1Mid.acceptChunk(threeChunks[0]))
        assertThrows("Parca 0 sonrasi sira atlayip 2 gelirse RelayTransportException atilmalidir", RelayTransportException::class.java) {
            r1Mid.acceptChunk(threeChunks[2])
        }

        // 2) Bozuk magic
        val badMagic = chunks[0].copyOf().apply { this[0] = 0x00 }
        assertThrows("Bozuk magic bayti reddedilmelidir", RelayTransportException::class.java) {
            RelayChunkReassembler().acceptChunk(badMagic)
        }

        // 3) Farklı oturum kimliği 2. parçada gelirse
        val otherSession = RelayTransportChunker.split(sample, sessionId = 99, maxChunkBytes = 208)
        val r3 = RelayChunkReassembler()
        assertNull("Ilk parca kabul edilmelidir", r3.acceptChunk(chunks[0]))
        assertThrows("Oturum kimligi degisirse reddedilmelidir", RelayTransportException::class.java) {
            r3.acceptChunk(otherSession[1])
        }

        // 4) Ayrılmış flags != 0
        val badFlags = chunks[0].copyOf().apply { this[3] = 0x01 }
        assertThrows("Ayrilmis flags biti sifir degilse reddedilmelidir", RelayTransportException::class.java) {
            RelayChunkReassembler().acceptChunk(badFlags)
        }

        // 5) 4096 B üstü yük bölünmeye kalkarsa reddedilir
        assertThrows("4096 B uzeri yuk reddedilmelidir", RelayTransportException::class.java) {
            RelayTransportChunker.split(ByteArray(4097), sessionId = 1, maxChunkBytes = 244)
        }
    }

    @Test
    fun g1_verifiesAllGoldenRelayTransportVectors() {
        val target = listOf(
            File("../../docs/golden/relay_transport_vectors.json"),
            File("../docs/golden/relay_transport_vectors.json"),
            File("docs/golden/relay_transport_vectors.json")
        ).firstOrNull { it.exists() }
        assertTrue("docs/golden/relay_transport_vectors.json bulunamalidir", target != null && target.exists())

        val raw = target!!.readText(Charsets.UTF_8)
        val blockRx = Regex("""\{\s*"id":\s*"([^"]+)",\s*"valid":\s*(true|false),\s*"reason":\s*"([^"]*)",\s*"expected_payload_hex":\s*"([^"]*)",\s*"chunks_hex":\s*\[(.*?)\]\s*\}""", RegexOption.DOT_MATCHES_ALL)
        val hexRx = Regex(""""([0-9a-fA-F]*)"""")
        val matches = blockRx.findAll(raw).toList()
        assertTrue("Altin vektor sayisi en az 20 olmalidir, bulunan=${matches.size}", matches.size >= 20)

        var validCount = 0
        var invalidCount = 0
        for (m in matches) {
            val id = m.groupValues[1]
            val expectValid = m.groupValues[2] == "true"
            val expectedHex = m.groupValues[4]
            val chunks = hexRx.findAll(m.groupValues[5]).map { hexToBytes(it.groupValues[1]) }.toList()
            if (expectValid) {
                validCount++
                val reassembler = RelayChunkReassembler()
                var output: ByteArray? = null
                for (ch in chunks) {
                    output = reassembler.acceptChunk(ch)
                }
                assertTrue("Gecerli vektor $id tamamlanmalidir", output != null)
                assertArrayEquals("Gecerli vektor $id yuk baytlari eslesmelidir", hexToBytes(expectedHex), output)
            } else {
                invalidCount++
                var failed = false
                try {
                    val reassembler = RelayChunkReassembler()
                    var output: ByteArray? = null
                    for (ch in chunks) {
                        output = reassembler.acceptChunk(ch)
                    }
                    if (output == null) failed = true
                } catch (_: RelayTransportException) {
                    failed = true
                }
                assertTrue("Gecersiz vektor $id reddedilmelidir", failed)
            }
        }
        assertTrue("Gecersiz altin vektor sayisi en az 8 olmalidir, bulunan=$invalidCount", invalidCount >= 8)
        assertTrue("Gecerli altin vektor sayisi en az 12 olmalidir, bulunan=$validCount", validCount >= 12)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        if (clean.isEmpty()) return ByteArray(0)
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
