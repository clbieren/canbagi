package com.canbagi.app.domain

import java.io.File
import kotlin.math.roundToInt

enum class SessionEventType {
    APP_PROCESS_START,
    ADV_START,
    ADV_STOP,
    ADV_FAILURE,
    ADV_MODE_CHANGE,
    ADV_EXPERIMENT,
    SCAN_START,
    SCAN_STOP,
    SCAN_START_BLOCKED,
    SCAN_GUARD_RATE_LIMITED,
    SCAN_PROFILE_CHANGE,
    SCAN_PROFILE_RATE_LIMITED,
    SCAN_EXPERIMENT_RESULT,
    BEACON_CAPTURED,
    GATT_ATTEMPT,
    GATT_SUCCESS,
    GATT_ERROR,
    FULL_PACKET_DECODED,
    STORE_WRITE,
    OUTBOX_COUNT,
    UPLOAD_ATTEMPT,
    UPLOAD_RESULT,
    SERVER_HEALTH_CHECK,
    POWER_TIER,
    POWER_TIER_CHANGE,
    BATTERY_PCT,
    BATTERY_OPT_INTENT,
    SCREEN_STATE,
    FGS_LIFECYCLE,
    PREREQ_CHANGE,
    FOLLOW_SESSION,
    FOLLOW_STATE_TRANSITION,
    SOS_LIFECYCLE,
    NETWORK_STATE,
    CARRIER_BEACON_START,
    CARRIER_BEACON_STOP,
    RELAY_CARRIER_SEEN,
    RELAY_SESSION_START,
    RELAY_SESSION_END,
    RELAY_RECORD_RECEIVED,
    RELAY_DIRECT_MERGE,
    RELAY_HOP_FORWARD,
    RELAY_HOP_DROP,
    GATT_SERVER_EVENT,
    SESSION_START
}

data class SessionEvent(
    val monotonicMs: Long,
    val type: SessionEventType,
    val details: Map<String, String> = emptyMap()
)

