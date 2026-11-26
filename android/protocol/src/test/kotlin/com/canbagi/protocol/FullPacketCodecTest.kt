package com.canbagi.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

class FullPacketCodecTest {

    private val deviceKey = ByteArray(32) { (it + 7).toByte() }
    private val aesKey = ByteArray(32) { (it + 33).toByte() }
    private val messageId = ByteArray(16) { (it + 50).toByte() }
    private val kisaId = KisaIdDeriver.derive(deviceKey, messageId)
    private val signer = JvmEcdsaP256Signer()
    private val otherSigner = JvmEcdsaP256Signer()
    private val deviceId = DeviceIdDeriver.derive(signer.publicKeyX509())

    private fun samplePacket(
        note: String = "TEST-3 kisi",
        tlvs: List<TlvEntry> = emptyList()
    ): FullPacket {
        return FullPacket(
            isTest = true,
            deviceId = deviceId,
            messageId = messageId,
            kisaId = kisaId,
            seq = 12,
            ageMinutes = 45,
            createdEpochSecHint = 1_764_150_000L,
            batteryPercent = 63,
            plainLocation = GeoPoint(37.5753123, 36.9228456),
            isCoarsePlain = false,
            accuracyMeters = 15,
            peopleCount = 3,
            note = note,
            tlvs = tlvs
        )
    }

    @Test
    fun encodeDecode_roundTrip_verifiesDeviceIdHmacEcdsaAndTlvs() {
        val tlvs = listOf(
            TlvEntry(ProtocolConstants.TLV_TYPE_BARO_DELTA, byteArrayOf(0x01, 0x02)),
            TlvEntry(ProtocolConstants.TLV_TYPE_STEP_COUNT, byteArrayOf(0x00, 0x10)),
            TlvEntry(ProtocolConstants.TLV_TYPE_WIFI_FINGERPRINT, byteArrayOf(0xAA.toByte(), 0xBB.toByte())),
            TlvEntry(ProtocolConstants.TLV_TYPE_CELL_ID, byteArrayOf(0x11, 0x22, 0x33))
        )
        val packet = samplePacket(note = "TEST-enkaz", tlvs = tlvs)
        val raw = FullPacketCodec.encode(packet, deviceKey, signer, LocationPrivacyMode.PRECISE_PLAIN)
        assertTrue(raw.size in ProtocolConstants.FULL_PACKET_MIN_BYTES..ProtocolConstants.FULL_PACKET_MAX_BYTES)

        val decoded = FullPacketCodec.decode(
            bytes = raw,
            deviceKey = deviceKey,
            verifier = JvmEcdsaP256Verifier,
            publicKeyX509 = signer.publicKeyX509()
        )
        assertEquals(packet.isTest, decoded.isTest)
        assertArrayEquals(deviceId, decoded.deviceId)
        assertArrayEquals(packet.messageId, decoded.messageId)
        assertArrayEquals(packet.kisaId, decoded.kisaId)
        assertEquals(packet.seq, decoded.seq)
        assertEquals(packet.ageMinutes, decoded.ageMinutes)
        assertEquals(packet.createdEpochSecHint, decoded.createdEpochSecHint)
        assertEquals(packet.batteryPercent, decoded.batteryPercent)
        assertEquals(packet.accuracyMeters, decoded.accuracyMeters)
        assertEquals(packet.peopleCount, decoded.peopleCount)
        assertEquals(packet.note, decoded.note)
        assertEquals(tlvs, decoded.tlvs)
        assertFalse(decoded.isCoarsePlain)
        assertTrue(abs(decoded.plainLocation!!.latitude - 37.5753123) < 1e-6)
        assertTrue(abs(decoded.plainLocation!!.longitude - 36.9228456) < 1e-6)
    }

    @Test
    fun fullPacketSizeBoundary_200PassesAnd201Fails() {
        // Tam 200 bayt: 129B sabit + 71B ASCII not = 200B (GEÇMELİ)
        val note71 = "A".repeat(ProtocolConstants.FULL_PACKET_MAX_VARIABLE_BYTES)
        val bytes200 = FullPacketCodec.encode(samplePacket(note = note71), deviceKey, signer)
        assertEquals(ProtocolConstants.FULL_PACKET_MAX_BYTES, bytes200.size)

        val decoded = FullPacketCodec.decode(
            bytes = bytes200,
            deviceKey = deviceKey,
            verifier = JvmEcdsaP256Verifier,
            publicKeyX509 = signer.publicKeyX509()
        )
        assertEquals(note71, decoded.note)

        // 201 bayt: 129B sabit + 72B ASCII not = 201B (REDDEDİLMELİ)
        val note72 = "A".repeat(ProtocolConstants.FULL_PACKET_MAX_VARIABLE_BYTES + 1)
        assertThrowsProtocol {
            FullPacketCodec.encode(samplePacket(note = note72), deviceKey, signer)
        }

        // Çok baytlı UTF-8 (36 Türkçe 'ğ' = 72 bayt > 71B) reddedilmeli
        assertThrowsProtocol {
            FullPacketCodec.encode(samplePacket(note = "ğ".repeat(36)), deviceKey, signer)
        }
    }

