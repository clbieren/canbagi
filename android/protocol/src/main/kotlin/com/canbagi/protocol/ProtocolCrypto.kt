package com.canbagi.protocol

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Standart JVM/Android HMAC-SHA256 yardımcısı. Kendi kriptografi algoritması YAZILMAZ.
 */
object HmacSha256 {
    private const val ALG = "HmacSHA256"

    fun compute(key: ByteArray, data: ByteArray): ByteArray {
        validateKey(key)
        val mac = Mac.getInstance(ALG)
        mac.init(SecretKeySpec(key, ALG))
        return mac.doFinal(data)
    }

    fun computeTruncated(key: ByteArray, data: ByteArray, length: Int): ByteArray {
        if (length !in 1..32) {
            throw ProtocolException("HMAC etiket uzunluğu 1..32 bayt olmalıdır: $length")
        }
        return compute(key, data).copyOfRange(0, length)
    }

    fun verifyTruncated(key: ByteArray, data: ByteArray, expectedTag: ByteArray): Boolean {
        if (expectedTag.size !in 1..32) return false
        val actual = computeTruncated(key, data, expectedTag.size)
        return MessageDigest.isEqual(actual, expectedTag)
    }

    private fun validateKey(key: ByteArray) {
        if (key.size < ProtocolConstants.MIN_DEVICE_KEY_BYTES) {
            throw ProtocolException(
                "Cihaz anahtarı en az ${ProtocolConstants.MIN_DEVICE_KEY_BYTES} bayt olmalıdır, gelen: ${key.size}"
            )
        }
    }
}

/**
 * ADR-004: kısa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]
 */
object KisaIdDeriver {
    fun derive(deviceKey: ByteArray, messageId: ByteArray): ByteArray {
        if (messageId.size != ProtocolConstants.MESSAGE_ID_BYTES) {
            throw ProtocolException(
                "message_id ${ProtocolConstants.MESSAGE_ID_BYTES} bayt olmalıdır, gelen: ${messageId.size}"
            )
        }
        return HmacSha256.computeTruncated(deviceKey, messageId, ProtocolConstants.KISA_ID_BYTES)
    }

    fun matches(deviceKey: ByteArray, messageId: ByteArray, candidateKisaId: ByteArray): Boolean {
        if (candidateKisaId.size != ProtocolConstants.KISA_ID_BYTES) return false
        val derived = derive(deviceKey, messageId)
        return MessageDigest.isEqual(derived, candidateKisaId)
    }
}

/**
 * Android Keystore veya JVM test anahtarı için ECDSA P-256 imza soyutlaması.
 * Çıktı daima 64 bayt ham R||S (IEEE P1363) biçimindedir.
 */
interface PacketSigner {
    fun sign(payload: ByteArray): ByteArray
    fun publicKeyX509(): ByteArray
}

interface PacketVerifier {
    fun verify(payload: ByteArray, rawSignature64: ByteArray, publicKeyX509: ByteArray): Boolean
}

/**
 * Testler ve Android dışı JVM doğrulaması için standart JCA ECDSA P-256 imzalayıcı.
 */
class JvmEcdsaP256Signer(
    private val keyPair: KeyPair = generateKeyPair()
) : PacketSigner {

    override fun sign(payload: ByteArray): ByteArray {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(keyPair.private)
        signature.update(payload)
        val der = signature.sign()
        return EcdsaSignatureFormat.derToRaw64(der)
    }

    override fun publicKeyX509(): ByteArray = keyPair.public.encoded

    companion object {
        fun generateKeyPair(): KeyPair {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            return kpg.generateKeyPair()
        }
    }
}

object JvmEcdsaP256Verifier : PacketVerifier {
    override fun verify(payload: ByteArray, rawSignature64: ByteArray, publicKeyX509: ByteArray): Boolean {
        if (rawSignature64.size != ProtocolConstants.ECDSA_RAW_SIG_BYTES) return false
        return runCatching {
            val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKeyX509))
            val der = EcdsaSignatureFormat.raw64ToDer(rawSignature64)
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initVerify(pubKey)
            signature.update(payload)
            signature.verify(der)
        }.getOrDefault(false)
    }
}

/**
 * Standart ASN.1 DER <-> 64 bayt ham R||S (IEEE P1363) dönüştürücü.
 * Android API 26+ ve tüm JVM sürümlerinde tutarlı sabit 64 bayt imza boyutu sağlar.
 */
internal object EcdsaSignatureFormat {
    fun derToRaw64(der: ByteArray): ByteArray {
        if (der.size < 8 || der[0] != 0x30.toByte()) {
            throw ProtocolException("Geçersiz DER ECDSA imza başlığı")
        }
        var offset = 2
        if ((der[1].toInt() and 0x80) != 0) {
            val lenBytes = der[1].toInt() and 0x7F
            offset = 2 + lenBytes
        }
        if (offset >= der.size || der[offset] != 0x02.toByte()) {
            throw ProtocolException("DER ECDSA R bileşeni eksik")
        }
        val rLen = der[offset + 1].toInt() and 0xFF
        val rStart = offset + 2
        val rEnd = rStart + rLen
        if (rEnd > der.size) throw ProtocolException("DER ECDSA R uzunluğu taşması")

        val sTagOffset = rEnd
        if (sTagOffset + 2 > der.size || der[sTagOffset] != 0x02.toByte()) {
            throw ProtocolException("DER ECDSA S bileşeni eksik")
        }
        val sLen = der[sTagOffset + 1].toInt() and 0xFF
        val sStart = sTagOffset + 2
        val sEnd = sStart + sLen
        if (sEnd > der.size) throw ProtocolException("DER ECDSA S uzunluğu taşması")

        val out = ByteArray(64)
        copyUnsignedInt32(der, rStart, rLen, out, 0)
        copyUnsignedInt32(der, sStart, sLen, out, 32)
        return out
    }

