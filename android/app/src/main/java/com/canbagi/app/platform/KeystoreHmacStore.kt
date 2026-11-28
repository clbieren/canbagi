package com.canbagi.app.platform

import android.security.keystore.KeyProperties
import android.security.keystore.KeyProtection
import java.security.KeyStore
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * ADR-010 Öneri A — k_cihaz HMAC anahtar deposu soyutlaması.
 * Üretimde Android Keystore içine HMAC-SHA256 anahtarı olarak içe aktarılır ve bir daha dışa aktarılamaz.
 */
interface HmacKeyStore {
    fun importDeviceKey(rawKey32: ByteArray)
    fun hasImportedKey(): Boolean
    fun isKeystoreBacked(): Boolean
    fun computeHmacSha256(data: ByteArray): ByteArray
}

/**
 * Android Keystore (API 26+) HMAC-SHA256 içe aktarım deposu.
 * İçe aktarım sonrası ham 32 B dizi sıfırlanır; anahtar Keystore dışına çıkarılamaz.
 * DURUM: KODLANDI — CİHAZ TESTİ BEKLİYOR (AndroidKeyStore donanım/TEE).
 */
class AndroidKeystoreHmacStore(
    private val alias: String = DEFAULT_ALIAS
) : HmacKeyStore {

    override fun importDeviceKey(rawKey32: ByteArray) {
        require(rawKey32.size == 32) { "k_cihaz tam 32 bayt olmalıdır" }
        try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val secretKey = SecretKeySpec(rawKey32, KeyProperties.KEY_ALGORITHM_HMAC_SHA256)
            val protection = KeyProtection.Builder(KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            ks.setEntry(alias, KeyStore.SecretKeyEntry(secretKey), protection)
        } finally {
            rawKey32.fill(0)
        }
    }

    override fun hasImportedKey(): Boolean {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.containsAlias(alias)
    }

    override fun isKeystoreBacked(): Boolean = true

    override fun computeHmacSha256(data: ByteArray): ByteArray {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = ks.getKey(alias, null)
            ?: throw IllegalStateException("Keystore içinde kayıtlı k_cihaz bulunamadı")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return mac.doFinal(data)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "canbagi_k_cihaz_hmac_v1"
    }
}
