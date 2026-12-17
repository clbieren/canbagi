package com.canbagi.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.canbagi.app.R
import com.canbagi.app.domain.FollowIndicatorState
import com.canbagi.app.domain.FollowSignalUiState
import com.canbagi.app.domain.SignalStrengthLevel
import com.canbagi.app.ui.theme.CanBagiIcons
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.app.ui.theme.LocalCanBagiColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * CanBağı'na özgü amblem: derinlik gradyanlı zemin içinde eş merkezli sinyal yayları ve yaşam noktası.
 */
@Composable
fun CanBagiBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = CanBagiTokens.Sizes.brandMarkSize
) {
    val colors = LocalCanBagiColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CanBagiTokens.Shapes.iconBadge)
            .background(
                Brush.verticalGradient(
                    listOf(colors.primaryActionGradientTop, colors.primaryActionGradientBottom)
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension / 2f
            val stroke = Stroke(width = r * 0.14f, cap = StrokeCap.Round)
            drawArc(
                color = colors.onPrimaryAction,
                startAngle = -52f,
                sweepAngle = 104f,
                useCenter = false,
                topLeft = Offset(c.x - r * 0.60f, c.y - r * 0.60f),
                size = Size(r * 1.20f, r * 1.20f),
                style = stroke
            )
            drawArc(
                color = colors.onPrimaryAction,
                startAngle = 128f,
                sweepAngle = 104f,
                useCenter = false,
                topLeft = Offset(c.x - r * 0.60f, c.y - r * 0.60f),
                size = Size(r * 1.20f, r * 1.20f),
                style = stroke
            )
            drawCircle(
                color = colors.onPrimaryAction,
                radius = r * 0.21f,
                center = c
            )
        }
    }
}

/**
 * Ekran 1 ("Hazır") için radyal ortam ışıklı, 36 çentikli ve cam kubbe parlaklıklı SOS verici tetiği.
 */
