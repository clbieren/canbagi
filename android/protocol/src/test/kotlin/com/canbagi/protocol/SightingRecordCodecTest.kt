package com.canbagi.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

class SightingRecordCodecTest {

    private val observerSigner = JvmEcdsaP256Signer()
    private val otherSigner = JvmEcdsaP256Signer()
    private val observerId = DeviceIdDeriver.derive(observerSigner.publicKeyX509())
    private val kisaId = byteArrayOf(0x11, 0x22, 0x33, 0x44)
    private val messageId = ByteArray(16) { (it + 70).toByte() }

    @Test
    fun encodeDecode_byTempKeyAndByMessageId_andHopOutsideSignature() {
        val recTemp = SightingRecord(
            isTest = true,
            observerDeviceId = observerId,
            target = SightingTarget.ByTempKey(SightingTempKey(kisaId, 19)),
            rssiAvgDbm = -78,
            rssiMaxDbm = -64,
            rssiSampleCount = 5,
            phy = BlePhyType.LE_CODED,
            observerLocation = ObserverLocationFix(GeoPoint(37.575312, 36.922845), 12, 8),
            observationAgeMinutes = 4,
            carrierHopCount = 0
        )
        val raw = SightingRecordCodec.encode(recTemp, observerSigner)
        assertEquals(98, raw.size) // 86 + 12B observer loc

        val decoded = SightingRecordCodec.decode(raw, JvmEcdsaP256Verifier, observerSigner.publicKeyX509())
        assertEquals(recTemp.isTest, decoded.isTest)
        assertEquals(recTemp.target, decoded.target)
        assertEquals(-78, decoded.rssiAvgDbm)
        assertEquals(-64, decoded.rssiMaxDbm)
        assertEquals(5, decoded.rssiSampleCount)
        assertEquals(BlePhyType.LE_CODED, decoded.phy)
        assertEquals(4, decoded.observationAgeMinutes)
        assertEquals(0, decoded.carrierHopCount)
        assertTrue(abs(decoded.observerLocation!!.location.latitude - 37.575312) < 1e-5)

        // Taşıyıcı hop sayısını artırmak ECDSA imzasını BOZMAMALI
        val hopped = SightingRecordCodec.withIncrementedHopCount(raw)
        val decodedHopped = SightingRecordCodec.decode(hopped, JvmEcdsaP256Verifier, observerSigner.publicKeyX509())
        assertEquals(1, decodedHopped.carrierHopCount)

        // message_id + konumsuz
        val recMsg = recTemp.copy(
            target = SightingTarget.ByMessageId(messageId),
            observerLocation = null,
            phy = BlePhyType.LE_1M
        )
        val rawMsg = SightingRecordCodec.encode(recMsg, observerSigner)
        assertEquals(97, rawMsg.size) // 86 + 11 (16-5)
        val decMsg = SightingRecordCodec.decode(rawMsg, JvmEcdsaP256Verifier, observerSigner.publicKeyX509())
        assertEquals(recMsg.target, decMsg.target)
        assertNull(decMsg.observerLocation)
    }