    fun raw64ToDer(raw64: ByteArray): ByteArray {
        if (raw64.size != 64) {
            throw ProtocolException("Ham ECDSA imzası 64 bayt olmalıdır, gelen: ${raw64.size}")
        }
        val r = toDerPositiveInteger(raw64.copyOfRange(0, 32))
        val s = toDerPositiveInteger(raw64.copyOfRange(32, 64))
        val seqLen = 2 + r.size + 2 + s.size
        val out = ByteArray(2 + seqLen)
        out[0] = 0x30
        out[1] = seqLen.toByte()
        out[2] = 0x02
        out[3] = r.size.toByte()
        System.arraycopy(r, 0, out, 4, r.size)
        val sPos = 4 + r.size
        out[sPos] = 0x02
        out[sPos + 1] = s.size.toByte()
        System.arraycopy(s, 0, out, sPos + 2, s.size)
        return out
    }

    private fun copyUnsignedInt32(src: ByteArray, srcPos: Int, srcLen: Int, dst: ByteArray, dstPos: Int) {
        var start = srcPos
        var len = srcLen
        while (len > 32 && src[start] == 0.toByte()) {
            start++
            len--
        }
        if (len > 32) throw ProtocolException("ECDSA bileşeni 32 bayttan büyük: $len")
        System.arraycopy(src, start, dst, dstPos + (32 - len), len)
    }

    private fun toDerPositiveInteger(component32: ByteArray): ByteArray {
        var firstNonZero = 0
        while (firstNonZero < component32.size - 1 && component32[firstNonZero] == 0.toByte()) {
            firstNonZero++
        }
        val trimmedLen = component32.size - firstNonZero
        val needsLeadingZero = (component32[firstNonZero].toInt() and 0x80) != 0
        val out = ByteArray(if (needsLeadingZero) trimmedLen + 1 else trimmedLen)
        if (needsLeadingZero) {
            out[0] = 0
            System.arraycopy(component32, firstNonZero, out, 1, trimmedLen)
        } else {
            System.arraycopy(component32, firstNonZero, out, 0, trimmedLen)
        }
        return out
    }
}

/**
 * ADR-005: COARSE_PLAIN_PRECISE_SEALED modunda hassas koordinat mühürleme arayüzü.
 * Üretimde yetkili sunucu açık anahtarı (ör. Tink/libsodium) ile değiştirilebilir.
 */
interface LocationSealer {
    fun seal(preciseLocation: GeoPoint, associatedData: ByteArray): ByteArray
    fun unseal(sealedBytes: ByteArray, associatedData: ByteArray): GeoPoint
}

/**
 * Standart AES-256-GCM kullanan referans/test LocationSealer.
 * Çıktı: 12B IV + 8B (lat_e7, lon_e7) şifreli + 16B GCM etiketi = 36 bayt.
 */
class AesGcmLocationSealer(
    private val aesKey: ByteArray,
    private val random: SecureRandom = SecureRandom()
) : LocationSealer {
    init {
        if (aesKey.size != 16 && aesKey.size != 32) {
            throw ProtocolException("AES anahtarı 16 veya 32 bayt olmalıdır, gelen: ${aesKey.size}")
        }
    }

    override fun seal(preciseLocation: GeoPoint, associatedData: ByteArray): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val plain = ByteBuffer.allocate(8)
            .putInt(Math.round(preciseLocation.latitude * ProtocolConstants.FULL_COORD_SCALE).toInt())
            .putInt(Math.round(preciseLocation.longitude * ProtocolConstants.FULL_COORD_SCALE).toInt())
            .array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(associatedData)
        val ciphertext = cipher.doFinal(plain)
        return iv + ciphertext
    }

    override fun unseal(sealedBytes: ByteArray, associatedData: ByteArray): GeoPoint {
        if (sealedBytes.size != 36) {
            throw ProtocolException("Mühürlü konum 36 bayt olmalıdır, gelen: ${sealedBytes.size}")
        }
        val iv = sealedBytes.copyOfRange(0, 12)
        val ciphertext = sealedBytes.copyOfRange(12, sealedBytes.size)
        val plain = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(associatedData)
            cipher.doFinal(ciphertext)
        }.getOrElse {
            throw ProtocolException("Mühürlü konum çözülemedi (etiket/anahtar uyuşmazlığı)", it)
        }
        val buf = ByteBuffer.wrap(plain)
        val lat = buf.int / ProtocolConstants.FULL_COORD_SCALE
        val lon = buf.int / ProtocolConstants.FULL_COORD_SCALE
        return GeoPoint(lat, lon)
    }
}
