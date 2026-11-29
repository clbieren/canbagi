package com.canbagi.app.platform

import android.Manifest
import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.canbagi.app.domain.DeviceHealthSnapshot
import com.canbagi.app.domain.SystemFingerprintStore

/**
 * Faz 9.5 G4 — Hızlı, UI'yi bloke etmeyen Android cihaz ayar sağlık denetleyicisi.
 */
object AndroidDeviceHealthChecker {
    fun check(context: Context): DeviceHealthSnapshot {
        val appCtx = context.applicationContext
        val btMgr = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btOn = runCatching { btMgr?.adapter?.isEnabled == true }.getOrDefault(false)

        val locMgr = appCtx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locOn = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                locMgr?.isLocationEnabled == true
            } else {
                @Suppress("DEPRECATION")
                (locMgr?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                    locMgr?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true)
            }
        }.getOrDefault(false)

        val hasLocPerm = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        val hasNotifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appCtx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBatOpt = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                pm?.isIgnoringBatteryOptimizations(appCtx.packageName) == true
            } else {
                true
            }
        }.getOrDefault(true)
        val powerSave = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)

        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val bgRestricted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                am?.isBackgroundRestricted == true
            } else {
                false
            }
        }.getOrDefault(false)

        val standbyBucket = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val usm = appCtx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                usm?.appStandbyBucket
            } else {
                null
            }
        }.getOrNull()

        val airplane = runCatching {
            Settings.Global.getInt(appCtx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }.getOrDefault(false)

        return DeviceHealthSnapshot(
            bluetoothEnabled = btOn,
            locationServiceEnabled = locOn,
            hasLocationPermission = hasLocPerm,
            hasNotificationPermission = hasNotifPerm,
            ignoringBatteryOptimizations = ignoringBatOpt,
            isBackgroundRestricted = bgRestricted,
            appStandbyBucket = standbyBucket,
            powerSaveMode = powerSave,
            airplaneModeOn = airplane
        )
    }
}

/**
 * Faz 9.5 G5 — Build.FINGERPRINT ve uygulama sürümünü yerelde saklayan SharedPreferences deposu.
 */
class SharedPrefsSystemFingerprintStore(context: Context) : SystemFingerprintStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadFingerprint(): String? = prefs.getString(KEY_FINGERPRINT, null)

    override fun loadVersionCode(): Long? =
        if (prefs.contains(KEY_VERSION_CODE)) prefs.getLong(KEY_VERSION_CODE, -1L) else null

    override fun save(fingerprint: String, versionCode: Long) {
        prefs.edit()
            .putString(KEY_FINGERPRINT, fingerprint)
            .putLong(KEY_VERSION_CODE, versionCode)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "canbagi_system_fingerprint_prefs"
        private const val KEY_FINGERPRINT = "last_build_fingerprint"
        private const val KEY_VERSION_CODE = "last_app_version_code"
    }
}
