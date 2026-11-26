package com.canbagi.app.spike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleCapabilityFormatterTest {

    private fun sampleCapabilities(model: String = "SM-A546E"): DeviceCapabilities {
        return DeviceCapabilities(
            deviceTag = "DEV_01",
            manufacturer = "samsung",
            model = model,
            androidVersion = "14",
            apiLevel = 34,
            hasBleFeature = true,
            bluetoothAdapterPresent = true,
            bluetoothEnabled = true,
            scanPolicyVariant = "standard",
            isMultipleAdvertisementSupported = true,
            isLeExtendedAdvertisingSupported = true,
            leMaximumAdvertisingDataLength = 1650,
            isLeCodedPhySupported = true,
            isLe2MPhySupported = true,
            isOffloadedFilteringSupported = true,
            isOffloadedScanBatchingSupported = false,
            probeWarning = null
        )
    }

    @Test
    fun csvRow_hasExactDeviceMatrixColumnCount() {
        val row = BleCapabilityFormatter.toMatrixCsvRow(sampleCapabilities())
        val cols = row.split(",")
        assertEquals(BleCapabilityFormatter.MATRIX_COLUMN_COUNT, cols.size)
        assertEquals("DEV_01", cols[0])
        assertEquals("samsung", cols[1])
        assertEquals("SM-A546E", cols[2])
        assertEquals("14", cols[3])
        assertEquals("34", cols[4])
        assertEquals("YES", cols[5])
        assertEquals("YES", cols[6])
        assertEquals("1650", cols[7])
        assertEquals("YES", cols[8])
        assertEquals("YES", cols[9])
        assertEquals("YES", cols[10])
        assertEquals("NO", cols[11])
    }

    @Test
    fun csvRow_escapesCommasInModelName() {
        val row = BleCapabilityFormatter.toMatrixCsvRow(sampleCapabilities(model = "Test,Model"))
        assertTrue(row.contains("\"Test,Model\""))
    }

    @Test
    fun jsonOutput_containsExpectedFieldsAndNoCoordinates() {
        val json = BleCapabilityFormatter.toJson(sampleCapabilities())
        assertTrue(json.contains("\"device_id\": \"DEV_01\""))
        assertTrue(json.contains("\"max_adv_len\": 1650"))
        assertTrue(json.contains("\"scan_policy_variant\": \"standard\""))
        assertFalse(json.contains("lat"))
        assertFalse(json.contains("lon"))
    }
}
