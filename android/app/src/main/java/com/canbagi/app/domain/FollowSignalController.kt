package com.canbagi.app.domain

import com.canbagi.core.search.SearchEngine
import com.canbagi.core.search.SignalTrend
import com.canbagi.core.search.WalkRssiSample

/**
 * Faz 10 G3/G4 — Sinyal seviyesi (3 çubuk; ASLA mesafe/metre değildir).
 */
enum class SignalStrengthLevel(val bars: Int, val label: String) {
    WEAK(1, "Zayıf sinyal"),
    MEDIUM(2, "Orta sinyal"),
    STRONG(3, "Güçlü sinyal");

    companion object {
        fun fromRssiDbm(rssiDbm: Int?): SignalStrengthLevel = when {
            rssiDbm == null -> WEAK
            rssiDbm >= -65 -> STRONG
            rssiDbm >= -80 -> MEDIUM
            else -> WEAK
        }
    }
}

/**
 * Faz 10 G3 — "Çevremde" sekmesi çağrı kartı görünüm modeli.
 * Mesafe, metre veya koordinat ALANI YOKTUR.
 */
data class NearbyCallItem(
    val recordKey: String,
    val kisaIdHex: String,
    val ageMinutes: Int,
    val sightingCount: Int,
    val peopleCount: Int? = null,
    val batteryPercent: Int? = null,
    val accuracyMeters: Int? = null,
    val rssiDbm: Int? = null,
    val uploadedToServer: Boolean = false,
    val senderDeviceIdHex: String? = null,
    val isNotHeard: Boolean = false,
    val isRenewed: Boolean = false
) {
    val isStale: Boolean get() = ageMinutes >= STALE_THRESHOLD_MINUTES
    val signalLevel: SignalStrengthLevel get() = SignalStrengthLevel.fromRssiDbm(rssiDbm)

    /** Faz 10.1 G2: Ara ekranı başlık altı kimlik satırı (kısa kimlik YOK, mesafe YOK). */
    fun followSummaryLabel(): String =
        if (peopleCount != null && peopleCount > 0) "$ageMinutes dk önce duyuldu · $peopleCount kişi"
        else "$ageMinutes dk önce duyuldu"

    companion object {
        const val STALE_THRESHOLD_MINUTES: Int = 30
    }
}

/**
 * Faz 10 G3 — "Çevremde" liste sıralaması: güncel ve en güçlü sinyal ÜSTTE, eski (30 dk+) altta.
 * RSSI yalnızca SIRA ölçütüdür, mesafe hesabı YAPILMAZ.
 */
object NearbyCallSorter {
    fun sort(items: List<NearbyCallItem>): List<NearbyCallItem> =
        items.sortedWith(
            compareBy<NearbyCallItem> { it.isStale }
                .thenByDescending { it.rssiDbm ?: Int.MIN_VALUE }
                .thenBy { it.ageMinutes }
        )
}

/**
 * Faz 10 G1/G3 — "Çevremde" sekmesi yeni çağrı kırmızı rozeti (1–9, "9+"; sekme açılınca sıfırlanır).
 */
class NearbyBadgeTracker {
    private val knownKeys = LinkedHashSet<String>()
    var unreadCount: Int = 0
        private set

    fun onCallsUpdated(currentKeys: Set<String>, isNearbyTabOpen: Boolean) {
        if (isNearbyTabOpen) {
            knownKeys.addAll(currentKeys)
            unreadCount = 0
            return
        }
        var added = 0
        for (k in currentKeys) {
            if (knownKeys.add(k)) added++
        }
        unreadCount += added
    }

    fun onNearbyTabOpened(currentKeys: Set<String>) {
        knownKeys.addAll(currentKeys)
        unreadCount = 0
    }

    fun badgeText(): String? = formatBadge(unreadCount)

    companion object {
        fun formatBadge(count: Int): String? = when {
            count <= 0 -> null
            count <= 9 -> count.toString()
            else -> "9+"
        }
    }
}

enum class FollowIndicatorState {
    WARMING,
    COOLING,
    STEADY,
    MEASURING,
    NO_SIGNAL
}

