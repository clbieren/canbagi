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

    fun createSignerProvider(@Suppress("UNUSED_PARAMETER") context: Context): SignerProvider {
        val keystoreSigner = AndroidPacketSigner()
        return object : SignerProvider {
            override fun getSigner(): PacketSigner = keystoreSigner
        }
    }

    fun loadDeviceKey(context: Context): ByteArray {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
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
