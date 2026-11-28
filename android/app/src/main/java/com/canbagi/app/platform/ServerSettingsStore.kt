package com.canbagi.app.platform

import android.content.Context
import com.canbagi.app.BuildConfig

/**
 * Faz 8 A2 — Çalışma zamanı sunucu URL ayarı.
 * Debug'ta yerel LAN / adb reverse (http://127.0.0.1:8080) düzenlenebilir;
 * Release'te YALNIZCA https:// adresine izin verilir.
 */
object ServerSettingsStore {
    private const val PREFS = "canbagi_server_settings"
    private const val KEY_URL = "server_url"

    fun getServerUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_URL, null)?.trim()
        if (!saved.isNullOrBlank()) return saved
        return if (BuildConfig.DEBUG) "http://127.0.0.1:8080" else ""
    }

    fun saveServerUrl(context: Context, rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_URL).apply()
            return Result.success("")
        }
        val lower = trimmed.lowercase()
        if (!BuildConfig.DEBUG && !lower.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Release derlemesinde yalnızca HTTPS sunucu adresi kullanılabilir"))
        }
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return Result.failure(IllegalArgumentException("Sunucu adresi http:// veya https:// ile başlamalıdır"))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_URL, trimmed).apply()
        return Result.success(trimmed)
    }
}
