package com.canbagi.app.domain

import com.canbagi.protocol.MiniBeaconCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class KisaIdIntervalStats(
    val kisaIdHex: String,
    val sampleCount: Int,
    val medianIntervalMs: Long?,
    val p90IntervalMs: Long?,
    val longestSilenceMs: Long
)

data class ScanUiStatus(
    val isScanning: Boolean = false,
    val activeProfile: ScanProfile? = null,
    val isRateLimited: Boolean = false,
    val guardRejectionCount: Int = 0,
    val statusNote: String = ""
)

/**
 * Faz 11 G1(f) — Gelen beacon zaman damgalarından kisa_id başına örnek aralığı istatistiği (ortanca, P90, en uzun sessizlik).
 */
class KisaIdIntervalTracker(
    private val maxIntervalsPerId: Int = 200
) {
    private val lock = Any()
    private val lastTimestampMs = HashMap<String, Long>()
    private val sampleCounts = HashMap<String, Int>()
    private val intervalsById = HashMap<String, MutableList<Long>>()

    fun recordSample(kisaIdHex: String, nowMs: Long) {
        if (kisaIdHex.isBlank()) return
        synchronized(lock) {
            sampleCounts[kisaIdHex] = (sampleCounts[kisaIdHex] ?: 0) + 1
            val prev = lastTimestampMs[kisaIdHex]
            if (prev != null && nowMs >= prev) {
                val list = intervalsById.getOrPut(kisaIdHex) { mutableListOf() }
                list.add(nowMs - prev)
                if (list.size > maxIntervalsPerId) {
                    list.removeAt(0)
                }
            }
            lastTimestampMs[kisaIdHex] = nowMs
        }
    }

    fun statsFor(kisaIdHex: String): KisaIdIntervalStats? = synchronized(lock) {
        val count = sampleCounts[kisaIdHex] ?: return@synchronized null
        val intervals = intervalsById[kisaIdHex]?.sorted().orEmpty()
        if (intervals.isEmpty()) {
            return@synchronized KisaIdIntervalStats(
                kisaIdHex = kisaIdHex,
                sampleCount = count,
                medianIntervalMs = null,
                p90IntervalMs = null,
                longestSilenceMs = 0L
            )
        }
        val mid = intervals.size / 2
        val median = if (intervals.size % 2 == 1) intervals[mid] else (intervals[mid - 1] + intervals[mid]) / 2L
        val p90Idx = (((intervals.size - 1) * 0.90).toInt()).coerceIn(0, intervals.lastIndex)
        val p90 = intervals[p90Idx]
        val longest = intervals.last()
        KisaIdIntervalStats(
            kisaIdHex = kisaIdHex,
            sampleCount = count,
            medianIntervalMs = median,
            p90IntervalMs = p90,
            longestSilenceMs = longest
        )
    }

    fun allStats(): List<KisaIdIntervalStats> = synchronized(lock) {
        sampleCounts.keys.sorted().mapNotNull { statsFor(it) }
    }
}

/**
 * Faz 13 G2 — SOS aktifken tarama politikası (varsayılan P0 DEĞİŞMEZ).
 */
enum class SosActiveScanPolicy(val code: String) {
    P0_KEEP_LOW_LATENCY("P0"),
    P1_THROTTLE_AND_STOP_SCREEN_OFF("P1")
}

/**
 * Faz 11 G1(a)-(f) — Tek sürekli ön plan tarama oturumu + düşük güç arka plan profili koordinatörü.
 * - Sekme değişimi (Hazır / Çevremde / Ara) taramayı DURDURMAZ veya YENİDEN BAŞLATMAZ.
 * - Ara ekranı aynı örnek akışına abone olur.
 * - ScanRestartGuard reddi sessizce yutulmaz: olay kaydedilir, UI uyarısı açılır, pencere açılınca otomatik yeniden denenir.
 */
