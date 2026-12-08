package com.canbagi.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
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
 * Faz 10 G1 — Tek kaynaklı CanBağı Apple-tarzı tasarım sistemi token'ları (docs/DESIGN_SYSTEM.md).
 * Ekran dosyalarında sabit renk/boyut kullanımı yasaktır; tüm bileşenler buradan beslenir.
 */
data class CanBagiColorPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val segmentedTrack: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val primaryAction: Color,
    val primaryActionGradientTop: Color,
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
        background = Color(0xFFF2F2F7),
        surface = Color(0xFFFFFFFF),
        segmentedTrack = Color(0xFFE5E5EA),
        textPrimary = Color(0xFF000000),
        textSecondary = Color(0xFF6C6C70),
        primaryAction = Color(0xFFD70015),
        primaryActionGradientTop = Color(0xFFE31722),
        onPrimaryAction = Color(0xFFFFFFFF),
        // WCAG AA düzeltmesi: #248A3D -> #1B7230 (#E8F5E9 üzerinde 3.91 -> 5.21 >= 4.5; bkz. docs/DESIGN_SYSTEM.md)
        success = Color(0xFF1B7230),
        successContainer = Color(0xFFE8F5E9),
        warning = Color(0xFFC93400),
        warningContainer = Color(0xFFFFF1E6),
        error = Color(0xFFD70015),
        errorContainer = Color(0xFFFDECEA),
        info = Color(0xFF0040DD),
        infoContainer = Color(0xFFE8F0FE),
        outline = Color(0xFFC6C6C8)
    )

    val DarkColors = CanBagiColorPalette(
        isDark = true,
        background = Color(0xFF000000),
        surface = Color(0xFF1C1C1E),
        segmentedTrack = Color(0xFF2C2C2E),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFAEAEB2),
        primaryAction = Color(0xFFFF453A),
        primaryActionGradientTop = Color(0xFFFF5E54),
        onPrimaryAction = Color(0xFF000000),
        success = Color(0xFF30D158),
        successContainer = Color(0xFF1C1C1E),
        warning = Color(0xFFFF9F0A),
        warningContainer = Color(0xFF1C1C1E),
        error = Color(0xFFFF453A),
        errorContainer = Color(0xFF1C1C1E),
        info = Color(0xFF0A84FF),
        infoContainer = Color(0xFF1C1C1E),
        outline = Color(0xFF38383A)
    )

    object Spacing {
        val gridUnit: Dp = 8.dp
        val screenPadding: Dp = 20.dp
        val itemGap: Dp = 16.dp
        val sectionGap: Dp = 24.dp
        val compactGap: Dp = 8.dp
        val tinyGap: Dp = 4.dp
        val borderWidth: Dp = 1.dp
        val hairlineWidth: Dp = 0.5.dp
        val ringStrokeWidth: Dp = 12.dp
        val ringStrokeThin: Dp = 4.dp
        val sosHaloOuterPadding: Dp = 10.dp
        val sosHaloInnerPadding: Dp = 8.dp
        val elevationNone: Dp = 0.dp
        val elevationSubtle: Dp = 2.dp
        val elevationOrb: Dp = 12.dp
    }

    object Sizes {
        val minTouchTarget: Dp = 56.dp
        val sosButtonDiameter: Dp = 240.dp
        val sosButtonDiameterCompact: Dp = 200.dp
        val followCircleDiameter: Dp = 240.dp
        val followCircleDiameterCompact: Dp = 200.dp
        val compactScreenHeightThreshold: Dp = 700.dp
        val activeStatusCircleDiameter: Dp = 160.dp
        val activeStatusCircleDiameterCompact: Dp = 120.dp
        val secondaryButtonHeight: Dp = 64.dp
        val bottomSheetButtonHeight: Dp = 64.dp
        val segmentedHeight: Dp = 56.dp
        val peopleChipSize: Dp = 56.dp
        val bottomBarHeight: Dp = 56.dp
        val grabberWidth: Dp = 36.dp
        val grabberHeight: Dp = 5.dp
        val iconStandard: Dp = 24.dp
        val iconLarge: Dp = 48.dp
        val progressDot: Dp = 10.dp
        val badgeMinSize: Dp = 20.dp
        val signalBarWidth: Dp = 6.dp
        val signalBarLowHeight: Dp = 8.dp
        val signalBarMidHeight: Dp = 14.dp
        val signalBarHighHeight: Dp = 20.dp
    }

    object Shapes {
        val card = RoundedCornerShape(20.dp)
        val button = CircleShape
        val actionRounded = RoundedCornerShape(16.dp)
        val pill = CircleShape
        val segmented = RoundedCornerShape(14.dp)
        val segmentedItem = RoundedCornerShape(11.dp)
        val bottomSheet = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        val grabber = CircleShape
        val signalBar = RoundedCornerShape(2.dp)
    }

    object Motion {
        const val pulseDurationMs: Int = 2_000
        const val pulseMinAlpha: Float = 0.15f
        const val pulseMaxAlpha: Float = 0.35f
        const val stoppedBannerDurationMs: Long = 3_000L
        const val activeTipAutoDismissMs: Long = 10_000L
        const val pressScale: Float = 0.96f
        const val pressDurationMs: Int = 100
        const val bottomBarSurfaceAlpha: Float = 0.94f
        const val staleRowAlpha: Float = 0.55f
        const val mutedRingAlpha: Float = 0.35f
        const val sosOuterHaloAlpha: Float = 0.08f
        const val sosInnerHaloAlpha: Float = 0.15f
        const val sosSubTextAlpha: Float = 0.90f
    }

    object Type {
        val largeTitle = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 34.sp,
            lineHeight = 41.sp
        )
        val mainTitle = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 32.sp,
            lineHeight = 38.sp
        )
        val statusTitle = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            lineHeight = 34.sp
        )
        val subtitle = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            lineHeight = 26.sp
        )
        val buttonLabel = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 26.sp
        )
        val body = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 20.sp,
            lineHeight = 26.sp
        )
        val bodyBold = body.copy(fontWeight = FontWeight.Bold)
        val secondary = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 17.sp,
            lineHeight = 22.sp
        )
        val secondaryBold = secondary.copy(fontWeight = FontWeight.SemiBold)
        /** Yalnızca "Ayrıntılar" içinde kullanılır. */
        val note = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 19.sp
        )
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
        displaySmall = CanBagiTokens.Type.largeTitle,
        headlineLarge = CanBagiTokens.Type.mainTitle,
        headlineMedium = CanBagiTokens.Type.statusTitle,
        titleMedium = CanBagiTokens.Type.subtitle,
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
 * Faz 10 G1 — Material Symbols Rounded vektör simgeleri (24dp, resim/illüstrasyon dosyası YOK).
 */
