package com.canbagi.app.domain

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 9.1 G1 — onStartFailure kodlarının sorun giderme tablosuyla aynı anlamı taşıdığını doğrular.
 */
class AdvertiseFailureCodesTest {
    @Test
    fun knownCodesMapToTroubleshootingMeanings() {
        assertTrue(AdvertiseFailureCodes.describe(1).startsWith("DATA_TOO_LARGE"))
        assertTrue(AdvertiseFailureCodes.describe(2).startsWith("TOO_MANY_ADVERTISERS"))
        assertTrue(AdvertiseFailureCodes.describe(3).startsWith("ALREADY_STARTED"))
        assertTrue(AdvertiseFailureCodes.describe(4).startsWith("INTERNAL_ERROR"))
        assertTrue(AdvertiseFailureCodes.describe(5).startsWith("FEATURE_UNSUPPORTED"))
        assertTrue(AdvertiseFailureCodes.describe(99).startsWith("UNKNOWN(99)"))
    }
}
