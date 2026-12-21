package com.canbagi.app.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CanBagiSdkTest {
    @Test
    fun uninitializedSdkReportsSafeDefaultsAndGuardsMutations() {
        val sdk = CanBagiSdk()
        val st = sdk.status()
        assertFalse(st.initialized)
        assertEquals("", st.serverBaseUrl)
        assertEquals(0, st.pendingOutboxCount)
        assertFalse(st.deviceRegistered)

        var threw = false
        try {
            sdk.syncOutbox()
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertEquals(true, threw)
    }
}