data class SessionSummary(
    val totalEvents: Int,
    val advDurationMs: Long,
    val totalCaptures: Int,
    val longestSilenceMs: Long,
    val avgRssiDbm: Int?,
    val gattAttempts: Int,
    val gattSuccesses: Int,
    val gattSuccessPercent: Int,
    val gattErr133Count: Int,
    val uploadSuccessCount: Int,
    val uploadFailureCount: Int,
    val processRestartCount: Int,
    val powerTierCounts: Map<String, Int>,
    // Faz 11 G10 ek metrikleri
    val advModesObserved: List<String> = emptyList(),
    val advModeTransitions: Int = 0,
    val scanModesObserved: List<String> = emptyList(),
    val scanProfileTransitions: Int = 0,
    val scanGuardRejections: Int = 0,
    val gattHintCounts: Map<String, Int> = emptyMap(),
    val kisaIdIntervalStats: List<KisaIdIntervalStats> = emptyList(),
    val followStateTransitions: Int = 0,
    val followMeasuringTotalMs: Long = 0L,
    val networkOnlineTransitions: Int = 0,
    val networkOfflineTransitions: Int = 0,
    val batteryStartPercent: Int? = null,
    val batteryEndPercent: Int? = null,
    val batteryChargingSeen: Boolean = false,
    // Faz 12 G3(e) GATT sure dagilimi
    val gattDurationStatsCount: Int = 0,
    val gattMinDurationMs: Long? = null,
    val gattMedDurationMs: Long? = null,
    val gattMaxDurationMs: Long? = null,
    val gattFailureReasons: Map<String, Int> = emptyMap(),
    // Faz 12 G6 guc kademesi sure dagilimi (ms) + G10 sunucu ayarli mi
    val powerTierDurationsMs: Map<String, Long> = emptyMap(),
    val serverConfigured: Boolean = true,
    // Faz 12.1 G8(b) ilk acilis adimlari + G2 yeniden baslatma sayaci + G5 surec bloklari/pil/not
    val onboardingSteps: List<String> = emptyList(),
    val sosRestartCount: Int = 0,
    val batteryOptIntentStatus: String = "basilmadi",
    val processBlocks: List<String> = emptyList(),
    val userNote: String = "",
    val sosScanPolicyCode: String = "P0",
    // Faz 13 G4(d)(e) + G5(nflTest)
    val sessionRole: String = "",
    val sessionRangeMeters: String = "",
    val isNeverForLocationVariant: Boolean = false,
    val scanStartedWithoutLocationPerm: Boolean = false,
    val previousProcessHintLine: String = "",
    // Faz 13 G6 yükleme öz-teşhis metrikleri
    val outboxPendingCount: Int = 0,
    val outboxOldestAgeSec: Long? = null,
    val lastReconnectUploadDelayMs: Long? = null,
    val reconnectDelayExceededReason: String? = null,
    val uploadFailureReasonCounts: Map<String, Int> = emptyMap(),
    // Faz 14 G8 aktarım (relay) metrikleri
    val carrierBeaconDurationMs: Long = 0L,
    val carrierBeaconStopReasons: Map<String, Int> = emptyMap(),
    val carrierSeenCountsByHash: Map<String, Int> = emptyMap(),
    val relaySessionsTotal: Int = 0,
    val relaySessionsSuccess: Int = 0,
    val relayFailureReasons: Map<String, Int> = emptyMap(),
    val relaySessionMinDurationMs: Long? = null,
    val relaySessionMedDurationMs: Long? = null,
    val relaySessionMaxDurationMs: Long? = null,
    val relayedRecordsReceived: Int = 0,
    val relayedHopDistribution: Map<String, Int> = emptyMap(),
    val relayLatencyMinMs: Long? = null,
    val relayLatencyMedMs: Long? = null,
    val relayLatencyMaxMs: Long? = null,
    val relayedByCarrierHash: Map<String, Int> = emptyMap(),
    val relayDirectMergeCount: Int = 0,
    // Faz 14.1 G1 debug yayin gucu raporlamasi
    val lastAdvTxPower: String = "NA",
    val lastCarrierTxPower: String = "NA",
    // Faz 14.3 B3 aktif depo arka ucu
    val storeBackendLabel: String = "NA",
    // Faz 14.4 M4/M5/M9 teshis ve zaman cipasi
    val buildInfoLine: String = "NA",
    val anchorEpochMs: Long? = null,
    val anchorMonotonicMs: Long? = null,
    val lastExitInfoLine: String = "NA",
    val lastCrashLine: String = "NA",
    val gattServerServicesAdded: Int = 0,
    val gattServerConnections: Int = 0,
    val gattServerReads: Int = 0,
    // Faz 14.5 seans izolasyonu ve genisletilmis GATT sunucu sayaclari
    val sessionId: String = "",
    val gattServerDisconnects: Int = 0,
    val gattServerSyncReads: Int = 0,
    val gattServerSyncWrites: Int = 0,
    // Çoklu atlama tanılama sayacları (yalnızca debug raporu, kullanıcı UI'ına yansımaz)
    val relayHopForwardCounts: Map<String, Int> = emptyMap(),
    val relayHopDropReasons: Map<String, Int> = emptyMap()
) {
    fun formatText(): String {
        val tiers = when {
            powerTierDurationsMs.isNotEmpty() -> powerTierDurationsMs.entries.joinToString(", ") { (k, ms) ->
                val cnt = powerTierCounts[k] ?: 1
                "$k=$cnt (${ms}ms)"
            }
            powerTierCounts.isEmpty() -> "yok"
            else -> powerTierCounts.entries.joinToString(", ") { "${it.key}=${it.value}" }
        }
        val advModes = if (advModesObserved.isEmpty()) "yok" else advModesObserved.joinToString(" -> ")
        val scanModes = if (scanModesObserved.isEmpty()) "yok" else scanModesObserved.joinToString(" -> ")
        val gattHints = if (gattHintCounts.isEmpty()) "yok" else gattHintCounts.entries.joinToString(", ") { "${it.key}=${it.value}" }
        val intervalLine = if (kisaIdIntervalStats.isEmpty()) {
            "yok"
        } else {
            kisaIdIntervalStats.joinToString("; ") { st ->
                "${st.kisaIdHex.take(6)}(n=${st.sampleCount}, med=${st.medianIntervalMs ?: "NA"}, p90=${st.p90IntervalMs ?: "NA"}, maxGap=${st.longestSilenceMs})"
            }
        }
        return buildString {
            appendLine("=== CANBAGI SEANS OZETI ===")
            if (sessionId.isNotBlank()) {
                appendLine("Seans ID: $sessionId")
            }
            if (buildInfoLine != "NA" && buildInfoLine.isNotBlank()) {
                appendLine("Derleme: $buildInfoLine")
            }
            if (anchorEpochMs != null && anchorMonotonicMs != null) {
                appendLine("Zaman cipasi: epoch_ms=$anchorEpochMs, monotonic_ms=$anchorMonotonicMs")
            }
            if (sessionRole.isNotBlank()) {
                appendLine("Rol: ${sessionRole.trim()}")
            }
            if (sessionRangeMeters.isNotBlank()) {
                appendLine("Test araligi (m): ${sessionRangeMeters.trim()}")
            }
            if (userNote.isNotBlank()) {
                appendLine("Olcum notu: ${userNote.trim()}")
            }
            appendLine("Toplam olay: $totalEvents")
            appendLine("Yayin suresi (ms): $advDurationMs")
            appendLine("Yayin modlari: $advModes (gecis=$advModeTransitions)")
            appendLine("Tarama modlari: $scanModes (profil_gecisi=$scanProfileTransitions)")
            appendLine("ScanRestartGuard red sayaci: $scanGuardRejections")
            appendLine("Toplam yakalama: $totalCaptures")
            appendLine("En uzun sessizlik (ms): $longestSilenceMs")
            appendLine("kisa_id aralik istatistikleri (ortanca/P90/sessizlik ms): $intervalLine")
            appendLine("Ortalama RSSI (dBm): ${avgRssiDbm ?: "NA"}")
            appendLine("GATT: $gattSuccesses/$gattAttempts (%$gattSuccessPercent), hata133=$gattErr133Count")
            appendLine("GATT sure dagilimi (ms): n=$gattDurationStatsCount, min=${gattMinDurationMs ?: "NA"}, med=${gattMedDurationMs ?: "NA"}, max=${gattMaxDurationMs ?: "NA"}")
            if (gattFailureReasons.isNotEmpty()) {
                appendLine("GATT hata nedenleri: ${gattFailureReasons.entries.joinToString(", ") { "${it.key}=${it.value}" }}")
            }
            appendLine("GATT ipucu kurallari: $gattHints")
            appendLine("Ara durum gecisleri: $followStateTransitions, Olculuyor toplam (ms): $followMeasuringTotalMs")
            appendLine("Ag gecisleri: online=$networkOnlineTransitions, offline=$networkOfflineTransitions")
            appendLine("Pil serisi (%): baslangic=${batteryStartPercent ?: "NA"}, bitis=${batteryEndPercent ?: "NA"}, sarj=$batteryChargingSeen")
            val uploadLine = if (!serverConfigured) {
                "Yukleme: sunucu ayarli degil"
            } else {
                "Yukleme: basarili=$uploadSuccessCount, hatali=$uploadFailureCount"
            }
            appendLine(uploadLine)
            appendLine("Outbox durumu: bekleyen=$outboxPendingCount, en_eski_yas_sn=${outboxOldestAgeSec ?: "NA"}")
            if (lastReconnectUploadDelayMs != null) {
                val slowSuffix = if (!reconnectDelayExceededReason.isNullOrBlank()) " (neden=$reconnectDelayExceededReason)" else ""
                appendLine("Ag donusu yukleme gecikmesi (ms): $lastReconnectUploadDelayMs$slowSuffix")
            }
            if (uploadFailureReasonCounts.isNotEmpty()) {
                appendLine("Yukleme hata nedenleri: ${uploadFailureReasonCounts.entries.joinToString(", ") { "${it.key}=${it.value}" }}")
            }
            appendLine("Surec baslatma: $processRestartCount")
            appendLine("Depo: $storeBackendLabel")
            appendLine("Son cikis (ExitInfo): $lastExitInfoLine")
            appendLine("Son cokme (Crash): $lastCrashLine")
            appendLine("GATT sunucu olaylari: servis=$gattServerServicesAdded, baglanti=$gattServerConnections, okuma=$gattServerReads, kopma=$gattServerDisconnects, sync_okuma=$gattServerSyncReads, sync_yazma=$gattServerSyncWrites")
            appendLine("Pil ayari intent: $batteryOptIntentStatus")
            if (batteryOptIntentStatus != "acildi") {
                appendLine("Pil muafiyeti uyarisi: Pil ayari acilmadi; pil muafiyetli uzun seans icin gecersiz uyarisi")
            }
            appendLine("Yayin yeniden baslatma (ayni cagri): $sosRestartCount")
            appendLine("Sos aktif tarama politikasi: $sosScanPolicyCode")
            val variantLine = if (isNeverForLocationVariant) {
                "Varyant (neverForLocation): nflTest (konumsuz_tarama=$scanStartedWithoutLocationPerm)"
            } else {
                "Varyant (neverForLocation): standard"
            }
            appendLine(variantLine)
            if (previousProcessHintLine.isNotBlank()) {
                appendLine("Onceki surec ipucu: $previousProcessHintLine")
            }
            appendLine("Guc kademesi dagilimi: $tiers")
            if (onboardingSteps.isNotEmpty()) {
                appendLine("Ilk acilis akisi: ${onboardingSteps.joinToString(" -> ")}")
            }
            val stopReasonStr = if (carrierBeaconStopReasons.isEmpty()) "yok" else carrierBeaconStopReasons.entries.joinToString(", ") { "${it.key}=${it.value}" }
            val seenHashStr = if (carrierSeenCountsByHash.isEmpty()) "yok" else carrierSeenCountsByHash.entries.joinToString(", ") { "${it.key}=${it.value}" }
            val relayFailStr = if (relayFailureReasons.isEmpty()) "yok" else relayFailureReasons.entries.joinToString(", ") { "${it.key}=${it.value}" }
            val hopDistStr = if (relayedHopDistribution.isEmpty()) "yok" else relayedHopDistribution.entries.joinToString(", ") { "${it.key}=${it.value}" }
            val byCarrierStr = if (relayedByCarrierHash.isEmpty()) "yok" else relayedByCarrierHash.entries.joinToString(", ") { "${it.key}=${it.value}" }
            appendLine("Tasiyici yayini: sure=${carrierBeaconDurationMs}ms, durma_nedenleri=[$stopReasonStr]")
            appendLine("Tasiyici varlik algilanma (4-hex): $seenHashStr")
            appendLine("Relay oturumlari: basarili=$relaySessionsSuccess/$relaySessionsTotal, sure_ms=(min=${relaySessionMinDurationMs ?: "NA"}, med=${relaySessionMedDurationMs ?: "NA"}, max=${relaySessionMaxDurationMs ?: "NA"}), hatalar=[$relayFailStr]")
            appendLine("Aktarilan kayitlar: toplam=$relayedRecordsReceived, hop=[$hopDistStr], tasiyici=[$byCarrierStr]")
            appendLine("Aktarim gecikmesi (ms): min=${relayLatencyMinMs ?: "NA"}, med=${relayLatencyMedMs ?: "NA"}, max=${relayLatencyMaxMs ?: "NA"}")
            appendLine("Dogrudan-aktarilan birlesme: $relayDirectMergeCount")
            if (relayHopForwardCounts.isNotEmpty() || relayHopDropReasons.isNotEmpty()) {
                val fwdStr = if (relayHopForwardCounts.isEmpty()) "yok" else relayHopForwardCounts.entries.joinToString(", ") { "${it.key}=${it.value}" }
                val drpStr = if (relayHopDropReasons.isEmpty()) "yok" else relayHopDropReasons.entries.joinToString(", ") { "${it.key}=${it.value}" }
                appendLine("Coklu atlama tanilama: ileri=[$fwdStr], dusurulen=[$drpStr]")
            }
            appendLine("Yayin gucu (tx_power): sos=$lastAdvTxPower, tasiyici=$lastCarrierTxPower")
            if (processBlocks.isNotEmpty()) {
                appendLine("SUREC BLOKLARI: ${processBlocks.joinToString(" | ")}")
            }
        }
    }
}

