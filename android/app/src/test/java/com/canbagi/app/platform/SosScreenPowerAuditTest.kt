package com.canbagi.app.platform

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.WindowManager
import com.canbagi.app.MainActivity
import com.canbagi.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Faz 9.1 G5 + Faz 9.2 Görev 4 — Gerçek ekran/güç/bildirim davranış testleri
 * (yalnızca sabit politika değil: kaynak taraması + Robolectric MainActivity pencere bayrağı +
 * Robolectric ProtectionModeService gerçek Notification ve NotificationChannel doğrulaması).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SosScreenPowerAuditTest {

    @Test
    fun g4a_mainSourcesContainNoKeepScreenOnOrBrightWakeLocks() {
        val mainDir = File("src/main")
        assertTrue("src/main dizini bulunmalı", mainDir.exists())
        val forbidden = listOf(
            "FLAG_KEEP_SCREEN_ON",
            "keepScreenOn = true",
            "setKeepScreenOn(true)",
            "android:keepScreenOn=\"true\"",
            "SCREEN_BRIGHT_WAKE_LOCK",
            "FULL_WAKE_LOCK",
            "SCREEN_ON_FORCE"
        )
        val violations = mutableListOf<String>()
        mainDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "xml") }
            .forEach { f ->
                // Yorum satırlarını temizleyerek yalnızca gerçek kod/XML kullanımlarını tara
                val codeOnly = f.readText(Charsets.UTF_8)
                    .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
                    .replace(Regex("//.*"), "")
                for (tok in forbidden) {
                    if (codeOnly.contains(tok)) {
                        // Faz 10 G4: FLAG_KEEP_SCREEN_ON yalnızca MainActivity içinde Ara (FollowSignalScreen)
                        // ekranına özel olup çıkışta clearFlags ile temizlenir; diğer hiçbir dosyada olamaz.
                        val isAllowedFollowScreenOnly =
                            tok == "FLAG_KEEP_SCREEN_ON" &&
                                f.name == "MainActivity.kt" &&
                                codeOnly.contains("onKeepScreenOnChanged") &&
                                codeOnly.contains("clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)")
                        if (!isAllowedFollowScreenOnly) {
                            violations.add("${f.path}: '$tok'")
                        }
                    }
                }
            }
        assertTrue("src/main içinde ekranı sürekli açık tutan API olmamalı: $violations", violations.isEmpty())
    }

    @Test
    fun g4b_robolectricMainActivityWindowDoesNotSetKeepScreenOnFlag() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        try {
            val activity = controller.get()
            val flags = activity.window.attributes.flags
            assertEquals(
                "MainActivity penceresinde FLAG_KEEP_SCREEN_ON bayrağı ASLA ayarlanmamalı",
                0,
                flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        } finally {
            controller.destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun g4c_robolectricProtectionServicePostsOngoingPublicLowImportanceNotification() {
        val serviceController = Robolectric.buildService(ProtectionModeService::class.java).create()
        try {
            val service = serviceController.get()
            val startIntent = Intent(service, ProtectionModeService::class.java).setAction(ProtectionModeService.ACTION_START)
            service.onStartCommand(startIntent, 0, 1)

            val shadowService = shadowOf(service)
            val notif = shadowService.lastForegroundNotification
            assertNotNull("ProtectionModeService gerçek bir ön plan bildirimi yayınlamalı", notif)
            assertEquals("Kilit ekranında görünürlük VISIBILITY_PUBLIC olmalı", Notification.VISIBILITY_PUBLIC, notif.visibility)
            assertTrue("Bildirim ongoing (FLAG_ONGOING_EVENT) olmalı", (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0)
            assertFalse("Bildirim autoCancel (FLAG_AUTO_CANCEL) olmamalı", (notif.flags and Notification.FLAG_AUTO_CANCEL) != 0)
            assertEquals("Bildirim kategorisi CATEGORY_SERVICE olmalı", Notification.CATEGORY_SERVICE, notif.category)

            val nm = RuntimeEnvironment.getApplication().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = nm.getNotificationChannel(ProtectionModeService.CHANNEL_ID)
            assertNotNull("Koruma Modu bildirim kanalı oluşturulmuş olmalı", channel)
            assertEquals("Bildirim kanalı önemi IMPORTANCE_LOW olmalı", NotificationManager.IMPORTANCE_LOW, channel.importance)
        } finally {
            serviceController.destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun g5_powerSavingTipAdvisesTurningScreenOffAnd112First() {
        val ctx = RuntimeEnvironment.getApplication()
        val tip = ctx.getString(R.string.active_power_tip)
        assertTrue("Güç tasarrufu metni ekranı kapatmayı önermeli", tip.contains("ekranı kapatın", ignoreCase = true))
        assertTrue("Güç tasarrufu metni önce 112'yi aramayı belirtmeli", tip.contains("112"))
    }
}
