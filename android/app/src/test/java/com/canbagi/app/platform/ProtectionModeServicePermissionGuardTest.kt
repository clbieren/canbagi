package com.canbagi.app.platform

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProtectionModeServicePermissionGuardTest {

    @Test
    fun withoutBluetoothPermissions_hasConnectedDeviceFgsPermissionsIsFalse_andStartDoesNotLaunchService() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.denyPermissions(
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )

        assertFalse(ProtectionModeService.hasConnectedDeviceFgsPermissions(app))

        ProtectionModeService.start(app)
        ProtectionModeService.startVolunteerListening(app)
        assertNull("İzin yokken ProtectionModeService FGS başlatılmamalı", shadowApp.nextStartedService)
    }

    @Test
    fun withBluetoothAdvertisePermission_hasConnectedDeviceFgsPermissionsIsTrue() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.denyPermissions(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )
        shadowApp.grantPermissions(Manifest.permission.BLUETOOTH_ADVERTISE)

        assertTrue(ProtectionModeService.hasConnectedDeviceFgsPermissions(app))
    }
}