/**
 * Faz 12 G9(b) — EMA tabanlı nitel sinyal seviyesi bantları (ASLA mesafe/yakın/uzak uydurmaz).
 * Eşik değerleri: BAŞLANGIÇ HİPOTEZİ, mesafe tablosuyla kalibre edilecek.
 */
enum class SignalBand(val label: String) {
    VERY_STRONG("Çok güçlü"),
    STRONG("Güçlü"),
    MEDIUM("Orta"),
    WEAK("Zayıf"),
    NONE("");
}

data class SignalBandConfig(
    /** BAŞLANGIÇ HİPOTEZİ, mesafe tablosuyla kalibre edilecek. */
    val veryStrongMinDbm: Double = -55.0,
    val strongMinDbm: Double = -70.0,
    val mediumMinDbm: Double = -85.0,
    val hysteresisDb: Double = 5.0
)

class SignalBandClassifier(
    private val config: SignalBandConfig = SignalBandConfig()
) {
    private var currentBand: SignalBand = SignalBand.NONE

    fun classify(emaDbm: Double?): SignalBand {
        if (emaDbm == null) {
            currentBand = SignalBand.NONE
            return currentBand
        }
        val h = config.hysteresisDb
        val next = when (currentBand) {
            SignalBand.NONE -> rawBand(emaDbm)
            SignalBand.VERY_STRONG -> when {
                emaDbm < config.veryStrongMinDbm - h -> rawBand(emaDbm)
                else -> SignalBand.VERY_STRONG
            }
            SignalBand.STRONG -> when {
                emaDbm >= config.veryStrongMinDbm + h -> SignalBand.VERY_STRONG
                emaDbm < config.strongMinDbm - h -> rawBand(emaDbm)
                else -> SignalBand.STRONG
            }
            SignalBand.MEDIUM -> when {
                emaDbm >= config.strongMinDbm + h -> rawBand(emaDbm)
                emaDbm < config.mediumMinDbm - h -> SignalBand.WEAK
                else -> SignalBand.MEDIUM
            }
            SignalBand.WEAK -> when {
                emaDbm >= config.mediumMinDbm + h -> rawBand(emaDbm)
                else -> SignalBand.WEAK
            }
        }
        currentBand = next
        return next
    }

    private fun rawBand(dbm: Double): SignalBand = when {
        dbm >= config.veryStrongMinDbm -> SignalBand.VERY_STRONG
        dbm >= config.strongMinDbm -> SignalBand.STRONG
        dbm >= config.mediumMinDbm -> SignalBand.MEDIUM
        else -> SignalBand.WEAK
    }
}

data class FollowSignalUiState(
    val targetKisaIdShort: String,
    val targetSummaryLabel: String = "",
    val indicator: FollowIndicatorState = FollowIndicatorState.NO_SIGNAL,
    val signalLevel: SignalStrengthLevel = SignalStrengthLevel.WEAK,
    val secondsSinceLastSeen: Long? = null,
    val sampleCount: Int = 0,
    val warmingTransitions: Int = 0,
    val coolingTransitions: Int = 0,
    val timeoutCount: Int = 0,
    val avgSampleIntervalMs: Long? = null,
    val possibleRenewedCallBanner: Boolean = false,
    val effectiveTimeoutSec: Int = 8,
    val measuringDurationMs: Long = 0L,
    val autoRenewedNotice: Boolean = false,
    val signalBand: SignalBand = SignalBand.NONE,
    val medianIntervalSec: Int? = null
)

/**
 * Faz 10 G4 — "Ara" ekranı iş mantığı: mevcut :core SearchEngine (medyan+EMA+histerezis)
 * ile hedef çağrının sinyal örneklerini işler, 8 sn zaman aşımı ve saniyede en fazla 3 darbe
 * titreşim üst sınırını uygular. Mesafe/koordinat/yön ASLA üretmez.
 */