object CanBagiIcons {
    val CheckCircle: ImageVector = Icons.Rounded.CheckCircle
    val Check: ImageVector = Icons.Rounded.Check
    val Warning: ImageVector = Icons.Rounded.Warning
    val LocationOn: ImageVector = Icons.Rounded.LocationOn
    val Call: ImageVector = Icons.Rounded.Call
    val Info: ImageVector = Icons.Rounded.Info
    val Close: ImageVector = Icons.Rounded.Close
    val Settings: ImageVector = Icons.Rounded.Settings
    val ExpandMore: ImageVector = Icons.Rounded.KeyboardArrowDown
    val ExpandLess: ImageVector = Icons.Rounded.KeyboardArrowUp
    val ChevronRight: ImageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight
    val ArrowBack: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack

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
                moveTo(13f, 5.83f)
                lineToRelative(1.88f, 1.88f)
                lineTo(13f, 9.59f)
                verticalLineTo(5.83f)
                close()
                moveTo(14.88f, 16.29f)
                lineTo(13f, 18.17f)
                verticalLineToRelative(-3.76f)
                lineToRelative(1.88f, 1.88f)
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
                moveTo(3f, 3f)
                lineTo(21f, 21f)
                lineTo(19.5f, 22.5f)
                lineTo(1.5f, 4.5f)
                close()
                moveTo(9f, 17f)
                lineToRelative(3f, 3f)
                lineToRelative(3f, -3f)
                curveToRelative(-1.65f, -1.66f, -4.34f, -1.66f, -6f, 0f)
                close()
            }
        }.build()
    }
}
