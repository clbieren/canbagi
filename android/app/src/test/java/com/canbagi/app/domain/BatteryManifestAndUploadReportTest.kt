package com.canbagi.app.domain

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.canbagi.app.platform.BatteryOptimizationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Faz 12 G10 — Sunucu ayarlı değil rapor ayrımı, ağ/yükleme/pil-intent logları ve Robolectric pil muafiyeti intent testi.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatteryManifestAndUploadReportTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g10_unconfiguredServerPrintsDistinctLineAndLogsHealthUploadAndBatteryEvents() {
        val logFile = tmp.newFile("g10_upload_battery.jsonl")
        val rec = SessionRecorder(logFile, enabled = true)

        rec.record(1_000L, SessionEventType.SERVER_HEALTH_CHECK, "url_set" to false, "reachable" to false, "reason" to "NOT_CONFIGURED")
        rec.record(2_000L, SessionEventType.UPLOAD_ATTEMPT, "reason" to "manual", "pending" to 2, "result" to "NOT_CONFIGURED")
        rec.record(3_000L, SessionEventType.BATTERY_OPT_INTENT, "action" to Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "opened" to true)

        val unconfiguredText = rec.computeSummary(serverConfigured = false).formatText()
        assertTrue("Sunucu ayarlı değilken 0/0 yerine açık satır basılmalı:\n$unconfiguredText", unconfiguredText.contains("Yukleme: sunucu ayarli degil"))
        assertFalse(unconfiguredText.contains("Yukleme: basarili=0, hatali=0"))

        val configuredText = rec.computeSummary(serverConfigured = true).formatText()
        assertTrue(configuredText.contains("Yukleme: basarili=0, hatali=0"))
        assertTrue(rec.readRawLines().any { it.contains("BATTERY_OPT_INTENT") && it.contains("\"opened\":\"true\"") })
        assertTrue(rec.readRawLines().any { it.contains("SERVER_HEALTH_CHECK") })
    }

    @Test
    @Suppress("DEPRECATION")
    fun g10_manifestDeclaresIgnoreBatteryPermissionAndIntentResolvesOrFallsBackCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("android/app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() }
        assertTrue("AndroidManifest.xml bulunmalı", manifestFile != null)
        assertTrue(
            "Manifestte REQUEST_IGNORE_BATTERY_OPTIMIZATIONS izni olmalı",
            manifestFile!!.readText().contains("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS")
        )

        // 1) Hiçbir doğrudan muafiyet intent'i yokken ACTION_APPLICATION_DETAILS_SETTINGS yedeğine düşer
        val resFallback = BatteryOptimizationHelper.createIntentWithMeta(ctx)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, resFallback.action)
        assertFalse(resFallback.resolvedDirect)

        // 2) Destekleyen cihazda ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS çözümlenir
        val pm = shadowOf(ctx.packageManager)
        val reqIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            android.net.Uri.parse("package:${ctx.packageName}")
        )
        val ri = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = "com.android.settings"; name = "BatteryOpt" }
        }
        pm.addResolveInfoForIntent(reqIntent, ri)
        val resDirect = BatteryOptimizationHelper.createIntentWithMeta(ctx)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, resDirect.action)
        assertTrue(resDirect.resolvedDirect)
    }
}
