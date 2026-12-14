package com.canbagi.app.domain

import kotlin.math.abs
import kotlin.math.exp

/**
 * Faz 12.1 G6 — Zaman tabanlı Ara ekranı tahmin edicisi parametreleri.
 * "Başlangıç hipotezi, seansla kalibre edilecek."
 */
data class TimeAwareEstimatorConfig(
    val tauSec: Double = 6.0,
    val medianWindowMs: Long = 10_000L,
    val minSamplesInWindow: Int = 3,
    val trendWindowMs: Long = 12_000L,
    val trendMinSamples: Int = 3,
    val trendMinNetChangeDb: Double = 6.0,
    val trendExitNetChangeDb: Double = 3.5,
    val trendMinDwellMs: Long = 2_000L,
    val trendStrongReversalDb: Double = 9.0,
    val bandConfig: SignalBandConfig = SignalBandConfig(
        veryStrongMinDbm = -55.0,
        strongMinDbm = -70.0,
        mediumMinDbm = -85.0,
        hysteresisDb = 3.0
    ),
    val bandConfirmSamples: Int = 2
)

data class EstimatorStepResult(
    val indicator: FollowIndicatorState,
    val band: SignalBand,
    val emaDbm: Double,
    val medianDbm: Double,
    val signalLevel: SignalStrengthLevel
)

/**
 * Faz 12.1 G6(a)-(c) — Pencere/yumuşatma örnek sayısına değil ZAMANA dayanır:
 * - alpha = 1 - exp(-dt / tau) (tau = 6 sn)
 * - Medyan penceresi: son 10 sn (en az 3 örnek; azsa ortalamaya düşer)
 * - Trend: son 12 sn içinde en az 3 örnek ve net >= 6 dB değişim
 * - Bant geçişi: 3 dB histerezis + 2 ardışık örnek onayı
 */
