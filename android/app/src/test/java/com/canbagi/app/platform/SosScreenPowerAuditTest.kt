package com.canbagi.app.platform

import androidx.core.app.NotificationCompat
import com.canbagi.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Faz 9.1 Görev 5 — SOS ekran, güç ve kalıcı bildirim denetim testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SosScreenPowerAuditTest {

    @Test
    fun g5_activeSosDoesNotKeepScreenOn() {
        val policy = SosScreenPowerPolicy.forActiveSos()
        assertFalse("SOS aktifken ekran sürekli açık tutulmamalı (pil koruması)", policy.keepScreenOn)
    }

    @Test
    fun g5_protectionNotificationIsOngoingNonAutoCancelPublicAndImmediate() {
        val policy = SosScreenPowerPolicy.forActiveSos()
        assertTrue("Kalıcı bildirim ongoing=true olmalı", policy.ongoingNotification)
        assertFalse("Kalıcı bildirim autoCancel=false olmalı", policy.autoCancelNotification)
        assertTrue("Bildirim sessiz olmalı", policy.silentNotification)
        assertEquals(NotificationCompat.VISIBILITY_PUBLIC, policy.lockScreenVisibility)
        assertEquals(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE, policy.foregroundServiceBehavior)
    }

    @Test
    fun g5_powerSavingTipAdvisesTurningScreenOff() {
        val ctx = RuntimeEnvironment.getApplication()
        val tip = ctx.getString(R.string.power_saving_tip)
        assertTrue("Güç tasarrufu metni ekranı kapatmayı önermeli", tip.contains("ekranı kapatın", ignoreCase = true))
    }
}
