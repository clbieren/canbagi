package com.canbagi.app.spike

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.util.Locale

data class BatterySnapshot(
    val elapsedRealtimeMs: Long,
    val batteryPercent: Int,
    val temperatureCelsius: Float,
    val isCharging: Boolean,
    val airplaneModeOn: Boolean,
    val networkSummary: String
)

data class BatteryBenchmarkResult(
    val durationMinutes: Double,
    val startPercent: Int,
    val endPercent: Int,
    val dropPercent: Int,
    val dropPercentPerHour: Double?,
    val startTempC: Float,
    val endTempC: Float,
    val startAirplaneMode: Boolean,
    val endAirplaneMode: Boolean,
    val networkSummary: String,
    val warning: String?
) {
    fun toMatrixNote(): String {
        val rate = dropPercentPerHour?.let { String.format(Locale.US, "%.2f%%/hr", it) } ?: "NA"
        return buildString {
            append(String.format(Locale.US, "dur=%.1fmin;", durationMinutes))
            append("bat=$startPercent->$endPercent ($rate);")
            append(String.format(Locale.US, "temp=%.1f->%.1fC;", startTempC, endTempC))
            append("airplane=$startAirplaneMode->$endAirplaneMode;")
            append("net=$networkSummary")
            if (!warning.isNullOrBlank()) {
                append(";warn=$warning")
            }
        }
    }
}

object BatteryBenchmarkCalculator {
    fun compute(start: BatterySnapshot, end: BatterySnapshot): BatteryBenchmarkResult {
        val deltaMs = (end.elapsedRealtimeMs - start.elapsedRealtimeMs).coerceAtLeast(0L)
        val durationMin = deltaMs / 60_000.0
        val drop = start.batteryPercent - end.batteryPercent
        val ratePerHour = if (durationMin >= 1.0) (drop * 60.0) / durationMin else null

        val warnings = mutableListOf<String>()
        if (start.isCharging || end.isCharging) warnings.add("sarj_takili_gecersiz")
        if (durationMin < 55.0) warnings.add("1_saatten_kisa")
        if (drop < 0) warnings.add("pil_yuzdesi_artti")

        return BatteryBenchmarkResult(
            durationMinutes = durationMin,
            startPercent = start.batteryPercent,
            endPercent = end.batteryPercent,
            dropPercent = drop,
            dropPercentPerHour = ratePerHour,
            startTempC = start.temperatureCelsius,
            endTempC = end.temperatureCelsius,
            startAirplaneMode = start.airplaneModeOn,
            endAirplaneMode = end.airplaneModeOn,
            networkSummary = "${start.networkSummary}->${end.networkSummary}",
            warning = warnings.takeIf { it.isNotEmpty() }?.joinToString("|")
        )
    }
}

/**
 * Modül 7: 1 saat ekran kapalı BLE yayın pil ölçüm altyapısı (R-07).
 * Pil yüzdesi, sıcaklık (°C), şarj durumu, uçak modu ve ağ özetini kaydeder; konum/kişisel veri YOKTUR.
 */
object BatteryBenchmarkRecorder {
    private const val PREFS_NAME = "canbagi_spike_module7"
    private const val KEY_ACTIVE = "active"
    private const val KEY_ELAPSED_MS = "elapsed_ms"
    private const val KEY_PCT = "pct"
    private const val KEY_TEMP = "temp"
    private const val KEY_CHARGING = "charging"
    private const val KEY_AIRPLANE = "airplane"
    private const val KEY_NET = "net"

    fun captureSnapshot(context: Context): BatterySnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val pct = if (level >= 0) ((level * 100) / scale).coerceIn(0, 100) else -1
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val airplaneOn = Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.AIRPLANE_MODE_ON,
            0
        ) != 0

        val netSummary = readNetworkSummary(context)

        return BatterySnapshot(
            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
            batteryPercent = pct,
            temperatureCelsius = tempTenths / 10.0f,
            isCharging = isCharging,
            airplaneModeOn = airplaneOn,
            networkSummary = netSummary
        )
    }

    fun startSession(context: Context): BatterySnapshot {
        val snap = captureSnapshot(context)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ACTIVE, true)
            .putLong(KEY_ELAPSED_MS, snap.elapsedRealtimeMs)
            .putInt(KEY_PCT, snap.batteryPercent)
            .putFloat(KEY_TEMP, snap.temperatureCelsius)
            .putBoolean(KEY_CHARGING, snap.isCharging)
            .putBoolean(KEY_AIRPLANE, snap.airplaneModeOn)
            .putString(KEY_NET, snap.networkSummary)
            .apply()
        Log.i(
            SpikeConfig.LOG_TAG,
            "MODULE7_BAT_START pct=${snap.batteryPercent}% temp=${snap.temperatureCelsius}C " +
                "charging=${snap.isCharging} airplane=${snap.airplaneModeOn} net=${snap.networkSummary}"
        )
        return snap
    }

    fun finishSession(context: Context): BatteryBenchmarkResult? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ACTIVE, false)) return null
        val start = BatterySnapshot(
            elapsedRealtimeMs = prefs.getLong(KEY_ELAPSED_MS, 0L),
            batteryPercent = prefs.getInt(KEY_PCT, -1),
            temperatureCelsius = prefs.getFloat(KEY_TEMP, 0f),
            isCharging = prefs.getBoolean(KEY_CHARGING, false),
            airplaneModeOn = prefs.getBoolean(KEY_AIRPLANE, false),
            networkSummary = prefs.getString(KEY_NET, "NA") ?: "NA"
        )
        val end = captureSnapshot(context)
        prefs.edit().putBoolean(KEY_ACTIVE, false).apply()

        val result = BatteryBenchmarkCalculator.compute(start, end)
        Log.i(SpikeConfig.LOG_TAG, "MODULE7_BAT_END ${result.toMatrixNote()}")
        return result
    }

    fun isSessionActive(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ACTIVE, false)
    }

    private fun readNetworkSummary(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "NA"
        return runCatching {
            val active = cm.activeNetwork ?: return "NONE"
            val caps = cm.getNetworkCapabilities(active) ?: return "NONE"
            val parts = mutableListOf<String>()
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) parts.add("WIFI")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) parts.add("CELL")
            if (parts.isEmpty()) "OTHER" else parts.joinToString("+")
        }.getOrDefault("NO_PERM")
    }
}
