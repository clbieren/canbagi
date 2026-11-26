package com.canbagi.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

class MiniBeaconCodecTest {

    private val deviceKey = ByteArray(32) { (it + 1).toByte() }
    private val wrongKey = ByteArray(32) { (it + 99).toByte() }
    private val messageId = ByteArray(16) { (it + 10).toByte() }
    private val kisaId = KisaIdDeriver.derive(deviceKey, messageId)

    @Test
    fun legacyAdvByteLimits_exactBoundaryAndOverflowProven() {
        // 19B payload + 7B overhead (3B Flags + 2B AD header + 2B CompanyID) = 26B <= 26B <= 31B
        assertEquals(26, MiniBeaconCodec.calculateLegacyAdvTotalBytes(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, true))
        assertTrue(MiniBeaconCodec.calculateLegacyAdvTotalBytes(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, true) <= ProtocolConstants.MINI_BEACON_TARGET_MAX_WITH_FLAGS_BYTES)
        assertTrue(MiniBeaconCodec.fitsLegacyAdvLimit(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, includeAutoFlags3B = true))

        // 31B kesin sınırı: 24B payload + 7B = 31B (geçer), 25B payload + 7B = 32B (kalır)
        assertEquals(31, MiniBeaconCodec.calculateLegacyAdvTotalBytes(24, includeAutoFlags3B = true))
        assertTrue(MiniBeaconCodec.fitsLegacyAdvLimit(24, includeAutoFlags3B = true))
        assertEquals(32, MiniBeaconCodec.calculateLegacyAdvTotalBytes(25, includeAutoFlags3B = true))
        assertFalse(MiniBeaconCodec.fitsLegacyAdvLimit(25, includeAutoFlags3B = true))

        // Flags olmadan: 27B payload + 4B = 31B (geçer), 28B payload + 4B = 32B (kalır)
        assertTrue(MiniBeaconCodec.fitsLegacyAdvLimit(27, includeAutoFlags3B = false))
        assertFalse(MiniBeaconCodec.fitsLegacyAdvLimit(28, includeAutoFlags3B = false))
    }

    @Test
    fun encodeDecode_roundTrip_withLocationAndFlags() {
        val beacon = MiniBeacon(
            isTest = true,
            urgency = UrgencyLevel.TRAPPED,
            batteryPercent = 75,
            kisaId = kisaId,
            seq = 42,
            ageMinutes = 135,
            location = GeoPoint(37.1234, 38.5678),
            isCoarseLocation = false,
            fullPacketAvailable = true
        )

        val encoded = MiniBeaconCodec.encode(beacon, deviceKey, LocationPrivacyMode.PRECISE_PLAIN)
        assertEquals(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, encoded.size)

        val decoded = MiniBeaconCodec.decode(encoded, deviceKey)
        assertEquals(beacon.isTest, decoded.isTest)
        assertEquals(beacon.urgency, decoded.urgency)
        assertEquals(75, decoded.batteryPercent)
        assertArrayEquals(kisaId, decoded.kisaId)
        assertEquals(42, decoded.seq)
        assertEquals(135, decoded.ageMinutes)
        assertFalse(decoded.isCoarseLocation)
        assertTrue(decoded.fullPacketAvailable)
        assertTrue(abs(decoded.location!!.latitude - 37.1234) < 0.00015)
        assertTrue(abs(decoded.location!!.longitude - 38.5678) < 0.00015)
    }

    @Test
    fun encodeDecode_withoutLocationAndUnknownBattery() {
        val beacon = MiniBeacon(
            isTest = true,
            urgency = UrgencyLevel.SOS_GENERAL,
            batteryPercent = null,
            kisaId = kisaId,
            seq = 0,
            ageMinutes = 0,
            location = null
        )

        val encoded = MiniBeaconCodec.encode(beacon, deviceKey)
        val decoded = MiniBeaconCodec.decode(encoded, deviceKey)
        assertNull(decoded.batteryPercent)
        assertNull(decoded.location)
        assertEquals(0, decoded.seq)
        assertEquals(0, decoded.ageMinutes)
    }

    @Test
    fun encodeDecode_extremeValidValues() {
        val extremes = listOf(
            GeoPoint(-90.0, -180.0),
            GeoPoint(90.0, 180.0),
            GeoPoint(0.0, 0.0),
            GeoPoint(-0.0001, 179.9999)
        )
        for (pt in extremes) {
            val beacon = MiniBeacon(
                isTest = true,
                urgency = UrgencyLevel.MEDICAL,
                batteryPercent = 100,
                kisaId = kisaId,
                seq = 255,
                ageMinutes = 65_535,
                location = pt
            )
            val bytes = MiniBeaconCodec.encode(beacon, deviceKey)
            val decoded = MiniBeaconCodec.decode(bytes, deviceKey)
            assertEquals(255, decoded.seq)
            assertEquals(65_535, decoded.ageMinutes)
            assertEquals(100, decoded.batteryPercent)
            assertTrue(abs(decoded.location!!.latitude - pt.latitude) < 0.00015)
            assertTrue(abs(decoded.location!!.longitude - pt.longitude) < 0.00015)
        }
    }

