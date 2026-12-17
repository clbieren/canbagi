package com.canbagi.app.domain

import android.content.Context

data class ConsentRecord(
    val accepted: Boolean = false,
    val version: String = CURRENT_CONSENT_VERSION,
    val acceptedEpochSec: Long = 0L,
    val onboardingCompleted: Boolean = false
) {
    companion object {
        const val CURRENT_CONSENT_VERSION = "kvkk-taslak-v1"
        const val EMERGENCY_CONSENT_VERSION = "kvkk-acil-v1"
    }
}

interface ConsentStore {
    fun load(): ConsentRecord
    fun saveConsent(
        accepted: Boolean,
        epochSec: Long,
        version: String = ConsentRecord.CURRENT_CONSENT_VERSION
    ): ConsentRecord
    fun markOnboardingCompleted(): ConsentRecord
}

class InMemoryConsentStore(initial: ConsentRecord = ConsentRecord()) : ConsentStore {
    private var current = initial

    override fun load(): ConsentRecord = current

    override fun saveConsent(accepted: Boolean, epochSec: Long, version: String): ConsentRecord {
        current = current.copy(
            accepted = accepted,
            version = version,
            acceptedEpochSec = if (accepted) epochSec else 0L
        )
        return current
    }

    override fun markOnboardingCompleted(): ConsentRecord {
        current = current.copy(onboardingCompleted = true)
        return current
    }
}

class SharedPrefsConsentStore(context: Context) : ConsentStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): ConsentRecord = ConsentRecord(
        accepted = prefs.getBoolean(KEY_ACCEPTED, false),
        version = prefs.getString(KEY_VERSION, ConsentRecord.CURRENT_CONSENT_VERSION)
            ?: ConsentRecord.CURRENT_CONSENT_VERSION,
        acceptedEpochSec = prefs.getLong(KEY_EPOCH_SEC, 0L),
        onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
    )

    override fun saveConsent(accepted: Boolean, epochSec: Long, version: String): ConsentRecord {
        val ts = if (accepted) epochSec else 0L
        prefs.edit()
            .putBoolean(KEY_ACCEPTED, accepted)
            .putString(KEY_VERSION, version)
            .putLong(KEY_EPOCH_SEC, ts)
            .apply()
        return load()
    }

    override fun markOnboardingCompleted(): ConsentRecord {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
        return load()
    }

    companion object {
        private const val PREFS_NAME = "canbagi_consent_prefs"
        private const val KEY_ACCEPTED = "kvkk_consent_accepted"
        private const val KEY_VERSION = "kvkk_consent_version"
        private const val KEY_EPOCH_SEC = "kvkk_consent_epoch_sec"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
    }
}

/**
 * Faz 9 B4 + Faz 9.5 G5 — Build.MANUFACTURER değerine göre üreticiye özgü pil ve arka plan yönlendirmesi.
 */
object OemBatteryGuidance {
    fun forManufacturer(manufacturer: String): String {
        val norm = manufacturer.trim().lowercase()
        return when {
            norm.contains("xiaomi") || norm.contains("redmi") || norm.contains("poco") ->
                "Xiaomi: Pil tasarrufunu 'Kısıtlama yok' yapın ve Otomatik başlatmayı açın."
            norm.contains("huawei") || norm.contains("honor") ->
                "Huawei: Pil > Uygulama başlatma bölümünde CanBağı için arka planı açın."
            norm.contains("samsung") ->
                "Samsung: Uygulama pil ayarını 'Kısıtlanmamış' yapın."
            norm.contains("oppo") || norm.contains("realme") || norm.contains("oneplus") ->
                "Oppo/OnePlus: Pil yönetiminde CanBağı arka plan etkinliğine izin verin."
            norm.contains("vivo") || norm.contains("iqoo") ->
                "Vivo: Pil ayarlarında CanBağı için yüksek arka plan tüketimine izin verin."
            else ->
                "Ayarlar > Uygulamalar > CanBağı > Pil bölümünden 'Kısıtlanmamış' seçin."
        }
    }

    /** Faz 9.5 G5 — Sihirbaz 4. perdesi için üreticiye özel tek cümlelik ek ipucu. */
    fun extraLockOrSleepTip(manufacturer: String): String? {
        val norm = manufacturer.trim().lowercase()
        return when {
            norm.contains("xiaomi") || norm.contains("redmi") || norm.contains("poco") ->
                "Son uygulamalar ekranında CanBağı'nı kilitleyin."
            norm.contains("samsung") ->
                "Uyku listesinden çıkarın."
            norm.contains("huawei") || norm.contains("honor") ->
                "Uygulama başlatmayı elle yönetin."
            norm.contains("oppo") || norm.contains("realme") || norm.contains("vivo") || norm.contains("oneplus") ->
                "Otomatik başlatma ve arka plan iznini açık tutun."
            else -> null
        }
    }
}
