package com.canbagi.app.domain

import com.canbagi.core.SightingAggregator
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTempKey

enum class CaptureOutcome {
    IGNORED_INVALID_FRAME,
    DEBOUNCED_DUPLICATE,
    FULL_PACKET_RESOLVED,
    UNRESOLVED_MINI_BEACON_STORED
}

/**
 * Faz 9 A2(a)(b) — Gerçek BLE tarama -> SightingAggregator (son 5 RSSI + debounce) ->
 * GATT tam paket çekme -> başarısızsa (kisa_id, seq) çözümsüz kayıt + imzalı SightingRecord (ADR-014).
 */
class VolunteerCapturePipeline(
    private val observerSigner: PacketSigner,
    private val store: LocalStore,
    private val gattClient: GattClientTransport,
    private val clock: Clock,
    private val isTestBuild: Boolean = true,
    private val replayDedupWindowMs: Long = 500L,
    private val gattTimeoutMs: Long = 4_000L,
    private val onStoreUpdated: () -> Unit = {}
) {
    private val observerDeviceId = DeviceIdDeriver.derive(observerSigner.publicKeyX509())
    private val relayCoordinator = VolunteerRelayCoordinator(
        observerSigner = observerSigner,
        store = store,
        clock = clock,
        isTestBuild = isTestBuild
    )
    val aggregator = SightingAggregator(
        monotonicMsProvider = { clock.monotonicMs() },
        maxRssiWindow = 5,
        replayDedupWindowMs = replayDedupWindowMs
    )

    var dbWriteCount: Int = 0
        private set
    var gattAttemptCount: Int = 0
        private set
    var gattSuccessCount: Int = 0
        private set

    fun onBleFrame(
        frame: ScannedBleFrame,
        onComplete: (CaptureOutcome) -> Unit = {}
    ) {
        val beacon = runCatching { MiniBeaconCodec.decode(frame.manufacturerData) }.getOrNull()
        if (beacon == null) {
            onComplete(CaptureOutcome.IGNORED_INVALID_FRAME)
            return
        }

        val tempKey = SightingTempKey(beacon.kisaId, beacon.seq)
        val accepted = aggregator.recordObservation(tempKey, frame.rssiDbm, frame.phy)
        if (!accepted) {
            onComplete(CaptureOutcome.DEBOUNCED_DUPLICATE)
            return
        }

        val summary = aggregator.getSummary(tempKey)!!
        val gattHandle = frame.gattAddress ?: frame.deviceAddressHash
        val shouldTryGatt = beacon.fullPacketAvailable && frame.hasGattServiceHint && gattHandle.isNotBlank()

        if (shouldTryGatt) {
            gattAttemptCount++
            gattClient.fetchFullPacket(gattHandle, gattTimeoutMs) { result ->
                val fullBytes = result.getOrNull()
                val decodedFull = if (fullBytes != null) {
                    runCatching {
                        relayCoordinator.onFullPacketCaptured(
                            fullPacketBytes = fullBytes,
                            rssiAvgDbm = summary.rssiAvgDbm,
                            rssiMaxDbm = summary.rssiMaxDbm,
                            sampleCount = summary.sampleCount
                        )
                    }.getOrNull()
                } else null

                if (decodedFull != null) {
                    gattSuccessCount++
                    dbWriteCount += 2
                    onStoreUpdated()
                    onComplete(CaptureOutcome.FULL_PACKET_RESOLVED)
                } else {
                    storeUnresolvedMiniBeacon(beacon.kisaId, beacon.seq, beacon.ageMinutes, beacon.batteryPercent, frame.manufacturerData, tempKey)
                    onComplete(CaptureOutcome.UNRESOLVED_MINI_BEACON_STORED)
                }
            }
        } else {
            storeUnresolvedMiniBeacon(beacon.kisaId, beacon.seq, beacon.ageMinutes, beacon.batteryPercent, frame.manufacturerData, tempKey)
            onComplete(CaptureOutcome.UNRESOLVED_MINI_BEACON_STORED)
        }
    }

    private fun storeUnresolvedMiniBeacon(
        kisaId: ByteArray,
        seq: Int,
        ageMinutes: Int,
        batteryPercent: Int?,
        rawMiniBeacon: ByteArray,
        tempKey: SightingTempKey
    ) {
        val nowMs = clock.monotonicMs()
        val kisaIdHex = kisaId.joinToString("") { "%02x".format(it) }
        val unresolvedRec = StoredMessageRecord(
            key = "mini:$kisaIdHex:$seq",
            messageIdHex = null,
            kisaIdHex = kisaIdHex,
            seq = seq,
            ageMinutes = ageMinutes,
            batteryPercent = batteryPercent,
            payloadBytes = rawMiniBeacon.copyOf(),
            trustLevel = TrustLevel.LOW_UNREGISTERED,
            isTombstone = false,
            firstSeenMs = nowMs,
            lastUpdatedMs = nowMs
        )
        store.upsert(unresolvedRec, nowMs)

        val sighting = aggregator.toSightingRecord(
            tempKey = tempKey,
            observerDeviceId = observerDeviceId,
            isTest = isTestBuild,
            observerLocation = null,
            resolvedMessageId = null
        )
        if (sighting != null) {
            val sightingBytes = SightingRecordCodec.encode(sighting, observerSigner = observerSigner)
            val sightingKey = "sight:mini:$kisaIdHex:$seq"
            store.saveSighting(sightingKey, sightingBytes, nowMs)
            store.upsert(
                StoredMessageRecord(
                    key = sightingKey,
                    messageIdHex = null,
                    kisaIdHex = kisaIdHex,
                    seq = seq,
                    ageMinutes = 0,
                    batteryPercent = null,
                    payloadBytes = sightingBytes,
                    trustLevel = TrustLevel.LOW_UNREGISTERED,
                    isTombstone = false,
                    firstSeenMs = nowMs,
                    lastUpdatedMs = nowMs
                ),
                nowMs
            )
            dbWriteCount += 2
        } else {
            dbWriteCount += 1
        }
        onStoreUpdated()
    }
}

