package com.canbagi.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Faz 9.3 — Tek kaynaklı CanBağı tasarım sistemi token'ları (docs/DESIGN_SYSTEM.md).
 * Ekran dosyalarında sabit renk/boyut kullanımı yasaktır; tüm bileşenler buradan beslenir.
 */
data class CanBagiColorPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val primaryAction: Color,
    val onPrimaryAction: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val error: Color,
    val errorContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val outline: Color
)

object CanBagiTokens {
    val LightColors = CanBagiColorPalette(
        isDark = false,
        background = Color(0xFFFFFFFF),
        surface = Color(0xFFF5F5F5),
        textPrimary = Color(0xFF111111),
        textSecondary = Color(0xFF4A4A4A),
        primaryAction = Color(0xFFC62828),
        onPrimaryAction = Color(0xFFFFFFFF),
        success = Color(0xFF1B5E20),
        successContainer = Color(0xFFE8F5E9),
        warning = Color(0xFF8A4B00),
        warningContainer = Color(0xFFFFF3E0),
        error = Color(0xFFB71C1C),
        errorContainer = Color(0xFFFDECEA),
        info = Color(0xFF0D47A1),
        infoContainer = Color(0xFFE3F2FD),
        outline = Color(0xFF616161)
    )

    val DarkColors = CanBagiColorPalette(
        isDark = true,
        background = Color(0xFF000000),
        surface = Color(0xFF121212),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFC7C7C7),
        primaryAction = Color(0xFFEF5350),
        onPrimaryAction = Color(0xFF000000),
        success = Color(0xFF81C784),
        successContainer = Color(0xFF121212),
        warning = Color(0xFFFFB74D),
        warningContainer = Color(0xFF121212),
        error = Color(0xFFEF9A9A),
        errorContainer = Color(0xFF121212),
        info = Color(0xFF90CAF9),
        infoContainer = Color(0xFF121212),
        outline = Color(0xFF9E9E9E)
    )

    object Spacing {
        val gridUnit: Dp = 8.dp
        val screenPadding: Dp = 20.dp
        val itemGap: Dp = 16.dp
        val sectionGap: Dp = 24.dp
        val compactGap: Dp = 8.dp
        val borderWidth: Dp = 2.dp
        val elevationNone: Dp = 0.dp
    }

    object Sizes {
        val minTouchTarget: Dp = 56.dp
        val sosButtonDiameter: Dp = 240.dp
        val sosButtonDiameterCompact: Dp = 200.dp
        val compactScreenHeightThreshold: Dp = 700.dp
        val activeStatusCircleDiameter: Dp = 160.dp
        val activeStatusCircleDiameterCompact: Dp = 120.dp
        val secondaryButtonHeight: Dp = 64.dp
        val bottomSheetButtonHeight: Dp = 72.dp
        val peopleChipSize: Dp = 64.dp
        val bottomBarHeight: Dp = 64.dp
        val iconStandard: Dp = 24.dp
        val iconLarge: Dp = 48.dp
        val progressDot: Dp = 10.dp
    }

    object Shapes {
        val card = RoundedCornerShape(24.dp)
        val button = CircleShape
        val pill = CircleShape
        val bottomSheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    }

    object Motion {
        const val pulseDurationMs: Int = 2_000
        const val pulseMinAlpha: Float = 0.15f
        const val pulseMaxAlpha: Float = 0.35f
        const val stoppedBannerDurationMs: Long = 3_000L
        const val activeTipAutoDismissMs: Long = 10_000L
    }

    object Type {
        val mainTitle = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 43.2.sp
        )
        val statusTitle = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            lineHeight = 37.8.sp
        )
        val buttonLabel = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            lineHeight = 29.7.sp
        )
        val body = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 20.sp,
            lineHeight = 27.sp
        )
        val bodyBold = body.copy(fontWeight = FontWeight.Bold)
        val secondary = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 21.6.sp
        )
        val secondaryBold = secondary.copy(fontWeight = FontWeight.Bold)
    }
}

val LocalCanBagiColors = staticCompositionLocalOf { CanBagiTokens.LightColors }

@Composable
fun CanBagiTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) CanBagiTokens.DarkColors else CanBagiTokens.LightColors
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.primaryAction,
            onPrimary = palette.onPrimaryAction,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surface,
            onSurfaceVariant = palette.textSecondary,
            error = palette.error,
            outline = palette.outline
        )
    } else {
        lightColorScheme(
            primary = palette.primaryAction,
            onPrimary = palette.onPrimaryAction,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surface,
            onSurfaceVariant = palette.textSecondary,
            error = palette.error,
            outline = palette.outline
        )
    }
    val typography = Typography(
        headlineLarge = CanBagiTokens.Type.mainTitle,
        headlineMedium = CanBagiTokens.Type.statusTitle,
        titleMedium = CanBagiTokens.Type.buttonLabel,
        bodyLarge = CanBagiTokens.Type.body,
        bodyMedium = CanBagiTokens.Type.body,
        bodySmall = CanBagiTokens.Type.secondary,
        labelLarge = CanBagiTokens.Type.buttonLabel
    )
    CompositionLocalProvider(LocalCanBagiColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}

/**
 * Faz 9.3 — Yalnızca gerekli Material vektör simgeleri (resim/illüstrasyon dosyası YOK).
 */
