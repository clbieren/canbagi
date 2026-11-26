package com.canbagi.app.spike

import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.ProtocolConstants
import com.canbagi.protocol.UrgencyLevel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanRecordParserTest {

    @Test
    fun parse_detectsAuto3ByteFlagsAnd26ByteMiniBeaconFrame() {
        val key = ByteArray(32) { (it + 1).toByte() }
        val msgId = ByteArray(16) { (it + 5).toByte() }
        val beacon = MiniBeacon(
            isTest = true,
            urgency = UrgencyLevel.SOS_GENERAL,
            batteryPercent = 80,
            kisaId = KisaIdDeriver.derive(key, msgId),
            seq = 9,
            ageMinutes = 3,
            location = null
        )
        val payload = MiniBeaconCodec.encode(beacon, key)
        assertEquals(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, payload.size)

        // 3B Flags + 23B Manufacturer Data (1B len=22, 1B type=0xFF, 2B companyId=0xFFFF, 19B payload) + trailing zeros
        val raw = ByteArray(62)
        raw[0] = 0x02 // Flags len
        raw[1] = 0x01 // Flags type
        raw[2] = 0x06 // LE General Discoverable + BR/EDR Not Supported
        raw[3] = (1 + 2 + payload.size).toByte() // 22 = 0x16
        raw[4] = 0xFF.toByte() // Manufacturer Specific Data
        raw[5] = 0xFF.toByte() // Company ID LSB (0xFFFF)
        raw[6] = 0xFF.toByte() // Company ID MSB
        System.arraycopy(payload, 0, raw, 7, payload.size)

        val parsed = ScanRecordParser.parse(raw)
        assertFalse(parsed.malformedTruncated)
        assertTrue(parsed.hasAuto3ByteFlags)
        assertEquals(26, parsed.activeBytesLength)
        assertTrue(parsed.activeBytesLength <= ProtocolConstants.LEGACY_ADV_MAX_BYTES)
        assertEquals(0xFFFF, parsed.manufacturerCompanyId)
        assertArrayEquals(payload, parsed.manufacturerPayload)

        val decoded = MiniBeaconCodec.decode(parsed.manufacturerPayload!!, key)
        assertEquals(9, decoded.seq)
        assertTrue(decoded.isTest)
    }

    @Test
    fun parse_handlesMissingFlagsAndTruncatedAdGracefully() {
        // Sadece 1 baytlık kesik AD yapısı (len=10 ama dizi 3 bayt)
        val truncated = byteArrayOf(10, 0xFF.toByte(), 0x01)
        val parsed = ScanRecordParser.parse(truncated)
        assertTrue(parsed.malformedTruncated)
        assertFalse(parsed.hasAuto3ByteFlags)
        assertNull(parsed.manufacturerCompanyId)
    }

    @Test
    fun parse_emptyOrAllZeroBytesReturnsEmpty() {
        val parsed = ScanRecordParser.parse(ByteArray(31))
        assertFalse(parsed.malformedTruncated)
        assertEquals(0, parsed.activeBytesLength)
        assertFalse(parsed.hasFlagsAd)
        assertNull(parsed.manufacturerPayload)
    }
}
