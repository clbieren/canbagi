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
}
