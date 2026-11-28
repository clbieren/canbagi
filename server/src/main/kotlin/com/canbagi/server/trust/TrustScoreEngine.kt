package com.canbagi.server.trust

import com.canbagi.server.config.TrustScoreConfig
import com.canbagi.server.model.TrustEvaluation
import com.canbagi.server.model.TrustLevel

data class TrustScoreInput(
    val signatureValid: Boolean,
    val isRegisteredDevice: Boolean,
    val registeredAtEpochSec: Long? = null,
    val eventEpochSec: Long? = null,
    val independentObserverIds: Set<String> = emptySet(),
    val hasInconsistentSighting: Boolean = false,
    val isMockLocation: Boolean = false,
    val isAutoTriggered: Boolean = false,
    val ageMinutes: Int = 0
)

/**
 * Faz 3 B3 + Faz 3.1 A3 — Kural tabanlı, şeffaf ve açıklanabilir güven skoru motoru.
 * YALNIZCA karar destek göstergesi üretir; otomatik kurtarma önceliklendirme/yönlendirme YAPMAZ.
 * - "kayıtlı cihaz" tam puanı yalnızca kayıt, olay zamanından en az 24 saat (config) ÖNCE yapıldıysa verilir;
 *   yakın zamanlı kayıt azaltılmış puan alır ("başlangıç hipotezi").
 * - Bağımsız gözlemciler Set üzerinden tekilleştirilir; aynı gözlemci asla birden çok kez sayılmaz.
 */
class TrustScoreEngine(
    private val config: TrustScoreConfig = TrustScoreConfig()
) {
    fun evaluate(input: TrustScoreInput): TrustEvaluation {
        var rawScore = 0
        val reasons = mutableListOf<String>()

        if (input.signatureValid) {
            rawScore += config.validSignatureBonus
            reasons.add("imza geçerli (+${config.validSignatureBonus})")
        }

        if (input.isRegisteredDevice) {
            val isMature = if (input.registeredAtEpochSec != null && input.eventEpochSec != null) {
                (input.eventEpochSec - input.registeredAtEpochSec) >= config.matureRegistrationAgeSeconds
            } else {
                true
            }
            if (isMature) {
                rawScore += config.registeredDeviceBonus
                reasons.add("kayıtlı cihaz ≥24 saat (+${config.registeredDeviceBonus})")
            } else {
                rawScore += config.recentRegisteredDeviceBonus
                reasons.add("yeni kayıtlı cihaz <24 saat (+${config.recentRegisteredDeviceBonus})")
            }
        } else {
            rawScore += config.unregisteredPenalty
            reasons.add("kayıtsız (${config.unregisteredPenalty})")
        }

        // Bağımsız gözlemci sayısı: azalan getiri, aynı gözlemci Set sayesinde asla çift sayılmaz
        val distinctObservers = input.independentObserverIds.size
        if (distinctObservers > 0) {
            var observerBonus = 0
            val schedule = config.observerDiminishingBonuses
            for (i in 0 until distinctObservers) {
                val step = if (i < schedule.size) schedule[i] else schedule.lastOrNull() ?: 1
                observerBonus += step
            }
            val cappedBonus = observerBonus.coerceAtMost(config.maxObserverBonus)
            rawScore += cappedBonus
            reasons.add("bağımsız gözlemci sayısı=$distinctObservers (+$cappedBonus)")
        }

        if (input.hasInconsistentSighting) {
            rawScore += config.inconsistentSightingPenalty
            reasons.add("tutarsız sighting (${config.inconsistentSightingPenalty})")
        }

        if (input.isMockLocation) {
            rawScore += config.mockLocationPenalty
            reasons.add("mock konum (${config.mockLocationPenalty})")
        }

        if (input.isAutoTriggered) {
            rawScore += config.autoTriggerPenalty
            reasons.add("otomatik tetikleme (${config.autoTriggerPenalty})")
        }

        if (input.ageMinutes > config.veryOldAgeThresholdMinutes) {
            rawScore += config.veryOldAgePenalty
            reasons.add("çok eski sinyal age=${input.ageMinutes}dk (${config.veryOldAgePenalty})")
        } else if (input.ageMinutes > config.oldAgeThresholdMinutes) {
            rawScore += config.oldAgePenalty
            reasons.add("eski sinyal age=${input.ageMinutes}dk (${config.oldAgePenalty})")
        }

        val clamped = rawScore.coerceIn(0, 100)
        val level = when {
            clamped >= config.highThreshold -> TrustLevel.HIGH
            clamped >= config.mediumThreshold -> TrustLevel.MEDIUM
            clamped >= config.lowThreshold -> TrustLevel.LOW
            else -> TrustLevel.UNVERIFIED
        }

        return TrustEvaluation(
            score = clamped,
            level = level,
            reasons = reasons
        )
    }
}
