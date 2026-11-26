package com.canbagi.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Kapanış A2 & A7: Kodek ve model doğrulama / saldırı dal kapsamı (>=%80 hedefi) + TLV 0x05 testleri.
 */
class ProtocolBranchValidationTest {

    private val deviceKey = ByteArray(32) { (it + 11).toByte() }
    private val aesKey = ByteArray(32) { (it + 44).toByte() }
    private val messageId = ByteArray(16) { (it + 60).toByte() }
    private val kisaId = KisaIdDeriver.derive(deviceKey, messageId)
    private val signer = JvmEcdsaP256Signer()
    private val deviceId = DeviceIdDeriver.derive(signer.publicKeyX509())

    private fun baseFullPacket(
        location: GeoPoint? = GeoPoint(37.5, 36.9),
        note: String = "TEST",
        tlvs: List<TlvEntry> = emptyList()
    ): FullPacket = FullPacket(
        isTest = true,
        deviceId = deviceId,
        messageId = messageId,
        kisaId = kisaId,
        seq = 5,
        ageMinutes = 10,
        createdEpochSecHint = 1_764_150_000L,
        batteryPercent = 50,
        plainLocation = location,
        isCoarsePlain = false,
        accuracyMeters = 10,
        peopleCount = 2,
        note = note,
        tlvs = tlvs
    )

