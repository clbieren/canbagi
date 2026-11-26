package com.canbagi.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KisaIdAndSeqWrapTest {

    private val keyA = ByteArray(32) { (it + 1).toByte() }
    private val keyB = ByteArray(32) { (it + 2).toByte() }
    private val msg1 = ByteArray(16) { (it + 10).toByte() }
    private val msg2 = ByteArray(16) { (it + 20).toByte() }

    @Test
    fun kisaId_derivationIsDeterministicAndSessionScoped() {
        val id1a = KisaIdDeriver.derive(keyA, msg1)
        val id1b = KisaIdDeriver.derive(keyA, msg1)
        val id2 = KisaIdDeriver.derive(keyA, msg2)
        val idOtherKey = KisaIdDeriver.derive(keyB, msg1)

        assertEquals(ProtocolConstants.KISA_ID_BYTES, id1a.size)
        assertTrue(id1a.contentEquals(id1b))
        assertFalse(id1a.contentEquals(id2))
        assertFalse(id1a.contentEquals(idOtherKey))
        assertTrue(KisaIdDeriver.matches(keyA, msg1, id1a))
        assertFalse(KisaIdDeriver.matches(keyB, msg1, id1a))
    }

    @Test
    fun sightingTempKey_usesContentEqualityInMaps() {
        val k1 = SightingTempKey(byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D), 255)
        val k2 = SightingTempKey(byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D), 255)
        val k3 = SightingTempKey(byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D), 0)

        assertEquals(k1, k2)
        assertEquals(k1.hashCode(), k2.hashCode())
        assertEquals("0a0b0c0d", k1.kisaIdHex())

        val map = mapOf(k1 to "sighting-1")
        assertEquals("sighting-1", map[k2])
        assertFalse(map.containsKey(k3))
    }

    @Test
    fun seqWrapHelper_handlesMod256WrapAndAgeOrdering() {
        assertEquals(1, SeqWrapHelper.nextSeq(0))
        assertEquals(255, SeqWrapHelper.nextSeq(254))
        assertEquals(0, SeqWrapHelper.nextSeq(255))

        // Aynı dakikada 255 -> 0 taşması: 0 daha yeni kabul edilmeli
        assertTrue(SeqWrapHelper.compareFreshness(255, 10, 0, 10) > 0)
        assertTrue(SeqWrapHelper.compareFreshness(0, 10, 255, 10) < 0)

        // Farklı dakikalarda age_min belirleyicidir (seq taşsa bile)
        assertTrue(SeqWrapHelper.compareFreshness(250, 10, 5, 11) > 0)
        assertTrue(SeqWrapHelper.compareFreshness(5, 11, 250, 10) < 0)
        assertEquals(0, SeqWrapHelper.compareFreshness(42, 10, 42, 10))

        // Age taşma doyurma
        assertEquals(0, SeqWrapHelper.saturateAgeMinutes(0))
        assertEquals(65_535, SeqWrapHelper.saturateAgeMinutes(65_535))
        assertEquals(65_535, SeqWrapHelper.saturateAgeMinutes(100_000))
    }
}
