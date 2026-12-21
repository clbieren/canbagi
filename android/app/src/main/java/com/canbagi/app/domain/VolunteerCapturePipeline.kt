package com.canbagi.app.domain

import com.canbagi.core.SightingAggregator
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.PacketSigner
import com.canbagi.protocol.ProtocolConstants
import com.canbagi.protocol.SightingRecordCodec
import com.canbagi.protocol.SightingTempKey
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class CaptureOutcome {
    IGNORED_INVALID_FRAME,
    DEBOUNCED_DUPLICATE,
    FULL_PACKET_RESOLVED,
    UNRESOLVED_MINI_BEACON_STORED
}

enum class GattHintReason {
    SERVICE_UUID,
    COMPANY_ID_MATCH,
    REPEATED_SAMPLES_3
}

data class MiniBeaconMetadata(
    val peopleCount: Int? = null,
    val batteryPercent: Int? = null,
    val accuracyMeters: Int? = null,
    val senderDeviceIdHex: String? = null
)

/**
 * Faz 11 G4(a) — Mini-Beacon veya Tam Paketten kişi sayısı, pil ve doğruluğu doğrudan çözer (GATT beklenmez).
 */
object MiniBeaconMetadataExtractor {
    fun extract(payloadBytes: ByteArray): MiniBeaconMetadata {
        if (payloadBytes.size == ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES) {
            val mini = runCatching { MiniBeaconCodec.decode(payloadBytes) }.getOrNull()
            if (mini != null) {
                return MiniBeaconMetadata(
                    peopleCount = mini.peopleCount,
                    batteryPercent = mini.batteryPercent,
                    accuracyMeters = mini.accuracyMeters
                )
            }
        }
        val full = runCatching { FullPacketCodec.decode(payloadBytes) }.getOrNull()
        if (full != null) {
            return MiniBeaconMetadata(
                peopleCount = full.peopleCount,
                batteryPercent = full.batteryPercent,
                accuracyMeters = full.accuracyMeters,
                senderDeviceIdHex = full.deviceId.joinToString("") { "%02x".format(it) }
            )
        }
        return MiniBeaconMetadata()
    }
}

/**
 * Faz 9 A2(a)(b) + Faz 11 G4 — Gerçek BLE tarama -> SightingAggregator (son 5 RSSI + debounce) ->
 * genişletilmiş GATT ipucu kuralı (servis UUID VEYA şirket kimliği VEYA >=3 örnek) + kisa_id başına 30 sn'de 1 deneme +
 * toplam eşzamanlı 1 bağlantı -> başarısızsa (kisa_id, seq) çözümsüz kayıt + mini-beacon alanları listede korunur.
 */
