package com.canbagi.app.platform

import android.content.Context
import android.util.Base64
import com.canbagi.app.domain.SignerProvider
import com.canbagi.protocol.PacketSigner

/**
 * Release kaynak seti kripto sağlayıcısı (A1 kapanışı).
 * Test imzalayıcısı veya sabit test cihaz anahtarı ASLA içermez.
 * Üretimde Android Keystore tabanlı [AndroidPacketSigner] ve kayıt sırasında sağlanan k_cihaz kullanılır.
 */
object AppCryptoProvider {
    private const val PREFS_NAME = "canbagi_release_device_key"
    private const val KEY_IV = "k_cihaz_iv"
    private const val KEY_CT = "k_cihaz_ct"

    val isTestBuild: Boolean = false

    private val lock = Any()

    @Volatile
    private var cachedSigner: PacketSigner? = null

    fun createSignerProvider(@Suppress("UNUSED_PARAMETER") context: Context): SignerProvider {
        val signer = cachedSigner ?: synchronized(lock) {
            cachedSigner ?: AndroidPacketSigner().also { cachedSigner = it }
        }
        return object : SignerProvider {
            override fun getSigner(): PacketSigner = signer
        }
    }

    fun saveRegisteredDeviceKey(context: Context, rawKey32: ByteArray) {
        require(rawKey32.size == 32) { "k_cihaz tam 32 bayt olmalıdır" }
        val (iv, ct) = KeystoreDbKeyWrapper.wrapBytes(rawKey32)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .apply()
    }

    fun hasRegisteredDeviceKey(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.contains(KEY_IV) && prefs.contains(KEY_CT)
    }

    fun loadDeviceKey(context: Context): ByteArray {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ivB64 = prefs.getString(KEY_IV, null)
        val ctB64 = prefs.getString(KEY_CT, null)
        if (ivB64 == null || ctB64 == null) {
            throw IllegalStateException(
                "Release derlemesinde sabit test k_cihaz kullanılamaz; cihaz önce /v1/devices/register ile kaydedilmelidir."
            )
        }
        return KeystoreDbKeyWrapper.unwrapBytes(
            iv = Base64.decode(ivB64, Base64.NO_WRAP),
            cipherText = Base64.decode(ctB64, Base64.NO_WRAP)
        )
    }
}
