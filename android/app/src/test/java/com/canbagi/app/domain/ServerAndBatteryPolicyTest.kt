package com.canbagi.app.domain

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.Settings
import com.canbagi.app.platform.BatteryOptimizationHelper
import com.canbagi.app.platform.HttpUploadApi
import com.canbagi.app.platform.ServerSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * Faz 11 G9 — Sunucu durum matrisi, debug LAN cleartext / release HTTPS ayrımı,
 * sağlık kontrolü ve REQUEST_IGNORE_BATTERY_OPTIMIZATIONS izin + intent testleri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServerAndBatteryPolicyTest {

    @Test
    fun g9_serverStatusMatrixSeparatesInternetFromServerAvailability() {
        val offline = ServerStatusFormatter.formatNearbyNetworkAndServerStatus(false, "http://192.168.1.5:8080", ServerReachability.UNREACHABLE, 2)
        assertTrue(offline.contains("İnternet yok"))

        val noUrl = ServerStatusFormatter.formatNearbyNetworkAndServerStatus(true, "", ServerReachability.NOT_CONFIGURED, 2)
        assertTrue("İnternet var ama URL yoksa ayrı belirtilmeli: $noUrl", noUrl.contains("İnternet var") && noUrl.contains("ayarlı değil"))

        val serverDown = ServerStatusFormatter.formatNearbyNetworkAndServerStatus(true, "http://192.168.1.5:8080", ServerReachability.UNREACHABLE, 1)
        assertTrue("İnternet var ama sunucu kapalıysa ayrı belirtilmeli: $serverDown", serverDown.contains("İnternet var, sunucu yok"))

        val uploading = ServerStatusFormatter.formatNearbyNetworkAndServerStatus(true, "http://192.168.1.5:8080", ServerReachability.UPLOADING, 1)
        assertTrue(uploading.contains("Gönderiliyor"))

        val ok = ServerStatusFormatter.formatNearbyNetworkAndServerStatus(true, "http://192.168.1.5:8080", ServerReachability.REACHABLE, 0)
        assertTrue(ok.contains("İnternet var"))
    }

    @Test
    fun g9_releaseNetworkConfigForbidsCleartextWhileDebugAllowsLan() {
        val userDir = File(System.getProperty("user.dir") ?: ".")
        val base = if (File(userDir, "src/main").exists()) userDir else File(userDir, "android/app")
        val debugCfg = File(base, "src/debug/res/xml/network_security_config.xml").readText()
        val mainCfg = File(base, "src/main/res/xml/network_security_config.xml").readText()
        val manifest = File(base, "src/main/AndroidManifest.xml").readText()

        assertTrue("Debug yapılandırması LAN test sunucuları için base-config cleartext izni vermeli", debugCfg.contains("cleartextTrafficPermitted=\"true\""))
        assertFalse("Main/Release network_security_config içinde cleartext izni ASLA olmamalı", mainCfg.contains("cleartextTrafficPermitted=\"true\""))
        assertTrue(mainCfg.contains("cleartextTrafficPermitted=\"false\""))
        assertTrue("Manifest usesCleartextTraffic=false olmalı", manifest.contains("usesCleartextTraffic=\"false\""))
        assertTrue("Manifest REQUEST_IGNORE_BATTERY_OPTIMIZATIONS izni içermeli", manifest.contains("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"))
    }

    @Test
    fun g9_urlValidationAndHealthCheckReturnClearTurkishStatus() {
        assertTrue(ServerSettingsStore.validateUrl("http://192.168.1.25:8080", allowHttp = true).isSuccess)
        assertTrue(ServerSettingsStore.validateUrl("192.168.1.25", allowHttp = true).isFailure)
        assertTrue(ServerSettingsStore.validateUrl("http://192.168.1.25:8080", allowHttp = false).isFailure)

        val srv = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = srv.localPort
        val worker = thread(start = true) {
            runCatching {
                srv.accept().use { client ->
                    client.getInputStream().read()
                    val body = """{"status":"ok"}"""
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\n\r\n$body"
                    client.getOutputStream().write(resp.toByteArray())
                    client.getOutputStream().flush()
                }
            }
        }
        try {
            val url = "http://127.0.0.1:$port"
            val ok = HttpUploadApi.checkHealth(url, allowInsecureHttpForTest = true)
            assertTrue("Sağlıklı sunucuda checkHealth true dönmeli: ${ok.message}", ok.ok)
            worker.join(1_000L)
            srv.close()
            val fail = HttpUploadApi.checkHealth(url, allowInsecureHttpForTest = true, connectTimeoutMs = 500)
            assertFalse("Kapalı sunucuda checkHealth false dönmeli", fail.ok)
            assertTrue(fail.message.isNotBlank())
        } finally {
            runCatching { srv.close() }
        }
    }

    @Test
    fun g9_batteryOptimizationIntentResolvesDirectRequestOrFallsBackCleanly() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val pm = shadowOf(ctx.packageManager)

        // 1) Doğrudan intent çözümlenemediğinde genel pil/uygulama ayarlarına düşer
        val fallbackIntent = BatteryOptimizationHelper.createIntent(ctx)
        assertTrue(
            "Yedek intent genel pil veya uygulama ayarlarına düşmeli (action=${fallbackIntent.action})",
            fallbackIntent.action == Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS ||
                fallbackIntent.action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        )

        // 2) Doğrudan ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS destekleniyorsa onu seç
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            android.net.Uri.parse("package:${ctx.packageName}")
        )
        val ri = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = "com.android.settings"; name = "BatteryOpt" }
        }
        pm.addResolveInfoForIntent(directIntent, ri)
        val chosenDirect = BatteryOptimizationHelper.createIntent(ctx)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, chosenDirect.action)
    }
}