object CanBagiIcons {
    val CheckCircle: ImageVector = Icons.Filled.CheckCircle
    val Check: ImageVector = Icons.Filled.Check
    val Warning: ImageVector = Icons.Filled.Warning
    val LocationOn: ImageVector = Icons.Filled.LocationOn
    val Call: ImageVector = Icons.Filled.Call
    val Info: ImageVector = Icons.Filled.Info
    val Close: ImageVector = Icons.Filled.Close
    val Settings: ImageVector = Icons.Filled.Settings
    val ExpandMore: ImageVector = Icons.Filled.KeyboardArrowDown
    val ExpandLess: ImageVector = Icons.Filled.KeyboardArrowUp

    val Error: ImageVector by lazy {
        ImageVector.Builder("Error", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black), pathFillType = PathFillType.NonZero) {
                moveTo(12f, 2f)
                curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
                reflectiveCurveToRelative(4.48f, 10f, 10f, 10f)
                reflectiveCurveToRelative(10f, -4.48f, 10f, -10f)
                reflectiveCurveTo(17.52f, 2f, 12f, 2f)
                close()
                moveTo(13f, 17f)
                horizontalLineToRelative(-2f)
                verticalLineToRelative(-2f)
                horizontalLineToRelative(2f)
                verticalLineToRelative(2f)
                close()
                moveTo(13f, 13f)
                horizontalLineToRelative(-2f)
                verticalLineTo(7f)
                horizontalLineToRelative(2f)
                verticalLineToRelative(6f)
                close()
            }
        }.build()
    }

    val LocationOff: ImageVector by lazy {
        ImageVector.Builder("LocationOff", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                curveTo(8.13f, 2f, 5f, 5.13f, 5f, 9f)
                curveToRelative(0f, 5.25f, 7f, 13f, 7f, 13f)
                reflectiveCurveToRelative(7f, -7.75f, 7f, -13f)
                curveToRelative(0f, -3.87f, -3.13f, -7f, -7f, -7f)
                close()
                moveTo(3f, 3f)
                lineTo(21f, 21f)
                lineTo(19.5f, 22.5f)
                lineTo(1.5f, 4.5f)
                close()
            }
        }.build()
    }

    val Battery: ImageVector by lazy {
        ImageVector.Builder("Battery", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(15.67f, 4f)
                horizontalLineTo(14f)
                verticalLineTo(2f)
                horizontalLineToRelative(-4f)
                verticalLineToRelative(2f)
                horizontalLineTo(8.33f)
                curveTo(7.6f, 4f, 7f, 4.6f, 7f, 5.33f)
                verticalLineToRelative(15.33f)
                curveTo(7f, 21.4f, 7.6f, 22f, 8.33f, 22f)
                horizontalLineToRelative(7.33f)
                curveToRelative(0.74f, 0f, 1.34f, -0.6f, 1.34f, -1.33f)
                verticalLineTo(5.33f)
                curveTo(17f, 4.6f, 16.4f, 4f, 15.67f, 4f)
                close()
            }
        }.build()
    }

    val Bluetooth: ImageVector by lazy {
        ImageVector.Builder("Bluetooth", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(17.71f, 7.71f)
                lineTo(12f, 2f)
                horizontalLineToRelative(-1f)
                verticalLineToRelative(7.59f)
                lineTo(6.41f, 5f)
                lineTo(5f, 6.41f)
                lineTo(10.59f, 12f)
                lineTo(5f, 17.59f)
                lineTo(6.41f, 19f)
                lineTo(11f, 14.41f)
                verticalLineTo(22f)
                horizontalLineToRelative(1f)
                lineToRelative(5.71f, -5.71f)
                lineToRelative(-4.3f, -4.29f)
                lineToRelative(4.3f, -4.29f)
                close()
            }
        }.build()
    }

    val Wifi: ImageVector by lazy {
        ImageVector.Builder("Wifi", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(1f, 9f)
                lineToRelative(2f, 2f)
                curveToRelative(4.97f, -4.97f, 13.03f, -4.97f, 18f, 0f)
                lineToRelative(2f, -2f)
                curveTo(16.93f, 2.93f, 7.08f, 2.93f, 1f, 9f)
                close()
                moveTo(9f, 17f)
                lineToRelative(3f, 3f)
                lineToRelative(3f, -3f)
                curveToRelative(-1.65f, -1.66f, -4.34f, -1.66f, -6f, 0f)
                close()
                moveTo(5f, 13f)
                lineToRelative(2f, 2f)
                curveToRelative(2.76f, -2.76f, 7.24f, -2.76f, 10f, 0f)
                lineToRelative(2f, -2f)
                curveTo(15.14f, 9.14f, 8.87f, 9.14f, 5f, 13f)
                close()
            }
        }.build()
    }

    val WifiOff: ImageVector by lazy {
        ImageVector.Builder("WifiOff", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(22.99f, 9f)
                curveTo(19.15f, 5.16f, 13.8f, 3.76f, 8.84f, 4.78f)
                lineToRelative(2.52f, 2.52f)
                curveToRelative(3.47f, -0.17f, 6.99f, 1.05f, 9.63f, 3.7f)
                lineToRelative(2f, -2f)
                close()
                moveTo(2f, 4.27f)
                lineToRelative(2.04f, 2.04f)
                lineTo(1f, 9f)
                lineToRelative(2f, 2f)
                lineToRelative(3.15f, -3.15f)
                lineTo(12f, 13.7f)
                lineToRelative(6.73f, 6.73f)
                lineTo(20f, 19.16f)
                lineTo(3.27f, 2.44f)
                lineTo(2f, 4.27f)
                close()
            }
        }.build()
    }
}