class VolunteerCapturePipeline(
    private val observerSigner: PacketSigner,
    private val store: LocalStore,
    private val gattClient: GattClientTransport,
    private val clock: Clock,
    private val isTestBuild: Boolean = true,
    private val replayDedupWindowMs: Long = 500L,
    private val gattTimeoutMs: Long = 6_000L,
    private val weakSignalGattTimeoutMs: Long = gattTimeoutMs,
    private val weakSignalRssiThresholdDbm: Int = -78,
    private val earlyRetryRssiGainDb: Int = 8,
    private val gattMinRetryIntervalPerKisaIdMs: Long = 60_000L,
    private val resolvedReuseBlockMs: Long = 600_000L,
    private val expectedDenseIntervalMs: Long = 1_500L,
    private val gattErrorBackoffBaseMs: Long = 60_000L,
    private val gattErrorBackoffCapMs: Long = 600_000L,
    private val sessionRecorder: SessionRecorder? = null,
    private val rawMetricsTracker: RawRadioMetricsTracker? = null,
    private val dispatchGatt: (() -> Unit) -> Unit = { it() },
    private val gattStartJitterMsProvider: () -> Long = { 0L },
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit = { _, action -> action() },
    private val onStoreUpdated: () -> Unit = {},
    private val onFullPacketResolved: (ByteArray, StoredMessageRecord) -> Unit = { _, _ -> }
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

    private val sampleCountsByKisaId = ConcurrentHashMap<String, AtomicInteger>()
    private val lastGattAttemptByKisaIdMs = ConcurrentHashMap<String, Long>()
    private val lastGattAttemptRssiByKisaId = ConcurrentHashMap<String, Int>()
    private val resolvedAtByKisaSeq = ConcurrentHashMap<String, Long>()
    private val highestResolvedSeqByKisaId = ConcurrentHashMap<String, Int>()
    private val lastResolvedAttemptByKisaIdMs = ConcurrentHashMap<String, Long>()
    private val inGattDispatch = ThreadLocal.withInitial { false }
    private val consecutiveErrorsByKisaId = ConcurrentHashMap<String, Int>()
    private val gattHintCountsMap = ConcurrentHashMap<GattHintReason, AtomicInteger>()

    @Volatile
    private var gattInFlight: Boolean = false

    fun isGattInFlight(): Boolean = gattInFlight

    @Volatile
    var isFollowScreenOpen: Boolean = false

    @Volatile
    var experimentGattSuspended: Boolean = false

    var dbWriteCount: Int = 0
        private set
    var gattAttemptCount: Int = 0
        private set
    var gattSuccessCount: Int = 0
        private set

    fun gattHintCounts(): Map<GattHintReason, Int> =
        gattHintCountsMap.entries.associate { it.key to it.value.get() }

    fun onBleFrame(
        frame: ScannedBleFrame,
        onComplete: (CaptureOutcome) -> Unit = {}
    ) {
        val beacon = runCatching { MiniBeaconCodec.decode(frame.manufacturerData) }.getOrNull()
        if (beacon == null) {
            rawMetricsTracker?.onAggregatorDecision(accepted = false)
            onComplete(CaptureOutcome.IGNORED_INVALID_FRAME)
            return
        }

        val tempKey = SightingTempKey(beacon.kisaId, beacon.seq)
        val accepted = aggregator.recordObservation(tempKey, frame.rssiDbm, frame.phy)
        rawMetricsTracker?.onAggregatorDecision(accepted = accepted)
        if (!accepted) {
            onComplete(CaptureOutcome.DEBOUNCED_DUPLICATE)
            return
        }

        val nowMs = clock.monotonicMs()
        val kisaIdHex = beacon.kisaId.joinToString("") { "%02x".format(it) }
        val seenCount = sampleCountsByKisaId.computeIfAbsent(kisaIdHex) { AtomicInteger(0) }.incrementAndGet()

        val summary = aggregator.getSummary(tempKey)!!
        val gattHandle = frame.gattAddress ?: frame.deviceAddressHash

        // G4(b)(c): genişletilmiş GATT ipucu kuralı
        val hints = mutableListOf<GattHintReason>()
        if (frame.hasGattServiceHint) hints.add(GattHintReason.SERVICE_UUID)
        if (frame.companyIdMatched) hints.add(GattHintReason.COMPANY_ID_MATCH)
        if (seenCount >= 3) hints.add(GattHintReason.REPEATED_SAMPLES_3)

        val lastAttempt = lastGattAttemptByKisaIdMs[kisaIdHex]
        val prevAttemptRssi = lastGattAttemptRssiByKisaId[kisaIdHex]
        val strongRssiImprovement = prevAttemptRssi != null && (frame.rssiDbm - prevAttemptRssi) >= earlyRetryRssiGainDb
        val earlyImprovedRetry = strongRssiImprovement && lastAttempt != null && (nowMs - lastAttempt) >= 10_000L
        val errCount = consecutiveErrorsByKisaId[kisaIdHex] ?: 0
        val requiredErrorBackoffMs = if (errCount <= 0) {
            0L
        } else {
            val shift = (errCount - 1).coerceAtMost(4)
            (gattErrorBackoffBaseMs * (1L shl shift)).coerceAtMost(gattErrorBackoffCapMs)
        }
        val errorBackoffElapsed = lastAttempt == null || (nowMs - lastAttempt) >= requiredErrorBackoffMs || earlyImprovedRetry

        val resolvedSeqKey = "$kisaIdHex:${beacon.seq}"
        val resolvedAtMs = resolvedAtByKisaSeq[resolvedSeqKey]
        val blockedByResolved10Min = resolvedAtMs != null && (nowMs - resolvedAtMs) < resolvedReuseBlockMs

        val highestResolvedSeq = highestResolvedSeqByKisaId[kisaIdHex]
        val isSeqBump = highestResolvedSeq != null && beacon.seq > highestResolvedSeq
        val lastResolvedAttempt = lastResolvedAttemptByKisaIdMs[kisaIdHex]
        val seqBumpCooldownElapsed = !isSeqBump || lastResolvedAttempt == null || (nowMs - lastResolvedAttempt) >= gattMinRetryIntervalPerKisaIdMs

        val rawMedian = rawMetricsTracker?.recentMedianIntervalMs()
        val isRawStreamDense = rawMedian != null && rawMedian <= expectedDenseIntervalMs
        val blockedByFollowSparse = isFollowScreenOpen && !isRawStreamDense

        val shouldTryGatt = !experimentGattSuspended &&
            !blockedByFollowSparse &&
            !blockedByResolved10Min &&
            seqBumpCooldownElapsed &&
            errorBackoffElapsed &&
            beacon.fullPacketAvailable &&
            gattHandle.isNotBlank() &&
            hints.isNotEmpty() &&
            !gattInFlight

        if (shouldTryGatt) {
            hints.forEach { reason ->
                gattHintCountsMap.computeIfAbsent(reason) { AtomicInteger(0) }.incrementAndGet()
            }
            gattInFlight = true
            lastGattAttemptByKisaIdMs[kisaIdHex] = nowMs
            lastGattAttemptRssiByKisaId[kisaIdHex] = frame.rssiDbm
            val gattStartMs = nowMs
            gattAttemptCount++
            sessionRecorder?.record(
                nowMs,
                SessionEventType.GATT_ATTEMPT,
                "kisa_id" to kisaIdHex.take(6),
                "hints" to hints.joinToString(",") { it.name },
                "seq" to beacon.seq,
                "peer" to frame.deviceAddressHash.take(4),
                "connectable" to (frame.isConnectable?.toString() ?: "NA")
            )

            var syncCompleted = false
            var preStoredMini = false
            fun handleGattResult(result: Result<ByteArray>) {
                syncCompleted = true
                gattInFlight = false
                val finishedMs = clock.monotonicMs()
                val durationMs = (finishedMs - gattStartMs).coerceAtLeast(0L)
                val fullBytes = result.getOrNull()
                val decodeOutcome = if (fullBytes != null) {
                    runCatching {
                        relayCoordinator.onFullPacketCaptured(
                            fullPacketBytes = fullBytes,
                            rssiAvgDbm = summary.rssiAvgDbm,
                            rssiMaxDbm = summary.rssiMaxDbm,
                            sampleCount = summary.sampleCount
                        )
                    }
                } else null

                val decodedFull = decodeOutcome?.getOrNull()
                if (decodedFull != null) {
                    gattSuccessCount++
                    dbWriteCount += 2
                    store.remove("mini:$kisaIdHex:${beacon.seq}")
                    store.remove("sight:mini:$kisaIdHex:${beacon.seq}")
                    consecutiveErrorsByKisaId.remove(kisaIdHex)
                    resolvedAtByKisaSeq[resolvedSeqKey] = finishedMs
                    highestResolvedSeqByKisaId[kisaIdHex] = maxOf(highestResolvedSeqByKisaId[kisaIdHex] ?: beacon.seq, beacon.seq)
                    lastResolvedAttemptByKisaIdMs[kisaIdHex] = finishedMs
                    sessionRecorder?.record(
                        finishedMs,
                        SessionEventType.GATT_SUCCESS,
                        "kisa_id" to kisaIdHex.take(6),
                        "duration_ms" to durationMs
                    )
                    onFullPacketResolved(fullBytes!!, decodedFull.first)
                    onStoreUpdated()
                    onComplete(CaptureOutcome.FULL_PACKET_RESOLVED)
                } else {
                    val errMsg = when {
                        result.isFailure -> result.exceptionOrNull()?.message ?: "gatt_failed"
                        decodeOutcome != null && decodeOutcome.isFailure -> {
                            val ex = decodeOutcome.exceptionOrNull()
                            val exName = ex?.javaClass?.simpleName ?: "DecodeError"
                            val exMsg = ex?.message ?: "unknown"
                            "decode_err:$exName:$exMsg (bytes=${fullBytes?.size ?: -1})"
                        }
                        else -> "gatt_empty_bytes"
                    }
                    consecutiveErrorsByKisaId[kisaIdHex] = (consecutiveErrorsByKisaId[kisaIdHex] ?: 0) + 1
                    sessionRecorder?.record(
                        finishedMs,
                        SessionEventType.GATT_ERROR,
                        "kisa_id" to kisaIdHex.take(6),
                        "err" to errMsg,
                        "reason" to errMsg,
                        "duration_ms" to durationMs
                    )
                    if (!preStoredMini) {
                        storeUnresolvedMiniBeacon(beacon.kisaId, beacon.seq, beacon.ageMinutes, beacon.batteryPercent, frame.manufacturerData, tempKey)
                    }
                    onComplete(CaptureOutcome.UNRESOLVED_MINI_BEACON_STORED)
                }
            }
            val startFetch: () -> Unit = {
                dispatchGatt {
                    val prev = inGattDispatch.get() ?: false
                    inGattDispatch.set(true)
                    try {
                        val effectiveTimeoutMs = if (frame.rssiDbm <= weakSignalRssiThresholdDbm) {
                            maxOf(gattTimeoutMs, weakSignalGattTimeoutMs)
                        } else {
                            gattTimeoutMs
                        }
                        gattClient.fetchFullPacket(gattHandle, effectiveTimeoutMs) { result ->
                            if (inGattDispatch.get() == true) {
                                handleGattResult(result)
                            } else {
                                dispatchGatt {
                                    handleGattResult(result)
                                }
                            }
                        }
                    } finally {
                        inGattDispatch.set(prev)
                    }
                }
            }
            val jitterMs = gattStartJitterMsProvider().coerceIn(0L, 1_000L)
            if (jitterMs > 0L) {
                scheduleDelayed(jitterMs) { startFetch() }
            } else {
                startFetch()
            }
            // Asenkron gerçek BLE'de kullanıcı kişi sayısını GATT'ı beklemeden hemen görsün
            if (!syncCompleted) {
                preStoredMini = true
                storeUnresolvedMiniBeacon(beacon.kisaId, beacon.seq, beacon.ageMinutes, beacon.batteryPercent, frame.manufacturerData, tempKey)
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