class FollowSignalController(
    targetKisaIdHex: String,
    private val clock: Clock,
    private val targetSummaryLabel: String = "",
    private val searchEngine: SearchEngine = SearchEngine(
        medianWindowSize = 5,
        emaAlpha = 0.35,
        hysteresisDb = 2.0,
        minSamplesForTrend = 3,
        minWindowMsForTrend = 4_000L
    ),
    val minSignalTimeoutMs: Long = DEFAULT_MIN_SIGNAL_TIMEOUT_MS,
    val maxSignalTimeoutMs: Long = DEFAULT_MAX_SIGNAL_TIMEOUT_MS,
    val renewedCallSilenceMs: Long = DEFAULT_RENEWED_CALL_SILENCE_MS,
    val maxHapticPulsesPerSecond: Int = MAX_HAPTIC_PULSES_PER_SECOND,
    initialActiveKisaIds: Set<String> = emptySet(),
    val targetSenderDeviceIdHex: String? = null,
    val onAutoTargetSwitched: (newKisaIdHex: String) -> Unit = {},
    initialRssiDbm: Int? = null,
    private val initialMedianIntervalMs: Long? = null,
    signalBandConfig: SignalBandConfig = SignalBandConfig()
) {
    private var normalizedTarget = targetKisaIdHex.trim().lowercase()
    val targetKisaIdShort: String get() = normalizedTarget.take(6)

    private val createdMs: Long = clock.monotonicMs()
    private val knownKisaIdsAtStart: MutableSet<String> = initialActiveKisaIds
        .map { it.trim().lowercase() }
        .toMutableSet()
        .apply { if (normalizedTarget.isNotEmpty()) add(normalizedTarget) }

    private val bandClassifier = SignalBandClassifier(signalBandConfig)
    private var lastSeenMs: Long? = null
    private var prevSampleMs: Long? = null
    private var totalIntervalMs: Long = 0L
    private var intervalCount: Int = 0
    private val recentIntervalsMs = ArrayDeque<Long>()
    private var sampleCount: Int = 0
    private var warmingTransitions: Int = 0
    private var coolingTransitions: Int = 0
    private var timeoutCount: Int = 0
    private var timedOutCurrently: Boolean = true
    private var currentIndicator: FollowIndicatorState = FollowIndicatorState.NO_SIGNAL
    private var currentLevel: SignalStrengthLevel = SignalStrengthLevel.WEAK
    private var currentBand: SignalBand = SignalBand.NONE
    private var possibleRenewedCallBanner: Boolean = false
    private var autoRenewedNotice: Boolean = false
    private var measuringEnteredMs: Long? = null
    private var accumulatedMeasuringMs: Long = 0L

    // Kayan 1 saniyelik titreşim darbe penceresi (üst sınır: saniyede 3 darbe)
    private val recentHapticMs = ArrayDeque<Long>()

    var uiState: FollowSignalUiState = FollowSignalUiState(
        targetKisaIdShort = targetKisaIdShort,
        targetSummaryLabel = targetSummaryLabel,
        effectiveTimeoutSec = (minSignalTimeoutMs / 1_000L).toInt()
    )
        private set

    init {
        if (initialRssiDbm != null) {
            searchEngine.addSample(WalkRssiSample(0.0, 0.0, initialRssiDbm.toDouble()), createdMs)
            val ema = searchEngine.currentFilteredRssi() ?: initialRssiDbm.toDouble()
            currentBand = bandClassifier.classify(ema)
            currentLevel = SignalStrengthLevel.fromRssiDbm(ema.toInt())
            currentIndicator = FollowIndicatorState.STEADY
            lastSeenMs = createdMs
            prevSampleMs = createdMs
            timedOutCurrently = false
            sampleCount = 1
            uiState = buildUiState(createdMs)
        }
    }

    fun onSignalSample(
        rssiDbm: Int,
        reduceMotion: Boolean = false,
        hapticsEnabled: Boolean = true
    ): Pair<FollowSignalUiState, Boolean> {
        val nowMs = clock.monotonicMs()
        prevSampleMs?.let { prev ->
            val dt = (nowMs - prev).coerceAtLeast(0L)
            totalIntervalMs += dt
            intervalCount++
            recentIntervalsMs.addLast(dt)
            if (recentIntervalsMs.size > 20) recentIntervalsMs.removeFirst()
        }
        prevSampleMs = nowMs
        lastSeenMs = nowMs
        timedOutCurrently = false
        possibleRenewedCallBanner = false
        sampleCount++

        val trend = searchEngine.addSample(WalkRssiSample(0.0, 0.0, rssiDbm.toDouble()), nowMs)
        val nextIndicator = when (trend) {
            SignalTrend.WARMER -> {
                if (currentIndicator != FollowIndicatorState.WARMING) warmingTransitions++
                FollowIndicatorState.WARMING
            }
            SignalTrend.COLDER -> {
                if (currentIndicator != FollowIndicatorState.COOLING) coolingTransitions++
                FollowIndicatorState.COOLING
            }
            SignalTrend.MEASURING -> FollowIndicatorState.MEASURING
            SignalTrend.STEADY -> FollowIndicatorState.STEADY
        }
        updateMeasuringDuration(nowMs, nextIndicator)
        currentIndicator = nextIndicator
        val ema = searchEngine.currentFilteredRssi() ?: rssiDbm.toDouble()
        currentLevel = SignalStrengthLevel.fromRssiDbm(ema.toInt())
        currentBand = bandClassifier.classify(ema)

        val shouldHaptic = evaluateHapticPulse(nowMs, nextIndicator, currentLevel, reduceMotion, hapticsEnabled)
        uiState = buildUiState(nowMs)
        return uiState to shouldHaptic
    }

    fun effectiveTimeoutMs(): Long {
        if (recentIntervalsMs.isEmpty()) return minSignalTimeoutMs
        val sorted = recentIntervalsMs.sorted()
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2L
        return (3L * median).coerceIn(minSignalTimeoutMs, maxSignalTimeoutMs)
    }

    fun onNearbyCallsSnapshot(calls: List<NearbyCallItem>): FollowSignalUiState {
        val nowMs = clock.monotonicMs()
        val devId = targetSenderDeviceIdHex?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (devId != null) {
            val newerSamePhone = calls.firstOrNull { item ->
                item.senderDeviceIdHex?.trim()?.lowercase() == devId &&
                    item.kisaIdHex.trim().lowercase().let { it.isNotEmpty() && it != normalizedTarget }
            }
            if (newerSamePhone != null) {
                val nextHex = newerSamePhone.kisaIdHex.trim().lowercase()
                normalizedTarget = nextHex
                knownKisaIdsAtStart.add(nextHex)
                autoRenewedNotice = true
                possibleRenewedCallBanner = false
                lastSeenMs = nowMs
                timedOutCurrently = false
                onAutoTargetSwitched(nextHex)
                uiState = buildUiState(nowMs)
                return uiState
            }
        }
        return onNearbyCallsSnapshot(calls.map { it.kisaIdHex }.toSet())
    }

    fun onNearbyCallsSnapshot(activeKisaIds: Set<String>): FollowSignalUiState {
        val nowMs = clock.monotonicMs()
        val last = lastSeenMs ?: createdMs
        val silentMs = (nowMs - last).coerceAtLeast(0L)
        val hasNewExternalKisaId = activeKisaIds.any { raw ->
            val norm = raw.trim().lowercase()
            norm.isNotEmpty() && norm != normalizedTarget && !norm.startsWith(normalizedTarget) && norm !in knownKisaIdsAtStart
        }
        if (silentMs >= renewedCallSilenceMs && hasNewExternalKisaId) {
            possibleRenewedCallBanner = true
            uiState = buildUiState(nowMs)
        }
        return uiState
    }

    fun tick(): FollowSignalUiState {
        val nowMs = clock.monotonicMs()
        val last = lastSeenMs
        val timeoutMs = effectiveTimeoutMs()
        if (last == null || (nowMs - last) >= timeoutMs) {
            if (!timedOutCurrently) {
                timedOutCurrently = true
                timeoutCount++
            }
            updateMeasuringDuration(nowMs, FollowIndicatorState.NO_SIGNAL)
            currentIndicator = FollowIndicatorState.NO_SIGNAL
            currentBand = SignalBand.NONE
        }
        uiState = buildUiState(nowMs)
        return uiState
    }

    private fun updateMeasuringDuration(nowMs: Long, nextIndicator: FollowIndicatorState) {
        if (nextIndicator == FollowIndicatorState.MEASURING) {
            if (measuringEnteredMs == null) measuringEnteredMs = nowMs
        } else {
            val entered = measuringEnteredMs
            if (entered != null && nowMs >= entered) {
                accumulatedMeasuringMs += (nowMs - entered)
            }
            measuringEnteredMs = null
        }
    }

    private fun evaluateHapticPulse(
        nowMs: Long,
        indicator: FollowIndicatorState,
        level: SignalStrengthLevel,
        reduceMotion: Boolean,
        hapticsEnabled: Boolean
    ): Boolean {
        if (reduceMotion || !hapticsEnabled) return false
        // Soğuyor, Ölçülüyor ve Sinyal yok durumlarında titreşim YOK
        if (indicator == FollowIndicatorState.COOLING ||
            indicator == FollowIndicatorState.NO_SIGNAL ||
            indicator == FollowIndicatorState.MEASURING
        ) return false

        val minGapMs = when {
            indicator == FollowIndicatorState.WARMING && level == SignalStrengthLevel.STRONG -> 340L
            indicator == FollowIndicatorState.WARMING && level == SignalStrengthLevel.MEDIUM -> 500L
            indicator == FollowIndicatorState.WARMING -> 700L
            else -> 900L // STEADY
        }

        // 1 saniyelik pencereyi temizle
        while (recentHapticMs.isNotEmpty() && (nowMs - recentHapticMs.first()) >= 1_000L) {
            recentHapticMs.removeFirst()
        }
        if (recentHapticMs.size >= maxHapticPulsesPerSecond) return false
        val lastHaptic = recentHapticMs.lastOrNull()
        if (lastHaptic != null && (nowMs - lastHaptic) < minGapMs) return false

        recentHapticMs.addLast(nowMs)
        return true
    }

    private fun buildUiState(nowMs: Long): FollowSignalUiState {
        val currentMeasuring = measuringEnteredMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        val medianMs: Long? = if (recentIntervalsMs.isNotEmpty()) {
            val s = recentIntervalsMs.sorted()
            val mid = s.size / 2
            if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2L
        } else {
            initialMedianIntervalMs
        }
        val medianSec = medianMs?.let { ((it + 500L) / 1_000L).toInt().coerceAtLeast(1) }
        val band = if (currentIndicator == FollowIndicatorState.NO_SIGNAL) SignalBand.NONE else currentBand
        return FollowSignalUiState(
            targetKisaIdShort = targetKisaIdShort,
            targetSummaryLabel = targetSummaryLabel,
            indicator = currentIndicator,
            signalLevel = currentLevel,
            secondsSinceLastSeen = lastSeenMs?.let { ((nowMs - it).coerceAtLeast(0L)) / 1_000L },
            sampleCount = sampleCount,
            warmingTransitions = warmingTransitions,
            coolingTransitions = coolingTransitions,
            timeoutCount = timeoutCount,
            avgSampleIntervalMs = if (intervalCount > 0) totalIntervalMs / intervalCount else null,
            possibleRenewedCallBanner = possibleRenewedCallBanner,
            effectiveTimeoutSec = (effectiveTimeoutMs() / 1_000L).toInt(),
            measuringDurationMs = accumulatedMeasuringMs + currentMeasuring,
            autoRenewedNotice = autoRenewedNotice,
            signalBand = band,
            medianIntervalSec = medianSec
        )
    }

    companion object {
        const val DEFAULT_MIN_SIGNAL_TIMEOUT_MS: Long = 15_000L
        const val DEFAULT_MAX_SIGNAL_TIMEOUT_MS: Long = 45_000L
        const val DEFAULT_RENEWED_CALL_SILENCE_MS: Long = 30_000L
        const val MAX_HAPTIC_PULSES_PER_SECOND: Int = 3
    }
}
