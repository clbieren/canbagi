package com.canbagi.core.search

import java.util.ArrayDeque
import java.util.Random
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10

enum class SignalTrend {
    WARMER,    // Isiniyor (RSSI belirgin artti)
    COLDER,    // Soguyor (RSSI belirgin azaldi)
    STEADY,    // Sabit / histerezis bandinda
    MEASURING  // Yeterli ornek veya sure toplanana dek notr durum
}

data class WalkRssiSample(
    val xMeters: Double,
    val yMeters: Double,
    val rssiDbm: Double
)

/**
 * En guclu sinyal alinan izgarasal bolge ozeti.
 * ONEMLI: ASLA mesafe (metre tahmini) veya kesin afetzede koordinati URETMEZ;
 * yalnizca "en guclu sinyal alinan bolge" (izgara hucresi) ve egilim dondurur (Rapor 5.3).
 */
data class StrongestSignalZone(
    val gridX: Int,
    val gridY: Int,
    val cellSizeMeters: Double,
    val meanRssiDbm: Double,
    val sampleCount: Int
)

/**
 * Rapor 5.3 — Kurtarici Arama Motoru (`:core`).
 * - Medyan + Ussel Hareketli Ortalama (EMA) RSSI gurultu filtresi
 * - Histerezisli isiniyor/soguyor siniflandiricisi
 * - Yuruyus izi izgara isi haritasi (ASLA mesafe/koordinat uretmez)
 */
class SearchEngine(
    private val medianWindowSize: Int = 5,
    private val emaAlpha: Double = 0.35,
    private val hysteresisDb: Double = 2.0,
    private val gridCellSizeMeters: Double = 5.0,
    private val minSamplesForTrend: Int = 1,
    private val minWindowMsForTrend: Long = 0L
) {
    private val window = ArrayDeque<Double>()
    private var emaRssi: Double? = null
    private var referenceRssi: Double? = null
    private var firstSampleMs: Long? = null
    private var totalSampleCount: Int = 0
    private val gridSums = HashMap<Pair<Int, Int>, Pair<Double, Int>>()

    fun currentFilteredRssi(): Double? = emaRssi

    fun addSample(sample: WalkRssiSample): SignalTrend = addSample(sample, timestampMs = null)

    fun addSample(sample: WalkRssiSample, timestampMs: Long?): SignalTrend {
        if (firstSampleMs == null && timestampMs != null) {
            firstSampleMs = timestampMs
        }
        totalSampleCount++
        window.addLast(sample.rssiDbm)
        while (window.size > medianWindowSize) window.removeFirst()

        val sorted = window.sorted()
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
        val prevEma = emaRssi
        val nextEma = if (prevEma == null) median else (emaAlpha * median + (1.0 - emaAlpha) * prevEma)
        emaRssi = nextEma

        val gx = floor(sample.xMeters / gridCellSizeMeters).toInt()
        val gy = floor(sample.yMeters / gridCellSizeMeters).toInt()
        val prevCell = gridSums[gx to gy]
        gridSums[gx to gy] = if (prevCell == null) (nextEma to 1) else (prevCell.first + nextEma to prevCell.second + 1)

        if (referenceRssi == null) {
            referenceRssi = nextEma
        }
        val insufficientSamples = totalSampleCount < minSamplesForTrend
        val insufficientWindow = timestampMs != null && firstSampleMs != null &&
            (timestampMs - firstSampleMs!!) < minWindowMsForTrend
        if (insufficientSamples || insufficientWindow) {
            return SignalTrend.MEASURING
        }

        val ref = referenceRssi ?: nextEma
        val delta = nextEma - ref
        return when {
            delta >= hysteresisDb -> {
                referenceRssi = nextEma
                SignalTrend.WARMER
            }
            delta <= -hysteresisDb -> {
                referenceRssi = nextEma
                SignalTrend.COLDER
            }
            else -> SignalTrend.STEADY
        }
    }

    fun strongestZone(): StrongestSignalZone? {
        val best = gridSums.entries.maxByOrNull { (_, v) -> v.first / v.second } ?: return null
        val (gx, gy) = best.key
        val (sum, cnt) = best.value
        return StrongestSignalZone(
            gridX = gx,
            gridY = gy,
            cellSizeMeters = gridCellSizeMeters,
            meanRssiDbm = sum / cnt,
            sampleCount = cnt
        )
    }

    fun heatmapCellCount(): Int = gridSums.size
}

