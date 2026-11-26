package com.canbagi.app.platform

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.canbagi.protocol.EcdsaSignatureFormat
import com.canbagi.protocol.PacketSigner
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Faz 2 B3 — Android Keystore ECDSA P-256 imzalayıcı (CİHAZ TESTİ BEKLİYOR).
 * StrongBox varsa önce StrongBox'ta, yoksa donanım destekli TEE'de anahtar üretir.
 * DER -> 64 B ham R||S dönüşümü :protocol'deki [EcdsaSignatureFormat.derToRaw64] ile yapılır.
 */
class AndroidPacketSigner(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : PacketSigner {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    init {
        ensureKeyPair()
    }

    override fun sign(payload: ByteArray): ByteArray {
        val entry = keyStore.getEntry(keyAlias, null) as KeyStore.PrivateKeyEntry
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(entry.privateKey)
        sig.update(payload)
        return EcdsaSignatureFormat.derToRaw64(sig.sign())
    }

    override fun publicKeyX509(): ByteArray {
        val cert = keyStore.getCertificate(keyAlias)
            ?: error("AndroidKeyStore sertifikası bulunamadı: $keyAlias")
        return cert.publicKey.encoded
    }

    private fun ensureKeyPair() {
        if (keyStore.containsAlias(keyAlias)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val strongBoxOk = runCatching { generateKey(useStrongBox = true) }.isSuccess
            if (strongBoxOk) return
        }
        generateKey(useStrongBox = false)
    }

    private fun generateKey(useStrongBox: Boolean) {
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        kpg.initialize(builder.build())
        kpg.generateKeyPair()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "canbagi_ecdsa_p256_v1"
    }
}