/**
 * Faz 9 C2 — Debug/test derlemelerinde etkin, 5 MB halka tamponlu (ring buffer) seans kaydedici.
 * - Kişisel veri ve koordinat ASLA yazmaz (koordinat anahtarları ve ondalık enlem/boylam değerleri reddedilir/maskelenir).
 * - kisa_id en fazla 6 hex karaktere kısaltılır.
 * - Tek satır JSONL formatı kullanır.
 */
class SessionRecorder(
    private val logFile: File,
    private val enabled: Boolean,
    val maxBytes: Long = DEFAULT_MAX_BYTES
) {
    private val lock = Any()

    fun record(event: SessionEvent) {
        if (!enabled) return
        val line = formatJsonLine(event) + "\n"
        synchronized(lock) {
            logFile.parentFile?.mkdirs()
            val lineBytes = line.toByteArray(Charsets.UTF_8)
            val existing = if (logFile.exists()) logFile.readBytes() else ByteArray(0)
            val combined = ByteArray(existing.size + lineBytes.size)
            System.arraycopy(existing, 0, combined, 0, existing.size)
            System.arraycopy(lineBytes, 0, combined, existing.size, lineBytes.size)

            if (combined.size <= maxBytes) {
                logFile.writeBytes(combined)
            } else {
                // En eski tam satırları baştan atarak maxBytes sınırının içinde kal
                val targetDrop = combined.size - maxBytes.toInt()
                var cutIdx = targetDrop
                while (cutIdx < combined.size && combined[cutIdx] != '\n'.code.toByte()) {
                    cutIdx++
                }
                val start = if (cutIdx < combined.size) cutIdx + 1 else (combined.size - maxBytes.toInt()).coerceAtLeast(0)
                val trimmed = if (start < combined.size) combined.copyOfRange(start, combined.size) else ByteArray(0)
                logFile.writeBytes(trimmed)
            }
        }
    }

    fun record(monotonicMs: Long, type: SessionEventType, vararg pairs: Pair<String, Any?>) {
        val map = linkedMapOf<String, String>()
        for ((k, v) in pairs) {
            if (v != null) map[k] = v.toString()
        }
        record(SessionEvent(monotonicMs, type, map))
    }

    fun readRawLines(): List<String> = synchronized(lock) {
        if (!logFile.exists()) emptyList()
        else logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
    }

    fun currentSizeBytes(): Long = synchronized(lock) {
        if (logFile.exists()) logFile.length() else 0L
    }

    fun clear() = synchronized(lock) {
        if (logFile.exists()) logFile.writeText("", Charsets.UTF_8)
    }

    fun computeSummary(
        externalIntervalStats: List<KisaIdIntervalStats> = emptyList(),
        externalTierDurationsMs: Map<com.canbagi.core.PowerTier, Long> = emptyMap(),
        serverConfigured: Boolean = true,
        userNote: String = "",
        sosScanPolicyCode: String = "P0",
        sessionRole: String = "",
        sessionRangeMeters: String = "",
        isNeverForLocationVariant: Boolean = false,
        scanStartedWithoutLocationPerm: Boolean = false,
        previousProcessHintLine: String = "",
        outboxPendingCount: Int = 0,
        outboxOldestAgeSec: Long? = null,
        configuredSosTxPower: String = "NA",
        configuredCarrierTxPower: String = "NA",
        configuredStoreBackend: String = "NA",
        buildInfoLine: String = "NA",
        anchorEpochMs: Long? = null,
        anchorMonotonicMs: Long? = null,
        lastExitInfoLine: String = "NA",
        lastCrashLine: String = "NA",
        referenceNowMs: Long? = null
    ): SessionSummary {
        val rawLines = readRawLines()
        val lastSessionStartIdx = rawLines.indexOfLast { it.contains("\"ev\":\"${SessionEventType.SESSION_START.name}\"") }
        val lines = if (lastSessionStartIdx >= 0) rawLines.subList(lastSessionStartIdx, rawLines.size) else rawLines
        var sessionId = ""
        var advStartMs: Long? = null
        var advDurationMs = 0L
        var lastEventMs: Long = 0L
        var totalCaptures = 0
        var lastCaptureMs: Long? = null
        var longestSilenceMs = 0L
        val rssiValues = mutableListOf<Int>()
        var gattAttempts = 0
        var gattSuccesses = 0
        var gattErr133 = 0
        var uploadOk = 0
        var uploadFail = 0
        var restarts = 0
        val tiers = LinkedHashMap<String, Int>()
        val advModesObserved = mutableListOf<String>()
        var advModeTransitions = 0
        val scanModesObserved = mutableListOf<String>()
        var scanProfileTransitions = 0
        var scanGuardRejections = 0
        val gattHintCounts = LinkedHashMap<String, Int>()
        val eventIntervalTracker = KisaIdIntervalTracker()
        var followStateTransitions = 0
        var followMeasuringTotalMs = 0L
        var networkOnlineTransitions = 0
        var networkOfflineTransitions = 0
        var batteryStartPercent: Int? = null
        var batteryEndPercent: Int? = null
        var batteryChargingSeen = false
        val gattDurationsMs = mutableListOf<Long>()
        val gattFailureReasons = LinkedHashMap<String, Int>()
        val onboardingSteps = mutableListOf<String>()
        var sosRestartCount = 0
        var batteryOptStatus = "basilmadi"
        val processBlocks = mutableListOf<String>()
        var curBlockEvents = 0
        var curBlockCaptures = 0
        var curBlockAdvMs = 0L
        var curBlockAdvStart: Long? = null
        val uploadFailureReasons = LinkedHashMap<String, Int>()
        var lastReconnectDelayMs: Long? = null
        var lastSlowReason: String? = null
        var carrierStartMs: Long? = null
        var carrierDurationMs = 0L
        val carrierStopReasons = LinkedHashMap<String, Int>()
        val carrierSeenByHash = LinkedHashMap<String, Int>()
        var relaySessionsTotal = 0
        var relaySessionsSuccess = 0
        val relayFailureReasons = LinkedHashMap<String, Int>()
        val relayDurationsMs = mutableListOf<Long>()
        var relayedRecordsReceived = 0
        val relayedHopDist = LinkedHashMap<String, Int>()
        val relayLatenciesMs = mutableListOf<Long>()
        val relayedByCarrier = LinkedHashMap<String, Int>()
        var relayDirectMergeCount = 0
        var lastAdvTxPower = configuredSosTxPower
        var lastCarrierTxPower = configuredCarrierTxPower
        var storeBackendLabel = configuredStoreBackend
        var gattSrvServices = 0
        var gattSrvConns = 0
        var gattSrvReads = 0
        var gattSrvDisconnects = 0
        var gattSrvSyncReads = 0
        var gattSrvSyncWrites = 0
        val relayHopForwardCounts = LinkedHashMap<String, Int>()
        val relayHopDropReasons = LinkedHashMap<String, Int>()

        fun closeCurrentBlockIfAny() {
            if (restarts > 0 || curBlockEvents > 0) {
                val idx = processBlocks.size + 1
                processBlocks.add("Surec #$idx(events=$curBlockEvents, yakalama=$curBlockCaptures, yayin=${curBlockAdvMs}ms)")
            }
            curBlockEvents = 0
            curBlockCaptures = 0
            curBlockAdvMs = 0L
            curBlockAdvStart = null
        }

        for (line in lines) {
            val tMs = extractLongField(line, "tMs") ?: continue
            if (tMs > lastEventMs) lastEventMs = tMs
            val ev = extractStringField(line, "ev") ?: continue
            if (ev == SessionEventType.APP_PROCESS_START.name && (restarts > 0 || curBlockEvents > 0)) {
                closeCurrentBlockIfAny()
            }
            curBlockEvents++
            when (ev) {
                SessionEventType.SESSION_START.name -> {
                    extractStringField(line, "session_id")?.takeIf { it.isNotBlank() }?.let { sessionId = it }
                }
                SessionEventType.APP_PROCESS_START.name -> {
                    restarts++
                    extractStringField(line, "store_backend")?.takeIf { it.isNotBlank() }?.let { storeBackendLabel = it }
                }
                SessionEventType.ADV_START.name -> {
                    if (advStartMs == null) advStartMs = tMs
                    if (curBlockAdvStart == null) curBlockAdvStart = tMs
                    val mode = extractStringField(line, "adv_mode") ?: extractStringField(line, "mode")
                    if (!mode.isNullOrBlank()) advModesObserved.add(mode)
                    extractStringField(line, "tx_power")?.takeIf { it.isNotBlank() }?.let { lastAdvTxPower = it }
                    extractStringField(line, "carrier_tx_power")?.takeIf { it.isNotBlank() }?.let { lastCarrierTxPower = it }
                }
                SessionEventType.ADV_MODE_CHANGE.name -> {
                    advModeTransitions++
                    val mode = extractStringField(line, "adv_mode") ?: extractStringField(line, "mode")
                    if (!mode.isNullOrBlank()) advModesObserved.add(mode)
                }
                SessionEventType.ADV_STOP.name -> {
                    val s = advStartMs
                    if (s != null && tMs >= s) {
                        advDurationMs += (tMs - s)
                    }
                    advStartMs = null
                    val cs = curBlockAdvStart
                    if (cs != null && tMs >= cs) curBlockAdvMs += (tMs - cs)
                    curBlockAdvStart = null
                }
                SessionEventType.SCAN_START.name -> {
                    val mode = extractStringField(line, "mode")
                    val profile = extractStringField(line, "profile")
                    val label = listOfNotNull(mode, profile).joinToString("/")
                    if (label.isNotBlank()) scanModesObserved.add(label)
                }
                SessionEventType.SCAN_PROFILE_CHANGE.name -> scanProfileTransitions++
                SessionEventType.SCAN_GUARD_RATE_LIMITED.name -> scanGuardRejections++
                SessionEventType.BEACON_CAPTURED.name -> {
                    totalCaptures++
                    curBlockCaptures++
                    val prev = lastCaptureMs
                    if (prev != null && tMs >= prev) {
                        val gap = tMs - prev
                        if (gap > longestSilenceMs) longestSilenceMs = gap
                    }
                    lastCaptureMs = tMs
                    extractStringField(line, "rssi")?.toIntOrNull()?.let { rssiValues.add(it) }
                    extractStringField(line, "kisa_id")?.take(6)?.let { kisa ->
                        if (kisa.isNotBlank()) eventIntervalTracker.recordSample(kisa, tMs)
                    }
                }
                SessionEventType.GATT_ATTEMPT.name -> {
                    gattAttempts++
                    extractStringField(line, "hints")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { hint ->
                        gattHintCounts[hint] = (gattHintCounts[hint] ?: 0) + 1
                    }
                }
                SessionEventType.GATT_SUCCESS.name -> {
                    gattSuccesses++
                    extractStringField(line, "duration_ms")?.toLongOrNull()?.let { gattDurationsMs.add(it) }
                }
                SessionEventType.GATT_ERROR.name -> {
                    if (extractStringField(line, "code") == "133" || line.contains("133")) {
                        gattErr133++
                    }
                    extractStringField(line, "duration_ms")?.toLongOrNull()?.let { gattDurationsMs.add(it) }
                    val reason = extractStringField(line, "reason") ?: extractStringField(line, "err")
                    if (!reason.isNullOrBlank()) {
                        gattFailureReasons[reason] = (gattFailureReasons[reason] ?: 0) + 1
                    }
                }
                SessionEventType.UPLOAD_ATTEMPT.name -> {
                    val delayStr = extractStringField(line, "reconnect_delay_ms")
                    delayStr?.toLongOrNull()?.let { d ->
                        lastReconnectDelayMs = d
                        lastSlowReason = extractStringField(line, "slow_reason")?.takeIf { it.isNotBlank() }
                    } ?: run {
                        extractStringField(line, "slow_reason")?.takeIf { it.isNotBlank() }?.let { r ->
                            lastSlowReason = r
                        }
                    }
                }
                SessionEventType.UPLOAD_RESULT.name -> {
                    if (extractStringField(line, "ok") == "true") {
                        uploadOk++
                    } else {
                        uploadFail++
                        val code = extractStringField(line, "reason_code")
                            ?: extractStringField(line, "reason")
                            ?: "OTHER"
                        uploadFailureReasons[code] = (uploadFailureReasons[code] ?: 0) + 1
                    }
                }
                SessionEventType.POWER_TIER.name,
                SessionEventType.POWER_TIER_CHANGE.name -> {
                    val tier = extractStringField(line, "tier") ?: extractStringField(line, "to") ?: "UNKNOWN"
                    tiers[tier] = (tiers[tier] ?: 0) + 1
                }
                SessionEventType.FOLLOW_STATE_TRANSITION.name -> followStateTransitions++
                SessionEventType.FOLLOW_SESSION.name -> {
                    extractStringField(line, "measuring_ms")?.toLongOrNull()?.let { ms ->
                        if (ms > 0L) followMeasuringTotalMs += ms
                    }
                }
                SessionEventType.NETWORK_STATE.name -> {
                    when (extractStringField(line, "online")) {
                        "true" -> networkOnlineTransitions++
                        "false" -> networkOfflineTransitions++
                    }
                }
                SessionEventType.BATTERY_PCT.name -> {
                    extractStringField(line, "pct")?.toIntOrNull()?.let { pct ->
                        if (batteryStartPercent == null) batteryStartPercent = pct
                        batteryEndPercent = pct
                    }
                    if (extractStringField(line, "charging") == "true") {
                        batteryChargingSeen = true
                    }
                }
                SessionEventType.CARRIER_BEACON_START.name -> {
                    if (carrierStartMs == null) carrierStartMs = tMs
                    extractStringField(line, "tx_power")?.takeIf { it.isNotBlank() }?.let { lastCarrierTxPower = it }
                }
                SessionEventType.CARRIER_BEACON_STOP.name -> {
                    val s = carrierStartMs
                    if (s != null && tMs >= s) carrierDurationMs += (tMs - s)
                    carrierStartMs = null
                    val r = extractStringField(line, "reason") ?: "OTHER"
                    carrierStopReasons[r] = (carrierStopReasons[r] ?: 0) + 1
                }
                SessionEventType.RELAY_CARRIER_SEEN.name -> {
                    val h = extractStringField(line, "carrier")?.take(4)
                    if (!h.isNullOrBlank()) carrierSeenByHash[h] = (carrierSeenByHash[h] ?: 0) + 1
                }
                SessionEventType.RELAY_SESSION_START.name -> relaySessionsTotal++
                SessionEventType.RELAY_SESSION_END.name -> {
                    if (extractStringField(line, "ok") == "true") relaySessionsSuccess++
                    else {
                        val err = extractStringField(line, "err") ?: "ERR"
                        relayFailureReasons[err] = (relayFailureReasons[err] ?: 0) + 1
                    }
                    extractStringField(line, "duration_ms")?.toLongOrNull()?.let { relayDurationsMs.add(it) }
                }
                SessionEventType.RELAY_RECORD_RECEIVED.name -> {
                    relayedRecordsReceived++
                    val hop = extractStringField(line, "hop") ?: "1"
                    val hopKey = "hop$hop"
                    relayedHopDist[hopKey] = (relayedHopDist[hopKey] ?: 0) + 1
                    extractStringField(line, "carrier")?.take(4)?.let { h ->
                        if (h.isNotBlank()) relayedByCarrier[h] = (relayedByCarrier[h] ?: 0) + 1
                    }
                    extractStringField(line, "latency_ms")?.toLongOrNull()?.let { relayLatenciesMs.add(it) }
                }
                SessionEventType.RELAY_DIRECT_MERGE.name -> relayDirectMergeCount++
                SessionEventType.RELAY_HOP_FORWARD.name -> {
                    val hop = extractStringField(line, "hop") ?: "1"
                    val hopKey = "hop$hop"
                    relayHopForwardCounts[hopKey] = (relayHopForwardCounts[hopKey] ?: 0) + 1
                }
                SessionEventType.RELAY_HOP_DROP.name -> {
                    val reason = extractStringField(line, "reason") ?: "other"
                    relayHopDropReasons[reason] = (relayHopDropReasons[reason] ?: 0) + 1
                }
                SessionEventType.GATT_SERVER_EVENT.name -> {
                    when (extractStringField(line, "op")) {
                        "service_added" -> gattSrvServices++
                        "connected" -> gattSrvConns++
                        "disconnected" -> gattSrvDisconnects++
                        "read" -> gattSrvReads++
                        "sync_read" -> gattSrvSyncReads++
                        "sync_write" -> gattSrvSyncWrites++
                    }
                }
                SessionEventType.PREREQ_CHANGE.name -> {
                    extractStringField(line, "step")?.takeIf { it.isNotBlank() }?.let { step ->
                        onboardingSteps.add("$step@${tMs}ms")
                    }
                }
                SessionEventType.SOS_LIFECYCLE.name -> {
                    val act = extractStringField(line, "action")
                    if (act == "restart_same_id" || act == "restart_broadcast") {
                        sosRestartCount++
                    }
                }
                SessionEventType.BATTERY_OPT_INTENT.name -> {
                    batteryOptStatus = if (extractStringField(line, "opened") == "true") "acildi" else "acilamadi"
                }
            }
        }
        val effectiveEndMs = maxOf(lastEventMs, referenceNowMs ?: 0L)
        val openAdvStart = advStartMs
        if (openAdvStart != null && effectiveEndMs >= openAdvStart) {
            advDurationMs += (effectiveEndMs - openAdvStart)
        }
        val openCurBlockAdv = curBlockAdvStart
        if (openCurBlockAdv != null && effectiveEndMs >= openCurBlockAdv) {
            curBlockAdvMs += (effectiveEndMs - openCurBlockAdv)
        }
        val openCarrierStart = carrierStartMs
        if (openCarrierStart != null && effectiveEndMs >= openCarrierStart) {
            carrierDurationMs += (effectiveEndMs - openCarrierStart)
        }
        closeCurrentBlockIfAny()

        val avgRssi = if (rssiValues.isEmpty()) null else rssiValues.average().roundToInt()
        val gattPct = if (gattAttempts == 0) 0 else ((gattSuccesses * 100.0) / gattAttempts).roundToInt()
        val resolvedStats = if (externalIntervalStats.isNotEmpty()) externalIntervalStats else eventIntervalTracker.allStats()
        val sortedGattDur = gattDurationsMs.sorted()
        val gattMinDur = sortedGattDur.firstOrNull()
        val gattMaxDur = sortedGattDur.lastOrNull()
        val gattMedDur = if (sortedGattDur.isEmpty()) null else {
            val mid = sortedGattDur.size / 2
            if (sortedGattDur.size % 2 == 1) sortedGattDur[mid] else (sortedGattDur[mid - 1] + sortedGattDur[mid]) / 2L
        }
        fun medianOfLongs(sorted: List<Long>): Long? = if (sorted.isEmpty()) null else {
            val mid = sorted.size / 2
            if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2L
        }
        val sortedRelayDur = relayDurationsMs.sorted()
        val sortedRelayLat = relayLatenciesMs.sorted()

        return SessionSummary(
            totalEvents = lines.size,
            advDurationMs = advDurationMs,
            totalCaptures = totalCaptures,
            longestSilenceMs = longestSilenceMs,
            avgRssiDbm = avgRssi,
            gattAttempts = gattAttempts,
            gattSuccesses = gattSuccesses,
            gattSuccessPercent = gattPct,
            gattErr133Count = gattErr133,
            uploadSuccessCount = uploadOk,
            uploadFailureCount = uploadFail,
            processRestartCount = restarts,
            powerTierCounts = tiers,
            advModesObserved = compressConsecutive(advModesObserved),
            advModeTransitions = advModeTransitions,
            scanModesObserved = compressConsecutive(scanModesObserved),
            scanProfileTransitions = scanProfileTransitions,
            scanGuardRejections = scanGuardRejections,
            gattHintCounts = gattHintCounts,
            kisaIdIntervalStats = resolvedStats,
            followStateTransitions = followStateTransitions,
            followMeasuringTotalMs = followMeasuringTotalMs,
            networkOnlineTransitions = networkOnlineTransitions,
            networkOfflineTransitions = networkOfflineTransitions,
            batteryStartPercent = batteryStartPercent,
            batteryEndPercent = batteryEndPercent,
            batteryChargingSeen = batteryChargingSeen,
            gattDurationStatsCount = sortedGattDur.size,
            gattMinDurationMs = gattMinDur,
            gattMedDurationMs = gattMedDur,
            gattMaxDurationMs = gattMaxDur,
            gattFailureReasons = gattFailureReasons,
            powerTierDurationsMs = externalTierDurationsMs.entries.associate { it.key.name to it.value },
            serverConfigured = serverConfigured,
            onboardingSteps = onboardingSteps,
            sosRestartCount = sosRestartCount,
            batteryOptIntentStatus = batteryOptStatus,
            processBlocks = if (restarts >= 2) processBlocks else emptyList(),
            userNote = userNote,
            sosScanPolicyCode = sosScanPolicyCode,
            sessionRole = sessionRole,
            sessionRangeMeters = sessionRangeMeters,
            isNeverForLocationVariant = isNeverForLocationVariant,
            scanStartedWithoutLocationPerm = scanStartedWithoutLocationPerm,
            previousProcessHintLine = previousProcessHintLine,
            outboxPendingCount = outboxPendingCount,
            outboxOldestAgeSec = outboxOldestAgeSec,
            lastReconnectUploadDelayMs = lastReconnectDelayMs,
            reconnectDelayExceededReason = lastSlowReason,
            uploadFailureReasonCounts = uploadFailureReasons,
            carrierBeaconDurationMs = carrierDurationMs,
            carrierBeaconStopReasons = carrierStopReasons,
            carrierSeenCountsByHash = carrierSeenByHash,
            relaySessionsTotal = relaySessionsTotal,
            relaySessionsSuccess = relaySessionsSuccess,
            relayFailureReasons = relayFailureReasons,
            relaySessionMinDurationMs = sortedRelayDur.firstOrNull(),
            relaySessionMedDurationMs = medianOfLongs(sortedRelayDur),
            relaySessionMaxDurationMs = sortedRelayDur.lastOrNull(),
            relayedRecordsReceived = relayedRecordsReceived,
            relayedHopDistribution = relayedHopDist,
            relayLatencyMinMs = sortedRelayLat.firstOrNull(),
            relayLatencyMedMs = medianOfLongs(sortedRelayLat),
            relayLatencyMaxMs = sortedRelayLat.lastOrNull(),
            relayedByCarrierHash = relayedByCarrier,
            relayDirectMergeCount = relayDirectMergeCount,
            lastAdvTxPower = lastAdvTxPower,
            lastCarrierTxPower = lastCarrierTxPower,
            storeBackendLabel = storeBackendLabel,
            buildInfoLine = buildInfoLine,
            anchorEpochMs = anchorEpochMs,
            anchorMonotonicMs = anchorMonotonicMs,
            lastExitInfoLine = lastExitInfoLine,
            lastCrashLine = lastCrashLine,
            gattServerServicesAdded = gattSrvServices,
            gattServerConnections = gattSrvConns,
            gattServerReads = gattSrvReads,
            sessionId = sessionId,
            gattServerDisconnects = gattSrvDisconnects,
            gattServerSyncReads = gattSrvSyncReads,
            gattServerSyncWrites = gattSrvSyncWrites,
            relayHopForwardCounts = relayHopForwardCounts,
            relayHopDropReasons = relayHopDropReasons
        )
    }

    /**
     * Faz 9 C3 + Faz 9.5 G9(a) + Faz 11 G10 — Özet üstte, sağlık/hata teşhis bloğu ve olay kayıtları altta tek .txt dosyası üretir.
     */
    fun exportReportTxt(
        targetFile: File,
        deviceCapabilityBlock: String,
        diagnosticsBlock: String = "",
        externalIntervalStats: List<KisaIdIntervalStats> = emptyList(),
        rawRadioLines: List<String> = emptyList(),
        experimentTableText: String = "",
        externalTierDurationsMs: Map<com.canbagi.core.PowerTier, Long> = emptyMap(),
        serverConfigured: Boolean = true,
        userNote: String = "",
        sosScanPolicyCode: String = "P0",
        sessionRole: String = "",
        sessionRangeMeters: String = "",
        isNeverForLocationVariant: Boolean = false,
        scanStartedWithoutLocationPerm: Boolean = false,
        previousProcessHintLine: String = "",
        outboxPendingCount: Int = 0,
        outboxOldestAgeSec: Long? = null,
        advExperimentTableText: String = "",
        configuredSosTxPower: String = "NA",
        configuredCarrierTxPower: String = "NA",
        configuredStoreBackend: String = "NA",
        buildInfoLine: String = "NA",
        anchorEpochMs: Long? = null,
        anchorMonotonicMs: Long? = null,
        lastExitInfoLine: String = "NA",
        lastCrashLine: String = "NA",
        referenceNowMs: Long? = null
    ): File {
        val summary = computeSummary(
            externalIntervalStats = externalIntervalStats,
            externalTierDurationsMs = externalTierDurationsMs,
            serverConfigured = serverConfigured,
            userNote = userNote,
            sosScanPolicyCode = sosScanPolicyCode,
            sessionRole = sessionRole,
            sessionRangeMeters = sessionRangeMeters,
            isNeverForLocationVariant = isNeverForLocationVariant,
            scanStartedWithoutLocationPerm = scanStartedWithoutLocationPerm,
            previousProcessHintLine = previousProcessHintLine,
            outboxPendingCount = outboxPendingCount,
            outboxOldestAgeSec = outboxOldestAgeSec,
            configuredSosTxPower = configuredSosTxPower,
            configuredCarrierTxPower = configuredCarrierTxPower,
            configuredStoreBackend = configuredStoreBackend,
            buildInfoLine = buildInfoLine,
            anchorEpochMs = anchorEpochMs,
            anchorMonotonicMs = anchorMonotonicMs,
            lastExitInfoLine = lastExitInfoLine,
            lastCrashLine = lastCrashLine,
            referenceNowMs = referenceNowMs
        )
        val lines = readRawLines()
        targetFile.parentFile?.mkdirs()
        val content = buildString {
            appendLine(summary.formatText())
            if (rawRadioLines.isNotEmpty()) {
                appendLine("=== HAM RADYO OLCUMU VE ELEME HUNISI (FAZ 12 G1) ===")
                for (r in rawRadioLines) appendLine(r)
                appendLine()
            }
            if (experimentTableText.isNotBlank()) {
                appendLine(experimentTableText.trim())
                appendLine()
            }
            if (advExperimentTableText.isNotBlank()) {
                appendLine(advExperimentTableText.trim())
                appendLine()
            }
            if (diagnosticsBlock.isNotBlank()) {
                appendLine("=== AYAR SAGLIK VE DAYANIKLILIK RAPORU (FAZ 9.5) ===")
                appendLine(diagnosticsBlock.trim())
                appendLine()
            }
            appendLine("=== CIHAZ VE BLE YETENEKLERI ===")
            appendLine(deviceCapabilityBlock.trim())
            appendLine()
            appendLine("=== OLAY KAYITLARI (JSONL, KOORDINATSIZ) ===")
            for (line in lines) {
                appendLine(line)
            }
        }
        targetFile.writeText(content, Charsets.UTF_8)
        return targetFile
    }

    companion object {
        fun formatDiagnosticsBlock(
            health: DeviceHealthSnapshot,
            manufacturer: String,
            model: String,
            androidRelease: String,
            apiLevel: Int,
            securityPatch: String,
            advertiseFailureCounts: Map<Int, Int>,
            scanFailureCounts: Map<Int, Int>,
            bluetoothOffCount: Int,
            bluetoothOnCount: Int,
            fgsStartCount: Int,
            fgsDestroyCount: Int,
            permissionsSummaryLine: String = ""
        ): String = buildString {
            appendLine("Cihaz: $manufacturer $model | Android $androidRelease (API $apiLevel) | Guvenlik yamasi: $securityPatch")
            if (permissionsSummaryLine.isNotBlank()) {
                appendLine("Izin durumu (ayri): $permissionsSummaryLine")
            }
            appendLine("Pil muafiyeti (ignoringBatteryOpt): ${health.ignoringBatteryOptimizations}")
            appendLine("Arka plan kisiti (isBackgroundRestricted): ${health.isBackgroundRestricted}")
            appendLine("Bekleme kovasi (appStandbyBucket): ${health.standbyBucketLabel()}")
            appendLine("Pil tasarruf modu: ${health.powerSaveMode}")
            appendLine("Konum servisi acik: ${health.locationServiceEnabled} | Konum izni: ${health.hasLocationPermission}")
            appendLine("Bluetooth acik: ${health.bluetoothEnabled} | Ucak modu: ${health.airplaneModeOn} | Bildirim izni: ${health.hasNotificationPermission}")
            appendLine("onStartFailure kodlari: ${if (advertiseFailureCounts.isEmpty()) "yok" else advertiseFailureCounts}")
            appendLine("SCAN_FAILED kodlari: ${if (scanFailureCounts.isEmpty()) "yok" else scanFailureCounts}")
            appendLine("Bluetooth kapanma/acilma sayisi: off=$bluetoothOffCount, on=$bluetoothOnCount")
            appendLine("Koruma Modu servisi baslangic/olum sayisi: start=$fgsStartCount, destroy=$fgsDestroyCount")
        }
        const val DEFAULT_MAX_BYTES: Long = 5L * 1024L * 1024L // 5 MB

        private val FORBIDDEN_COORD_KEYS = setOf(
            "lat", "lon", "lng", "latitude", "longitude", "coord", "coords", "gps", "location"
        )
        private val DECIMAL_COORD_REGEX = Regex("""-?\d{1,2}\.\d{3,}""")

        internal fun sanitizeDetails(raw: Map<String, String>): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for ((k, v) in raw) {
                val lowerKey = k.trim().lowercase()
                if (lowerKey in FORBIDDEN_COORD_KEYS || (lowerKey.contains("lat") && !lowerKey.contains("latency")) || lowerKey.contains("lon")) {
                    continue
                }
                val safeValue = when (lowerKey) {
                    "kisa_id", "kisaid" -> v.take(6)
                    else -> DECIMAL_COORD_REGEX.replace(v, "[REDACTED]")
                }
                out[k] = safeValue
            }
            return out
        }

        internal fun formatJsonLine(event: SessionEvent): String {
            val clean = sanitizeDetails(event.details)
            val dJson = clean.entries.joinToString(",") { (k, v) ->
                "\"${escapeJson(k)}\":\"${escapeJson(v)}\""
            }
            return "{\"tMs\":${event.monotonicMs},\"ev\":\"${event.type.name}\",\"d\":{$dJson}}"
        }

        private fun compressConsecutive(items: List<String>): List<String> {
            val out = ArrayList<String>(items.size)
            for (item in items) {
                if (out.isEmpty() || out.last() != item) out.add(item)
            }
            return out
        }

        private fun escapeJson(s: String): String =
            s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

        private fun extractLongField(line: String, key: String): Long? {
            val m = Regex("\"$key\":(\\d+)").find(line) ?: return null
            return m.groupValues[1].toLongOrNull()
        }

        private fun extractStringField(line: String, key: String): String? {
            val m = Regex("\"$key\":\"([^\"]*)\"").find(line) ?: return null
            return m.groupValues[1]
        }
    }
}

/**
 * Faz 14.3 B5 — Aynı OS süreci içinde Activity yeniden oluşsa bile `APP_PROCESS_START`
 * yalnızca gerçek süreç açılışında bir kez kaydedilir.
 */
object ProcessSessionFlag {
    private val claimed = java.util.concurrent.atomic.AtomicBoolean(false)
    fun claimFirstProcessStart(): Boolean = claimed.compareAndSet(false, true)
    internal fun resetForTest() = claimed.set(false)
}
