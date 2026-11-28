package com.canbagi.app.domain

import kotlin.math.roundToInt

/**
 * Faz 9.2 Görev 2 — Eski konumda doğruluk yarıçapı büyütme politikası (istemci davranışı; protokol baytları değişmez).
 * - Varsayılan eski_konum_hızı = 0.8 m/sn (~48 m/dk) — "başlangıç hipotezi".
 * - Taze konumda (<= freshGraceSeconds) yarıçap değişmez.
 * - fix_age bilinmiyorsa ve konum "son bilinen" ise 5 dakika (300 sn) varsayılır.
 * - Alt sınır: ham doğruluk; üst sınır: 5000 m.
 */
data class LocationAccuracyConfig(
    val staleDriftSpeedMps: Double = DEFAULT_STALE_DRIFT_SPEED_MPS,
    val freshGraceSeconds: Int = DEFAULT_FRESH_GRACE_SEC,
    val unknownLastKnownAgeSeconds: Int = DEFAULT_UNKNOWN_LAST_KNOWN_AGE_SEC,
    val maxAccuracyMeters: Int = MAX_ACCURACY_METERS
) {
    companion object {
        const val DEFAULT_STALE_DRIFT_SPEED_MPS: Double = 0.8 // ~48 m/dk (başlangıç hipotezi)
        const val DEFAULT_FRESH_GRACE_SEC: Int = 60
        const val DEFAULT_UNKNOWN_LAST_KNOWN_AGE_SEC: Int = 300 // 5 dk
        const val MAX_ACCURACY_METERS: Int = 5_000
    }
}

object LocationAccuracyExpander {
    fun effectiveAccuracyMeters(
        rawAccuracyMeters: Int?,
        fixAgeSeconds: Int?,
        isLastKnown: Boolean,
        config: LocationAccuracyConfig = LocationAccuracyConfig()
    ): Int? {
        val raw = rawAccuracyMeters ?: return null
        val effectiveAge = when {
            fixAgeSeconds != null -> fixAgeSeconds.coerceAtLeast(0)
            isLastKnown -> config.unknownLastKnownAgeSeconds
            else -> 0
        }
        if (effectiveAge <= config.freshGraceSeconds) {
            return raw.coerceIn(1, config.maxAccuracyMeters)
        }
        val driftMeters = (config.staleDriftSpeedMps.coerceAtLeast(0.0) * effectiveAge).roundToInt()
        val expanded = raw + driftMeters
        return expanded.coerceIn(raw, config.maxAccuracyMeters)
    }

    fun effectiveAgeSeconds(
        fixAgeSeconds: Int?,
        isLastKnown: Boolean,
        config: LocationAccuracyConfig = LocationAccuracyConfig()
    ): Int? = when {
        fixAgeSeconds != null -> fixAgeSeconds.coerceAtLeast(0)
        isLastKnown -> config.unknownLastKnownAgeSeconds
        else -> null
    }
}
