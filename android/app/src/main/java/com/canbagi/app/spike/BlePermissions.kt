package com.canbagi.app.spike

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Android 8 (API 26) – Android 15 (API 35) arası BLE ve bildirim izin yardımcısı.
 * ADR-002 gereği CALL_PHONE izni hiçbir zaman istenmez.
 */
object BlePermissions {

    fun requiredPermissions(isNeverForLocationVariant: Boolean = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT): List<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
            // ADR-006: standard varyantta neverForLocation olmadığından konum izni gereklidir.
            if (!isNeverForLocationVariant) {
                list.add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        } else {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list
    }

    fun missingPermissions(
        context: Context,
        isNeverForLocationVariant: Boolean = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT
    ): List<String> {
        return requiredPermissions(isNeverForLocationVariant).filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        }
    }
}
