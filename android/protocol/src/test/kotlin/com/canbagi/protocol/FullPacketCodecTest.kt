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

    private fun samplePacket(note: String = "TEST-3 kisi"): FullPacket {
        return FullPacket(
            isTest = true,
            urgency = UrgencyLevel.TRAPPED,
            messageId = messageId,
            kisaId = kisaId,
            seq = 12,
            ageMinutes = 45,
            createdEpochSec = 1_764_150_000L,
            batteryPercent = 63,
            plainLocation = GeoPoint(37.5753123, 36.9228456),
            isCoarsePlain = false,
            accuracyMeters = 15,
            peopleCount = 3,
            note = note
        )
    }

    @Test
    fun encodeDecode_roundTrip_verifiesHmacAndEcdsa() {
        val packet = samplePacket("TEST-enkaz")
        val raw = FullPacketCodec.encode(packet, deviceKey, signer, LocationPrivacyMode.PRECISE_PLAIN)
        assertTrue(raw.size in ProtocolConstants.FULL_PACKET_MIN_BYTES..ProtocolConstants.FULL_PACKET_MAX_BYTES)

        val decoded = FullPacketCodec.decode(
            bytes = raw,
            deviceKey = deviceKey,
            verifier = JvmEcdsaP256Verifier,
            publicKeyX509 = signer.publicKeyX509()
        )
        assertEquals(packet.isTest, decoded.isTest)
        assertEquals(packet.urgency, decoded.urgency)
        assertArrayEquals(packet.messageId, decoded.messageId)
        assertArrayEquals(packet.kisaId, decoded.kisaId)
        assertEquals(packet.seq, decoded.seq)
        assertEquals(packet.ageMinutes, decoded.ageMinutes)
        assertEquals(packet.createdEpochSec, decoded.createdEpochSec)
        assertEquals(packet.batteryPercent, decoded.batteryPercent)
        assertEquals(packet.accuracyMeters, decoded.accuracyMeters)
        assertEquals(packet.peopleCount, decoded.peopleCount)
        assertEquals(packet.note, decoded.note)
        assertFalse(decoded.isCoarsePlain)
        assertTrue(abs(decoded.plainLocation!!.latitude - 37.5753123) < 1e-6)
        assertTrue(abs(decoded.plainLocation!!.longitude - 36.9228456) < 1e-6)
    }

    @Test
    fun fullPacketSizeBoundary_160PassesAnd161Fails() {
        // Tam 160 bayt: 119B sabit + 41B ASCII not = 160B (GEÇMELİ)
        val note41 = "A".repeat(ProtocolConstants.FULL_PACKET_MAX_VARIABLE_BYTES)
        val bytes160 = FullPacketCodec.encode(samplePacket(note = note41), deviceKey, signer)
        assertEquals(ProtocolConstants.FULL_PACKET_MAX_BYTES, bytes160.size)

        val decoded = FullPacketCodec.decode(
            bytes = bytes160,
            deviceKey = deviceKey,
            verifier = JvmEcdsaP256Verifier,
            publicKeyX509 = signer.publicKeyX509()
        )
        assertEquals(note41, decoded.note)

        // 161 bayt: 119B sabit + 42B ASCII not = 161B (REDDEDİLMELİ)
        val note42 = "A".repeat(ProtocolConstants.FULL_PACKET_MAX_VARIABLE_BYTES + 1)
        assertThrowsProtocol {
            FullPacketCodec.encode(samplePacket(note = note42), deviceKey, signer)
        }

        // Çok baytlı UTF-8 (Türkçe karakterler) 41 baytı aşarsa reddedilmeli
        val turkishOverflow = "ğ".repeat(21) // 42 UTF-8 bayt
        assertThrowsProtocol {
            FullPacketCodec.encode(samplePacket(note = turkishOverflow), deviceKey, signer)
        }
    }

    @Test
    fun privacyMode_coarsePlainAndSealedPreciseLocation_roundTripAndTamperCheck() {
        val sealer = AesGcmLocationSealer(aesKey)
        val packet = samplePacket(note = "TEST") // 36B sealed + 4B note = 40B <= 41B -> 159B <= 160B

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
        assertEquals(37.58, decoded.plainLocation!!.latitude, 1e-6)
        assertEquals(36.92, decoded.plainLocation!!.longitude, 1e-6)
        assertEquals(36, decoded.sealedPreciseLocation.size)

        val unsealed = sealer.unseal(decoded.sealedPreciseLocation, decoded.messageId)
        assertTrue(abs(unsealed.latitude - 37.5753123) < 1e-6)
        assertTrue(abs(unsealed.longitude - 36.9228456) < 1e-6)

        // Yanlış AAD (farklı message_id) ile mühür açılamamalı
        val wrongMsgId = messageId.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertThrowsProtocol { sealer.unseal(decoded.sealedPreciseLocation, wrongMsgId) }

        // Bozulmuş mühür açılamamalı
        val tamperedSealed = decoded.sealedPreciseLocation.copyOf().also { it[20] = (it[20].toInt() xor 0x01).toByte() }
        assertThrowsProtocol { sealer.unseal(tamperedSealed, decoded.messageId) }
    }

    @Test
    fun decode_rejectsTamperedSignatureWrongKeyAndMismatchedKisaId() {
        val raw = FullPacketCodec.encode(samplePacket("TEST"), deviceKey, signer)

        // Yanlış açık anahtar ile ECDSA doğrulaması başarısız
        assertThrowsProtocol {
            FullPacketCodec.decode(raw, deviceKey, JvmEcdsaP256Verifier, otherSigner.publicKeyX509())
        }

        // İmza baytı bozulduğunda başarısız
        val badSig = raw.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte() }
        assertThrowsProtocol {
            FullPacketCodec.decode(badSig, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        }

        // HMAC baytı bozulduğunda başarısız
        val hmacOffset = raw.size - ProtocolConstants.ECDSA_RAW_SIG_BYTES - 1
        val badHmac = raw.copyOf().also { it[hmacOffset] = (it[hmacOffset].toInt() xor 0x01).toByte() }
        assertThrowsProtocol {
            FullPacketCodec.decode(badHmac, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        }

        // Kısa ve uzun bayt dizileri
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf(ProtocolConstants.FULL_PACKET_MIN_BYTES - 1)) }
        assertThrowsProtocol { FullPacketCodec.decode(ByteArray(ProtocolConstants.FULL_PACKET_MAX_BYTES + 1)) }

        // kisa_id uyuşmazlığı encode sırasında reddedilmeli
        val badKisaPacket = samplePacket("TEST").copy(kisaId = byteArrayOf(0, 0, 0, 0))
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