    @Test
    fun decode_rejectsTamperedCanonicalBytesWrongObserverKeyAndBadInputs() {
        val rec = SightingRecord(
            isTest = true,
            observerDeviceId = observerId,
            target = SightingTarget.ByTempKey(SightingTempKey(kisaId, 1)),
            rssiAvgDbm = -80,
            rssiMaxDbm = -70,
            rssiSampleCount = 3,
            phy = BlePhyType.LE_2M,
            observerLocation = null,
            observationAgeMinutes = 0
        )
        val raw = SightingRecordCodec.encode(rec, observerSigner)

        // Kanonik bayt (RSSI) bozulduğunda ECDSA reddetmeli
        val badRssi = raw.copyOf().also { it[15] = (-50).toByte() }
        assertThrowsProtocol { SightingRecordCodec.decode(badRssi, JvmEcdsaP256Verifier, observerSigner.publicKeyX509()) }

        // Yanlış gözlemci anahtarı
        assertThrowsProtocol { SightingRecordCodec.decode(raw, JvmEcdsaP256Verifier, otherSigner.publicKeyX509()) }

        // Ayrılmış bit ve sürüm v2
        assertThrowsProtocol { SightingRecordCodec.decode(raw.copyOf().also { it[0] = 2 }) }
        assertThrowsProtocol { SightingRecordCodec.decode(raw.copyOf().also { it[1] = (it[1].toInt() or 0x40).toByte() }) }

        // Model kısıtları: rssiAvg > rssiMax, sampleCount=0
        assertThrowsProtocol { rec.copy(rssiAvgDbm = -60, rssiMaxDbm = -70) }
        assertThrowsProtocol { rec.copy(rssiSampleCount = 0) }
    }

    @Test
    fun sightingRecord_additionalValidationAndHopOverflowBranches() {
        val rec = SightingRecord(
            isTest = true,
            observerDeviceId = observerId,
            target = SightingTarget.ByTempKey(SightingTempKey(kisaId, 1)),
            rssiAvgDbm = -80,
            rssiMaxDbm = -70,
            rssiSampleCount = 3,
            phy = BlePhyType.LE_1M,
            observerLocation = ObserverLocationFix(GeoPoint(10.0, 20.0), null, null),
            observationAgeMinutes = 5,
            carrierHopCount = 255
        )
        val raw = SightingRecordCodec.encode(rec, observerSigner)
        val dec = SightingRecordCodec.decode(raw, JvmEcdsaP256Verifier, observerSigner.publicKeyX509())
        assertEquals(rec, dec)
        assertEquals(rec.hashCode(), dec.hashCode())
        assertNull(dec.observerLocation!!.accuracyMeters)
        assertNull(dec.observerLocation!!.fixAgeSeconds)

        // Hop taşması (>255) ve boş dizi reddedilmeli
        assertThrowsProtocol { SightingRecordCodec.withIncrementedHopCount(raw) }
        assertThrowsProtocol { SightingRecordCodec.withIncrementedHopCount(ByteArray(0)) }

        // Kısa/uzun ham dizi ve yarım verifier parametreleri
        assertThrowsProtocol { SightingRecordCodec.decode(ByteArray(50)) }
        assertThrowsProtocol { SightingRecordCodec.decode(raw + byteArrayOf(0x00)) }
        assertThrowsProtocol { SightingRecordCodec.decode(raw, verifier = JvmEcdsaP256Verifier, observerPublicKeyX509 = null) }
        assertThrowsProtocol { SightingRecordCodec.decode(raw, verifier = null, observerPublicKeyX509 = observerSigner.publicKeyX509()) }

        // Model ve yardımcı sınırları
        assertThrowsProtocol { SightingRecordCodec.encode(rec.copy(observerDeviceId = ByteArray(8)), observerSigner) }
        assertThrowsProtocol { BlePhyType.fromCode(9) }
        assertThrowsProtocol { SightingTarget.ByMessageId(ByteArray(4)) }
        assertThrowsProtocol { ObserverLocationFix(GeoPoint(0.0, 0.0), 65_535, 0) }
        assertThrowsProtocol { ObserverLocationFix(GeoPoint(0.0, 0.0), 0, 65_535) }
        assertThrowsProtocol { rec.copy(version = 2) }
        assertThrowsProtocol { rec.copy(observerDeviceId = ByteArray(2)) }
        assertThrowsProtocol { rec.copy(rssiAvgDbm = -128) }
        assertThrowsProtocol { rec.copy(rssiMaxDbm = 1) }
        assertThrowsProtocol { rec.copy(observationAgeMinutes = 65_536) }
        assertThrowsProtocol { rec.copy(carrierHopCount = 256) }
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
