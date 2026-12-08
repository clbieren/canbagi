package com.canbagi.app.domain

import kotlin.math.roundToInt

enum class ExperimentVariant(
    val code: String,
    val label: String,
    val strategy: ScanFilterStrategy
) {
    A("A", "A (Filtreli)", ScanFilterStrategy.HARDWARE_COMPANY_ID),
    B("B", "B (Filtresiz)", ScanFilterStrategy.UNFILTERED_SW_COMPANY_ID),
    C("C", "C (MaxMatch)", ScanFilterStrategy.HARDWARE_COMPANY_ID_MAX_MATCHES)
}

data class ScanVariantResult(
    val variant: ExperimentVariant,
    val durationMs: Long,
    val rawPackets: Int,
    val packetsPerSec: Double,
    val medianIntervalMs: Long?,
    val p90IntervalMs: Long?,
    val longestSilenceMs: Long,
    val avgRssiDbm: Int?
)

data class ExperimentRunState(
    val isRunning: Boolean = false,
    val activeVariant: ExperimentVariant? = null,
    val remainingSec: Int = 0,
    val results: List<ScanVariantResult> = emptyList(),
    val tableText: String = ""
)

/**
 * Faz 12 G2 — Debug/test amaçlı A/B/C 3×60 sn tarama deneyi aracı.
 * Deney boyunca GATT kapatılır ve mevcut varsayılan üretim tarama ayarları DEĞİŞTİRİLMEZ.
 */
