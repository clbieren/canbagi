package com.canbagi.core

import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.JvmEcdsaP256Verifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SosLifecycleTest {

    private val deviceKey = ByteArray(32) { (it + 3).toByte() }
    private val signer = JvmEcdsaP256Signer()
    private val msgId = ByteArray(16) { (it + 21).toByte() }

    @Test
    fun lifecycle_activePendingUpdateCancelAndSafeProduceSignedTombstonesWithHigherSeq() {
        var nowMs = 10_000L
        val lc = SosLifecycle(
            deviceKey = deviceKey,
            signer = signer,
            isTestBuild = true,
            monotonicMsProvider = { nowMs },
            epochSecHintProvider = { 1_764_200_000L }
        )
        assertEquals(SosState.IDLE, lc.state)

        val e0 = lc.startSos(msgId, peopleCount = 3, batteryPercent = 70, location = GeoPoint(37.5, 36.9), note = "TEST")
        assertEquals(SosState.ACTIVE, e0.state)
        assertEquals(0, e0.packet.seq)
        assertFalse(e0.isTombstone)

        assertEquals(SosState.PENDING_SEND, lc.markPendingSend())

        nowMs += 120_000L
        val e1 = lc.updateActiveSos(peopleCount = 3, batteryPercent = 65, location = GeoPoint(37.5, 36.9))
        assertEquals(1, e1.packet.seq)
        assertEquals(2, e1.packet.ageMinutes)

        val cancel = lc.cancelSos(batteryPercent = 64)
        assertEquals(SosState.CANCELLED, cancel.state)
        assertTrue(cancel.isTombstone)
        assertEquals(2, cancel.packet.seq)
        assertEquals(SosLifecycle.TOMBSTONE_CANCELLED, cancel.packet.note)
        val decodedCancel = FullPacketCodec.decode(cancel.encodedBytes, deviceKey, JvmEcdsaP256Verifier, signer.publicKeyX509())
        assertEquals(SosLifecycle.TOMBSTONE_CANCELLED, decodedCancel.note)

        // Yeni oturum + "Güvendeyim" tombstone
        lc.startSos(msgId, peopleCount = 1, batteryPercent = 60, location = null)
        val safe = lc.markSafeAndClose(batteryPercent = 59)
        assertEquals(SosState.CLOSED, safe.state)
        assertTrue(safe.isTombstone)
        assertEquals(1, safe.packet.seq)
        assertEquals(SosLifecycle.TOMBSTONE_SAFE, safe.packet.note)
    }

    @Test(expected = IllegalArgumentException::class)
    fun cancelWhenIdle_rejected() {
        val lc = SosLifecycle(deviceKey, signer, monotonicMsProvider = { 1_000L }, epochSecHintProvider = { 1_760_000_000L })
        lc.cancelSos(50)
    }

    @Test(expected = IllegalArgumentException::class)
    fun startWhenAlreadyActive_rejected() {
        val lc = SosLifecycle(deviceKey, signer, monotonicMsProvider = { 1_000L }, epochSecHintProvider = { 1_760_000_000L })
        lc.startSos(msgId, 1, 50, null)
        lc.startSos(msgId, 1, 50, null)
    }
}
