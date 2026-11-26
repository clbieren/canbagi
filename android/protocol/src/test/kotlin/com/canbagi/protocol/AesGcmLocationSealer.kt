package com.canbagi.protocol

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * YALNIZCA TEST KAYNAK SETİNDE BULUNAN 36 B AES-256-GCM LocationSealer.
 * Üretim/release derlemesinde bulunamaz (verifyNoTestCryptoInRelease ile korunur).
 * Çıktı: 12B IV + 8B (lat_e7, lon_e7) şifreli + 16B GCM etiketi = 36 bayt.
 */
class AesGcmLocationSealer(
    private val aesKey: ByteArray,
    override val keyId: Int = 1,
    private val random: SecureRandom = SecureRandom()
) : LocationSealer {
    init {
        if (aesKey.size != 16 && aesKey.size != 32) {
            throw ProtocolException("AES anahtarı 16 veya 32 bayt olmalıdır, gelen: ${aesKey.size}")
        }
        if (keyId !in 1..255) {
            throw ProtocolException("Test sealer keyId 1..255 olmalıdır: $keyId")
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
