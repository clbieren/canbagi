package com.canbagi.app.domain

import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec

/**
 * Faz 13 G1 — Yayın Deneyi Aracı modları (M1..M5).
 * Gerçek SOS aktifken çalıştırılmaz; saf TEST etiketi taşır.
 */
enum class AdvExperimentMode(
    val code: String,
    val label: String,
    val strategy: AdvertiserApiStrategy,
    val connectable: Boolean,
    val scannable: Boolean,
    val includeScanResponse: Boolean,
    val pauseOwnScan: Boolean
) {
    M1("M1", "M1 (Mevcut Legacy + Tarama Acik)", AdvertiserApiStrategy.LEGACY_START_ADVERTISING, true, true, true, false),
    M2("M2", "M2 (AdvSet API26 + Connectable)", AdvertiserApiStrategy.ADVERTISING_SET_API26, true, true, true, false),
    M3("M3", "M3 (AdvSet Non-Conn Saf Olcum)", AdvertiserApiStrategy.ADVERTISING_SET_API26, false, false, false, false),
    M4("M4", "M4 (M1 Legacy + Tarama Durdur)", AdvertiserApiStrategy.LEGACY_START_ADVERTISING, true, true, true, true),
    M5("M5", "M5 (M2 AdvSet + Tarama Durdur)", AdvertiserApiStrategy.ADVERTISING_SET_API26, true, true, true, true)
}

data class AdvExperimentResult(
    val mode: AdvExperimentMode,
    val durationMs: Long,
    val startedOk: Boolean,
    val apiUsed: String,
    val grantedTxPowerDbm: Int?,
    val grantedIntervalUnits: Int?,
    val failureCode: Int?
)

data class AdvExperimentState(
    val isRunning: Boolean = false,
    val activeMode: AdvExperimentMode? = null,
    val remainingSec: Int = 0,
    val results: List<AdvExperimentResult> = emptyList(),
    val tableText: String = "",
    val errorNote: String? = null
)

/**
 * Faz 13 G1 — Debug/Test Yayın Deneyi Yürütücüsü (M1..M5, 60 sn, sıralı veya tekil).
 * - Rıza yoksa veya gerçek SOS aktifse başlatmaz.
 * - M4/M5 kendi taramasını durdurur ve bitiş/iptalde MUTLAKA geri başlatır.
 */
