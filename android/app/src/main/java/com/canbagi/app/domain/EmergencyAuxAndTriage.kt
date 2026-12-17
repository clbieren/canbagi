package com.canbagi.app.domain

import java.util.Locale

/**
 * Enkaz altı hızlı durum etiketleri (Triage — Protokol v1.1 `note` alanı içinde taşınır).
 */
enum class TriageTag(val wireCode: String, val labelTr: String) {
    INJURED("YARALI", "Yaralı var"),
    CHILD_OR_ELDERLY("COCUK_YASLI", "Çocuk / yaşlı"),
    MEDICATION_NEEDED("ILAC", "İlaç gerekli")
}

/**
 * `TriageTag` kümesini 200 baytlık Tam Paket bütçesi içinde güvenli ve deterministik biçimde kodlar/çözer.
 */
object TriageNoteCodec {
    private const val TEST_ONLY_NOTE = "TEST-SOS"
    private const val TEST_PREFIX = "TEST|"
    private const val TRIAGE_PREFIX = "TR:"

    fun encodeNote(tags: Set<TriageTag>, isTestBuild: Boolean): String {
        if (tags.isEmpty()) return if (isTestBuild) TEST_ONLY_NOTE else ""
        val orderedCodes = TriageTag.entries
            .filter { it in tags }
            .joinToString(",") { it.wireCode }
        val prefix = if (isTestBuild) TEST_PREFIX else ""
        return "$prefix$TRIAGE_PREFIX$orderedCodes"
    }

    fun decodeTags(note: String): Set<TriageTag> {
        val trimmed = note.trim()
        if (trimmed.isEmpty() || trimmed == TEST_ONLY_NOTE) return emptySet()
        val idx = trimmed.indexOf(TRIAGE_PREFIX)
        if (idx < 0) return emptySet()
        val rawCodes = trimmed.substring(idx + TRIAGE_PREFIX.length)
        if (rawCodes.isBlank()) return emptySet()
        val byCode = TriageTag.entries.associateBy { it.wireCode }
        val result = linkedSetOf<TriageTag>()
        for (token in rawCodes.split(',')) {
            val tag = byCode[token.trim()]
            if (tag != null) result.add(tag)
        }
        return result
    }

    fun formatHumanTurkish(tags: Set<TriageTag>): String =
        TriageTag.entries.filter { it in tags }.joinToString(", ") { it.labelTr }
}

/**
 * Çevrimdışı koordinatlı SMS taslağı oluşturucu (`ACTION_SENDTO` ile kullanılır; teknik jargon içermez).
 */
object EmergencySmsDraftBuilder {
    fun buildBody(
        peopleCount: Int,
        triageTags: Set<TriageTag>,
        latitude: Double?,
        longitude: Double?,
        accuracyMeters: Int?,
        locationAgeSeconds: Int?,
        isMockLocation: Boolean
    ): String {
        val safePeople = peopleCount.coerceIn(1, 14)
        val parts = mutableListOf<String>()
        parts.add("ACİL YARDIM ÇAĞRISI: Enkaz altındayım. Kişi sayısı: $safePeople.")

        if (triageTags.isNotEmpty()) {
            parts.add("Durum: ${TriageNoteCodec.formatHumanTurkish(triageTags)}.")
        }

        val validCoords = !isMockLocation &&
            latitude != null && longitude != null &&
            latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            !(latitude == 0.0 && longitude == 0.0)

        if (validCoords) {
            val latStr = String.format(Locale.US, "%.5f", latitude)
            val lonStr = String.format(Locale.US, "%.5f", longitude)
            val details = mutableListOf<String>()
            if (accuracyMeters != null && accuracyMeters > 0) {
                details.add("yaklaşık $accuracyMeters m")
            }
            if (locationAgeSeconds != null && locationAgeSeconds >= 60) {
                details.add("${locationAgeSeconds / 60} dk önce")
            }
            val meta = if (details.isNotEmpty()) " (${details.joinToString(", ")})" else ""
            parts.add("Konumum: $latStr, $lonStr$meta https://maps.google.com/?q=$latStr,$lonStr")
        } else {
            parts.add("Konum henüz alınamadı.")
        }

        return parts.joinToString(" ")
    }
}

interface RescueAudioSink {
    fun startSosWhistle(cyclePauseMs: Long): Boolean
    fun stopWhistle()
}

interface RescueFlashSink {
    fun isFlashAvailable(): Boolean
    fun setTorch(on: Boolean): Boolean
}

data class RescueBeaconAuxState(
    val whistleEnabled: Boolean = false,
    val flashEnabled: Boolean = false,
    val flashSupported: Boolean = true,
    val whistleAutoPausedForBattery: Boolean = false,
    val flashAutoPausedForBattery: Boolean = false,
    val cyclePauseMs: Long = NORMAL_CYCLE_PAUSE_MS
) {
    companion object {
        const val NORMAL_CYCLE_PAUSE_MS: Long = 2_500L
        const val LOW_BATTERY_CYCLE_PAUSE_MS: Long = 6_000L
    }
}

