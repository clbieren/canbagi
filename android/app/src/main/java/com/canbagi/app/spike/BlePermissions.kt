package com.canbagi.app.spike

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Android 8 (API 26) – Android 15 (API 35) arası BLE, bildirim ve FGS izin matrisi yardımcısı.
 * - API ≤ 30: BLUETOOTH, BLUETOOTH_ADMIN (manifest) + ACCESS_FINE_LOCATION (çalışma zamanı)
 * - API ≥ 31: BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE, BLUETOOTH_CONNECT (+ standard varyantta ACCESS_FINE_LOCATION)
 * - API ≥ 33: POST_NOTIFICATIONS
 * - API ≥ 34: FOREGROUND_SERVICE_CONNECTED_DEVICE (manifest)
 * - Arka plan konumu (ACCESS_BACKGROUND_LOCATION) YALNIZCA ayrı açıklamalı gözlemci konumu isteği içindir.
 * - ADR-002 gereği CALL_PHONE izni hiçbir zaman istenmez.
 */
object BlePermissions {

    const val PERM_FOREGROUND_SERVICE_CONNECTED_DEVICE = "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE"
    const val PERM_ACCESS_BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"

    fun requiredRuntimePermissions(
        sdkInt: Int,
        isNeverForLocationVariant: Boolean = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT
    ): List<String> {
        val list = mutableListOf<String>()
        if (sdkInt >= Build.VERSION_CODES.S) {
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

        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list
    }

    fun requiredManifestPermissions(
        sdkInt: Int,
        isNeverForLocationVariant: Boolean = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT
    ): List<String> {
        val list = mutableListOf<String>()
        if (sdkInt <= Build.VERSION_CODES.R) {
            list.add(Manifest.permission.BLUETOOTH)
            list.add(Manifest.permission.BLUETOOTH_ADMIN)
            list.add(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
            if (!isNeverForLocationVariant) {
                list.add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (sdkInt >= Build.VERSION_CODES.P) {
            list.add(Manifest.permission.FOREGROUND_SERVICE)
        }
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            list.add(PERM_FOREGROUND_SERVICE_CONNECTED_DEVICE)
        }
        return list
    }

    /**
     * Arka plan konumu ilk izin istemine KARIŞTIRILMAZ; yalnızca gönüllü gözlemci konumu için
     * ayrı ve gerekçeli bir adımda sorulabilir (API 29+).
     */
    fun optionalBackgroundLocationPermission(sdkInt: Int): String? =
        if (sdkInt >= Build.VERSION_CODES.Q) PERM_ACCESS_BACKGROUND_LOCATION else null

    fun requiredPermissions(isNeverForLocationVariant: Boolean = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT): List<String> =
        requiredRuntimePermissions(Build.VERSION.SDK_INT, isNeverForLocationVariant)

    fun missingPermissions(
        context: Context,
        isNeverForLocationVariant: Boolean = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT
    ): List<String> {
        return requiredPermissions(isNeverForLocationVariant).filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        }
    }
}
