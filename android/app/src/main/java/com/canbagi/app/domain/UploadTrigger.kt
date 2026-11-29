package com.canbagi.app.domain

import java.util.concurrent.atomic.AtomicBoolean

enum class UploadDispatchPath {
    DIRECT_IN_SERVICE,
    WORKMANAGER_FALLBACK,
    SKIPPED_OFFLINE,
    SKIPPED_IN_FLIGHT
}

/**
 * Faz 9.5 G1 — Android'den bağımsız yükleme yönlendirici.
 * İnternet geri geldiğinde Koruma Modu servisi çalışıyorsa doğrudan servis içinden yükler;
 * WorkManager yalnızca servis çalışmıyorsa yedek olarak kullanılır (Android 16 FGS iş kotası uyumu).
 * Çift tetiklemede tek uçuş (inFlight) garantisi sağlar.
 */
class UploadTrigger(
    private val isProtectionServiceRunning: () -> Boolean,
    private val isInternetAvailable: () -> Boolean,
    private val runDirectUpload: (onComplete: () -> Unit) -> Unit,
    private val enqueueWorkManagerFallback: () -> Unit
) {
    private val inFlight = AtomicBoolean(false)

    fun isInFlight(): Boolean = inFlight.get()

    fun onConnectivityChanged(online: Boolean): UploadDispatchPath {
        if (!online) return UploadDispatchPath.SKIPPED_OFFLINE
        return triggerIfOnline()
    }

    fun triggerIfOnline(): UploadDispatchPath {
        if (!isInternetAvailable()) return UploadDispatchPath.SKIPPED_OFFLINE
        if (!inFlight.compareAndSet(false, true)) return UploadDispatchPath.SKIPPED_IN_FLIGHT
        return if (isProtectionServiceRunning()) {
            try {
                runDirectUpload { inFlight.set(false) }
                UploadDispatchPath.DIRECT_IN_SERVICE
            } catch (t: Throwable) {
                inFlight.set(false)
                throw t
            }
        } else {
            try {
                enqueueWorkManagerFallback()
            } finally {
                inFlight.set(false)
            }
            UploadDispatchPath.WORKMANAGER_FALLBACK
        }
    }
}
