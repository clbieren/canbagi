package com.canbagi.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * Faz 9.3 T2 — CanBagiTokens açık ve koyu tema tüm metin/zemin çiftleri WCAG AA (≥4.5:1) testi.
 */
class DesignSystemContrastTest {

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = fg.luminance().toDouble()
        val l2 = bg.luminance().toDouble()
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun assertWcagAa(label: String, fg: Color, bg: Color, minRatio: Double = 4.5) {
        val ratio = contrastRatio(fg, bg)
        assertTrue("$label kontrastı >= $minRatio olmalı (mevcut=${"%.2f".format(ratio)})", ratio >= minRatio)
    }

    @Test
    fun t2_lightThemeAllTokenPairsMeetWcagAa() {
        val c = CanBagiTokens.LightColors
        assertWcagAa("Light textPrimary/background", c.textPrimary, c.background)
        assertWcagAa("Light textPrimary/surface", c.textPrimary, c.surface)
        assertWcagAa("Light textSecondary/background", c.textSecondary, c.background)
        assertWcagAa("Light textSecondary/surface", c.textSecondary, c.surface)
        assertWcagAa("Light onPrimaryAction/primaryAction", c.onPrimaryAction, c.primaryAction)
        assertWcagAa("Light success/successContainer", c.success, c.successContainer)
        assertWcagAa("Light success/background", c.success, c.background)
        assertWcagAa("Light warning/warningContainer", c.warning, c.warningContainer)
        assertWcagAa("Light warning/background", c.warning, c.background)
        assertWcagAa("Light error/errorContainer", c.error, c.errorContainer)
        assertWcagAa("Light error/background", c.error, c.background)
        assertWcagAa("Light info/infoContainer", c.info, c.infoContainer)
        assertWcagAa("Light info/background", c.info, c.background)
    }

    @Test
    fun t2_darkThemeAllTokenPairsMeetWcagAa() {
        val c = CanBagiTokens.DarkColors
        assertWcagAa("Dark textPrimary/background", c.textPrimary, c.background)
        assertWcagAa("Dark textPrimary/surface", c.textPrimary, c.surface)
        assertWcagAa("Dark textSecondary/background", c.textSecondary, c.background)
        assertWcagAa("Dark textSecondary/surface", c.textSecondary, c.surface)
        assertWcagAa("Dark onPrimaryAction/primaryAction", c.onPrimaryAction, c.primaryAction)
        assertWcagAa("Dark success/background", c.success, c.background)
        assertWcagAa("Dark success/surface", c.success, c.surface)
        assertWcagAa("Dark warning/background", c.warning, c.background)
        assertWcagAa("Dark warning/surface", c.warning, c.surface)
        assertWcagAa("Dark error/background", c.error, c.background)
        assertWcagAa("Dark error/surface", c.error, c.surface)
        assertWcagAa("Dark info/background", c.info, c.background)
        assertWcagAa("Dark info/surface", c.info, c.surface)
    }

    @Test
    fun g3_nearbySummaryCountUsesPrimaryTextNotRed() {
        // Kırmızı yalnızca SOS/hata içindir; Çevremde özet sayısı birincil metin rengi kullanmalı.
        assertTrue(CanBagiTokens.LightColors.textPrimary != CanBagiTokens.LightColors.primaryAction)
        assertTrue(CanBagiTokens.DarkColors.textPrimary != CanBagiTokens.DarkColors.primaryAction)
        assertWcagAa("Light summary count textPrimary/surface", CanBagiTokens.LightColors.textPrimary, CanBagiTokens.LightColors.surface)
        assertWcagAa("Dark summary count textPrimary/surface", CanBagiTokens.DarkColors.textPrimary, CanBagiTokens.DarkColors.surface)

        val userDir = java.io.File(System.getProperty("user.dir") ?: ".")
        val srcFile = listOf(
            java.io.File(userDir, "src/main/java/com/canbagi/app/ui/NearbyAndFollowScreens.kt"),
            java.io.File(userDir, "android/app/src/main/java/com/canbagi/app/ui/NearbyAndFollowScreens.kt")
        ).firstOrNull { it.exists() }
        assertTrue("NearbyAndFollowScreens.kt bulunmalı", srcFile != null)
        val text = srcFile!!.readText()
        val idx = text.indexOf("nearby_summary_count_number")
        assertTrue("nearby_summary_count_number testTag bulunmalı", idx >= 0)
        val snippet = text.substring(maxOf(0, idx - 260), minOf(text.length, idx + 120))
        assertTrue("Özet sayısı colors.textPrimary kullanmalı:\n$snippet", snippet.contains("colors.textPrimary"))
        assertTrue("Özet sayısı kırmızı (primaryAction/error) kullanmamalı:\n$snippet", !snippet.contains("colors.primaryAction") && !snippet.contains("colors.error"))
    }
}
