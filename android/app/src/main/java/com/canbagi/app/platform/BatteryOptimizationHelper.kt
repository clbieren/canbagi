package com.canbagi.app.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Faz 11 G9(d) — Pil optimizasyonu muafiyet intent'ini çözer; cihaz üreticisi desteklemezse genel pil/uygulama ayarlarına düşer.
 */
object BatteryOptimizationHelper {
    fun createIntent(context: Context): Intent {
        val pm = context.packageManager
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        if (pm.resolveActivity(direct, 0) != null) {
            return direct
        }
        val listSettings = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (pm.resolveActivity(listSettings, 0) != null) {
            return listSettings
        }
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    }
}
