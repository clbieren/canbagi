package com.canbagi.app.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

data class BatteryOptimizationIntentMeta(
    val intent: Intent,
    val action: String,
    val resolvedDirect: Boolean
)

/**
 * Faz 11 G9(d) + Faz 12 G10(c) — Pil optimizasyonu muafiyet intent'ini çözer; cihaz desteklemezse genel pil/uygulama ayarlarına düşer.
 */
object BatteryOptimizationHelper {
    fun createIntent(context: Context): Intent = createIntentWithMeta(context).intent

    fun createIntentWithMeta(context: Context): BatteryOptimizationIntentMeta {
        val pm = context.packageManager
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        if (pm.resolveActivity(direct, 0) != null) {
            return BatteryOptimizationIntentMeta(
                intent = direct,
                action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                resolvedDirect = true
            )
        }
        val listSettings = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (pm.resolveActivity(listSettings, 0) != null) {
            return BatteryOptimizationIntentMeta(
                intent = listSettings,
                action = Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                resolvedDirect = false
            )
        }
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
        return BatteryOptimizationIntentMeta(
            intent = fallback,
            action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            resolvedDirect = false
        )
    }
}