class ScanExperimentRunner(
    private val scanner: BleScanner,
    private val clock: Clock,
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit,
    private val setGattSuspended: (Boolean) -> Unit,
    private val sessionRecorder: SessionRecorder? = null,
    val phaseDurationMs: Long = 60_000L,
    private val onStateUpdated: (ExperimentRunState) -> Unit = {}
) {
    private val lock = Any()
    private var running = false
    private var activeVariantIdx = 0
    private var phaseStartMs = 0L
    private var lastFrameMs: Long? = null
    private var longestSilenceMs = 0L
    private val phaseIntervalsMs = mutableListOf<Long>()
    private val phaseRssiValues = mutableListOf<Int>()
    private var phasePacketCount = 0
    private val completedResults = mutableListOf<ScanVariantResult>()
    private val variants = ExperimentVariant.entries

    var state: ExperimentRunState = ExperimentRunState()
        private set

    fun startExperiment() {
        synchronized(lock) {
            if (running) return
            running = true
            completedResults.clear()
            activeVariantIdx = 0
            setGattSuspended(true)
            startPhaseLocked(variants[0])
        }
    }

    fun cancelExperiment() {
        synchronized(lock) {
            if (!running) return
            running = false
            scanner.stopScanning()
            setGattSuspended(false)
            publishStateLocked(
                ExperimentRunState(
                    isRunning = false,
                    activeVariant = null,
                    remainingSec = 0,
                    results = completedResults.toList(),
                    tableText = formatResultsTable(completedResults)
                )
            )
        }
    }

    fun onRawFrameObserved(rssiDbm: Int?, nowMs: Long = clock.monotonicMs()) {
        synchronized(lock) {
            if (!running) return
            phasePacketCount++
            if (rssiDbm != null) phaseRssiValues.add(rssiDbm)
            val prev = lastFrameMs
            if (prev != null && nowMs >= prev) {
                val gap = nowMs - prev
                if (gap > longestSilenceMs) longestSilenceMs = gap
                phaseIntervalsMs.add(gap)
            }
            lastFrameMs = nowMs
        }
    }

    private fun startPhaseLocked(variant: ExperimentVariant) {
        phaseStartMs = clock.monotonicMs()
        lastFrameMs = null
        longestSilenceMs = 0L
        phaseIntervalsMs.clear()
        phaseRssiValues.clear()
        phasePacketCount = 0

        scanner.stopScanning()
        scanner.startScanningWithProfile(
            ScanStartParams(
                profile = ScanProfile.FOREGROUND_REALTIME,
                dutyCyclePercent = 80,
                reportDelayMs = 0L,
                filterKind = variant.strategy.name,
                filterStrategy = variant.strategy
            )
        ) { _ ->
            // Akış ana tarama hattından veya testlerden onRawFrameObserved ile sayılır.
        }

        publishStateLocked(
            ExperimentRunState(
                isRunning = true,
                activeVariant = variant,
                remainingSec = (phaseDurationMs / 1_000L).toInt(),
                results = completedResults.toList(),
                tableText = formatResultsTable(completedResults)
            )
        )

        val expectedIdx = activeVariantIdx
        scheduleDelayed(phaseDurationMs) {
            onPhaseTimerExpired(expectedIdx)
        }
    }

    private fun onPhaseTimerExpired(expectedIdx: Int) {
        synchronized(lock) {
            if (!running || expectedIdx != activeVariantIdx) return
            val finishedVariant = variants[activeVariantIdx]
            val elapsed = (clock.monotonicMs() - phaseStartMs).coerceAtLeast(1L)
            val sorted = phaseIntervalsMs.sorted()
            val median = if (sorted.isEmpty()) null else {
                val mid = sorted.size / 2
                if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2L
            }
            val p90 = if (sorted.isEmpty()) null else {
                val idx = (((sorted.size - 1) * 0.90).toInt()).coerceIn(0, sorted.lastIndex)
                sorted[idx]
            }
            val avgRssi = if (phaseRssiValues.isEmpty()) null else phaseRssiValues.average().roundToInt()
            val pps = (phasePacketCount * 1000.0) / elapsed.toDouble()

            val result = ScanVariantResult(
                variant = finishedVariant,
                durationMs = elapsed,
                rawPackets = phasePacketCount,
                packetsPerSec = pps,
                medianIntervalMs = median,
                p90IntervalMs = p90,
                longestSilenceMs = longestSilenceMs,
                avgRssiDbm = avgRssi
            )
            completedResults.add(result)
            sessionRecorder?.record(
                clock.monotonicMs(),
                SessionEventType.SCAN_EXPERIMENT_RESULT,
                "variant" to finishedVariant.code,
                "strategy" to finishedVariant.strategy.name,
                "raw_packets" to result.rawPackets,
                "pps" to "%.2f".format(result.packetsPerSec),
                "median_ms" to (result.medianIntervalMs ?: -1L),
                "p90_ms" to (result.p90IntervalMs ?: -1L),
                "max_silence_ms" to result.longestSilenceMs,
                "avg_rssi" to (result.avgRssiDbm ?: 0)
            )

            activeVariantIdx++
            if (activeVariantIdx < variants.size) {
                startPhaseLocked(variants[activeVariantIdx])
            } else {
                running = false
                scanner.stopScanning()
                setGattSuspended(false)
                publishStateLocked(
                    ExperimentRunState(
                        isRunning = false,
                        activeVariant = null,
                        remainingSec = 0,
                        results = completedResults.toList(),
                        tableText = formatResultsTable(completedResults)
                    )
                )
            }
        }
    }

    private fun publishStateLocked(next: ExperimentRunState) {
        state = next
        onStateUpdated(next)
    }

    companion object {
        fun formatResultsTable(results: List<ScanVariantResult>): String {
            if (results.isEmpty()) return ""
            return buildString {
                appendLine("=== A/B/C TARAMA DENEYI SONUCLARI ===")
                appendLine("Varyant | HamPaket | Pkt/sn | Ortanca(ms) | P90(ms) | MaxSessizlik(ms) | OrtRSSI")
                for (r in results) {
                    appendLine(
                        "${r.variant.label} | ${r.rawPackets} | ${"%.2f".format(r.packetsPerSec)} | " +
                            "${r.medianIntervalMs ?: "NA"} | ${r.p90IntervalMs ?: "NA"} | ${r.longestSilenceMs} | ${r.avgRssiDbm ?: "NA"}"
                    )
                }
            }.trim()
        }
    }
}
