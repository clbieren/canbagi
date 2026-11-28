package com.canbagi.app.platform

import androidx.core.app.NotificationCompat

/**
 * Faz 9.1 Görev 5 — SOS aktifken ekran, güç ve kalıcı bildirim politikası.
 * - keepScreenOn = false: Ekran sürekli açık TUTULMAZ (pil tasarrufu için sistem zaman aşımıyla kapanır).
 * - ongoing = true, autoCancel = false: Kalıcı bildirim dokununca veya kolayca silinmez.
 * - lockScreenVisibility = VISIBILITY_PUBLIC: Kişisel veri/konum içermediğinden kilit ekranında durum görünür.
 * - foregroundServiceBehavior = FOREGROUND_SERVICE_IMMEDIATE: Android 12+ bildirim gecikmesi engellenir.
 */
data class SosScreenPowerConfig(
    val keepScreenOn: Boolean = false,
    val ongoingNotification: Boolean = true,
    val autoCancelNotification: Boolean = false,
    val silentNotification: Boolean = true,
    val lockScreenVisibility: Int = NotificationCompat.VISIBILITY_PUBLIC,
    val foregroundServiceBehavior: Int = NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
)

object SosScreenPowerPolicy {
    fun forActiveSos(): SosScreenPowerConfig = SosScreenPowerConfig(
        keepScreenOn = false,
        ongoingNotification = true,
        autoCancelNotification = false,
        silentNotification = true,
        lockScreenVisibility = NotificationCompat.VISIBILITY_PUBLIC,
        foregroundServiceBehavior = NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
    )
}