class ForegroundScanCoordinator(
    private val scanner: BleScanner,
    private val restartGuard: ScanRestartGuard,
    private val clock: Clock,
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit,
    private val postToMain: (() -> Unit) -> Unit = { it() },
    private val sessionRecorder: SessionRecorder? = null,
    private val backgroundReportDelayMs: Long = 5_000L,
    private val rawMetricsTracker: RawRadioMetricsTracker? = null,
    private val backgroundGraceDelayMs: Long = 10_000L,
    private val maxProfileTransitionsPer30s: Int = 2,
    private val profileTransitionWindowMs: Long = 30_000L,
    private val isBluetoothEnabled: () -> Boolean = { true },
    private val onBeaconFrame: (ScannedBleFrame, kisaIdHex: String?) -> Unit = { _, _ -> }
) {
    private val _uiStatus = MutableStateFlow(ScanUiStatus())
    val uiStatus: StateFlow<ScanUiStatus> = _uiStatus.asStateFlow()
    val intervalTracker = KisaIdIntervalTracker()

    private val latestRssiMap = ConcurrentHashMap<String, Int>()
    private var consentAccepted: Boolean = false
    private var inForeground: Boolean = false
    private var activeTab: Int = 0
    private var desiredProfile: ScanProfile? = null
    private var activeProfile: ScanProfile? = null
    private var retryScheduled: Boolean = false
    private var guardRejections: Int = 0
    private var bgGraceGeneration: Long = 0L
    private val profileTransitionTimestamps = ArrayDeque<Long>()

    @Volatile
    private var sosActive: Boolean = false

    @Volatile
    var sosActiveScanPolicy: SosActiveScanPolicy = SosActiveScanPolicy.P0_KEEP_LOW_LATENCY
        set(value) {
            if (field != value) {
                field = value
                if (consentAccepted && sosActive) {
                    applySosPolicyChange()
                }
            }
        }

    fun onSosActiveChanged(active: Boolean) {
        if (sosActive == active) return
        sosActive = active
        if (!consentAccepted) return
        applySosPolicyChange()
    }

    private fun applySosPolicyChange() {
        val policyP1 = sosActive && sosActiveScanPolicy == SosActiveScanPolicy.P1_THROTTLE_AND_STOP_SCREEN_OFF
        if (policyP1 && !inForeground) {
            stopScanningWithReason("sos_p1_screen_off")
        } else {
            ensureDesiredScanning(forceParamRefresh = false)
        }
    }

    @Volatile
    private var followTargetKisaIdHex: String? = null

    @Volatile
    private var followListener: ((Int) -> Unit)? = null

    @Volatile
    private var lastScanStartMs: Long = 0L

    @Volatile
    private var lastFollowSampleMs: Long? = null

    fun isScanActive(): Boolean = scanner.isScanning()

    fun setConsentAccepted(accepted: Boolean) {
        setConsentAndEnsureReturn(accepted)
    }

    fun setConsentAndEnsureReturn(accepted: Boolean): Boolean {
        consentAccepted = accepted
        if (!accepted) {
            bgGraceGeneration++
            stopAll()
            return false
        }
        return ensureDesiredScanning()
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        this.inForeground = inForeground
        if (!consentAccepted) return
        if (inForeground) {
            // Ön plana dönüş anında; bekleyen arka plan geçişi varsa iptal edilir
            bgGraceGeneration++
            ensureDesiredScanning()
        } else {
            if (backgroundGraceDelayMs <= 0L) {
                ensureDesiredScanning()
            } else {
                val expectedGen = ++bgGraceGeneration
                scheduleDelayed(backgroundGraceDelayMs) {
                    if (!this.inForeground && consentAccepted && bgGraceGeneration == expectedGen && isBluetoothEnabled()) {
                        ensureDesiredScanning()
                    }
                }
            }
        }
    }

    /**
     * Sekme değişimi taramayı ASLA durdurup yeniden başlatmaz (G1b).
     */
    fun onTabChanged(tab: Int) {
        activeTab = tab
    }

    fun subscribeFollow(kisaIdHex: String, listener: (Int) -> Unit) {
        followTargetKisaIdHex = kisaIdHex.trim().lowercase()
        followListener = listener
        lastFollowSampleMs = clock.monotonicMs()
    }

    fun isFollowSubscribedTo(kisaIdHex: String): Boolean {
        val norm = kisaIdHex.trim().lowercase()
        return followListener != null && followTargetKisaIdHex == norm
    }

    fun unsubscribeFollow() {
        followTargetKisaIdHex = null
        followListener = null
        lastFollowSampleMs = null
    }

    /**
     * Ara ekranında donanım duplicate-filter nedeniyle örnek akışı durduğunda
     * ScanRestartGuard sınırlarına uyarak ön plan taramasını seyrek aralıkla yeniler.
     */
    fun refreshFollowScanIfStalled(
        nowMs: Long = clock.monotonicMs(),
        stallThresholdMs: Long = 10_000L,
        minRefreshGapMs: Long = 12_000L
    ): Boolean {
        if (!inForeground || !consentAccepted || !isBluetoothEnabled()) return false
        if (followListener == null || activeProfile != ScanProfile.FOREGROUND_REALTIME || retryScheduled) return false
        val lastSample = lastFollowSampleMs ?: lastScanStartMs
        if ((nowMs - lastSample) < stallThresholdMs) return false
        if ((nowMs - lastScanStartMs) < minRefreshGapMs) return false
        return startWithProfile(ScanProfile.FOREGROUND_REALTIME)
    }

    fun latestRssiSnapshot(): Map<String, Int> = latestRssiMap.toMap()

    private fun stopScanningWithReason(reason: String) {
        bgGraceGeneration++
        if (scanner.isScanning() || activeProfile != null) {
            scanner.stopScanning()
            sessionRecorder?.record(clock.monotonicMs(), SessionEventType.SCAN_STOP, "reason" to reason)
        }
        desiredProfile = null
        activeProfile = null
        retryScheduled = false
        updateStatus(isScanning = false, profile = null, isRateLimited = false, note = "")
    }

    fun stopAll() {
        stopScanningWithReason("stopAll")
    }

    private fun ensureDesiredScanning(forceParamRefresh: Boolean = false): Boolean {
        if (!consentAccepted || !isBluetoothEnabled()) return false
        val p1Active = sosActive && sosActiveScanPolicy == SosActiveScanPolicy.P1_THROTTLE_AND_STOP_SCREEN_OFF
        if (p1Active && !inForeground) {
            stopScanningWithReason("sos_p1_screen_off")
            return false
        }
        val targetProfile = if (p1Active || !inForeground) {
            ScanProfile.BACKGROUND_LOW_POWER
        } else {
            ScanProfile.FOREGROUND_REALTIME
        }
        desiredProfile = targetProfile

        // Zaten aynı profilde çalışıyorsa veya aynı profil için bekleyen yeniden deneme varsa tekrar başlama
        if ((!forceParamRefresh && scanner.isScanning() && activeProfile == targetProfile) || retryScheduled) {
            return scanner.isScanning()
        }

        // Faz 12 G5: İlk başlatma değil, mevcut aktif profil değişimiyse 30 sn'de maks 2 geçiş sınırı
        val prev = activeProfile
        if (prev != null && prev != targetProfile) {
            val nowMs = clock.monotonicMs()
            while (profileTransitionTimestamps.isNotEmpty() && (nowMs - profileTransitionTimestamps.first()) >= profileTransitionWindowMs) {
                profileTransitionTimestamps.removeFirst()
            }
            if (profileTransitionTimestamps.size >= maxProfileTransitionsPer30s) {
                sessionRecorder?.record(
                    nowMs,
                    SessionEventType.SCAN_PROFILE_RATE_LIMITED,
                    "from" to prev.name,
                    "to" to targetProfile.name
                )
                return scanner.isScanning()
            }
        }
        return startWithProfile(targetProfile)
    }

    private fun startWithProfile(profile: ScanProfile): Boolean {
        val prevProfile = activeProfile
        when (val decision = restartGuard.tryAcquireStart()) {
            is ScanStartDecision.RateLimited -> {
                guardRejections++
                BleErrorTracker.recordScanGuardRejection()
                sessionRecorder?.record(
                    clock.monotonicMs(),
                    SessionEventType.SCAN_GUARD_RATE_LIMITED,
                    "retry_after_ms" to decision.retryAfterMs,
                    "profile" to profile.name,
                    "count" to guardRejections
                )
                updateStatus(
                    isScanning = scanner.isScanning(),
                    profile = activeProfile,
                    isRateLimited = true,
                    note = "Tarama kısa süre bekletiliyor"
                )
                if (!retryScheduled) {
                    retryScheduled = true
                    scheduleDelayed(decision.retryAfterMs + 50L) {
                        retryScheduled = false
                        val desired = desiredProfile
                        if (consentAccepted && desired != null) {
                            startWithProfile(desired)
                        }
                    }
                }
                return scanner.isScanning()
            }
            ScanStartDecision.Allowed -> Unit
        }

        val p1Fg = sosActive && sosActiveScanPolicy == SosActiveScanPolicy.P1_THROTTLE_AND_STOP_SCREEN_OFF && inForeground
        val params = when (profile) {
            ScanProfile.FOREGROUND_REALTIME -> ScanStartParams(
                profile = ScanProfile.FOREGROUND_REALTIME,
                dutyCyclePercent = 80,
                reportDelayMs = 0L,
                filterKind = "COMPANY_ID"
            )
            ScanProfile.BACKGROUND_LOW_POWER -> ScanStartParams(
                profile = ScanProfile.BACKGROUND_LOW_POWER,
                dutyCyclePercent = 20,
                reportDelayMs = if (p1Fg) 0L else backgroundReportDelayMs.coerceIn(0L, 5_000L),
                filterKind = "COMPANY_ID"
            )
        }

        val started = scanner.startScanningWithProfile(params) { frame ->
            handleIncomingFrame(frame)
        }
        if (started) {
            val nowMs = clock.monotonicMs()
            lastScanStartMs = nowMs
            activeProfile = profile
            if (prevProfile != null && prevProfile != profile) {
                profileTransitionTimestamps.addLast(nowMs)
                sessionRecorder?.record(
                    nowMs,
                    SessionEventType.SCAN_PROFILE_CHANGE,
                    "from" to prevProfile.name,
                    "to" to profile.name
                )
            }
            sessionRecorder?.record(
                nowMs,
                SessionEventType.SCAN_START,
                "mode" to if (profile == ScanProfile.FOREGROUND_REALTIME) "LOW_LATENCY" else "LOW_POWER",
                "profile" to profile.name,
                "report_delay_ms" to params.reportDelayMs,
                "filter" to params.filterKind,
                "duty_cycle" to params.dutyCyclePercent
            )
            updateStatus(
                isScanning = true,
                profile = profile,
                isRateLimited = false,
                note = ""
            )
            return true
        }
        return false
    }

    private fun handleIncomingFrame(frame: ScannedBleFrame) {
        val nowMs = clock.monotonicMs()
        val beacon = runCatching { MiniBeaconCodec.decode(frame.manufacturerData) }.getOrNull()
        val kisaIdHex = beacon?.kisaId?.joinToString("") { "%02x".format(it) }
        if (kisaIdHex != null) {
            rawMetricsTracker?.onMiniBeaconDecision(kisaIdHex, nowMs)
            latestRssiMap[kisaIdHex] = frame.rssiDbm
            intervalTracker.recordSample(kisaIdHex, nowMs)
        } else {
            rawMetricsTracker?.onMiniBeaconDecision(null, nowMs)
            rawMetricsTracker?.onDroppedMiniBeaconPayload(frame.manufacturerData, requireTestFlag = true)
            return
        }
        val target = followTargetKisaIdHex
        val listener = followListener
        val matchFollow = target != null && listener != null &&
            (kisaIdHex == target || kisaIdHex.startsWith(target))
        if (matchFollow) {
            lastFollowSampleMs = nowMs
        }

        onBeaconFrame(frame, kisaIdHex)
        if (matchFollow) {
            postToMain {
                listener?.invoke(frame.rssiDbm)
            }
        }
    }

    private fun updateStatus(isScanning: Boolean, profile: ScanProfile?, isRateLimited: Boolean, note: String) {
        val next = ScanUiStatus(
            isScanning = isScanning,
            activeProfile = profile,
            isRateLimited = isRateLimited,
            guardRejectionCount = guardRejections,
            statusNote = note
        )
        postToMain {
            _uiStatus.value = next
        }
    }
}
