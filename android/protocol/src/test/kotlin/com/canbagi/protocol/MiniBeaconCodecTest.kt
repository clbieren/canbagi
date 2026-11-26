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
    fun legacyAdvByteLimits_v11Payload20BFits31BAndOverflowFails() {
        // v1.1: 20B payload + 7B overhead (3B Flags + 2B AD + 2B CompanyID) = 27B <= 31B
        assertEquals(27, MiniBeaconCodec.calculateLegacyAdvTotalBytes(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, true))
        assertTrue(MiniBeaconCodec.fitsLegacyAdvLimit(ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES, includeAutoFlags3B = true))

        // 31B kesin sınırı: 24B + 7B = 31B (geçer), 25B + 7B = 32B (kalır)
        assertEquals(31, MiniBeaconCodec.calculateLegacyAdvTotalBytes(24, includeAutoFlags3B = true))
        assertTrue(MiniBeaconCodec.fitsLegacyAdvLimit(24, includeAutoFlags3B = true))
        assertEquals(32, MiniBeaconCodec.calculateLegacyAdvTotalBytes(25, includeAutoFlags3B = true))
        assertFalse(MiniBeaconCodec.fitsLegacyAdvLimit(25, includeAutoFlags3B = true))

        // Flags olmadan: 27B + 4B = 31B (geçer), 28B + 4B = 32B (kalır)
        assertTrue(MiniBeaconCodec.fitsLegacyAdvLimit(27, includeAutoFlags3B = false))
        assertFalse(MiniBeaconCodec.fitsLegacyAdvLimit(28, includeAutoFlags3B = false))
    }

    @Test
    fun accuracyLogCodec_covers1mTo10kmAndUnknown() {
        assertEquals(ProtocolConstants.MINI_ACCURACY_UNKNOWN, AccuracyLogCodec.encode(null))
        assertNull(AccuracyLogCodec.decode(ProtocolConstants.MINI_ACCURACY_UNKNOWN))

        assertEquals(1, AccuracyLogCodec.decode(AccuracyLogCodec.encode(1)))
        assertEquals(10_000, AccuracyLogCodec.decode(AccuracyLogCodec.encode(10_000)))
        // 0 m -> 1 m'ye sıkıştırılır, 50_000 m -> 10_000 m'ye sıkıştırılır
        assertEquals(1, AccuracyLogCodec.decode(AccuracyLogCodec.encode(0)))
        assertEquals(10_000, AccuracyLogCodec.decode(AccuracyLogCodec.encode(50_000)))

        for (m in listOf(5, 15, 50, 100, 500, 2500)) {
            val decoded = AccuracyLogCodec.decode(AccuracyLogCodec.encode(m))!!
            val relErr = abs(decoded - m).toDouble() / m.toDouble()
            assertTrue("Doğruluk log hatası %3 altında olmalı ($m -> $decoded)", relErr < 0.03)
        }
        assertThrowsProtocol { AccuracyLogCodec.encode(-1) }
        assertThrowsProtocol { AccuracyLogCodec.decode(256) }
    }

    @Test
    fun encodeDecode_roundTrip_v11PeopleBattery6PctAndAccuracyLog() {
        val beacon = MiniBeacon(
            isTest = true,
            peopleCount = 5,
            batteryPercent = 74, // 74 / 6 = 12 -> decode 72%
            accuracyMeters = 100,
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
        assertEquals(true, decoded.isTest)
        assertEquals(5, decoded.peopleCount)
        assertEquals(72, decoded.batteryPercent)
        assertEquals(100, decoded.accuracyMeters)
        assertArrayEquals(kisaId, decoded.kisaId)
        assertEquals(42, decoded.seq)
        assertEquals(135, decoded.ageMinutes)
        assertFalse(decoded.isCoarseLocation)
        assertTrue(decoded.fullPacketAvailable)
        assertTrue(abs(decoded.location!!.latitude - 37.1234) < 0.00015)
        assertTrue(abs(decoded.location!!.longitude - 38.5678) < 0.00015)
    }

    @Test
    fun encodeDecode_unknownSentinelsForPeopleBatteryAccuracyAndLocation() {
        val beacon = MiniBeacon(
            isTest = true,
            peopleCount = null,
            batteryPercent = null,
            accuracyMeters = null,
            kisaId = kisaId,
            seq = 0,
            ageMinutes = 0,
            location = null
        )

        val encoded = MiniBeaconCodec.encode(beacon, deviceKey)
        val decoded = MiniBeaconCodec.decode(encoded, deviceKey)
        assertNull(decoded.peopleCount)
        assertNull(decoded.batteryPercent)
        assertNull(decoded.accuracyMeters)
        assertNull(decoded.location)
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
                peopleCount = 14,
                batteryPercent = 100, // 100 / 6 -> clamp 14 -> 84%
                accuracyMeters = 10_000,
                kisaId = kisaId,
                seq = 255,
                ageMinutes = 65_535,
                location = pt
            )
            val bytes = MiniBeaconCodec.encode(beacon, deviceKey)
            val decoded = MiniBeaconCodec.decode(bytes, deviceKey)
            assertEquals(14, decoded.peopleCount)
            assertEquals(84, decoded.batteryPercent)
            assertEquals(10_000, decoded.accuracyMeters)
            assertEquals(255, decoded.seq)
            assertEquals(65_535, decoded.ageMinutes)
            assertTrue(abs(decoded.location!!.latitude - pt.latitude) < 0.00015)
            assertTrue(abs(decoded.location!!.longitude - pt.longitude) < 0.00015)
        }
    }

    @Test
    fun privacyMode_coarseQuantizesTo0001DegApprox110m() {
        val precise = GeoPoint(37.1278, 38.5632)
        val beacon = MiniBeacon(
            isTest = true,
            peopleCount = 2,
            batteryPercent = 42,
            accuracyMeters = 25,
            kisaId = kisaId,
            seq = 7,
            ageMinutes = 12,
            location = precise
        )
        val bytes = MiniBeaconCodec.encode(beacon, deviceKey, LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED)
        val decoded = MiniBeaconCodec.decode(bytes, deviceKey)
        assertTrue(decoded.isCoarseLocation)
        assertEquals(37.128, decoded.location!!.latitude, 0.0001)
        assertEquals(38.563, decoded.location!!.longitude, 0.0001)
    }

    @Test
    fun decode_rejectsWrongSizeAndEverySingleBitFlipAndWrongKey() {
        val beacon = MiniBeacon(
            isTest = true,
            peopleCount = 3,
            batteryPercent = 60,
            accuracyMeters = 15,
            kisaId = kisaId,
            seq = 1,
            ageMinutes = 5,
            location = GeoPoint(39.0, 35.0)
        )
        val valid = MiniBeaconCodec.encode(beacon, deviceKey)

        // Sınır-1 (19B), Sınır+1 (21B), Boş
        assertThrowsProtocol { MiniBeaconCodec.decode(valid.copyOf(19), deviceKey) }
        assertThrowsProtocol { MiniBeaconCodec.decode(valid + byteArrayOf(0x00), deviceKey) }
        assertThrowsProtocol { MiniBeaconCodec.decode(ByteArray(0), deviceKey) }

        // Yanlış anahtar
        assertThrowsProtocol { MiniBeaconCodec.decode(valid, wrongKey) }

        // Her baytta tek bit çevrilmesi HMAC tarafından yakalanmalı
        for (i in valid.indices) {
            val corrupted = valid.copyOf()
            corrupted[i] = (corrupted[i].toInt() xor 0x01).toByte()
            assertThrowsProtocol { MiniBeaconCodec.decode(corrupted, deviceKey) }
        }
    }

    @Test
    fun decode_withoutKey_stillRejectsMalformedVersionAndSentinels() {
        val beacon = MiniBeacon(
            isTest = true,
            peopleCount = 1,
            batteryPercent = 50,
            accuracyMeters = 10,
            kisaId = kisaId,
            seq = 1,
            ageMinutes = 5,
            location = null
        )
        val valid = MiniBeaconCodec.encode(beacon, deviceKey)

        val badVer = valid.copyOf().also { it[0] = (0x20 or (it[0].toInt() and 0x0F)).toByte() }
        assertThrowsProtocol { MiniBeaconCodec.decode(badVer, deviceKey = null) }

        val badNoLoc = valid.copyOf().also { it[10] = 0x00 }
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

        assertThrowsProtocol { MiniBeacon(isTest = true, peopleCount = 15, batteryPercent = 50, accuracyMeters = 10, kisaId = kisaId, seq = 0, ageMinutes = 0, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, peopleCount = -1, batteryPercent = 50, accuracyMeters = 10, kisaId = kisaId, seq = 0, ageMinutes = 0, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, peopleCount = 1, batteryPercent = 101, accuracyMeters = 10, kisaId = kisaId, seq = 0, ageMinutes = 0, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, peopleCount = 1, batteryPercent = 50, accuracyMeters = -5, kisaId = kisaId, seq = 0, ageMinutes = 0, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, peopleCount = 1, batteryPercent = 50, accuracyMeters = 10, kisaId = kisaId, seq = 256, ageMinutes = 0, location = null) }
        assertThrowsProtocol { MiniBeacon(isTest = true, peopleCount = 1, batteryPercent = 50, accuracyMeters = 10, kisaId = kisaId, seq = 0, ageMinutes = 65_536, location = null) }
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
