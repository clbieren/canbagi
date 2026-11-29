package com.canbagi.app.domain

/**
 * Faz 9.5 G4 — Cihaz ayar sağlık durumu anlık görüntüsü (UI'yi bloke etmeyen hızlı denetim).
 */
data class DeviceHealthSnapshot(
    val bluetoothEnabled: Boolean = true,
    val locationServiceEnabled: Boolean = true,
    val hasLocationPermission: Boolean = true,
    val hasNotificationPermission: Boolean = true,
    val ignoringBatteryOptimizations: Boolean = true,
    val isBackgroundRestricted: Boolean = false,
    val appStandbyBucket: Int? = null,
    val powerSaveMode: Boolean = false,
    val airplaneModeOn: Boolean = false
) {
    /** Aktif çağrı sırasında kritik ayar bozulduysa kısa Türkçe kırmızı uyarı döner (≤120 karakter, jargonsuz). */
    fun activeCriticalWarning(): String? = when {
        !bluetoothEnabled -> "Bluetooth kapalı. Çağrı duyulamaz."
        isBackgroundRestricted -> "Arka plan kısıtlı. Pil ayarından izin verin."
        else -> null
    }

    fun standbyBucketLabel(): String = when (appStandbyBucket) {
        null -> "bilinmiyor"
        5 -> "EXEMPTED(5)"
        10 -> "ACTIVE(10)"
        20 -> "WORKING_SET(20)"
        30 -> "FREQUENT(30)"
        40 -> "RARE(40)"
        45 -> "RESTRICTED(45)"
        else -> "BUCKET($appStandbyBucket)"
    }
}

/**
 * Faz 9.5 G5 — Üretici / sistem güncellemesi (OTA) ve uygulama sürümü değişikliği algısı.
 */
interface SystemFingerprintStore {
    fun loadFingerprint(): String?
    fun loadVersionCode(): Long?
    fun save(fingerprint: String, versionCode: Long)
}

class InMemorySystemFingerprintStore(
    private var fp: String? = null,
    private var ver: Long? = null
) : SystemFingerprintStore {
    override fun loadFingerprint(): String? = fp
    override fun loadVersionCode(): Long? = ver
    override fun save(fingerprint: String, versionCode: Long) {
        fp = fingerprint
        ver = versionCode
    }
}

class SystemChangeDetector(private val store: SystemFingerprintStore) {
    /**
     * İlk açılışta mevcut değerleri kaydeder ve false döner.
     * Sonraki açılışlarda Build.FINGERPRINT veya uygulama sürümü değişmişse true döner ve yeni değerleri saklar.
     */
    fun checkAndUpdate(currentFingerprint: String, currentVersionCode: Long): Boolean {
        val prevFp = store.loadFingerprint()
        val prevVer = store.loadVersionCode()
        if (prevFp == null && prevVer == null) {
            store.save(currentFingerprint, currentVersionCode)
            return false
        }
        val changed = (prevFp != currentFingerprint) || (prevVer != currentVersionCode)
        if (changed) {
            store.save(currentFingerprint, currentVersionCode)
        }
        return changed
    }
}