/**
 * SENTETIK yayilim modeli (GERCEK ENKAZ DEGIL!):
 * Log-distance + Gaussian golgelenme (sigma in {4, 8, 12} dB) + duvar zayiflamasi.
 */
object SyntheticPropagationBenchmark {
    fun sampleRssiDbm(
        txX: Double,
        txY: Double,
        rxX: Double,
        rxY: Double,
        sigmaDb: Double,
        wallLossDb: Double,
        rng: Random
    ): Double {
        val dist = hypot(txX - rxX, txY - rxY).coerceAtLeast(0.5)
        val pathLoss = 20.0 * 1.4 * log10(dist) // n=2.8 ic mekan/enkaz hipotezi
        return -59.0 - pathLoss - wallLossDb + rng.nextGaussian() * sigmaDb
    }

    fun evaluateWalkStrategies(
        sigmaDb: Double,
        wallLossDb: Double = 8.0,
        reachRadiusMeters: Double = 5.0,
        trials: Int = 50
    ): Pair<Double, Double> {
        var greedyHits = 0
        var gridHits = 0
        for (t in 0 until trials) {
            val rng = Random(1000L + t)
            val tx = 15.0 + rng.nextDouble() * 20.0
            val ty = 15.0 + rng.nextDouble() * 20.0

            // 1) Acgozlu yuruyus (4 yonde ornekle, en yuksek filtreli RSSI yonune 3m ilerle)
            val gEng = SearchEngine(gridCellSizeMeters = 5.0)
            var gx = 5.0; var gy = 5.0
            repeat(20) {
                var bestDx = 0.0; var bestDy = 0.0; var bestRssi = -999.0
                for ((dx, dy) in listOf(3.0 to 0.0, -3.0 to 0.0, 0.0 to 3.0, 0.0 to -3.0)) {
                    val nx = (gx + dx).coerceIn(0.0, 40.0)
                    val ny = (gy + dy).coerceIn(0.0, 40.0)
                    val r = sampleRssiDbm(tx, ty, nx, ny, sigmaDb, wallLossDb, rng)
                    if (r > bestRssi) { bestRssi = r; bestDx = dx; bestDy = dy }
                }
                gx = (gx + bestDx).coerceIn(0.0, 40.0)
                gy = (gy + bestDy).coerceIn(0.0, 40.0)
                gEng.addSample(WalkRssiSample(gx, gy, bestRssi))
            }
            val gZone = gEng.strongestZone()!!
            val gCenterX = (gZone.gridX + 0.5) * gZone.cellSizeMeters
            val gCenterY = (gZone.gridY + 0.5) * gZone.cellSizeMeters
            if (hypot(gCenterX - tx, gCenterY - ty) <= reachRadiusMeters) greedyHits++

            // 2) Izgara tarama (5m adimlarla sistematik tarama)
            val sEng = SearchEngine(gridCellSizeMeters = 5.0)
            for (ix in 0..8) for (iy in 0..8) {
                val sx = ix * 5.0; val sy = iy * 5.0
                repeat(3) {
                    sEng.addSample(WalkRssiSample(sx, sy, sampleRssiDbm(tx, ty, sx, sy, sigmaDb, wallLossDb, rng)))
                }
            }
            val sZone = sEng.strongestZone()!!
            val sCenterX = (sZone.gridX + 0.5) * sZone.cellSizeMeters
            val sCenterY = (sZone.gridY + 0.5) * sZone.cellSizeMeters
            if (hypot(sCenterX - tx, sCenterY - ty) <= reachRadiusMeters) gridHits++
        }
        return (greedyHits.toDouble() / trials) to (gridHits.toDouble() / trials)
    }
}