class AdvertiseExperimentRunner(
    private val advertiser: DelegatingBleAdvertiser,
    private val clock: Clock,
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit,
    private val consentProvider: () -> Boolean,
    private val isRealSosActive: () -> Boolean,
    private val pauseOwnScan: () -> Unit,
    private val resumeOwnScan: () -> Unit,
    private val sessionRecorder: SessionRecorder? = null,
    val phaseDurationMs: Long = 60_000L,
    private val onStateUpdated: (AdvExperimentState) -> Unit = {}
) {
    private val lock = Any()
    private var running = false
    private var queue: List<AdvExperimentMode> = emptyList()
    private var queueIdx = 0
    private var phaseStartMs = 0L
    private var phaseStartedOk = false
    private var pausedScanDuringExperiment = false
    private var runGeneration = 0L
    private val completedResults = mutableListOf<AdvExperimentResult>()

    var state: AdvExperimentState = AdvExperimentState()
        private set

    fun startSequentialAll(): Boolean = startModes(AdvExperimentMode.entries)

    fun startSingleMode(mode: AdvExperimentMode): Boolean = startModes(listOf(mode))

    private fun startModes(modes: List<AdvExperimentMode>): Boolean {
        synchronized(lock) {
            if (running || modes.isEmpty()) return false
            if (!consentProvider()) {
                publishLocked(state.copy(errorNote = "Deney için önce açık rıza verilmelidir."))
                return false
            }
            if (isRealSosActive()) {
                publishLocked(state.copy(errorNote = "Gerçek SOS aktifken yayın deneyi başlatılamaz."))
                return false
            }
            running = true
            queue = modes
            queueIdx = 0
            completedResults.clear()
            startPhaseLocked(queue[0])
            return true
        }
    }

    fun cancelExperiment() {
        synchronized(lock) {
            if (!running) return
            recordPhaseStopLocked(queue[queueIdx])
            finishLocked()
        }
    }

    private fun startPhaseLocked(mode: AdvExperimentMode) {
        phaseStartMs = clock.monotonicMs()
        if (mode.pauseOwnScan && !pausedScanDuringExperiment) {
            pausedScanDuringExperiment = true
            pauseOwnScan()
        } else if (!mode.pauseOwnScan && pausedScanDuringExperiment) {
            pausedScanDuringExperiment = false
            resumeOwnScan()
        }

        val testPayload = MiniBeaconCodec.encode(
            MiniBeacon(
                isTest = true,
                peopleCount = 1,
                batteryPercent = 80,
                accuracyMeters = 10,
                kisaId = byteArrayOf(0x7E.toByte(), 0x57.toByte(), 0x00, (mode.ordinal + 1).toByte()),
                seq = mode.ordinal,
                ageMinutes = 0,
                location = GeoPoint(0.0, 0.0),
                fullPacketAvailable = mode.connectable
            ),
            ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        )
        phaseStartedOk = advertiser.startWithRequest(
            AdvertiseRequest(
                miniBeaconBytes = testPayload,
                fullPacketBytes = if (mode.connectable) testPayload else null,
                intervalMs = 100L,
                mode = AdvertisingTransportMode.LEGACY_1M_ONLY,
                connectable = mode.connectable,
                scannable = mode.scannable,
                includeScanResponse = mode.includeScanResponse,
                strategyOverride = mode.strategy
            )
        )

        val info = advertiser.runtimeInfo()
        sessionRecorder?.record(
            phaseStartMs,
            SessionEventType.ADV_EXPERIMENT,
            "phase" to "start",
            "mode" to mode.code,
            "api" to (info?.apiUsed ?: mode.strategy.name),
            "connectable" to mode.connectable,
            "scannable" to mode.scannable,
            "pause_scan" to mode.pauseOwnScan,
            "interval_ms" to (info?.requestedIntervalMs ?: 100L),
            "tx_power" to (info?.grantedTxPowerDbm?.toString() ?: "NA"),
            "started" to phaseStartedOk,
            "tag" to "TEST"
        )

        publishLocked(
            AdvExperimentState(
                isRunning = true,
                activeMode = mode,
                remainingSec = (phaseDurationMs / 1_000L).toInt(),
                results = completedResults.toList(),
                tableText = formatTable(completedResults),
                errorNote = null
            )
        )

        val gen = ++runGeneration
        val expectedIdx = queueIdx
        scheduleDelayed(phaseDurationMs) {
            onPhaseExpired(gen, expectedIdx)
        }
    }

    private fun onPhaseExpired(gen: Long, expectedIdx: Int) {
        synchronized(lock) {
            if (!running || gen != runGeneration || expectedIdx != queueIdx) return
            recordPhaseStopLocked(queue[queueIdx])
            queueIdx++
            if (queueIdx < queue.size) {
                startPhaseLocked(queue[queueIdx])
            } else {
                finishLocked()
            }
        }
    }

    private fun recordPhaseStopLocked(mode: AdvExperimentMode) {
        val nowMs = clock.monotonicMs()
        val elapsed = (nowMs - phaseStartMs).coerceAtLeast(1L)
        val info = advertiser.runtimeInfo()
        val failure = advertiser.lastFailureCode() ?: info?.failureCode
        val res = AdvExperimentResult(
            mode = mode,
            durationMs = elapsed,
            startedOk = phaseStartedOk,
            apiUsed = info?.apiUsed ?: mode.strategy.name,
            grantedTxPowerDbm = info?.grantedTxPowerDbm,
            grantedIntervalUnits = info?.grantedIntervalUnits,
            failureCode = failure
        )
        completedResults.add(res)
        sessionRecorder?.record(
            nowMs,
            SessionEventType.ADV_EXPERIMENT,
            "phase" to "stop",
            "mode" to mode.code,
            "api" to res.apiUsed,
            "duration_ms" to elapsed,
            "tx_power" to (res.grantedTxPowerDbm?.toString() ?: "NA"),
            "interval_units" to (res.grantedIntervalUnits?.toString() ?: "NA"),
            "failure_code" to (res.failureCode?.toString() ?: "none")
        )
    }

    private fun finishLocked() {
        running = false
        runGeneration++
        advertiser.stopAdvertising()
        if (pausedScanDuringExperiment) {
            pausedScanDuringExperiment = false
            resumeOwnScan()
        }
        publishLocked(
            AdvExperimentState(
                isRunning = false,
                activeMode = null,
                remainingSec = 0,
                results = completedResults.toList(),
                tableText = formatTable(completedResults),
                errorNote = null
            )
        )
    }

    private fun publishLocked(next: AdvExperimentState) {
        state = next
        onStateUpdated(next)
    }

    companion object {
        fun formatTable(results: List<AdvExperimentResult>): String {
            if (results.isEmpty()) return ""
            return buildString {
                appendLine("=== YAYIN DENEYI SONUCLARI (M1..M5, TEST) ===")
                appendLine("Mod | API | Sure(ms) | TxPower | IntervalBirim | Hata")
                for (r in results) {
                    appendLine(
                        "${r.mode.code} | ${r.apiUsed} | ${r.durationMs} | " +
                            "${r.grantedTxPowerDbm ?: "NA"} | ${r.grantedIntervalUnits ?: "NA"} | ${r.failureCode ?: "yok"}"
                    )
                }
            }.trim()
        }
    }
}