    @Test
    fun privacyMode_coarseQuantizesPlainLocationAndSetsCoarseFlag() {
        val precise = GeoPoint(37.1278, 38.5632)
        val beacon = MiniBeacon(
            isTest = true,
            urgency = UrgencyLevel.INJURED,
            batteryPercent = 40,
            kisaId = kisaId,
            seq = 7,
            ageMinutes = 12,
            location = precise
        )
        val bytes = MiniBeaconCodec.encode(beacon, deviceKey, LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED)
        val decoded = MiniBeaconCodec.decode(bytes, deviceKey)
        assertTrue(decoded.isCoarseLocation)
        assertEquals(37.13, decoded.location!!.latitude, 0.0001)
        assertEquals(38.56, decoded.location!!.longitude, 0.0001)
    }

    @Test
    fun decode_rejectsWrongSizeAndTamperedBytesAndWrongKey() {
        val beacon = MiniBeacon(
            isTest = true,
            urgency = UrgencyLevel.SOS_GENERAL,
            batteryPercent = 50,
            kisaId = kisaId,
            seq = 1,
            ageMinutes = 5,
            location = GeoPoint(39.0, 35.0)
        )
        val valid = MiniBeaconCodec.encode(beacon, deviceKey)

        // Kısa ve uzun bayt dizileri (sınır-1, sınır+1)
        assertThrowsProtocol { MiniBeaconCodec.decode(valid.copyOf(18), deviceKey) }
        assertThrowsProtocol { MiniBeaconCodec.decode(valid + byteArrayOf(0x00), deviceKey) }
        assertThrowsProtocol { MiniBeaconCodec.decode(ByteArray(0), deviceKey) }

        // Yanlış anahtar
        assertThrowsProtocol { MiniBeaconCodec.decode(valid, wrongKey) }

        // Her baytta tek bit bozulması HMAC ile yakalanmalı
        for (i in valid.indices) {
            val corrupted = valid.copyOf()
            corrupted[i] = (corrupted[i].toInt() xor 0x01).toByte()
            assertThrowsProtocol { MiniBeaconCodec.decode(corrupted, deviceKey) }
        }
    }

    @Test
    fun decode_withoutKey_stillRejectsMalformedFields() {
        val beacon = MiniBeacon(
            isTest = true,
            urgency = UrgencyLevel.SOS_GENERAL,
            batteryPercent = 50,
            kisaId = kisaId,
            seq = 1,
            ageMinutes = 5,
            location = null
        )
        val valid = MiniBeaconCodec.encode(beacon, deviceKey)

        // Desteklenmeyen sürüm (v2)
        val badVer = valid.copyOf().also { it[0] = (0x20 or (it[0].toInt() and 0x0F)).toByte() }
        assertThrowsProtocol { MiniBeaconCodec.decode(badVer, deviceKey = null) }

        // Geçersiz pil adımı (25)
        val badBat = valid.copyOf().also { it[1] = 25.toByte() }
        assertThrowsProtocol { MiniBeaconCodec.decode(badBat, deviceKey = null) }

        // HAS_LOCATION=0 iken sentinel bozulmuş
        val badNoLoc = valid.copyOf().also { it[9] = 0x00 }
        assertThrowsProtocol { MiniBeaconCodec.decode(badNoLoc, deviceKey = null) }
    }

    @Test
    fun modelValidation_rejectsOutOfRangeInputs() {
        assertThrowsProtocol { GeoPoint(90.0001, 0.0) }
        assertThrowsProtocol { GeoPoint(-90.0001, 0.0) }
        assertThrowsProtocol { GeoPoint(0.0, 180.0001) }
        assertThrowsProtocol { GeoPoint(0.0, -180.0001) }
        assertThrowsProtocol { GeoPoint(Double.NaN, 0.0) }
        assertThrowsProtocol { GeoPoint(0.0, Double.POSITIVE_INFINITY) }

        assertThrowsProtocol { MiniBeacon(isTest = true, urgency = UrgencyLevel.SOS_GENERAL, batteryPercent = 50, kisaId = kisaId, seq = -1, ageMinutes = 0, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, urgency = UrgencyLevel.SOS_GENERAL, batteryPercent = 50, kisaId = kisaId, seq = 256, ageMinutes = 0, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, urgency = UrgencyLevel.SOS_GENERAL, batteryPercent = 50, kisaId = kisaId, seq = 0, ageMinutes = -1, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, urgency = UrgencyLevel.SOS_GENERAL, batteryPercent = 50, kisaId = kisaId, seq = 0, ageMinutes = 65_536, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, urgency = UrgencyLevel.SOS_GENERAL, batteryPercent = 101, kisaId = kisaId, seq = 0, ageMinutes = 0, location = null) }
    }

    private fun assertThrowsProtocol(block: () -> Unit) {
        try {
            block()
            fail("ProtocolException bekleniyordu")
        } catch (_: ProtocolException) {
            // beklenen
        }
    }
}
