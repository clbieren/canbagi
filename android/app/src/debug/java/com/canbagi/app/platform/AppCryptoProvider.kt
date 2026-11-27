package com.canbagi.app.platform

import android.content.Context
import com.canbagi.app.domain.SignerProvider
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner

/**
 * Debug kaynak seti kripto sağlayıcısı (A1 kapanışı).
 * YALNIZCA debug derlemelerinde derlenir; release derlemesinde bu dosya classpath'te YOKTUR.
 */
object AppCryptoProvider {
    val isTestBuild: Boolean = true

    fun createSignerProvider(@Suppress("UNUSED_PARAMETER") context: Context): SignerProvider {
        val debugSigner = JvmEcdsaP256Signer()
        return object : SignerProvider {
            override fun getSigner(): PacketSigner = debugSigner
        }
    }

    fun loadDeviceKey(@Suppress("UNUSED_PARAMETER") context: Context): ByteArray {
        // Yalnızca debug/test amaçlı sentetik k_cihaz (üretim/release derlemesinde bulunmaz)
        return ByteArray(32) { (0x40 + it).toByte() }
    }
}
