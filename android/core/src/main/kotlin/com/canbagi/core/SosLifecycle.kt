package com.canbagi.core

import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacket
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.LocationSealer
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.SeqWrapHelper

enum class SosState {
    IDLE,
    ACTIVE,
    PENDING_SEND,
    CANCELLED,
    CLOSED
}

data class SignedSosEmission(
    val state: SosState,
    val packet: FullPacket,
    val encodedBytes: ByteArray,
    val isTombstone: Boolean
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is SignedSosEmission && state == other.state && packet == other.packet &&
            encodedBytes.contentEquals(other.encodedBytes) && isTombstone == other.isTombstone)

    override fun hashCode(): Int {
        var r = state.hashCode()
        r = 31 * r + packet.hashCode()
        r = 31 * r + encodedBytes.contentHashCode()
        r = 31 * r + isTombstone.hashCode()
        return r
    }
}

/**
 * Afetzede SOS yaşam döngüsü: Aktif / Gönderilmeyi Bekliyor / İptal Edildi / Kapatıldı.
 * İptal ve "Güvendeyim" durumları daha yüksek seq ile imzalı tombstone paketi üretir.
 */
class SosLifecycle(
    private val deviceKey: ByteArray,
    private val signer: PacketSigner,
    private val isTestBuild: Boolean = true,
    private val privacyMode: LocationPrivacyMode = LocationPrivacyMode.PRECISE_PLAIN,
    private val locationSealer: LocationSealer? = null,
    private val monotonicMsProvider: () -> Long = { System.nanoTime() / 1_000_000L },
    private val epochSecHintProvider: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    var state: SosState = SosState.IDLE
        private set
    var activeMessageId: ByteArray? = null
        private set
    var currentSeq: Int = 0
        private set
    private var startedMonotonicMs: Long = 0L

    fun startSos(
        messageId: ByteArray,
        peopleCount: Int?,
        batteryPercent: Int?,
        location: GeoPoint?,
        accuracyMeters: Int? = null,
        note: String = ""
    ): SignedSosEmission {
        require(state == SosState.IDLE || state == SosState.CANCELLED || state == SosState.CLOSED) {
            "Aktif SOS varken yeni SOS başlatılamaz (mevcut=$state)"
        }
        activeMessageId = messageId.copyOf()
        currentSeq = 0
        startedMonotonicMs = monotonicMsProvider()
        state = SosState.ACTIVE
        return emitPacket(
            targetState = SosState.ACTIVE,
            peopleCount = peopleCount,
            batteryPercent = batteryPercent,
            location = location,
            accuracyMeters = accuracyMeters,
            note = note,
            isTombstone = false
        )
    }

    fun markPendingSend(): SosState {
        require(state == SosState.ACTIVE) { "PENDING_SEND yalnızca ACTIVE durumundan geçilebilir" }
        state = SosState.PENDING_SEND
        return state
    }

    fun updateActiveSos(
        peopleCount: Int?,
        batteryPercent: Int?,
        location: GeoPoint?,
        accuracyMeters: Int? = null,
        note: String = ""
    ): SignedSosEmission {
        require(state == SosState.ACTIVE || state == SosState.PENDING_SEND) {
            "Yalnızca ACTIVE veya PENDING_SEND durumunda güncellenebilir (mevcut=$state)"
        }
        currentSeq = SeqWrapHelper.nextSeq(currentSeq)
        return emitPacket(
            targetState = state,
            peopleCount = peopleCount,
            batteryPercent = batteryPercent,
            location = location,
            accuracyMeters = accuracyMeters,
            note = note,
            isTombstone = false
        )
    }

    fun cancelSos(batteryPercent: Int?): SignedSosEmission {
        require(state == SosState.ACTIVE || state == SosState.PENDING_SEND) {
            "Yalnızca aktif SOS iptal edilebilir (mevcut=$state)"
        }
        currentSeq = SeqWrapHelper.nextSeq(currentSeq)
        state = SosState.CANCELLED
        return emitPacket(
            targetState = SosState.CANCELLED,
            peopleCount = 0,
            batteryPercent = batteryPercent,
            location = null,
            accuracyMeters = null,
            note = TOMBSTONE_CANCELLED,
            isTombstone = true
        )
    }

    fun markSafeAndClose(batteryPercent: Int?): SignedSosEmission {
        require(state == SosState.ACTIVE || state == SosState.PENDING_SEND) {
            "Yalnızca aktif SOS 'güvendeyim' ile kapatılabilir (mevcut=$state)"
        }
        currentSeq = SeqWrapHelper.nextSeq(currentSeq)
        state = SosState.CLOSED
        return emitPacket(
            targetState = SosState.CLOSED,
            peopleCount = 0,
            batteryPercent = batteryPercent,
            location = null,
            accuracyMeters = null,
            note = TOMBSTONE_SAFE,
            isTombstone = true
        )
    }

    private fun emitPacket(
        targetState: SosState,
        peopleCount: Int?,
        batteryPercent: Int?,
        location: GeoPoint?,
        accuracyMeters: Int?,
        note: String,
        isTombstone: Boolean
    ): SignedSosEmission {
        val mid = activeMessageId ?: error("activeMessageId eksik")
        val elapsedMin = ((monotonicMsProvider() - startedMonotonicMs).coerceAtLeast(0L)) / 60_000L
        val ageMin = SeqWrapHelper.saturateAgeMinutes(elapsedMin)
        val devId = DeviceIdDeriver.derive(signer.publicKeyX509())
        val kisaId = KisaIdDeriver.derive(deviceKey, mid)

        val packet = FullPacket(
            isTest = isTestBuild,
            deviceId = devId,
            messageId = mid,
            kisaId = kisaId,
            seq = currentSeq,
            ageMinutes = ageMin,
            createdEpochSecHint = epochSecHintProvider(),
            batteryPercent = batteryPercent,
            plainLocation = location,
            isCoarsePlain = false,
            accuracyMeters = accuracyMeters,
            peopleCount = peopleCount,
            note = note
        )
        val encoded = FullPacketCodec.encode(packet, deviceKey, signer, privacyMode, locationSealer)
        return SignedSosEmission(
            state = targetState,
            packet = packet,
            encodedBytes = encoded,
            isTombstone = isTombstone
        )
    }

    companion object {
        const val TOMBSTONE_CANCELLED = "TOMBSTONE:CANCELLED"
        const val TOMBSTONE_SAFE = "TOMBSTONE:SAFE"
    }
}
