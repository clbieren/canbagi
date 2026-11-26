package com.canbagi.core

import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.SightingTarget
import com.canbagi.protocol.SightingTempKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SightingAggregatorTest {

    @Test
    fun aggregatesLast5RssiSamples_blocksReplayWithinWindow_andBuildsSightingRecord() {
        var nowMs = 10_000L
        val agg = SightingAggregator(monotonicMsProvider = { nowMs }, maxRssiWindow = 5, replayDedupWindowMs = 500L)
        val key = SightingTempKey(byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D), 3)

        assertNull(agg.getSummary(key))

        assertTrue(agg.recordObservation(key, -90, BlePhyType.LE_1M))
        // 100ms sonra gelen replay yok sayılmalı
        nowMs += 100L
        assertFalse(agg.recordObservation(key, -50, BlePhyType.LE_1M))

        // 5 yeni örnek (pencere 5: ilk -90 dışarı atılır, son 5 = -80,-70,-60,-75,-65 -> avg=-70, max=-60)
        for (rssi in listOf(-80, -70, -60, -75, -65)) {
            nowMs += 1_000L
            assertTrue(agg.recordObservation(key, rssi, BlePhyType.LE_CODED))
        }

        val summary = agg.getSummary(key)!!
        assertEquals(-70, summary.rssiAvgDbm)
        assertEquals(-60, summary.rssiMaxDbm)
        assertEquals(6, summary.sampleCount)
        assertEquals(BlePhyType.LE_CODED, summary.phy)

        nowMs += 120_000L // 2 dakika ileri
        val signer = JvmEcdsaP256Signer()
        val devId = DeviceIdDeriver.derive(signer.publicKeyX509())
        val rec = agg.toSightingRecord(key, devId, isTest = true)!!
        assertEquals(2, rec.observationAgeMinutes)
        assertTrue(rec.target is SightingTarget.ByTempKey)

        val msgId = ByteArray(16) { 9 }
        val recByMsg = agg.toSightingRecord(key, devId, isTest = true, resolvedMessageId = msgId)!!
        assertTrue(recByMsg.target is SightingTarget.ByMessageId)
    }
}