@Composable
fun TacticalBeaconTrigger(
    sosDiameter: Dp,
    onTriggerSos: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalCanBagiColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) CanBagiTokens.Motion.pressScale else 1f,
        animationSpec = tween(durationMillis = CanBagiTokens.Motion.pressDurationMs),
        label = "beaconPressScale"
    )
    val outerDiameter = sosDiameter + CanBagiTokens.Spacing.sectionGap + CanBagiTokens.Spacing.itemGap

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(outerDiameter)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        // Geniş yumuşak radyal ortam ışığı + 36 hassas kadran çentiği + 4 ana eksen işareti
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val borderPx = CanBagiTokens.Spacing.borderWidth.toPx()
            val tickShortPx = CanBagiTokens.Spacing.dialTickLength.toPx()
            val tickMajorPx = CanBagiTokens.Spacing.dialTickMajorLength.toPx()

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors.primaryAction.copy(
                            alpha = if (colors.isDark) CanBagiTokens.Motion.ambientGlowDarkAlpha else CanBagiTokens.Motion.ambientGlowAlpha
                        ),
                        Color.Transparent
                    ),
                    center = c,
                    radius = maxR
                ),
                radius = maxR,
                center = c
            )

            drawCircle(
                color = colors.primaryAction.copy(alpha = CanBagiTokens.Motion.sosInnerHaloAlpha),
                radius = maxR - tickMajorPx,
                center = c,
                style = Stroke(width = borderPx)
            )

            for (i in 0 until 36) {
                val angleRad = Math.toRadians((i * 10.0) - 90.0)
                val isMajor = i % 9 == 0
                val len = if (isMajor) tickMajorPx else tickShortPx
                val outerR = maxR - borderPx
                val innerR = outerR - len
                val cosA = cos(angleRad).toFloat()
                val sinA = sin(angleRad).toFloat()
                drawLine(
                    color = colors.primaryAction.copy(
                        alpha = if (isMajor) CanBagiTokens.Motion.dialCrosshairAlpha else CanBagiTokens.Motion.dialTickAlpha
                    ),
                    start = Offset(c.x + innerR * cosA, c.y + innerR * sinA),
                    end = Offset(c.x + outerR * cosA, c.y + outerR * sinA),
                    strokeWidth = if (isMajor) borderPx * 2f else borderPx,
                    cap = StrokeCap.Round
                )
            }
        }

        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onTriggerSos()
            },
            interactionSource = interaction,
            shape = CanBagiTokens.Shapes.button,
            contentPadding = PaddingValues(CanBagiTokens.Spacing.elevationNone),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = CanBagiTokens.Spacing.elevationNone,
                pressedElevation = CanBagiTokens.Spacing.elevationNone
            ),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                contentColor = colors.onPrimaryAction
            ),
            modifier = Modifier
                .size(sosDiameter)
                .shadow(
                    elevation = CanBagiTokens.Spacing.elevationOrb,
                    shape = CanBagiTokens.Shapes.button,
                    ambientColor = colors.primaryAction,
                    spotColor = colors.primaryAction
                )
                .clip(CanBagiTokens.Shapes.button)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colors.primaryActionGradientTop,
                            colors.primaryAction,
                            colors.primaryActionGradientBottom
                        )
                    )
                )
                .border(
                    width = CanBagiTokens.Spacing.orbInnerBorderWidth,
                    color = colors.onPrimaryAction.copy(alpha = CanBagiTokens.Motion.orbSpecularAlpha),
                    shape = CanBagiTokens.Shapes.button
                )
                .testTag("sos_main_circle_button")
                .semantics { contentDescription = "Enkazdayım yardım çağrısı oluştur" }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                // Kubbe üst kavisli cam parlaklığı (specular highlight arc)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pad = CanBagiTokens.Sizes.beaconSpecularPadding.toPx()
                    val strokePx = CanBagiTokens.Spacing.orbInnerBorderWidth.toPx() * 1.5f
                    drawArc(
                        color = colors.onPrimaryAction.copy(alpha = CanBagiTokens.Motion.domeHighlightAlpha),
                        startAngle = -142f,
                        sweepAngle = 104f,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = Size(size.width - pad * 2f, size.height - pad * 2f),
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.tinyGap)
                ) {
                    Text(
                        text = stringResource(R.string.btn_sos_main_title),
                        style = CanBagiTokens.Type.mainTitle,
                        color = colors.onPrimaryAction,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.btn_sos_main_sub),
                        style = CanBagiTokens.Type.body,
                        color = colors.onPrimaryAction.copy(alpha = CanBagiTokens.Motion.sosSubTextAlpha),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * Ekran 2 ("Yayındasınız") için tıklanamaz 24 çentikli canlı yayın radarı.
 */
@Composable
fun ActiveBroadcastRadar(
    diameter: Dp,
    pulseAlpha: Float,
    isStalled: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalCanBagiColors.current
    val ringColor = if (isStalled) colors.error else colors.success
    val innerBg = if (isStalled) colors.errorContainer else colors.successContainer

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(diameter)
            .testTag("active_status_circle")
            .semantics {
                contentDescription = if (reduceMotion) "Yayın aktif durum halkası sabit" else "Yayın aktif nabız halkası"
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(pulseAlpha)
                .clip(CanBagiTokens.Shapes.button)
                .background(ringColor)
                .testTag("active_pulse_ring")
                .semantics { this[PulseAlphaSemanticsKey] = pulseAlpha }
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val borderPx = CanBagiTokens.Spacing.borderWidth.toPx()
            val tickPx = CanBagiTokens.Spacing.dialTickLength.toPx()

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = CanBagiTokens.Motion.ambientGlowDarkAlpha),
                        Color.Transparent
                    ),
                    center = c,
                    radius = maxR
                ),
                radius = maxR,
                center = c
            )

            for (i in 0 until 24) {
                val angleRad = Math.toRadians((i * 15.0) - 90.0)
                val outerR = maxR - borderPx
                val innerR = outerR - tickPx
                val cosA = cos(angleRad).toFloat()
                val sinA = sin(angleRad).toFloat()
                drawLine(
                    color = ringColor.copy(
                        alpha = if (i % 6 == 0) CanBagiTokens.Motion.dialCrosshairAlpha else CanBagiTokens.Motion.dialTickAlpha
                    ),
                    start = Offset(c.x + innerR * cosA, c.y + innerR * sinA),
                    end = Offset(c.x + outerR * cosA, c.y + outerR * sinA),
                    strokeWidth = if (i % 6 == 0) borderPx * 1.5f else borderPx,
                    cap = StrokeCap.Round
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(diameter - CanBagiTokens.Spacing.sectionGap)
                .clip(CanBagiTokens.Shapes.button)
                .background(colors.surface)
                .border(
                    CanBagiTokens.Spacing.borderWidth,
                    ringColor.copy(alpha = CanBagiTokens.Motion.radarMidRingAlpha),
                    CanBagiTokens.Shapes.button
                )
                .padding(CanBagiTokens.Spacing.ringInnerPadding)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CanBagiTokens.Shapes.button)
                    .background(innerBg)
                    .border(
                        CanBagiTokens.Spacing.borderWidth,
                        ringColor,
                        CanBagiTokens.Shapes.button
                    )
            ) {
                Icon(
                    imageVector = if (isStalled) CanBagiIcons.Error else CanBagiIcons.Check,
                    contentDescription = null,
                    tint = ringColor,
                    modifier = Modifier.size(CanBagiTokens.Sizes.iconLarge)
                )
            }
        }
    }
}

