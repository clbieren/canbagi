package com.canbagi.app.domain

/**
 * Ağ geri geldiğinde (çevrimdışı -> çevrimiçi geçişi) veya elle yüklemede
 * cihaz kaydı ve outbox yükleme sırasını yöneten saf iş mantığı yardımcısı.
 *
 * Kritik sıra:
 * - Kayıtsızken üretilmiş bekleyen `self:` SOS paketleri varsa, önce onlar (`TLV 0x05` ile) yüklenir,
 *   ardından cihaz kaydı (`/v1/devices/register`) yapılır (aksi halde yeni `k_cihaz` önceki paketlerin HMAC'i ile çakışır).
 * - Aksi halde (örn. alıcı telefonu / `sight:` kayıtları), önce cihaz kaydı yapılır, ardından outbox yüklenir.
 */
object OfflineReconnectSyncCoordinator {

    fun isDebugLoopbackUrl(url: String, isDebug: Boolean): Boolean {
        if (!isDebug) return false
        val norm = url.trim().lowercase()
        return norm.startsWith("http://127.0.0.1") || norm.startsWith("http://localhost")
    }

    fun hasPendingOwnSos(store: LocalStore): Boolean =
        store.allRecords().any { rec ->
            rec.key.startsWith("self:") && !rec.uploadedToServer && !store.isAcked(rec.key)
        }

    fun executeReconnectSync(
        consentAccepted: Boolean,
        serverUrl: String,
        isOnlineOrLoopback: Boolean,
        isDeviceRegistered: () -> Boolean,
        store: LocalStore,
        registerDevice: () -> Boolean,
        syncOutbox: () -> OutboxSyncSummary
    ): OutboxSyncSummary? {
        if (!consentAccepted || serverUrl.isBlank() || !isOnlineOrLoopback) return null

        val pendingPreRegOwnSos = !isDeviceRegistered() && hasPendingOwnSos(store)
        if (pendingPreRegOwnSos) {
            val preSummary = syncOutbox()
            registerDevice()
            val remainingSummary = if (preSummary.pendingRemaining > 0 && isDeviceRegistered()) {
                syncOutbox()
            } else {
                preSummary
            }
            return remainingSummary
        }

        if (!isDeviceRegistered()) {
            registerDevice()
        }
        return syncOutbox()
    }
}