/**
 * Faz 9 A2(c) — Çalışma zamanı yayın stratejisinin görünür Türkçe etiketi (ADR-012).
 */
object AdvertisingStrategyLabel {
    fun describe(mode: AdvertisingTransportMode): String = when (mode) {
        AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_CODED ->
            "Yayın Stratejisi: Legacy + Extended Coded PHY (uzun menzil)"
        AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_1M ->
            "Yayın Stratejisi: Legacy + Extended 1M"
        AdvertisingTransportMode.LEGACY_1M_ONLY ->
            "Yayın Stratejisi: Legacy 1M (geriye dönük uyumlu)"
    }
}

enum class PrerequisiteAction {
    READY,
    ENABLE_BLUETOOTH,
    REQUEST_PERMISSIONS,
    ENABLE_LOCATION
}

data class PrerequisiteStatus(
    val action: PrerequisiteAction,
    val message: String,
    val buttonLabel: String?
)

/**
 * Faz 9 A2(d) — Bluetooth kapalı / izin eksik / konum kapalı durumu denetimi.
 */
object PrerequisiteChecker {
    fun evaluate(
        bluetoothEnabled: Boolean,
        missingPermissions: List<String>,
        locationEnabled: Boolean,
        locationRequiredForBle: Boolean
    ): PrerequisiteStatus {
        if (!bluetoothEnabled) {
            return PrerequisiteStatus(
                action = PrerequisiteAction.ENABLE_BLUETOOTH,
                message = "Bluetooth kapalı: yakındaki çağrıları yakalamak ve SOS yayını yapmak için Bluetooth'u açın.",
                buttonLabel = "Bluetooth'u Aç"
            )
        }
        if (missingPermissions.isNotEmpty()) {
            return PrerequisiteStatus(
                action = PrerequisiteAction.REQUEST_PERMISSIONS,
                message = "Eksik izinler var (${missingPermissions.size}): BLE yayını ve tarama için izin verin.",
                buttonLabel = "İzinleri Ver"
            )
        }
        if (locationRequiredForBle && !locationEnabled) {
            return PrerequisiteStatus(
                action = PrerequisiteAction.ENABLE_LOCATION,
                message = "Konum servisi kapalı: bu Android sürümünde BLE taraması için konum servisini açın.",
                buttonLabel = "Konumu Aç"
            )
        }
        return PrerequisiteStatus(
            action = PrerequisiteAction.READY,
            message = "BLE hazır: Bluetooth, izinler ve konum koşulları tamam.",
            buttonLabel = null
        )
    }
}

data class ProtectionWatchdogStatus(
    val stoppedUnexpectedly: Boolean,
    val warningMessage: String?
)

/**
 * Faz 9 A2(e)(f) — Koruma Modu beklenmedik durma uyarısı (BOOT_COMPLETED YOKTUR).
 */
object ProtectionWatchdog {
    fun evaluate(protectionDesired: Boolean, serviceRunning: Boolean): ProtectionWatchdogStatus {
        return if (protectionDesired && !serviceRunning) {
            ProtectionWatchdogStatus(
                stoppedUnexpectedly = true,
                warningMessage = "Koruma Modu durdu — sistem arka planı kapattı veya cihaz yeniden başladı. Yeniden başlatın."
            )
        } else {
            ProtectionWatchdogStatus(stoppedUnexpectedly = false, warningMessage = null)
        }
    }
}