/**
 * "Çağrıyı takip et" ekranı için OKSIZ, dürüst akustik sonar sinyal görselleştiricisi.
 * Yön oku içermez; yalnızca dairesel sonar halkaları + sinyal yoğunluğu yayı + sinyal çubukları/bant adı gösterir.
 */
@Composable
fun SonarSignalVisualizer(
    uiState: FollowSignalUiState,
    circleDiameter: Dp,
    isCompact: Boolean,
    indicatorLabel: String,
    indicatorTextColor: Color,
    indicatorRingColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = LocalCanBagiColors.current
    val sweepAngle = when {
        uiState.indicator == FollowIndicatorState.NO_SIGNAL -> 0f
        uiState.signalLevel == SignalStrengthLevel.STRONG -> 330f
        uiState.signalLevel == SignalStrengthLevel.MEDIUM -> 240f
        else -> 120f
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(circleDiameter)
            .testTag("follow_indicator_circle")
            .semantics {
                liveRegion = LiveRegionMode.Polite
                val bandPart = if (uiState.indicator != FollowIndicatorState.NO_SIGNAL && uiState.signalBand.label.isNotEmpty()) {
                    ", ${uiState.signalBand.label}"
                } else ""
                contentDescription = "$indicatorLabel$bandPart, ${uiState.signalLevel.label}"
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val borderPx = CanBagiTokens.Spacing.borderWidth.toPx()
            val tickShortPx = CanBagiTokens.Spacing.dialTickLength.toPx()
            val tickMajorPx = CanBagiTokens.Spacing.dialTickMajorLength.toPx()
            val arcStrokePx = CanBagiTokens.Spacing.dialStrokeWidth.toPx()

            // Yumuşak radyal ortam ışığı
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        indicatorRingColor.copy(
                            alpha = if (colors.isDark) CanBagiTokens.Motion.ambientGlowDarkAlpha else CanBagiTokens.Motion.ambientGlowAlpha
                        ),
                        Color.Transparent
                    ),
                    center = c,
                    radius = maxR
                ),
                radius = maxR,
                center = c
            )

            // 3 eş merkezli sonar halkası
            drawCircle(
                color = indicatorRingColor.copy(alpha = CanBagiTokens.Motion.sonarRing1Alpha),
                radius = maxR * 0.96f,
                center = c,
                style = Stroke(width = borderPx)
            )
            drawCircle(
                color = indicatorRingColor.copy(alpha = CanBagiTokens.Motion.sonarRing2Alpha),
                radius = maxR * 0.88f,
                center = c,
                style = Stroke(width = borderPx)
            )

            // 36 dış kadran çentiği
            for (i in 0 until 36) {
                val angleRad = Math.toRadians((i * 10.0) - 90.0)
                val isMajor = i % 9 == 0
                val len = if (isMajor) tickMajorPx else tickShortPx
                val outerR = maxR - borderPx
                val innerR = outerR - len
                val cosA = cos(angleRad).toFloat()
                val sinA = sin(angleRad).toFloat()
                drawLine(
                    color = colors.textSecondary.copy(
                        alpha = if (isMajor) CanBagiTokens.Motion.dialCrosshairAlpha else CanBagiTokens.Motion.dialTickAlpha
                    ),
                    start = Offset(c.x + innerR * cosA, c.y + innerR * sinA),
                    end = Offset(c.x + outerR * cosA, c.y + outerR * sinA),
                    strokeWidth = if (isMajor) borderPx * 2f else borderPx,
                    cap = StrokeCap.Round
                )
            }

            // Sinyal yoğunluğu yayı (arc gauge)
            val arcR = maxR - tickMajorPx - arcStrokePx / 2f - borderPx * 2f
            val arcTopLeft = Offset(c.x - arcR, c.y - arcR)
            val arcSize = Size(arcR * 2f, arcR * 2f)
            drawArc(
                color = indicatorRingColor.copy(alpha = CanBagiTokens.Motion.dialTrackAlpha),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = arcStrokePx, cap = StrokeCap.Round)
            )
            if (sweepAngle > 0f) {
                drawArc(
                    color = indicatorRingColor,
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = arcStrokePx, cap = StrokeCap.Round)
                )
            }
        }

        // Merkez yüksek kontrastlı sonar çekirdeği (OK YOK)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(circleDiameter - CanBagiTokens.Spacing.sectionGap - CanBagiTokens.Spacing.itemGap)
                .clip(CanBagiTokens.Shapes.button)
                .background(colors.surface)
                .border(
                    CanBagiTokens.Spacing.borderWidth,
                    indicatorRingColor.copy(alpha = CanBagiTokens.Motion.sonarRing3Alpha),
                    CanBagiTokens.Shapes.button
                )
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
            ) {
                if (uiState.indicator == FollowIndicatorState.NO_SIGNAL) {
                    Icon(
                        imageVector = CanBagiIcons.Radar,
                        contentDescription = null,
                        tint = indicatorTextColor,
                        modifier = Modifier.size(CanBagiTokens.Sizes.iconLarge)
                    )
                } else {
                    SignalStrengthBars(level = uiState.signalLevel)
                }
                if (uiState.indicator != FollowIndicatorState.NO_SIGNAL && uiState.signalBand.label.isNotEmpty()) {
                    Text(
                        text = uiState.signalBand.label,
                        style = if (isCompact) CanBagiTokens.Type.subtitle else CanBagiTokens.Type.statusTitle,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("follow_signal_band_label")
                    )
                }
            }
        }
    }
}

