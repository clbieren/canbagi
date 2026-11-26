package com.canbagi.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/**
 * Düzeltme Turu 1 (Madde 4): ECDSA P-256 ASN.1 DER <-> 64 B ham R||S dönüşümü
 * için 500 rastgele imza döngüsü stres testi (31/32/33 baytlık DER kenar durumları dahil).
 */
class EcdsaSignatureFormatStressTest {

    @Test
    fun derAndRaw64_roundTripAndVerify_500RandomSignatures() {
        val signer = JvmEcdsaP256Signer()
        val pubKey = signer.publicKeyX509()
        val random = SecureRandom()

        repeat(500) { idx ->
            val payload = ByteArray(32 + (idx % 64)).also { random.nextBytes(it) }
            val rawSig = signer.sign(payload)
            assertEquals("İmza #$idx 64 bayt olmalı", ProtocolConstants.ECDSA_RAW_SIG_BYTES, rawSig.size)

            val der = EcdsaSignatureFormat.raw64ToDer(rawSig)
            val roundTripRaw = EcdsaSignatureFormat.derToRaw64(der)
            assertTrue("İmza #$idx DER->raw64 gidiş-dönüş eşleşmeli", rawSig.contentEquals(roundTripRaw))
            assertTrue("İmza #$idx doğrulanmalı", JvmEcdsaP256Verifier.verify(payload, rawSig, pubKey))

            // Tek bit çevrildiğinde doğrulama başarısız olmalı (her 25. turda kontrol)
            if (idx % 25 == 0) {
                val tampered = rawSig.copyOf().also { it[idx % 64] = (it[idx % 64].toInt() xor 0x01).toByte() }
                assertFalse("Bozulmuş imza #$idx reddedilmeli", JvmEcdsaP256Verifier.verify(payload, tampered, pubKey))
            }
        }
    }
}