    @Test
    fun tlv0x05_compressedPubkeyDuplicateAndZeroLengthTlvs_roundTrip() {
        val fakeCompressed33 = ByteArray(ProtocolConstants.COMPRESSED_P256_PUBKEY_BYTES) { (it + 2).toByte() }
            .also { it[0] = 0x02 }
        val tlvs = listOf(
            TlvEntry(ProtocolConstants.TLV_TYPE_UNREGISTERED_PUBKEY, fakeCompressed33),
            TlvEntry(ProtocolConstants.TLV_TYPE_BARO_DELTA, ByteArray(0)), // 0 uzunluklu TLV
            TlvEntry(ProtocolConstants.TLV_TYPE_BARO_DELTA, byteArrayOf(0x09)) // aynı tip tekrarı
        )
        val raw = FullPacketCodec.encode(baseFullPacket(note = "", tlvs = tlvs), deviceKey, signer)
        val decoded = FullPacketCodec.decode(raw, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        assertEquals(tlvs, decoded.tlvs)
        assertEquals(TlvType.UNREGISTERED_PUBKEY, TlvType.fromCodeOrNull(0x05))
        assertNull(TlvType.fromCodeOrNull(0x99))
    }

    @Test
    fun fullPacketWireAttackBranches_reservedFlagsTlvSealedLengthAndSentinels() {
        val raw = FullPacketCodec.encode(baseFullPacket(location = null, note = "AB"), deviceKey, signer)
        val decodedNoLoc = FullPacketCodec.decode(raw)
        assertNull(decodedNoLoc.plainLocation)

        // 1) Desteklenmeyen sürüm (v2)
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[0] = 2 }) }
        // 2) Ayrılmış bayrak bitleri (bit 5..7) set
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[1] = (it[1].toInt() or 0x20).toByte() }) }
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[1] = (it[1].toInt() or 0x80).toByte() }) }
        // 3) Negatif createdEpochSecHint (MSB=1)
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[33] = 0x80.toByte() }) }
        // 4) Geçersiz pil değeri (101)
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[41] = 101.toByte() }) }
        // 5) HAS_LOCATION=0 iken sentinel bozuk
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[42] = 0x00 }) }
        // 6) HAS_LOCATION=1 iken sentinel koordinat
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[1] = (it[1].toInt() or ProtocolConstants.FLAG_HAS_LOCATION).toByte() }) }
        // 7) sealedLen==0 ama sealedKeyId!=0
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[53] = 5 }) }
        // 8) HAS_SEALED_LOC bayrağı var ama sealedLen==0
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[1] = (it[1].toInt() or ProtocolConstants.FLAG_FULL_PKT_AVAILABLE).toByte() }) }
        // 9) HAS_TLV bayrağı var ama tlvLen==0
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[1] = (it[1].toInt() or ProtocolConstants.FLAG_HAS_TLV).toByte() }) }
        // 10) noteLen tutarsız (toplam uzunluk uyuşmazlığı)
        assertThrowsProtocol { FullPacketCodec.decode(raw.copyOf().also { it[55] = 9 }) }
        // 11) Verifier var ama publicKeyX509 null (ve tersi)
        assertThrowsProtocol { FullPacketCodec.decode(raw, verifier = JvmEcdsaP256Verifier, publicKeyX509 = null) }
        assertThrowsProtocol { FullPacketCodec.decode(raw, verifier = null, publicKeyX509 = signer.publicKeyX509()) }

        // 12) sealedLen > 0 ama HAS_SEALED_LOC=0
        val sealer = AesGcmLocationSealer(aesKey, keyId = 2)
        val rawSealed = FullPacketCodec.encode(
            baseFullPacket(note = ""),
            deviceKey,
            signer,
            LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED,
            sealer
        )
        assertThrowsProtocol {
            FullPacketCodec.decode(rawSealed.copyOf().also { it[1] = (it[1].toInt() and ProtocolConstants.FLAG_FULL_PKT_AVAILABLE.inv()).toByte() })
        }

        // 13) COARSE_PLAIN_PRECISE_SEALED + null sealer reddedilmeli; konum null iken sealer gerekmez
        assertThrowsProtocol {
            FullPacketCodec.encode(baseFullPacket(), deviceKey, signer, LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED, null)
        }
        val coarseNoLoc = FullPacketCodec.encode(
            baseFullPacket(location = null),
            deviceKey,
            signer,
            LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED,
            null
        )
        assertNull(FullPacketCodec.decode(coarseNoLoc).plainLocation)

        // 14) Hazır mühürlü konum + COARSE_PLAIN_PRECISE_SEALED
        val preSealed = FullPacketCodec.encode(
            baseFullPacket(note = "").copy(sealedKeyId = 3, sealedPreciseLocation = ByteArray(10) { 1 }),
            deviceKey,
            signer,
            LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED,
            null
        )
        assertEquals(3, FullPacketCodec.decode(preSealed).sealedKeyId)
    }

    @Test
    fun forgedWirePacketWithValidHmacAndEcdsa_stillRejectsMismatchedKisaIdAndDeviceId() {
        // M8 & M9 test boşluğu kapatması: HMAC ve ECDSA geçerli olsa bile sahte kisa_id veya device_id reddedilmeli
        val validRaw = FullPacketCodec.encode(baseFullPacket(note = "FORGE"), deviceKey, signer)
        val headerAndVarLen = validRaw.size - ProtocolConstants.FULL_PACKET_TRAILER_BYTES

        fun resign(mutated: ByteArray): ByteArray {
            val mac = HmacSha256.computeTruncated(deviceKey, mutated.copyOfRange(0, headerAndVarLen), ProtocolConstants.FULL_HMAC_TAG_BYTES)
            System.arraycopy(mac, 0, mutated, headerAndVarLen, mac.size)
            val sig = signer.sign(mutated.copyOfRange(0, headerAndVarLen + ProtocolConstants.FULL_HMAC_TAG_BYTES))
            System.arraycopy(sig, 0, mutated, headerAndVarLen + ProtocolConstants.FULL_HMAC_TAG_BYTES, sig.size)
            return mutated
        }

        // Sahte kisa_id (ofset 26..29) + yeniden hesaplanmış geçerli HMAC ve ECDSA
        val forgedKisa = resign(validRaw.copyOf().also { it[26] = (it[26].toInt() xor 0xFF).toByte() })
        assertThrowsProtocol {
            FullPacketCodec.decode(forgedKisa, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        }

        // Sahte device_id (ofset 2..9) + yeniden hesaplanmış geçerli HMAC ve ECDSA
        val forgedDevId = resign(validRaw.copyOf().also { it[2] = (it[2].toInt() xor 0xFF).toByte() })
        assertThrowsProtocol {
            FullPacketCodec.decode(forgedDevId, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        }
    }

    @Test
    fun cryptoAndDerAndHelperErrorBranches() {
        // HmacSha256 sınırları
        assertThrowsProtocol { HmacSha256.compute(ByteArray(8), byteArrayOf(1)) }
        assertThrowsProtocol { HmacSha256.computeTruncated(deviceKey, byteArrayOf(1), 0) }
        assertThrowsProtocol { HmacSha256.computeTruncated(deviceKey, byteArrayOf(1), 33) }
        assertFalse(HmacSha256.verifyTruncated(deviceKey, byteArrayOf(1), ByteArray(0)))
        assertFalse(HmacSha256.verifyTruncated(deviceKey, byteArrayOf(1), ByteArray(33)))

        // DeviceIdDeriver / KisaIdDeriver sınırları
        assertThrowsProtocol { DeviceIdDeriver.derive(ByteArray(0)) }
        assertFalse(DeviceIdDeriver.matches(signer.publicKeyX509(), ByteArray(4)))
        assertThrowsProtocol { KisaIdDeriver.derive(deviceKey, ByteArray(4)) }
        assertFalse(KisaIdDeriver.matches(deviceKey, messageId, ByteArray(2)))

        // EcdsaSignatureFormat bozuk DER / raw64
        assertThrowsProtocol { EcdsaSignatureFormat.derToRaw64(ByteArray(4)) }
        assertThrowsProtocol { EcdsaSignatureFormat.derToRaw64(byteArrayOf(0x31, 6, 2, 1, 1, 2, 1, 1)) }
        assertThrowsProtocol { EcdsaSignatureFormat.derToRaw64(byteArrayOf(0x30, 6, 0x03, 1, 1, 2, 1, 1)) }
        assertThrowsProtocol { EcdsaSignatureFormat.derToRaw64(byteArrayOf(0x30, 6, 0x02, 20, 1, 2, 1, 1)) }
        assertThrowsProtocol { EcdsaSignatureFormat.derToRaw64(byteArrayOf(0x30, 6, 0x02, 1, 1, 0x03, 1, 1)) }
        assertThrowsProtocol { EcdsaSignatureFormat.derToRaw64(byteArrayOf(0x30, 6, 0x02, 1, 1, 0x02, 20, 1)) }
        assertThrowsProtocol { EcdsaSignatureFormat.raw64ToDer(ByteArray(63)) }
        assertFalse(JvmEcdsaP256Verifier.verify(byteArrayOf(1), ByteArray(10), signer.publicKeyX509()))
        assertFalse(JvmEcdsaP256Verifier.verify(byteArrayOf(1), ByteArray(64), byteArrayOf(0x01, 0x02)))

        // SeqWrapHelper hata dalları
        assertThrowsProtocol { SeqWrapHelper.nextSeq(-1) }
        assertThrowsProtocol { SeqWrapHelper.nextSeq(256) }
        assertThrowsProtocol { SeqWrapHelper.compareFreshness(-1, 0, 0, 0) }
        assertThrowsProtocol { SeqWrapHelper.compareFreshness(0, 65_536, 0, 0) }
        assertThrowsProtocol { SeqWrapHelper.saturateAgeMinutes(-1) }

        // MiniBeaconCodec negatif yük uzunluğu + HAS_LOCATION=1 sentinel
        assertThrowsProtocol { MiniBeaconCodec.calculateLegacyAdvTotalBytes(-1, true) }
        val miniRaw = MiniBeaconCodec.encode(
            MiniBeacon(isTest = true, peopleCount = null, batteryPercent = null, accuracyMeters = null, kisaId = kisaId, seq = 0, ageMinutes = 0, location = null),
            deviceKey
        )
        assertThrowsProtocol {
            MiniBeaconCodec.decode(miniRaw.copyOf().also { it[0] = (it[0].toInt() or ProtocolConstants.FLAG_HAS_LOCATION).toByte() })
        }
    }

    @Test
    fun models_validationAndEqualsHashCodeCoverage() {
        val m1 = MiniBeacon(isTest = true, peopleCount = 2, batteryPercent = 49, accuracyMeters = 10, kisaId = kisaId, seq = 1, ageMinutes = 2, location = GeoPoint(1.0, 2.0))
        val m2 = m1.copy()
        assertEquals(m1, m2)
        assertEquals(m1.hashCode(), m2.hashCode())
        assertEquals(m1, m1)
        assertNotEquals(m1, "other")
        assertNotEquals(m1, m1.copy(seq = 2))
        assertEquals(SightingTempKey(kisaId, 1), m1.toSightingTempKey())
        assertTrue(m1.toSightingTempKey().toString().contains("seq=1"))

        val f1 = baseFullPacket()
        val f2 = f1.copy()
        assertEquals(f1, f2)
        assertEquals(f1.hashCode(), f2.hashCode())
        assertEquals(f1, f1)
        assertNotEquals(f1, "other")
        assertNotEquals(f1, f1.copy(note = "DIFF"))
        assertEquals(SightingTempKey(kisaId, 5), f1.toSightingTempKey())

        val t1 = TlvEntry(1, byteArrayOf(1, 2))
        val t2 = TlvEntry(1, byteArrayOf(1, 2))
        assertEquals(t1, t2)
        assertEquals(t1.hashCode(), t2.hashCode())
        assertNotEquals(t1, "other")
        assertNotEquals(t1, TlvEntry(2, byteArrayOf(1, 2)))
        assertThrowsProtocol { TlvEntry(-1, ByteArray(0)) }
        assertThrowsProtocol { TlvEntry(1, ByteArray(256)) }

        assertThrowsProtocol { SightingTempKey(ByteArray(2), 0) }
        assertThrowsProtocol { SightingTempKey(kisaId, 256) }
        assertThrowsProtocol { f1.copy(version = 2) }
        assertThrowsProtocol { f1.copy(deviceId = ByteArray(2)) }
        assertThrowsProtocol { f1.copy(messageId = ByteArray(2)) }
        assertThrowsProtocol { f1.copy(kisaId = ByteArray(2)) }
        assertThrowsProtocol { f1.copy(seq = 256) }
        assertThrowsProtocol { f1.copy(ageMinutes = 65_536) }
        assertThrowsProtocol { f1.copy(createdEpochSecHint = -1) }
        assertThrowsProtocol { f1.copy(batteryPercent = 101) }
        assertThrowsProtocol { f1.copy(accuracyMeters = 65_535) }
        assertThrowsProtocol { f1.copy(peopleCount = 255) }
        assertThrowsProtocol { f1.copy(sealedKeyId = 256) }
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