class TimeAwareSignalEstimator(
    private val config: TimeAwareEstimatorConfig = TimeAwareEstimatorConfig(),
    initialSeedRssiDbm: Int? = null
) {
    private data class TimedSample(val tsMs: Long, val rssiDbm: Double, val emaDbm: Double)

    private val samples = ArrayDeque<TimedSample>()
    private var prevSampleMs: Long? = null
    private var emaDbm: Double? = null

    private var currentBand: SignalBand = if (initialSeedRssiDbm != null) {
        rawBand(initialSeedRssiDbm.toDouble(), config.bandConfig)
    } else {
        SignalBand.NONE
    }
    private var pendingBandDirection: Int = 0 // +1 = zayıflıyor (ordinal artışı), -1 = güçleniyor (ordinal azalışı)
    private var pendingBandCount: Int = 0
    private var lastTrendTransitionMs: Long = Long.MIN_VALUE
    private var lastIndicator: FollowIndicatorState = if (initialSeedRssiDbm != null) {
        FollowIndicatorState.MEASURING
    } else {
        FollowIndicatorState.NO_SIGNAL
    }

    @Synchronized
    fun currentBand(): SignalBand = currentBand
    @Synchronized
    fun currentIndicator(): FollowIndicatorState = lastIndicator
    @Synchronized
    fun currentEma(): Double? = emaDbm
    @Synchronized
    fun lastSampleTimestampMs(): Long? = prevSampleMs

    @Synchronized
    fun addSample(nowMs: Long, rssiDbm: Int): EstimatorStepResult {
        val value = rssiDbm.toDouble()
        // 1) Zaman tabanlı EMA: alpha = 1 - exp(-dt / tau)
        val prevMs = prevSampleMs
        val prevEma = emaDbm
        val nextEma = if (prevEma == null || prevMs == null) {
            value
        } else {
            val dtSec = ((nowMs - prevMs).coerceAtLeast(0L)) / 1000.0
            val alpha = if (config.tauSec > 0.0) (1.0 - exp(-dtSec / config.tauSec)).coerceIn(0.05, 1.0) else 1.0
            alpha * value + (1.0 - alpha) * prevEma
        }
        emaDbm = nextEma
        prevSampleMs = nowMs

        samples.addLast(TimedSample(nowMs, value, nextEma))
        val keepSinceMs = nowMs - maxOf(config.medianWindowMs, config.trendWindowMs) - 2_000L
        while (samples.size > 32 && samples.first().tsMs < keepSinceMs) {
            samples.removeFirst()
        }

        // 2) Son 10 sn medyan penceresi (en az 3 örnek yoksa elde olan örneklerin ortalaması)
        val recentForMedian = samples.filter { (nowMs - it.tsMs) <= config.medianWindowMs }
        val medianWindowVals = if (recentForMedian.isNotEmpty()) recentForMedian.map { it.rssiDbm } else listOf(value)
        val windowMedian = if (recentForMedian.size >= config.minSamplesInWindow) {
            medianOf(medianWindowVals)
        } else {
            medianWindowVals.average()
        }

        // 3) Son 12 sn içindeki net değişim: histerezis (giriş 6 dB, çıkış 3.5 dB) + min 2 sn kalış süresi (dwell)
        val recentForTrend = samples.filter { (nowMs - it.tsMs) <= config.trendWindowMs }
        val nextIndicator = if (recentForTrend.size < config.trendMinSamples) {
            FollowIndicatorState.MEASURING
        } else {
            val pairs = (1 until recentForTrend.size).map { idx ->
                (recentForTrend[idx - 1].rssiDbm + recentForTrend[idx].rssiDbm) / 2.0
            }
            val recentPairMean = pairs.last()
            val minPair = pairs.min()
            val maxPair = pairs.max()
            val minEma = recentForTrend.minOf { it.emaDbm }
            val maxEma = recentForTrend.maxOf { it.emaDbm }
            val minNet = config.trendMinNetChangeDb
            val exitNet = config.trendExitNetChangeDb.coerceAtMost(minNet)
            val upGain = nextEma - minEma
            val downDrop = maxEma - nextEma
            val pairUp = recentPairMean - minPair
            val pairDown = maxPair - recentPairMean

            val enterWarm = upGain >= minNet && pairUp >= minNet * 0.65 && pairUp >= pairDown
            val enterCool = downDrop >= minNet && pairDown >= minNet * 0.65 && pairDown >= pairUp
            val stayWarm = lastIndicator == FollowIndicatorState.WARMING &&
                upGain >= exitNet && pairUp >= exitNet * 0.55 && pairUp >= pairDown
            val stayCool = lastIndicator == FollowIndicatorState.COOLING &&
                downDrop >= exitNet && pairDown >= exitNet * 0.55 && pairDown >= pairUp

            val candidate = when {
                enterWarm -> FollowIndicatorState.WARMING
                enterCool -> FollowIndicatorState.COOLING
                stayWarm -> FollowIndicatorState.WARMING
                stayCool -> FollowIndicatorState.COOLING
                else -> FollowIndicatorState.STEADY
            }

            val inSettledState = lastIndicator != FollowIndicatorState.MEASURING &&
                lastIndicator != FollowIndicatorState.NO_SIGNAL
            val strongOppositeReversal =
                (lastIndicator == FollowIndicatorState.WARMING && candidate == FollowIndicatorState.COOLING && downDrop >= config.trendStrongReversalDb) ||
                    (lastIndicator == FollowIndicatorState.COOLING && candidate == FollowIndicatorState.WARMING && upGain >= config.trendStrongReversalDb)

            if (inSettledState && candidate != lastIndicator && lastTrendTransitionMs != Long.MIN_VALUE &&
                (nowMs - lastTrendTransitionMs) < config.trendMinDwellMs && !strongOppositeReversal
            ) {
                lastIndicator
            } else {
                candidate
            }
        }
        if (nextIndicator != lastIndicator) {
            lastTrendTransitionMs = nowMs
        }
        lastIndicator = nextIndicator

        // 4) Sinyal seviyesi kelimesi: 3 dB histerezis + 2 ardışık aynı-yönlü örnek onayı
        val desired = desiredBandWithHysteresis(currentBand, nextEma, config.bandConfig)
        if (currentBand == SignalBand.NONE) {
            currentBand = desired
            pendingBandDirection = 0
            pendingBandCount = 0
        } else if (desired == currentBand) {
            pendingBandDirection = 0
            pendingBandCount = 0
        } else {
            val dir = if (desired.ordinal > currentBand.ordinal) 1 else -1
            if (pendingBandDirection == dir) {
                pendingBandCount++
            } else {
                pendingBandDirection = dir
                pendingBandCount = 1
            }
            if (pendingBandCount >= config.bandConfirmSamples) {
                currentBand = desired
                pendingBandDirection = 0
                pendingBandCount = 0
            }
        }

        return EstimatorStepResult(
            indicator = nextIndicator,
            band = currentBand,
            emaDbm = nextEma,
            medianDbm = windowMedian,
            signalLevel = SignalStrengthLevel.fromRssiDbm(nextEma.toInt())
        )
    }

    @Synchronized
    fun markTimedOut() {
        lastIndicator = FollowIndicatorState.NO_SIGNAL
        currentBand = SignalBand.NONE
        pendingBandDirection = 0
        pendingBandCount = 0
    }

    private fun medianOf(vals: List<Double>): Double {
        val s = vals.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2.0
    }

    companion object {
        fun rawBand(dbm: Double, bc: SignalBandConfig): SignalBand = when {
            dbm >= bc.veryStrongMinDbm -> SignalBand.VERY_STRONG
            dbm >= bc.strongMinDbm -> SignalBand.STRONG
            dbm >= bc.mediumMinDbm -> SignalBand.MEDIUM
            else -> SignalBand.WEAK
        }

        fun desiredBandWithHysteresis(cur: SignalBand, emaDbm: Double, bc: SignalBandConfig): SignalBand {
            if (cur == SignalBand.NONE) return rawBand(emaDbm, bc)
            val h = bc.hysteresisDb
            return when (cur) {
                SignalBand.VERY_STRONG -> if (emaDbm < bc.veryStrongMinDbm - h) rawBand(emaDbm, bc) else SignalBand.VERY_STRONG
                SignalBand.STRONG -> when {
                    emaDbm >= bc.veryStrongMinDbm + h -> SignalBand.VERY_STRONG
                    emaDbm < bc.strongMinDbm - h -> rawBand(emaDbm, bc)
                    else -> SignalBand.STRONG
                }
                SignalBand.MEDIUM -> when {
                    emaDbm >= bc.strongMinDbm + h -> rawBand(emaDbm, bc)
                    emaDbm < bc.mediumMinDbm - h -> SignalBand.WEAK
                    else -> SignalBand.MEDIUM
                }
                SignalBand.WEAK -> if (emaDbm >= bc.mediumMinDbm + h) rawBand(emaDbm, bc) else SignalBand.WEAK
                SignalBand.NONE -> rawBand(emaDbm, bc)
            }
        }

        fun bandDistance(a: SignalBand, b: SignalBand): Int {
            if (a == SignalBand.NONE || b == SignalBand.NONE) return 0
            return abs(a.ordinal - b.ordinal)
        }
    }
}

