package com.canbagi.app.platform

import android.content.Context
import com.canbagi.app.BuildConfig
import java.net.URI

/**
 * Faz 8 A2 + Faz 11 G9 — Çalışma zamanı sunucu URL ayarı ve biçim doğrulaması.
 * Debug'ta yerel LAN / adb reverse (http://...) düzenlenebilir;
 * Release'te YALNIZCA https:// adresine izin verilir.
 */
object ServerSettingsStore {
    private const val PREFS = "canbagi_server_settings"
    private const val KEY_URL = "server_url"
    private const val KEY_SERVER_PUB_X509_B64 = "server_pub_x509_b64"

    fun validateUrl(rawUrl: String, allowHttp: Boolean = BuildConfig.DEBUG): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) {
            return Result.success("")
        }
        val lower = trimmed.lowercase()
        if (!allowHttp && !lower.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Release derlemesinde yalnızca HTTPS sunucu adresi kullanılabilir"))
        }
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return Result.failure(IllegalArgumentException("Sunucu adresi http:// veya https:// ile başlamalıdır (ör. http://192.168.1.10:8080)"))
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Geçersiz URL biçimi (ör. http://192.168.1.10:8080)"))
        val host = uri.host
        if (host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Sunucu adresi bir IP veya alan adı içermelidir"))
        }
        if (uri.port != -1 && uri.port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Port numarası 1–65535 aralığında olmalıdır"))
        }
        return Result.success(trimmed)
    }

    fun hasExplicitUserUrl(context: Context): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_URL, null).isNullOrBlank()

    fun getServerUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_URL, null)?.trim()
        if (!saved.isNullOrBlank()) return saved
        return if (BuildConfig.DEBUG) "http://127.0.0.1:8080" else ""
    }

    fun saveServerUrl(context: Context, rawUrl: String): Result<String> {
        val validated = validateUrl(rawUrl, allowHttp = BuildConfig.DEBUG)
        validated.onSuccess { clean ->
            if (clean.isBlank()) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_URL).apply()
            } else {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_URL, clean).apply()
            }
        }
        return validated
    }

    fun getServerPublicKeyX509(context: Context): ByteArray? {
        val b64 = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SERVER_PUB_X509_B64, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return runCatching { java.util.Base64.getDecoder().decode(b64) }.getOrNull()
    }

    fun saveServerPublicKeyX509(context: Context, x509Bytes: ByteArray) {
        if (x509Bytes.isEmpty()) return
        val b64 = java.util.Base64.getEncoder().encodeToString(x509Bytes)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SERVER_PUB_X509_B64, b64)
            .apply()
    }
}
