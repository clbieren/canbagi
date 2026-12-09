package com.canbagi.app.platform

import android.content.Context
import android.util.Base64
import com.canbagi.app.domain.SignerProvider
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.PacketSigner
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * Debug kaynak seti kripto sağlayıcısı (kalıcı seans/cihaz anahtarlı).
 * YALNIZCA debug derlemelerinde derlenir; release derlemesinde bu dosya classpath'te YOKTUR.
 */
object AppCryptoProvider {
    private const val PREFS_NAME = "canbagi_debug_crypto_v1"
    private const val KEY_PRIV_PKCS8_B64 = "ec_priv_pkcs8_b64"
    private const val KEY_PUB_X509_B64 = "ec_pub_x509_b64"
    private const val KEY_REGISTERED_K_CIHAZ_B64 = "registered_k_cihaz_b64"

    val isTestBuild: Boolean = true

    private val lock = Any()

    @Volatile
    private var cachedSigner: PacketSigner? = null

    @Volatile
    private var cachedDeviceKey: ByteArray? = null

    fun createSignerProvider(context: Context): SignerProvider {
        val signer = getOrCreateSigner(context.applicationContext)
        return object : SignerProvider {
            override fun getSigner(): PacketSigner = signer
        }
    }

    private fun getOrCreateSigner(appContext: Context): PacketSigner {
        cachedSigner?.let { return it }
        synchronized(lock) {
            cachedSigner?.let { return it }
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val privB64 = prefs.getString(KEY_PRIV_PKCS8_B64, null)
            val pubB64 = prefs.getString(KEY_PUB_X509_B64, null)
            val loaded = if (privB64 != null && pubB64 != null) {
                runCatching {
                    val kf = KeyFactory.getInstance("EC")
                    val priv = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.NO_WRAP)))
                    val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP)))
                    JvmEcdsaP256Signer(KeyPair(pub, priv))
                }.getOrNull()
            } else null

            val resolved = loaded ?: run {
                val kp = JvmEcdsaP256Signer.generateKeyPair()
                prefs.edit()
                    .putString(KEY_PRIV_PKCS8_B64, Base64.encodeToString(kp.private.encoded, Base64.NO_WRAP))
                    .putString(KEY_PUB_X509_B64, Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP))
                    .apply()
                JvmEcdsaP256Signer(kp)
            }
            cachedSigner = resolved
            return resolved
        }
    }

    fun saveRegisteredDeviceKey(context: Context, rawKey32: ByteArray) {
        require(rawKey32.size == 32) { "k_cihaz tam 32 bayt olmalıdır" }
        synchronized(lock) {
            val copy = rawKey32.copyOf()
            cachedDeviceKey = copy.copyOf()
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_REGISTERED_K_CIHAZ_B64, Base64.encodeToString(copy, Base64.NO_WRAP))
                .apply()
        }
    }

    fun hasRegisteredDeviceKey(context: Context): Boolean {
        if (cachedDeviceKey != null) return true
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_REGISTERED_K_CIHAZ_B64, null) != null
    }

    fun loadDeviceKey(context: Context): ByteArray {
        cachedDeviceKey?.let { return it.copyOf() }
        synchronized(lock) {
            cachedDeviceKey?.let { return it.copyOf() }
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val b64 = prefs.getString(KEY_REGISTERED_K_CIHAZ_B64, null)
            if (b64 != null) {
                val decoded = runCatching { Base64.decode(b64, Base64.NO_WRAP) }.getOrNull()
                if (decoded != null && decoded.size == 32) {
                    cachedDeviceKey = decoded.copyOf()
                    return decoded
                }
            }
            // Yalnızca kayıt öncesi debug/test amaçlı sentetik k_cihaz (release derlemesinde bulunmaz)
            return ByteArray(32) { (0x40 + it).toByte() }
        }
    }

    internal fun resetCacheForTest() {
        synchronized(lock) {
            cachedSigner = null
            cachedDeviceKey = null
        }
    }
}