    @Test
    fun tlv_skipsUnknownTypesForForwardCompatibilityAndRejectsMalformedTlvs() {
        val knownTlv = TlvEntry(ProtocolConstants.TLV_TYPE_BARO_DELTA, byteArrayOf(0x05, 0x06))
        val unknownTlv = TlvEntry(0x7F, byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte()))
        val packet = samplePacket(note = "TEST-TLV", tlvs = listOf(knownTlv, unknownTlv))

        val raw = FullPacketCodec.encode(packet, deviceKey, signer)
        val decoded = FullPacketCodec.decode(raw, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        // Bilinmeyen tip 0x7F atlanmalı, bilinen tip 0x01 korunmalı
        assertEquals(listOf(knownTlv), decoded.tlvs)
        assertEquals("TEST-TLV", decoded.note)

        // Bozuk TLV testleri: kesik başlık (1 bayt) ve taşan uzunluk
        assertThrowsProtocol { FullPacketCodec.decodeTlvsSkippingUnknown(byteArrayOf(0x01)) }
        assertThrowsProtocol { FullPacketCodec.decodeTlvsSkippingUnknown(byteArrayOf(0x01, 0x05, 0xAA.toByte(), 0xBB.toByte())) }
    }

    @Test
    fun privacyMode_coarse0001DegAndSealedKeyId_roundTripAndTamperCheck() {
        val sealer = AesGcmLocationSealer(aesKey, keyId = 7)
        val packet = samplePacket(
            note = "TEST-SEALED",
            tlvs = listOf(TlvEntry(ProtocolConstants.TLV_TYPE_STEP_COUNT, byteArrayOf(0x01, 0x00)))
        )

        val raw = FullPacketCodec.encode(
            packet = packet,
            deviceKey = deviceKey,
            signer = signer,
            privacyMode = LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED,
            locationSealer = sealer
        )
        assertTrue(raw.size <= ProtocolConstants.FULL_PACKET_MAX_BYTES)

        val decoded = FullPacketCodec.decode(
            bytes = raw,
            deviceKey = deviceKey,
            verifier = JvmEcdsaP256Verifier,
            publicKeyX509 = signer.publicKeyX509()
        )
        assertTrue(decoded.isCoarsePlain)
        assertEquals(7, decoded.sealedKeyId)
        assertEquals(37.575, decoded.plainLocation!!.latitude, 1e-6)
        assertEquals(36.923, decoded.plainLocation!!.longitude, 1e-6)
        assertEquals(36, decoded.sealedPreciseLocation.size)
        assertEquals("TEST-SEALED", decoded.note)
        assertEquals(1, decoded.tlvs.size)

        val unsealed = sealer.unseal(decoded.sealedPreciseLocation, decoded.messageId)
        assertTrue(abs(unsealed.latitude - 37.5753123) < 1e-6)
        assertTrue(abs(unsealed.longitude - 36.9228456) < 1e-6)

        // Yanlış AAD ve bozulmuş mühür reddedilmeli
        val wrongMsgId = messageId.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertThrowsProtocol { sealer.unseal(decoded.sealedPreciseLocation, wrongMsgId) }
        val tampered = decoded.sealedPreciseLocation.copyOf().also { it[20] = (it[20].toInt() xor 0x01).toByte() }
        assertThrowsProtocol { sealer.unseal(tampered, decoded.messageId) }
    }

    @Test
    fun decode_rejectsTamperedSigWrongDeviceIdWrongKeyAndBadSizes() {
        val raw = FullPacketCodec.encode(samplePacket("TEST"), deviceKey, signer)

        // Yanlış açık anahtar -> device_id ve ECDSA reddeder
        assertThrowsProtocol {
            FullPacketCodec.decode(raw, deviceKey, JvmEcdsaP256Verifier, otherSigner.publicKeyX509())
        }

        // İmza bozulduğunda başarısız
        val badSig = raw.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte() }
        assertThrowsProtocol {
            FullPacketCodec.decode(badSig, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        }

        // HMAC bozulduğunda başarısız
        val hmacOffset = raw.size - ProtocolConstants.ECDSA_RAW_SIG_BYTES - 1
        val badHmac = raw.copyOf().also { it[hmacOffset] = (it[hmacOffset].toInt() xor 0x01).toByte() }
        assertThrowsProtocol {
            FullPacketCodec.decode(badHmac, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        }

        // Sınır dışı uzunluklar
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf(ProtocolConstants.FULL_PACKET_MIN_BYTES - 1)) }
        assertThrowsProtocol { FullPacketCodec.decode(ByteArray(ProtocolConstants.FULL_PACKET_MAX_BYTES + 1)) }

        // Uyumsuz device_id veya kisa_id encode sırasında reddedilmeli
        val badDevIdPacket = samplePacket("TEST").copy(deviceId = ByteArray(8))
        assertThrowsProtocol { FullPacketCodec.encode(badDevIdPacket, deviceKey, signer) }
        val badKisaPacket = samplePacket("TEST").copy(kisaId = ByteArray(4))
        assertThrowsProtocol { FullPacketCodec.encode(badKisaPacket, deviceKey, signer) }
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
