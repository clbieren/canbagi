package com.canbagi.app.spike

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtendedBleHelperTest {

    @Test
    fun canUseMode_rejectsWhenHardwareLacksSupportOrLength() {
        assertFalse(
            ExtendedBleHelper.canUseMode(
                mode = ExtendedPhyMode.LE_1M_EXTENDED,
                extAdvSupported = false,
                codedPhySupported = false,
                maxAdvDataLen = 31,
                payloadBytes = 131
            ).first
        )

        assertFalse(
            ExtendedBleHelper.canUseMode(
                mode = ExtendedPhyMode.LE_CODED_LONG_RANGE,
                extAdvSupported = true,
                codedPhySupported = false,
                maxAdvDataLen = 1650,
                payloadBytes = 131
            ).first
        )

        // 4B AD+CompanyID + 160B payload = 164B > 160B maxAdvDataLen -> reddedilmeli
        assertFalse(
            ExtendedBleHelper.canUseMode(
                mode = ExtendedPhyMode.LE_1M_EXTENDED,
                extAdvSupported = true,
                codedPhySupported = true,
                maxAdvDataLen = 160,
                payloadBytes = 160
            ).first
        )

        // 4B + 160B = 164B <= 1650B -> geçmeli
        assertTrue(
            ExtendedBleHelper.canUseMode(
                mode = ExtendedPhyMode.LE_CODED_LONG_RANGE,
                extAdvSupported = true,
                codedPhySupported = true,
                maxAdvDataLen = 1650,
                payloadBytes = 160
            ).first
        )
    }
}
