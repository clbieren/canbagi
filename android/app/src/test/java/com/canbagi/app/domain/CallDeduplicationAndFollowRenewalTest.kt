package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.PacketSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 12 G7 — Aynı device_id için tek satır, 2 dk Duyulmuyor + sayı/rozet dışlama, Ara otomatik kisa_id geçişi testleri.
 */
class CallDeduplicationAndFollowRenewalTest {

    private class FakeStore(private val d: InMemoryMessageStore = InMemoryMessageStore()) : LocalStore, MessageStore by d {
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) {}
        override fun isAcked(itemKey: String): Boolean = false
    }

    private fun fullBytes(signer: PacketSigner, deviceKey: ByteArray, msgId: ByteArray, seq: Int): Pair<String, ByteArray> {
        val kisaId = KisaIdDeriver.derive(deviceKey, msgId)
        val kisaHex = kisaId.joinToString("") { "%02x".format(it) }
        val bytes = FullPacketCodec.encode(
            FullPacket(
                isTest = true,
                deviceId = DeviceIdDeriver.derive(signer.publicKeyX509()),
                messageId = msgId,
                kisaId = kisaId,
                seq = seq,
                ageMinutes = 0,
                createdEpochSecHint = 1_770_000_000L,
                batteryPercent = 65,
                peopleCount = 2,
                plainLocation = GeoPoint(39.0, 32.0),
                accuracyMeters = 15,
                isCoarsePlain = false,
                sealedPreciseLocation = ByteArray(0),
                sealedKeyId = 255,
                note = "TEST"
            ),
            deviceKey = deviceKey,
            signer = signer
        )
        return kisaHex to bytes
    }

    private fun miniBytes(kisaHex: String, seq: Int = 1): ByteArray {
        val kisa = kisaHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 50,
                accuracyMeters = 20,
                kisaId = kisa,
                seq = seq,
                ageMinutes = 0,
                location = GeoPoint(39.0, 32.0),
                fullPacketAvailable = true
            ),
            deviceKey = ByteArray(32) { 7 }
        )
    }

    @Test
    fun g7_sameDeviceIdTwoKisaIdsCollapseToSingleRowAndUpdateInPlace() {
        val store = FakeStore()
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val signerA = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val signerB = JvmEcdsaP256Signer(JvmEcdsaP256Signer.generateKeyPair())
        val devKey = ByteArray(32) { 1 }
        val (kisaA1, fullA1) = fullBytes(signerA, devKey, ByteArray(16) { 10 }, seq = 1)
        val (kisaA2, fullA2) = fullBytes(signerA, devKey, ByteArray(16) { 20 }, seq = 1)
        val (kisaB1, fullB1) = fullBytes(signerB, devKey, ByteArray(16) { 30 }, seq = 1)

        val repo = NearbyCallsRepository(store = store, clock = clock)
        repo.setNearbyTabOpen(false)

        // Telefon A 1. çağrı
        store.upsert(StoredMessageRecord("msg:a1", "a1", kisaA1, 1, 0, 65, fullA1, TrustLevel.HIGH_REGISTERED, false, nowMs, nowMs), nowMs)
        repo.onStoreChanged()
        assertEquals(1, repo.calls.value.size)
        assertEquals(1, repo.unreadBadgeCount.value)

        // Telefon A yeni message_id (kisaA2) ile çağrıyı yeniledi -> TEK SATIR kalmalı, rozet 1 kalmalı, isRenewed=true!
        nowMs += 15_000L
        store.upsert(StoredMessageRecord("msg:a2", "a2", kisaA2, 1, 0, 64, fullA2, TrustLevel.HIGH_REGISTERED, false, nowMs, nowMs), nowMs)
        repo.onStoreChanged()
        assertEquals("Aynı device_id için listede TEK satır olmalı", 1, repo.calls.value.size)
        assertEquals(kisaA2, repo.calls.value.first().kisaIdHex)
        assertTrue(repo.calls.value.first().isRenewed)
        assertEquals("Yenilenen aynı telefon rozeti artırmamalı", 1, repo.unreadBadgeCount.value)

        // Telefon B ayrı device_id -> 2. satır olur ve rozet 2 olur
        nowMs += 5_000L
        store.upsert(StoredMessageRecord("msg:b1", "b1", kisaB1, 1, 0, 50, fullB1, TrustLevel.HIGH_REGISTERED, false, nowMs, nowMs), nowMs)
        repo.onStoreChanged()
        assertEquals(2, repo.calls.value.size)
        assertEquals(2, repo.unreadBadgeCount.value)
    }

    @Test
    fun g7_unknownDeviceIdNotHeardFor2MinMarkedNotHeardAndExcludedFromActiveCountAndBadge() {
        val store = FakeStore()
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val repo = NearbyCallsRepository(store = store, clock = clock, notHeardThresholdMs = 120_000L)
        repo.setNearbyTabOpen(false)

        // GATT çözümsüz mini-beacon (device_id bilinmiyor)
        store.upsert(StoredMessageRecord("mini:aa112233:1", null, "aa112233", 1, 0, 50, miniBytes("aa112233"), TrustLevel.LOW_UNREGISTERED, false, nowMs, nowMs), nowMs)
        repo.onStoreChanged()
        assertEquals(1, repo.calls.value.size)
        assertFalse(repo.calls.value.first().isNotHeard)
        assertEquals(1, repo.activeHeardCount.value)
        assertEquals(1, repo.unreadBadgeCount.value)

        // > 2 dk boyunca tekrar duyulmadı -> Duyulmuyor etiketli, aktif sayıdan ve rozetten düşer!
        nowMs += 125_000L
        repo.onStoreChanged()
        assertEquals(1, repo.calls.value.size)
        assertTrue(repo.calls.value.first().isNotHeard)
        assertEquals(0, repo.activeHeardCount.value)
        assertEquals(0, repo.unreadBadgeCount.value)
    }

    @Test
    fun g7_followScreenAutoSwitchesKisaIdForSameDeviceId_butShowsManualBannerWhenDeviceIdUnknown() {
        var nowMs = 1_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val switchedTo = mutableListOf<String>()

        // 1) device_id BİLİNİYOR -> otomatik yeni kisa_id'ye geçmeli ve "Çağrı yenilendi" göstermeli
        val followKnown = FollowSignalController(
            targetKisaIdHex = "aaaa1111",
            clock = clock,
            targetSenderDeviceIdHex = "dev11223344556677",
            onAutoTargetSwitched = { newHex -> switchedTo.add(newHex) }
        )
        followKnown.onSignalSample(-65)
        nowMs += 20_000L
        followKnown.tick() // hedef 20 sn sessiz / NO_SIGNAL
        val nextUi = followKnown.onNearbyCallsSnapshot(
            listOf(
                NearbyCallItem("msg:2", "bbbb2222", 0, 2, senderDeviceIdHex = "dev11223344556677", rssiDbm = -60)
            )
        )
        assertEquals(listOf("bbbb2222"), switchedTo)
        assertEquals("bbbb22", nextUi.targetKisaIdShort)
        assertTrue(nextUi.autoRenewedNotice)
        assertFalse(nextUi.possibleRenewedCallBanner)

        // 2) device_id BİLİNMİYOR -> otomatik geçiş YOK, manuel bant gösterilir
        val switchedUnknown = mutableListOf<String>()
        val followUnknown = FollowSignalController(
            targetKisaIdHex = "cccc3333",
            clock = clock,
            targetSenderDeviceIdHex = null,
            onAutoTargetSwitched = { switchedUnknown.add(it) }
        )
        followUnknown.onSignalSample(-68)
        nowMs += 31_000L
        val manualUi = followUnknown.onNearbyCallsSnapshot(
            listOf(NearbyCallItem("mini:dddd4444:1", "dddd4444", 0, 1, senderDeviceIdHex = null))
        )
        assertTrue("device_id bilinmiyorsa otomatik geçiş OLMAMALI", switchedUnknown.isEmpty())
        assertTrue(manualUi.possibleRenewedCallBanner)
    }
}
