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
    val rssiDbm: Int? = null,
    val uploadedToServer: Boolean = false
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
    NO_SIGNAL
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
    val avgSampleIntervalMs: Long? = null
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
    private val searchEngine: SearchEngine = SearchEngine(medianWindowSize = 5, emaAlpha = 0.35, hysteresisDb = 2.0),
    val signalTimeoutMs: Long = DEFAULT_SIGNAL_TIMEOUT_MS,
    val maxHapticPulsesPerSecond: Int = MAX_HAPTIC_PULSES_PER_SECOND
) {
    val targetKisaIdShort: String = targetKisaIdHex.take(6)

    private var lastSeenMs: Long? = null
    private var prevSampleMs: Long? = null
    private var totalIntervalMs: Long = 0L
    private var intervalCount: Int = 0
    private var sampleCount: Int = 0
    private var warmingTransitions: Int = 0
    private var coolingTransitions: Int = 0
    private var timeoutCount: Int = 0
    private var timedOutCurrently: Boolean = true
    private var currentIndicator: FollowIndicatorState = FollowIndicatorState.NO_SIGNAL
    private var currentLevel: SignalStrengthLevel = SignalStrengthLevel.WEAK

    // Kayan 1 saniyelik titreşim darbe penceresi (üst sınır: saniyede 3 darbe)
    private val recentHapticMs = ArrayDeque<Long>()

    var uiState: FollowSignalUiState = FollowSignalUiState(
        targetKisaIdShort = targetKisaIdShort,
        targetSummaryLabel = targetSummaryLabel
    )
        private set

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
        }
        prevSampleMs = nowMs
        lastSeenMs = nowMs
        timedOutCurrently = false
        sampleCount++

        val trend = searchEngine.addSample(WalkRssiSample(0.0, 0.0, rssiDbm.toDouble()))
        val nextIndicator = when (trend) {
            SignalTrend.WARMER -> {
                if (currentIndicator != FollowIndicatorState.WARMING) warmingTransitions++
                FollowIndicatorState.WARMING
            }
            SignalTrend.COLDER -> {
                if (currentIndicator != FollowIndicatorState.COOLING) coolingTransitions++
                FollowIndicatorState.COOLING
            }
            SignalTrend.STEADY -> FollowIndicatorState.STEADY
        }
        currentIndicator = nextIndicator
        val filtered = searchEngine.currentFilteredRssi()?.toInt() ?: rssiDbm
        currentLevel = SignalStrengthLevel.fromRssiDbm(filtered)

        val shouldHaptic = evaluateHapticPulse(nowMs, nextIndicator, currentLevel, reduceMotion, hapticsEnabled)
        uiState = buildUiState(nowMs)
        return uiState to shouldHaptic
    }

    fun tick(): FollowSignalUiState {
        val nowMs = clock.monotonicMs()
        val last = lastSeenMs
        if (last == null || (nowMs - last) >= signalTimeoutMs) {
            if (!timedOutCurrently) {
                timedOutCurrently = true
                timeoutCount++
            }
            currentIndicator = FollowIndicatorState.NO_SIGNAL
        }
        uiState = buildUiState(nowMs)
        return uiState
    }

    private fun evaluateHapticPulse(
        nowMs: Long,
        indicator: FollowIndicatorState,
        level: SignalStrengthLevel,
        reduceMotion: Boolean,
        hapticsEnabled: Boolean
    ): Boolean {
        if (reduceMotion || !hapticsEnabled) return false
        // Soğuyor ve Sinyal yok durumlarında titreşim YOK
        if (indicator == FollowIndicatorState.COOLING || indicator == FollowIndicatorState.NO_SIGNAL) return false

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

    private fun buildUiState(nowMs: Long): FollowSignalUiState = FollowSignalUiState(
        targetKisaIdShort = targetKisaIdShort,
        targetSummaryLabel = targetSummaryLabel,
        indicator = currentIndicator,
        signalLevel = currentLevel,
        secondsSinceLastSeen = lastSeenMs?.let { ((nowMs - it).coerceAtLeast(0L)) / 1_000L },
        sampleCount = sampleCount,
        warmingTransitions = warmingTransitions,
        coolingTransitions = coolingTransitions,
        timeoutCount = timeoutCount,
        avgSampleIntervalMs = if (intervalCount > 0) totalIntervalMs / intervalCount else null
    )

    companion object {
        const val DEFAULT_SIGNAL_TIMEOUT_MS: Long = 8_000L
        const val MAX_HAPTIC_PULSES_PER_SECOND: Int = 3
    }
}