/**
 * Faz 12.1 G6(d) — Ara ekranı tahmin edici durumunu çağrı (device_id veya kisa_id) başına
 * ekrandan bağımsız olarak en fazla [ttlMs] (60 sn) korur.
 */
class FollowEstimatorRepository(
    private val clock: Clock,
    private val ttlMs: Long = 60_000L
) {
    private data class Entry(
        val estimator: TimeAwareSignalEstimator,
        var lastTouchedMs: Long
    )

    private val entries = LinkedHashMap<String, Entry>()
    private val kisaToKey = LinkedHashMap<String, String>()

    @Synchronized
    fun getOrCreate(
        targetKisaIdHex: String,
        senderDeviceIdHex: String?,
        initialRssiDbm: Int?,
        config: TimeAwareEstimatorConfig = TimeAwareEstimatorConfig()
    ): TimeAwareSignalEstimator {
        val nowMs = clock.monotonicMs()
        pruneExpiredLocked(nowMs)
        val normKisa = targetKisaIdHex.trim().lowercase()
        val key = keyFor(normKisa, senderDeviceIdHex)
        if (normKisa.isNotEmpty()) kisaToKey[normKisa] = key
        val existing = entries[key]
        if (existing != null) {
            existing.lastTouchedMs = nowMs
            return existing.estimator
        }
        val created = TimeAwareSignalEstimator(config, initialRssiDbm)
        entries[key] = Entry(created, nowMs)
        return created
    }

    @Synchronized
    fun touch(targetKisaIdHex: String, senderDeviceIdHex: String?) {
        val normKisa = targetKisaIdHex.trim().lowercase()
        val key = keyFor(normKisa, senderDeviceIdHex)
        if (normKisa.isNotEmpty()) kisaToKey[normKisa] = key
        entries[key]?.lastTouchedMs = clock.monotonicMs()
    }

    /**
     * Bugfix #4: Ara ekranı kapalıyken yakalanan paketlerin takip edilen tahmin ediciyi arka planda güncellemesi.
     * Henüz takip edilmemiş kisa_id'ler için yeni girdi oluşturmaz.
     */
    @Synchronized
    fun recordBackgroundSampleIfTracked(
        kisaIdHex: String,
        rssiDbm: Int,
        nowMs: Long = clock.monotonicMs()
    ): Boolean {
        pruneExpiredLocked(nowMs)
        val normKisa = kisaIdHex.trim().lowercase()
        if (normKisa.isEmpty()) return false
        val key = kisaToKey[normKisa] ?: "kisa:$normKisa"
        val entry = entries[key] ?: return false
        entry.lastTouchedMs = nowMs
        entry.estimator.addSample(nowMs, rssiDbm)
        return true
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        entries.entries.removeAll { (_, e) -> (nowMs - e.lastTouchedMs) > ttlMs }
        kisaToKey.entries.removeAll { (_, k) -> !entries.containsKey(k) }
    }

    private fun keyFor(kisaHex: String, devHex: String?): String {
        val dev = devHex?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return if (dev != null) "dev:$dev" else "kisa:${kisaHex.trim().lowercase()}"
    }
}