/**
 * Son 2–3 metre yakın arama araçlarını (Mors SOS düdüğü ve kamera flaşı) pil koruma kurallarıyla yönetir.
 */
class RescueBeaconAuxController(
    private val audioSink: RescueAudioSink,
    private val flashSink: RescueFlashSink
) {
    var state: RescueBeaconAuxState = RescueBeaconAuxState(
        flashSupported = runCatching { flashSink.isFlashAvailable() }.getOrDefault(false)
    )
        private set

    private var lastBatteryPercent: Int? = null
    private var lastCharging: Boolean = false

    fun toggleWhistle(): RescueBeaconAuxState {
        if (state.whistleEnabled) {
            runCatching { audioSink.stopWhistle() }
            state = state.copy(whistleEnabled = false, whistleAutoPausedForBattery = false)
            return state
        }
        val pct = lastBatteryPercent
        if (!lastCharging && pct != null && pct <= CRITICAL_BATTERY_PERCENT) {
            state = state.copy(whistleEnabled = false, whistleAutoPausedForBattery = true)
            return state
        }
        val pauseMs = computeCyclePauseMs(pct, lastCharging)
        val started = runCatching { audioSink.startSosWhistle(pauseMs) }.getOrDefault(false)
        state = state.copy(
            whistleEnabled = started,
            whistleAutoPausedForBattery = false,
            cyclePauseMs = pauseMs
        )
        return state
    }

    fun toggleFlash(): RescueBeaconAuxState {
        val supported = runCatching { flashSink.isFlashAvailable() }.getOrDefault(false)
        if (!supported) {
            state = state.copy(flashEnabled = false, flashSupported = false, flashAutoPausedForBattery = false)
            return state
        }
        if (state.flashEnabled) {
            runCatching { flashSink.setTorch(false) }
            state = state.copy(flashEnabled = false, flashSupported = true, flashAutoPausedForBattery = false)
            return state
        }
        val pct = lastBatteryPercent
        if (!lastCharging && pct != null && pct <= LOW_BATTERY_PERCENT) {
            state = state.copy(flashEnabled = false, flashSupported = true, flashAutoPausedForBattery = true)
            return state
        }
        val turnedOn = runCatching { flashSink.setTorch(true) }.getOrDefault(false)
        state = state.copy(
            flashEnabled = turnedOn,
            flashSupported = true,
            flashAutoPausedForBattery = false
        )
        return state
    }

    fun onBatteryChanged(batteryPercent: Int?, isCharging: Boolean): RescueBeaconAuxState {
        lastBatteryPercent = batteryPercent
        lastCharging = isCharging
        val pauseMs = computeCyclePauseMs(batteryPercent, isCharging)

        var nextWhistle = state.whistleEnabled
        var nextFlash = state.flashEnabled
        var whistlePaused = state.whistleAutoPausedForBattery
        var flashPaused = state.flashAutoPausedForBattery

        val criticalStop = !isCharging && batteryPercent != null && batteryPercent <= CRITICAL_BATTERY_PERCENT
        val lowFlashStop = !isCharging && batteryPercent != null && batteryPercent <= LOW_BATTERY_PERCENT

        if (criticalStop) {
            if (nextWhistle) {
                runCatching { audioSink.stopWhistle() }
                nextWhistle = false
                whistlePaused = true
            }
        } else {
            whistlePaused = false
            if (nextWhistle && pauseMs != state.cyclePauseMs) {
                nextWhistle = runCatching { audioSink.startSosWhistle(pauseMs) }.getOrDefault(false)
            }
        }

        if (lowFlashStop) {
            if (nextFlash) {
                runCatching { flashSink.setTorch(false) }
                nextFlash = false
                flashPaused = true
            }
        } else {
            flashPaused = false
        }

        state = state.copy(
            whistleEnabled = nextWhistle,
            flashEnabled = nextFlash,
            whistleAutoPausedForBattery = whistlePaused,
            flashAutoPausedForBattery = flashPaused,
            cyclePauseMs = pauseMs
        )
        return state
    }

    fun stopAll(): RescueBeaconAuxState {
        runCatching { audioSink.stopWhistle() }
        if (state.flashEnabled) {
            runCatching { flashSink.setTorch(false) }
        }
        state = state.copy(
            whistleEnabled = false,
            flashEnabled = false,
            whistleAutoPausedForBattery = false,
            flashAutoPausedForBattery = false
        )
        return state
    }

    private fun computeCyclePauseMs(batteryPercent: Int?, isCharging: Boolean): Long {
        if (isCharging || batteryPercent == null || batteryPercent > LOW_BATTERY_PERCENT) {
            return RescueBeaconAuxState.NORMAL_CYCLE_PAUSE_MS
        }
        return RescueBeaconAuxState.LOW_BATTERY_CYCLE_PAUSE_MS
    }

    companion object {
        const val LOW_BATTERY_PERCENT: Int = 20
        const val CRITICAL_BATTERY_PERCENT: Int = 10
    }
}