/**
 * "Çevremde" özet kartı için 3 eş merkezli canlı tarama halkalı mini radar grafiği.
 */
@Composable
fun MiniScanningRadar(
    isListening: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalCanBagiColors.current
    val radarColor = if (isListening) colors.success else colors.warning
    val bgTint = if (isListening) colors.successContainer else colors.warningContainer

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(CanBagiTokens.Sizes.miniRadarSize)
            .clip(CanBagiTokens.Shapes.button)
            .background(bgTint)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val borderPx = CanBagiTokens.Spacing.borderWidth.toPx()
            drawCircle(
                color = radarColor.copy(alpha = CanBagiTokens.Motion.sonarRing2Alpha),
                radius = maxR * 0.84f,
                center = c,
                style = Stroke(width = borderPx)
            )
            drawCircle(
                color = radarColor.copy(alpha = CanBagiTokens.Motion.sonarRing3Alpha),
                radius = maxR * 0.56f,
                center = c,
                style = Stroke(width = borderPx)
            )
            drawArc(
                color = radarColor,
                startAngle = -70f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(c.x - maxR * 0.84f, c.y - maxR * 0.84f),
                size = Size(maxR * 1.68f, maxR * 1.68f),
                style = Stroke(width = borderPx * 2f, cap = StrokeCap.Round)
            )
            drawCircle(
                color = radarColor,
                radius = maxR * 0.16f,
                center = c
            )
        }
    }
}
