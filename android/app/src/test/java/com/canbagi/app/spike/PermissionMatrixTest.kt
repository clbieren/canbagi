package com.canbagi.app.spike

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Faz 9 A3 — API 26, 29, 30, 31, 33, 34, 35 izin matrisi ve manifest doğrulama testleri.
 */
class PermissionMatrixTest {

    @Test
    fun api26_29_30_useClassicBluetoothAndFineLocationWithoutApi31Permissions() {
        for (api in listOf(26, 29, 30)) {
            val runtime = BlePermissions.requiredRuntimePermissions(api, isNeverForLocationVariant = false)
            val manifest = BlePermissions.requiredManifestPermissions(api, isNeverForLocationVariant = false)

            assertTrue("API $api çalışma zamanında ACCESS_FINE_LOCATION istemeli", runtime.contains(Manifest.permission.ACCESS_FINE_LOCATION))
            assertFalse("API $api BLUETOOTH_SCAN istememeli", runtime.contains(Manifest.permission.BLUETOOTH_SCAN))
            assertFalse("API $api POST_NOTIFICATIONS istememeli", runtime.contains(Manifest.permission.POST_NOTIFICATIONS))

            assertTrue("API $api manifestte BLUETOOTH olmalı", manifest.contains(Manifest.permission.BLUETOOTH))
            assertTrue("API $api manifestte BLUETOOTH_ADMIN olmalı", manifest.contains(Manifest.permission.BLUETOOTH_ADMIN))
            assertFalse("API $api CALL_PHONE içermemeli", manifest.contains(Manifest.permission.CALL_PHONE))
        }
    }

    @Test
    fun api31_33_34_35_useModernBluetoothPermissionsAndNoLegacyRuntime() {
        for (api in listOf(31, 33, 34, 35)) {
            val runtime = BlePermissions.requiredRuntimePermissions(api, isNeverForLocationVariant = false)
            val manifest = BlePermissions.requiredManifestPermissions(api, isNeverForLocationVariant = false)

            assertTrue("API $api BLUETOOTH_SCAN istemeli", runtime.contains(Manifest.permission.BLUETOOTH_SCAN))
            assertTrue("API $api BLUETOOTH_ADVERTISE istemeli", runtime.contains(Manifest.permission.BLUETOOTH_ADVERTISE))
            assertTrue("API $api BLUETOOTH_CONNECT istemeli", runtime.contains(Manifest.permission.BLUETOOTH_CONNECT))
            assertTrue("API $api standard varyantta ACCESS_FINE_LOCATION istemeli", runtime.contains(Manifest.permission.ACCESS_FINE_LOCATION))

            assertFalse("API $api manifestte eski BLUETOOTH olmamalı", manifest.contains(Manifest.permission.BLUETOOTH))
            assertFalse("API $api manifestte eski BLUETOOTH_ADMIN olmamalı", manifest.contains(Manifest.permission.BLUETOOTH_ADMIN))
            assertFalse("API $api CALL_PHONE içermemeli", runtime.contains(Manifest.permission.CALL_PHONE))
        }
    }

    @Test
    fun api33PlusAddsPostNotificationsAndApi34PlusAddsConnectedDeviceFgs() {
        assertFalse(BlePermissions.requiredRuntimePermissions(31).contains(Manifest.permission.POST_NOTIFICATIONS))
        for (api in listOf(33, 34, 35)) {
            assertTrue("API $api POST_NOTIFICATIONS istemeli", BlePermissions.requiredRuntimePermissions(api).contains(Manifest.permission.POST_NOTIFICATIONS))
        }

        assertFalse(BlePermissions.requiredManifestPermissions(33).contains(BlePermissions.PERM_FOREGROUND_SERVICE_CONNECTED_DEVICE))
        for (api in listOf(34, 35)) {
            assertTrue(
                "API $api FOREGROUND_SERVICE_CONNECTED_DEVICE içermeli",
                BlePermissions.requiredManifestPermissions(api).contains(BlePermissions.PERM_FOREGROUND_SERVICE_CONNECTED_DEVICE)
            )
        }
    }

    @Test
    fun backgroundLocationIsSeparateOptionalRequestOnlyOnApi29Plus() {
        assertNull(BlePermissions.optionalBackgroundLocationPermission(26))
        for (api in listOf(29, 30, 31, 33, 34, 35)) {
            assertEquals(
                BlePermissions.PERM_ACCESS_BACKGROUND_LOCATION,
                BlePermissions.optionalBackgroundLocationPermission(api)
            )
            // İlk çalışma zamanı isteğine ASLA karıştırılmamalı
            assertFalse(
                BlePermissions.requiredRuntimePermissions(api, false)
                    .contains(BlePermissions.PERM_ACCESS_BACKGROUND_LOCATION)
            )
        }
    }

    @Test
    fun manifestsHaveNoCallPhoneNoBootCompletedAndStandardHasNoNeverForLocation() {
        val stripComments = Regex("<!--[\\s\\S]*?-->")
        val mainManifest = File("src/main/AndroidManifest.xml").readText().replace(stripComments, "")
        val standardManifest = File("src/standard/AndroidManifest.xml").readText().replace(stripComments, "")

        assertFalse("Main manifest CALL_PHONE içermemeli", mainManifest.contains("CALL_PHONE"))
        assertFalse("Main manifest BOOT_COMPLETED içermemeli", mainManifest.contains("BOOT_COMPLETED"))
        assertTrue("Main manifest FOREGROUND_SERVICE_CONNECTED_DEVICE içermeli", mainManifest.contains("FOREGROUND_SERVICE_CONNECTED_DEVICE"))
        assertFalse("Standard manifest neverForLocation içermemeli", standardManifest.contains("neverForLocation"))
        assertNotNull(standardManifest)
    }
}
