package com.canbagi.app.domain

import java.io.File
import kotlin.math.roundToInt

enum class SessionEventType {
    APP_PROCESS_START,
    ADV_START,
    ADV_STOP,
    ADV_FAILURE,
    ADV_MODE_CHANGE,
    SCAN_START,
    SCAN_STOP,
    SCAN_GUARD_RATE_LIMITED,
    SCAN_PROFILE_CHANGE,
    BEACON_CAPTURED,
    GATT_ATTEMPT,
    GATT_SUCCESS,
    GATT_ERROR,
    FULL_PACKET_DECODED,
    STORE_WRITE,
    OUTBOX_COUNT,
    UPLOAD_RESULT,
    POWER_TIER,
    BATTERY_PCT,
    SCREEN_STATE,
    FGS_LIFECYCLE,
    PREREQ_CHANGE,
    FOLLOW_SESSION,
    FOLLOW_STATE_TRANSITION,
    NETWORK_STATE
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
    val powerTierCounts: Map<String, Int>
) {
    fun formatText(): String {
        val tiers = if (powerTierCounts.isEmpty()) "yok" else powerTierCounts.entries.joinToString(", ") { "${it.key}=${it.value}" }
        return buildString {
            appendLine("=== CANBAGI SEANS OZETI ===")
            appendLine("Toplam olay: $totalEvents")
            appendLine("Yayin suresi (ms): $advDurationMs")
            appendLine("Toplam yakalama: $totalCaptures")
            appendLine("En uzun sessizlik (ms): $longestSilenceMs")
            appendLine("Ortalama RSSI (dBm): ${avgRssiDbm ?: "NA"}")
            appendLine("GATT: $gattSuccesses/$gattAttempts (%$gattSuccessPercent), hata133=$gattErr133Count")
            appendLine("Yukleme: basarili=$uploadSuccessCount, hatali=$uploadFailureCount")
            appendLine("Surec baslatma: $processRestartCount")
            appendLine("Guc kademesi dagilimi: $tiers")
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

    fun computeSummary(): SessionSummary {
        val lines = readRawLines()
        var advStartMs: Long? = null
        var advDurationMs = 0L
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

        for (line in lines) {
            val tMs = extractLongField(line, "tMs") ?: continue
            val ev = extractStringField(line, "ev") ?: continue
            when (ev) {
                SessionEventType.APP_PROCESS_START.name -> restarts++
                SessionEventType.ADV_START.name -> if (advStartMs == null) advStartMs = tMs
                SessionEventType.ADV_STOP.name -> {
                    val s = advStartMs
                    if (s != null && tMs >= s) {
                        advDurationMs += (tMs - s)
                    }
                    advStartMs = null
                }
                SessionEventType.BEACON_CAPTURED.name -> {
                    totalCaptures++
                    val prev = lastCaptureMs
                    if (prev != null && tMs >= prev) {
                        val gap = tMs - prev
                        if (gap > longestSilenceMs) longestSilenceMs = gap
                    }
                    lastCaptureMs = tMs
                    extractStringField(line, "rssi")?.toIntOrNull()?.let { rssiValues.add(it) }
                }
                SessionEventType.GATT_ATTEMPT.name -> gattAttempts++
                SessionEventType.GATT_SUCCESS.name -> gattSuccesses++
                SessionEventType.GATT_ERROR.name -> {
                    if (extractStringField(line, "code") == "133" || line.contains("133")) {
                        gattErr133++
                    }
                }
                SessionEventType.UPLOAD_RESULT.name -> {
                    if (extractStringField(line, "ok") == "true") uploadOk++ else uploadFail++
                }
                SessionEventType.POWER_TIER.name -> {
                    val tier = extractStringField(line, "tier") ?: "UNKNOWN"
                    tiers[tier] = (tiers[tier] ?: 0) + 1
                }
            }
        }

        val avgRssi = if (rssiValues.isEmpty()) null else rssiValues.average().roundToInt()
        val gattPct = if (gattAttempts == 0) 0 else ((gattSuccesses * 100.0) / gattAttempts).roundToInt()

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
            powerTierCounts = tiers
        )
    }

    /**
     * Faz 9 C3 + Faz 9.5 G9(a) — Özet üstte, sağlık/hata teşhis bloğu ve olay kayıtları altta tek .txt dosyası üretir.
     */
    fun exportReportTxt(
        targetFile: File,
        deviceCapabilityBlock: String,
        diagnosticsBlock: String = ""
    ): File {
        val summary = computeSummary()
        val lines = readRawLines()
        targetFile.parentFile?.mkdirs()
        val content = buildString {
            appendLine(summary.formatText())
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
            fgsDestroyCount: Int
        ): String = buildString {
            appendLine("Cihaz: $manufacturer $model | Android $androidRelease (API $apiLevel) | Guvenlik yamasi: $securityPatch")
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
                if (lowerKey in FORBIDDEN_COORD_KEYS || lowerKey.contains("lat") || lowerKey.contains("lon")) {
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
