package com.canbagi.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.canbagi.app.BuildConfig
import com.canbagi.app.R
import com.canbagi.app.domain.BroadcastLiveness
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.PriorityWarningBanner
import com.canbagi.app.domain.RescueBeaconAuxState
import com.canbagi.app.domain.SessionSummary
import com.canbagi.app.domain.TriageNoteCodec
import com.canbagi.app.domain.TriageTag
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.ui.theme.CanBagiIcons
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.app.ui.theme.LocalCanBagiColors
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import kotlinx.coroutines.delay

/**
 * Faz 9.4 G5b — Gerçek nabız animasyonunun o anki alpha değerini testlerin okuyabilmesi için semantik anahtar.
 */
val PulseAlphaSemanticsKey = SemanticsPropertyKey<Float>("PulseAlpha")

/**
 * Faz 9.3 — Durdurma onay alt sayfası adımları (G3).
 */
enum class StopSheetStep {
    HIDDEN,
    WHY_STOP,
    CONFIRM_CANCEL,
    CONFIRM_SAFE
}

@Composable
fun sosStateLabel(state: SosState): String = when (state) {
    SosState.IDLE -> stringResource(R.string.sos_state_idle)
    SosState.ACTIVE -> stringResource(R.string.sos_state_active)
    SosState.PENDING_SEND -> stringResource(R.string.sos_state_pending_send)
    SosState.CANCELLED -> stringResource(R.string.sos_state_cancelled)
    SosState.CLOSED -> stringResource(R.string.sos_state_closed)
}

/**
 * Faz 9.3 — Aktif çağrı ekranındaki Konum satırı (simge + ≤8 kelime kısa Türkçe metin).
 * Ekran 1'de (çağrı kapalı) ASLA çağrılmaz (G1).
 */
fun formatActiveLocationRow(state: VictimSosUiState): Pair<String, Boolean> {
    if (state.isLocationFetching && !state.hasLocation) {
        return "Konum alınıyor…" to false
    }
    if (!state.hasLocation) {
        return "Konum alınamadı" to true
    }
    val mins = (state.locationAgeSeconds ?: 0) / 60
    return when {
        state.isMockLocation -> "Sahte konum algılandı" to true
        state.isLocationStale -> "Konum eski ($mins dk önce)" to true
        mins > 0 -> "Konum alındı ($mins dk önce)" to false
        else -> "Konum alındı" to false
    }
}

/**
 * Faz 9.3 — Ana SOS ekranı sarmalayıcısı: çağrı kapalıysa Ekran 1 (Hazır), aktifse Ekran 2 (Yayındasınız).
 */
@Composable
fun VictimSosSection(
    state: VictimSosUiState,
    onSelectPeople: (Int) -> Unit,
    onTriggerSos: () -> Unit,
    onCall112: () -> Unit,
    onCancelSos: () -> Unit = {},
    onMarkSafe: () -> Unit,
    warningBanner: PriorityWarningBanner? = null,
    onWarningAction: () -> Unit = {},
    onRestartBroadcast: () -> Unit = onTriggerSos,
    liveness: BroadcastLiveness? = null,
    nowMonotonicMs: Long = state.lastBroadcastMonotonicMs ?: state.sosStartedMonotonicMs ?: 0L,
    reduceMotion: Boolean = false,
    stoppedFeedbackVisible: Boolean = false,
    initialStopSheetStep: StopSheetStep = StopSheetStep.HIDDEN,
    criticalHealthWarning: String? = null,
    showDevGear: Boolean = false,
    onOpenDevSettings: () -> Unit = {},
    onToggleTriageTag: (TriageTag) -> Unit = {},
    showEmergencyConsentSheet: Boolean = false,
    onAcceptEmergencyConsent: () -> Unit = {},
    onDismissEmergencyConsent: () -> Unit = {},
    auxState: RescueBeaconAuxState = RescueBeaconAuxState(),
    onToggleWhistle: () -> Unit = {},
    onToggleFlash: () -> Unit = {},
    onOpenSmsDraft: () -> Unit = {},
    showSetupReminder: Boolean = false,
    onCompleteSetup: () -> Unit = {}
) {
    val isActive = state.sosState == SosState.ACTIVE || state.sosState == SosState.PENDING_SEND
    if (isActive) {
        ActiveSosScreen(
            state = state,
            liveness = liveness ?: BroadcastLiveness(
                hasEverBroadcast = state.lastBroadcastMonotonicMs != null,
                secondsSinceLastSuccess = state.lastBroadcastMonotonicMs?.let { ((nowMonotonicMs - it).coerceAtLeast(0L)) / 1_000L },
                isStalled = state.broadcastStalled
            ),
            nowMonotonicMs = nowMonotonicMs,
            reduceMotion = reduceMotion,
            initialStopSheetStep = initialStopSheetStep,
            criticalHealthWarning = criticalHealthWarning,
            auxState = auxState,
            onCall112 = onCall112,
            onCancelSos = onCancelSos,
            onMarkSafe = onMarkSafe,
            onRestartBroadcast = onRestartBroadcast,
            onToggleWhistle = onToggleWhistle,
            onToggleFlash = onToggleFlash,
            onOpenSmsDraft = onOpenSmsDraft
        )
    } else {
        ReadySosScreen(
            state = state,
            warningBanner = warningBanner,
            stoppedFeedbackVisible = stoppedFeedbackVisible,
            showDevGear = showDevGear,
            onOpenDevSettings = onOpenDevSettings,
            onWarningAction = onWarningAction,
            onSelectPeople = onSelectPeople,
            onTriggerSos = onTriggerSos,
            onCall112 = onCall112,
            onToggleTriageTag = onToggleTriageTag,
            showEmergencyConsentSheet = showEmergencyConsentSheet,
            onAcceptEmergencyConsent = onAcceptEmergencyConsent,
            onDismissEmergencyConsent = onDismissEmergencyConsent,
            showSetupReminder = showSetupReminder,
            onCompleteSetup = onCompleteSetup
        )
    }
}

/**
 * Faz 9.3 — EKRAN 1: ANA EKRAN, ÇAĞRI KAPALI ("Hazır", açık tema).
 * - Konum satırı, çağrı süresi, güç önerisi BU EKRANDA YOKTUR (G1).
 * - Aynı anda en fazla 1 uyarı bandı (öncelik: rıza > Bluetooth > izin > konum servisi).
 */
@Composable
fun ReadySosScreen(
    state: VictimSosUiState,
    warningBanner: PriorityWarningBanner? = null,
    stoppedFeedbackVisible: Boolean = false,
    showDevGear: Boolean = false,
    onOpenDevSettings: () -> Unit = {},
    onWarningAction: () -> Unit = {},
    onSelectPeople: (Int) -> Unit,
    onTriggerSos: () -> Unit,
    onCall112: () -> Unit,
    topInsets: WindowInsets = WindowInsets.statusBars,
    onToggleTriageTag: (TriageTag) -> Unit = {},
    showEmergencyConsentSheet: Boolean = false,
    onAcceptEmergencyConsent: () -> Unit = {},
    onDismissEmergencyConsent: () -> Unit = {},
    showSetupReminder: Boolean = false,
    onCompleteSetup: () -> Unit = {}
) {
    val colors = LocalCanBagiColors.current
    val haptic = LocalHapticFeedback.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val isCompact = screenHeightDp < CanBagiTokens.Sizes.compactScreenHeightThreshold.value
    val sosDiameter = if (isCompact) {
        CanBagiTokens.Sizes.sosButtonDiameterCompact
    } else {
        CanBagiTokens.Sizes.sosButtonDiameter
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors.primaryAction.copy(alpha = CanBagiTokens.Motion.sosOuterHaloAlpha),
                        Color.Transparent
                    ),
                    center = Offset(size.width / 2f, size.height * 0.36f),
                    radius = size.width * 0.72f
                ),
                center = Offset(size.width / 2f, size.height * 0.36f),
                radius = size.width * 0.72f
            )
        }
        if (showEmergencyConsentSheet) {
            EmergencyConsentSheetOverlay(
                onAccept = onAcceptEmergencyConsent,
                onCall112 = onCall112,
                onDismiss = onDismissEmergencyConsent
            )
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(topInsets)
        ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(if (isCompact) CanBagiTokens.Spacing.innerPadding else CanBagiTokens.Spacing.screenPadding)
                .testTag("ready_scrollable_content"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(
                if (isCompact) CanBagiTokens.Spacing.compactGap else CanBagiTokens.Spacing.itemGap
            )
        ) {
        // Apple HIG Navigation Bar: üst satırda kompakt durum/araçlar, altında tam genişlik Büyük Başlık
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.tinyGap)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val batteryLow = state.batteryPercent != null && state.batteryPercent <= 20
                Surface(
                    color = colors.surface,
                    shape = CanBagiTokens.Shapes.pill,
                    border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = CanBagiTokens.Spacing.itemGap,
                            vertical = CanBagiTokens.Spacing.compactGap
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.tinyGap)
                    ) {
                        Icon(
                            imageVector = CanBagiIcons.Battery,
                            contentDescription = "Pil seviyesi",
                            tint = if (batteryLow) colors.warning else colors.success,
                            modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                        )
                        Text(
                            text = state.batteryPercent?.let {
                                stringResource(R.string.label_battery_level, it)
                            } ?: stringResource(R.string.label_battery_unknown),
                            style = CanBagiTokens.Type.secondaryBold,
                            color = colors.textPrimary
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    if (BuildConfig.DEBUG) {
                        Surface(
                            color = colors.infoContainer,
                            shape = CanBagiTokens.Shapes.pill,
                            border = BorderStroke(
                                CanBagiTokens.Spacing.borderWidth,
                                colors.info.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.badge_test_mode_small),
                                style = CanBagiTokens.Type.secondaryBold,
                                color = colors.info,
                                modifier = Modifier.padding(
                                    horizontal = CanBagiTokens.Spacing.itemGap,
                                    vertical = CanBagiTokens.Spacing.compactGap
                                )
                            )
                        }
                    }
                    if (showDevGear) {
                        Surface(
                            color = colors.surface,
                            shape = CanBagiTokens.Shapes.button,
                            border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline)
                        ) {
                            IconButton(
                                onClick = onOpenDevSettings,
                                modifier = Modifier
                                    .size(CanBagiTokens.Sizes.minTouchTarget)
                                    .semantics { contentDescription = "Geliştirici ve rapor ayarları" }
                            ) {
                                Icon(
                                    imageVector = CanBagiIcons.Settings,
                                    contentDescription = "Ayarlar",
                                    tint = colors.textSecondary
                                )
                            }
                        }
                    }
                }
            }
            if (screenHeightDp >= CanBagiTokens.Sizes.compactScreenHeightThreshold.value) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CanBagiBrandMark()
                    Text(
                        text = "CanBağı",
                        style = CanBagiTokens.Type.largeTitle,
                        color = colors.textPrimary
                    )
                }
            }
        }

        // Çağrı durduruldu 3 sn geri bildirim bandı
        if (stoppedFeedbackVisible) {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.infoContainer),
                shape = CanBagiTokens.Shapes.card,
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Text(
                    text = stringResource(R.string.status_call_stopped_toast),
                    style = CanBagiTokens.Type.bodyBold,
                    color = colors.info,
                    modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap)
                )
            }
        }

        // Tek öncelikli uyarı bandı (aynı anda EN FAZLA 1; engelleyici olmayanlar sarı/bilgi renginde, SOS'u engellemez)
        if (warningBanner != null) {
            val isError = warningBanner.kind == PriorityBannerKind.NO_CONSENT || warningBanner.kind == PriorityBannerKind.BLUETOOTH_OFF
            val isInfo = warningBanner.kind == PriorityBannerKind.OTA_RECHECK_BATTERY ||
                warningBanner.kind == PriorityBannerKind.NOTIFICATION_PERMISSION_MISSING
            val bannerBg = when {
                isError -> colors.errorContainer
                isInfo -> colors.infoContainer
                else -> colors.warningContainer
            }
            val bannerFg = when {
                isError -> colors.error
                isInfo -> colors.info
                else -> colors.warning
            }
            val bannerIcon = when (warningBanner.kind) {
                PriorityBannerKind.BLUETOOTH_OFF -> CanBagiIcons.Bluetooth
                PriorityBannerKind.LOCATION_OFF -> CanBagiIcons.LocationOff
                PriorityBannerKind.NO_CONSENT -> CanBagiIcons.Error
                PriorityBannerKind.BATTERY_OPT_DISABLED, PriorityBannerKind.OTA_RECHECK_BATTERY -> CanBagiIcons.Battery
                PriorityBannerKind.NOTIFICATION_PERMISSION_MISSING -> CanBagiIcons.Info
                else -> CanBagiIcons.Warning
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = bannerBg),
                shape = CanBagiTokens.Shapes.card,
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("priority_warning_banner")
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Column(
                    modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                    ) {
                        Icon(
                            imageVector = bannerIcon,
                            contentDescription = warningBanner.actionLabel,
                            tint = bannerFg,
                            modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                        )
                        Text(
                            text = warningBanner.message,
                            style = CanBagiTokens.Type.bodyBold,
                            color = bannerFg
                        )
                    }
                    Button(
                        onClick = onWarningAction,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = CanBagiTokens.Spacing.elevationNone,
                            pressedElevation = CanBagiTokens.Spacing.elevationNone
                        ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.surface,
                            contentColor = bannerFg
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .semantics { contentDescription = warningBanner.actionLabel }
                    ) {
                        Text(
                            text = warningBanner.actionLabel,
                            style = CanBagiTokens.Type.buttonLabel,
                            color = bannerFg
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(CanBagiTokens.Spacing.tinyGap))

        TacticalBeaconTrigger(
            sosDiameter = sosDiameter,
            onTriggerSos = onTriggerSos
        )

        Spacer(modifier = Modifier.height(CanBagiTokens.Spacing.tinyGap))

        // Enstrüman Tuş Takımı: "Kaç kişisiniz?" + 4 fiziksel tuş (1 / 2 / 3 / 4+)
        Card(
            colors = CardDefaults.cardColors(containerColor = colors.surface),
            shape = CanBagiTokens.Shapes.card,
            border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
            elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(CanBagiTokens.Spacing.itemGap),
                verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
            ) {
                Text(
                    text = stringResource(R.string.label_how_many_people),
                    style = CanBagiTokens.Type.secondaryBold,
                    color = colors.textPrimary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.keyCapHeight)
                        .testTag("people_segmented_selector"),
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    listOf(1 to "1", 2 to "2", 3 to "3", 4 to "4+").forEach { (count, label) ->
                        val selected = (count < 4 && state.peopleCount == count) || (count == 4 && state.peopleCount >= 4)
                        Surface(
                            color = if (selected) colors.textPrimary else colors.segmentedTrack,
                            shape = CanBagiTokens.Shapes.keyCap,
                            border = BorderStroke(
                                CanBagiTokens.Spacing.borderWidth,
                                if (selected) colors.textPrimary else colors.outline
                            ),
                            shadowElevation = CanBagiTokens.Spacing.elevationNone,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = CanBagiTokens.Sizes.keyCapHeight)
                                .clip(CanBagiTokens.Shapes.keyCap)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectPeople(count)
                                }
                                .semantics { contentDescription = "$label kişi seç" }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = if (selected) CanBagiTokens.Type.buttonLabel else CanBagiTokens.Type.body,
                                    color = if (selected) colors.surface else colors.textPrimary
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    thickness = CanBagiTokens.Spacing.hairlineWidth,
                    color = colors.outline
                )
                Text(
                    text = stringResource(R.string.label_triage_optional),
                    style = CanBagiTokens.Type.secondaryBold,
                    color = colors.textSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("triage_tags_row"),
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    TriageTag.entries.forEach { tag ->
                        val selected = tag in state.triageTags
                        val label = when (tag) {
                            TriageTag.INJURED -> stringResource(R.string.triage_injured)
                            TriageTag.CHILD_OR_ELDERLY -> stringResource(R.string.triage_child_elderly)
                            TriageTag.MEDICATION_NEEDED -> stringResource(R.string.triage_medication)
                        }
                        Surface(
                            color = if (selected) colors.errorContainer else colors.segmentedTrack,
                            shape = CanBagiTokens.Shapes.chip,
                            border = BorderStroke(
                                CanBagiTokens.Spacing.borderWidth,
                                if (selected) colors.primaryAction else colors.outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                .clip(CanBagiTokens.Shapes.chip)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleTriageTag(tag)
                                }
                                .testTag("triage_chip_${tag.wireCode}")
                                .semantics { contentDescription = "$label durumu seç" }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(
                                    horizontal = CanBagiTokens.Spacing.compactGap,
                                    vertical = CanBagiTokens.Spacing.tinyGap
                                )
                            ) {
                                Text(
                                    text = label,
                                    style = if (selected) CanBagiTokens.Type.secondaryBold else CanBagiTokens.Type.secondary,
                                    color = if (selected) colors.primaryAction else colors.textPrimary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showSetupReminder) {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.infoContainer),
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(
                    CanBagiTokens.Spacing.borderWidth,
                    colors.info.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                ),
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("card_complete_skipped_setup")
            ) {
                Column(
                    modifier = Modifier.padding(CanBagiTokens.Spacing.innerPadding),
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    Text(
                        text = stringResource(R.string.ready_setup_incomplete_msg),
                        style = CanBagiTokens.Type.secondary,
                        color = colors.textPrimary
                    )
                    OutlinedButton(
                        onClick = onCompleteSetup,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.info),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .testTag("btn_complete_skipped_setup")
                            .semantics { contentDescription = "Kurulumu tamamla" }
                    ) {
                        Text(
                            text = stringResource(R.string.ready_setup_incomplete_action),
                            style = CanBagiTokens.Type.buttonLabel,
                            color = colors.info
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(CanBagiTokens.Spacing.tinyGap))
        }

        // Apple HIG sabit alt eylem çubuğu: 0.5dp ince ayırıcı + çerçevesiz renkli (tinted) 112 düğmesi
        Surface(
            color = colors.background,
            shadowElevation = CanBagiTokens.Spacing.elevationNone,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ready_pinned_bottom_bar")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(
                    thickness = CanBagiTokens.Spacing.hairlineWidth,
                    color = colors.outline
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = CanBagiTokens.Spacing.screenPadding,
                            vertical = CanBagiTokens.Spacing.itemGap
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    Button(
                        onClick = onCall112,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        border = BorderStroke(
                            CanBagiTokens.Spacing.borderWidth,
                            colors.primaryAction.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                        ),
                        elevation = ButtonDefaults.buttonElevation(
                            defaultElevation = CanBagiTokens.Spacing.elevationNone,
                            pressedElevation = CanBagiTokens.Spacing.elevationNone
                        ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.errorContainer,
                            contentColor = colors.primaryAction
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                            .testTag("btn_call_112")
                            .semantics { contentDescription = "112 acil arama ekranını aç" }
                    ) {
                        Icon(
                            imageVector = CanBagiIcons.Call,
                            contentDescription = null,
                            tint = colors.primaryAction,
                            modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                        )
                        Spacer(modifier = Modifier.width(CanBagiTokens.Spacing.compactGap))
                        Text(
                            text = stringResource(R.string.btn_call_112_short),
                            style = CanBagiTokens.Type.buttonLabel,
                            color = colors.primaryAction
                        )
                    }
                    Text(
                        text = stringResource(R.string.helper_112_dialer),
                        style = CanBagiTokens.Type.secondary,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        }
        }
    }
}

/**
 * ADR-018 — Tek dokunuşlu acil durum rızası alt sayfası (`kvkk-acil-v1`, TASLAK: hukuki görüş bekliyor).
 */
@Composable
fun EmergencyConsentSheetOverlay(
    onAccept: () -> Unit,
    onCall112: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalCanBagiColors.current
    var fullLegalOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background.copy(alpha = 0.72f))
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clickable(onClick = onDismiss)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CanBagiTokens.Shapes.bottomSheet)
                .background(colors.surface, CanBagiTokens.Shapes.bottomSheet)
                .border(CanBagiTokens.Spacing.borderWidth, colors.outline, CanBagiTokens.Shapes.bottomSheet)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(CanBagiTokens.Spacing.screenPadding)
                .testTag("emergency_consent_sheet"),
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding)
        ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(CanBagiTokens.Sizes.grabberWidth)
                            .height(CanBagiTokens.Sizes.grabberHeight)
                            .clip(CanBagiTokens.Shapes.grabber)
                            .background(colors.outline)
                    )
                }

                Text(
                    text = stringResource(R.string.emergency_consent_title),
                    style = CanBagiTokens.Type.statusTitle,
                    color = colors.textPrimary
                )

                Surface(
                    color = colors.warningContainer,
                    shape = CanBagiTokens.Shapes.chip,
                    border = BorderStroke(
                        CanBagiTokens.Spacing.borderWidth,
                        colors.warning.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                    )
                ) {
                    Text(
                        text = stringResource(R.string.emergency_consent_draft_badge),
                        style = CanBagiTokens.Type.secondaryBold,
                        color = colors.warning,
                        modifier = Modifier.padding(
                            horizontal = CanBagiTokens.Spacing.innerPadding,
                            vertical = CanBagiTokens.Spacing.compactGap
                        )
                    )
                }

                Text(
                    text = stringResource(R.string.emergency_consent_item1),
                    style = CanBagiTokens.Type.secondary,
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(R.string.emergency_consent_item2),
                    style = CanBagiTokens.Type.secondaryBold,
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(R.string.emergency_consent_item3),
                    style = CanBagiTokens.Type.secondary,
                    color = colors.textSecondary
                )

                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.segmentedTrack),
                    shape = CanBagiTokens.Shapes.card,
                    elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(CanBagiTokens.Spacing.innerPadding)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                .clickable { fullLegalOpen = !fullLegalOpen }
                                .testTag("btn_emergency_consent_read_full")
                        ) {
                            Text(
                                text = stringResource(R.string.emergency_consent_read_full),
                                style = CanBagiTokens.Type.secondaryBold,
                                color = colors.info,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (fullLegalOpen) CanBagiIcons.ExpandLess else CanBagiIcons.ExpandMore,
                                contentDescription = null,
                                tint = colors.info
                            )
                        }
                        if (fullLegalOpen) {
                            Text(
                                text = stringResource(R.string.emergency_consent_full_legal),
                                style = CanBagiTokens.Type.note,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(top = CanBagiTokens.Spacing.compactGap)
                            )
                        }
                    }
                }

                Button(
                    onClick = onAccept,
                    shape = CanBagiTokens.Shapes.actionRounded,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAction,
                        contentColor = colors.onPrimaryAction
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                        .testTag("btn_emergency_consent_accept")
                ) {
                    Text(
                        text = stringResource(R.string.emergency_consent_btn_accept),
                        style = CanBagiTokens.Type.buttonLabel
                    )
                }

                OutlinedButton(
                    onClick = onCall112,
                    shape = CanBagiTokens.Shapes.actionRounded,
                    border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                        .testTag("btn_emergency_consent_112")
                ) {
                    Text(
                        text = stringResource(R.string.emergency_consent_btn_112),
                        style = CanBagiTokens.Type.buttonLabel,
                        color = colors.textPrimary
                    )
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shape = CanBagiTokens.Shapes.actionRounded,
                    border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                        .testTag("btn_emergency_consent_cancel")
                ) {
                    Text(
                        text = stringResource(R.string.emergency_consent_btn_cancel),
                        style = CanBagiTokens.Type.buttonLabel,
                        color = colors.textSecondary
                    )
                }
        }
    }
}

/**
 * Faz 9.3 — EKRAN 2: ANA EKRAN, ÇAĞRI AKTİF ("Yayındasınız", koyu tema #000000).
 * - Ortadaki 160dp durum dairesi TIKLANAMAZ (G5).
 * - Yalnızca SOS aktifken 2 sn nabız halkası (reduceMotion açıksa hareket YOK).
 * - Eski konum yalnızca Konum satırında sarı renge döner (G6b).
 */
@Composable
fun ActiveSosScreen(
    state: VictimSosUiState,
    liveness: BroadcastLiveness,
    nowMonotonicMs: Long,
    reduceMotion: Boolean = false,
    initialStopSheetStep: StopSheetStep = StopSheetStep.HIDDEN,
    initialTipVisible: Boolean = true,
    criticalHealthWarning: String? = null,
    auxState: RescueBeaconAuxState = RescueBeaconAuxState(),
    onCall112: () -> Unit,
    onCancelSos: () -> Unit,
    onMarkSafe: () -> Unit,
    onRestartBroadcast: () -> Unit,
    topInsets: WindowInsets = WindowInsets.statusBars,
    onToggleWhistle: () -> Unit = {},
    onToggleFlash: () -> Unit = {},
    onOpenSmsDraft: () -> Unit = {}
) {
    val colors = LocalCanBagiColors.current
    val haptic = LocalHapticFeedback.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val isCompact = screenHeightDp < CanBagiTokens.Sizes.compactScreenHeightThreshold.value
    val statusCircleDiameter = if (isCompact) {
        CanBagiTokens.Sizes.activeStatusCircleDiameterCompact
    } else {
        CanBagiTokens.Sizes.activeStatusCircleDiameter
    }
    var detailsExpanded by remember { mutableStateOf(false) }
    var tipVisible by remember { mutableStateOf(initialTipVisible) }
    var sheetStep by remember { mutableStateOf(initialStopSheetStep) }

    // Faz 9.4 G2: bilgi kartı ana ekranda yalnızca ilk açılışta 10 saniye görünür ve kendiliğinden kapanır
    LaunchedEffect(Unit) {
        if (tipVisible) {
            delay(CanBagiTokens.Motion.activeTipAutoDismissMs)
            tipVisible = false
        }
    }

    val pulseAlpha: Float = if (reduceMotion || liveness.isStalled) {
        CanBagiTokens.Motion.pulseMinAlpha
    } else {
        val transition = rememberInfiniteTransition(label = "sosPulse")
        val anim by transition.animateFloat(
            initialValue = CanBagiTokens.Motion.pulseMinAlpha,
            targetValue = CanBagiTokens.Motion.pulseMaxAlpha,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = CanBagiTokens.Motion.pulseDurationMs),
                repeatMode = RepeatMode.Reverse
            ),
            label = "sosPulseAlpha"
        )
        anim
    }

    val activeAmbientColor = if (liveness.isStalled) colors.error else colors.success
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        activeAmbientColor.copy(alpha = CanBagiTokens.Motion.sosOuterHaloAlpha),
                        Color.Transparent
                    ),
                    center = Offset(size.width / 2f, size.height * 0.25f),
                    radius = size.width * 0.65f
                ),
                center = Offset(size.width / 2f, size.height * 0.25f),
                radius = size.width * 0.65f
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(topInsets)
        ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(if (isCompact) CanBagiTokens.Spacing.innerPadding else CanBagiTokens.Spacing.screenPadding)
                .testTag("active_scrollable_content"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(
                if (isCompact) CanBagiTokens.Spacing.compactGap else CanBagiTokens.Spacing.itemGap
            )
        ) {
            // En üstte büyük durum: yumuşak konteyner rozeti içinde onay simgesi + "Çağrınız yayında"
            val headerTint = if (liveness.isStalled) colors.error else colors.success
            val headerBg = if (liveness.isStalled) colors.errorContainer else colors.successContainer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap),
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = "Çağrı yayında"
                }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(CanBagiTokens.Sizes.iconBadgeSmall)
                        .clip(CanBagiTokens.Shapes.button)
                        .background(headerBg)
                        .border(
                            CanBagiTokens.Spacing.borderWidth,
                            headerTint.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha),
                            CanBagiTokens.Shapes.button
                        )
                ) {
                    Icon(
                        imageVector = if (liveness.isStalled) CanBagiIcons.Error else CanBagiIcons.CheckCircle,
                        contentDescription = null,
                        tint = headerTint,
                        modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                    )
                }
                Text(
                    text = stringResource(R.string.status_active_title),
                    style = CanBagiTokens.Type.statusTitle,
                    color = colors.textPrimary
                )
            }
            Text(
                text = stringResource(R.string.status_active_subtitle),
                style = CanBagiTokens.Type.body,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )

            // G3: Durdurma onay sayfası açıkken kaydırmaya gerek kalmadan hemen görünür (panik UX + 360x640 + %200 yazı boyutu)
            if (sheetStep != StopSheetStep.HIDDEN) {
                StopSosBottomSheetOverlay(
                    step = sheetStep,
                    onKeepRunning = { sheetStep = StopSheetStep.HIDDEN },
                    onChooseCancel = { sheetStep = StopSheetStep.CONFIRM_CANCEL },
                    onChooseSafe = { sheetStep = StopSheetStep.CONFIRM_SAFE },
                    onConfirmCancel = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        sheetStep = StopSheetStep.HIDDEN
                        onCancelSos()
                    },
                    onConfirmSafe = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        sheetStep = StopSheetStep.HIDDEN
                        onMarkSafe()
                    }
                )
            } else {

            // Ortada 160dp (küçük ekranda <700dp -> 120dp) TIKLANAMAZ nabız halkalı yayın radarı (G5, Faz 9.4 G2)
            ActiveBroadcastRadar(
                diameter = statusCircleDiameter,
                pulseAlpha = pulseAlpha,
                isStalled = liveness.isStalled,
                reduceMotion = reduceMotion
            )

            // Üç satırlık Durum Listesi (Konum / Yayın / Pil)
            val statusBadgeSize = if (isCompact) CanBagiTokens.Sizes.navPillHeight else CanBagiTokens.Sizes.iconBadgeSmall
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(if (isCompact) CanBagiTokens.Spacing.innerPadding else CanBagiTokens.Spacing.itemGap),
                    verticalArrangement = Arrangement.spacedBy(
                        if (isCompact) CanBagiTokens.Spacing.compactGap else CanBagiTokens.Spacing.innerPadding
                    )
                ) {
                    // 1) Konum satırı (yalnızca bu satır eski konumda sarı olur — G6b)
                    val (locText, locWarning) = formatActiveLocationRow(state)
                    val locColor = when {
                        !state.hasLocation && !state.isLocationFetching -> colors.error
                        locWarning -> colors.warning
                        else -> colors.success
                    }
                    val locBadgeBg = when {
                        !state.hasLocation && !state.isLocationFetching -> colors.errorContainer
                        locWarning -> colors.warningContainer
                        else -> colors.successContainer
                    }
                    val locIcon = if (state.hasLocation) CanBagiIcons.LocationOn else CanBagiIcons.LocationOff
                    val locEndIcon = when {
                        !state.hasLocation && !state.isLocationFetching -> CanBagiIcons.Error
                        locWarning -> CanBagiIcons.Warning
                        state.isLocationFetching -> CanBagiIcons.Info
                        else -> CanBagiIcons.CheckCircle
                    }
                    StatusListRow(
                        leadingIcon = locIcon,
                        badgeBackground = locBadgeBg,
                        badgeSize = statusBadgeSize,
                        text = locText,
                        trailingIcon = locEndIcon,
                        tint = locColor,
                        textColor = if (locWarning) colors.warning else colors.textPrimary,
                        contentDesc = "Konum durumu: $locText"
                    )

                    HorizontalDivider(
                        thickness = CanBagiTokens.Spacing.hairlineWidth,
                        color = colors.outline
                    )

                    // 2) Yayın satırı (G2: durduysa kırmızı ve tıklanabilir)
                    if (liveness.isStalled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                .clip(CanBagiTokens.Shapes.card)
                                .clickable { onRestartBroadcast() }
                                .padding(vertical = CanBagiTokens.Spacing.tinyGap)
                                .testTag("broadcast_stalled_row")
                                .semantics { contentDescription = "Yayın durdu yeniden başlat" }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(statusBadgeSize)
                                    .clip(CanBagiTokens.Shapes.button)
                                    .background(colors.errorContainer)
                            ) {
                                Icon(CanBagiIcons.Error, contentDescription = null, tint = colors.error, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
                            }
                            Text(
                                text = stringResource(R.string.status_broadcast_stopped_tap),
                                style = CanBagiTokens.Type.bodyBold,
                                color = colors.error,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(CanBagiIcons.Error, contentDescription = null, tint = colors.error, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
                        }
                    } else {
                        StatusListRow(
                            leadingIcon = CanBagiIcons.Bluetooth,
                            badgeBackground = colors.successContainer,
                            badgeSize = statusBadgeSize,
                            text = stringResource(R.string.status_broadcast_running),
                            trailingIcon = CanBagiIcons.CheckCircle,
                            tint = colors.success,
                            textColor = colors.textPrimary,
                            contentDesc = "Yayın durumu: Yayın sürüyor"
                        )
                    }

                    HorizontalDivider(
                        thickness = CanBagiTokens.Spacing.hairlineWidth,
                        color = colors.outline
                    )

                    // 3) Pil satırı (G6e: ≤%15 uyarısı PowerStateMachine kademesinden gelir)
                    val lowBat = state.isLowBatteryThrottled || (state.batteryPercent != null && state.batteryPercent <= 15)
                    val batText = when {
                        lowBat -> stringResource(R.string.status_battery_low_throttled)
                        state.batteryPercent != null -> stringResource(R.string.label_battery_level, state.batteryPercent)
                        else -> stringResource(R.string.label_battery_unknown)
                    }
                    StatusListRow(
                        leadingIcon = CanBagiIcons.Battery,
                        badgeBackground = if (lowBat) colors.warningContainer else colors.segmentedTrack,
                        badgeSize = statusBadgeSize,
                        text = batText,
                        trailingIcon = if (lowBat) CanBagiIcons.Warning else CanBagiIcons.CheckCircle,
                        tint = if (lowBat) colors.warning else colors.textSecondary,
                        textColor = if (lowBat) colors.warning else colors.textPrimary,
                        contentDesc = "Pil durumu: $batText"
                    )

                    // 4) Faz 9.5 G4: Aktif çağrı sırasında kritik ayar bozulursa (Bluetooth kapandı / arka plan kısıtlı) kırmızı uyarı
                    if (criticalHealthWarning != null) {
                        HorizontalDivider(
                            thickness = CanBagiTokens.Spacing.hairlineWidth,
                            color = colors.outline
                        )
                        StatusListRow(
                            leadingIcon = CanBagiIcons.Error,
                            badgeBackground = colors.errorContainer,
                            badgeSize = statusBadgeSize,
                            text = criticalHealthWarning,
                            trailingIcon = CanBagiIcons.Error,
                            tint = colors.error,
                            textColor = colors.error,
                            contentDesc = "Kritik ayar uyarısı: $criticalHealthWarning"
                        )
                    }
                }
            }

            // "Ayrıntılar" (açılır, varsayılan KAPALI — teknik terim YOK; bilgi metni varsayılan olarak burada)
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .clickable { detailsExpanded = !detailsExpanded }
                            .semantics { contentDescription = "Ayrıntıları aç veya kapat" }
                    ) {
                        Text(
                            text = stringResource(R.string.label_details_toggle),
                            style = CanBagiTokens.Type.bodyBold,
                            color = colors.textPrimary
                        )
                        Icon(
                            imageVector = if (detailsExpanded) CanBagiIcons.ExpandLess else CanBagiIcons.ExpandMore,
                            contentDescription = null,
                            tint = colors.textPrimary
                        )
                    }
                    if (detailsExpanded) {
                        val elapsedMin = if (liveness.elapsedBroadcastMinutes > 0) {
                            liveness.elapsedBroadcastMinutes
                        } else {
                            state.sosStartedMonotonicMs?.let { ((nowMonotonicMs - it).coerceAtLeast(0L) / 60_000L).toInt() } ?: 0
                        }
                        val runningMinutesText = stringResource(R.string.label_broadcast_running_minutes, elapsedMin)
                        val accText = state.locationAccuracyMeters?.let { "Konum doğruluğu: yaklaşık $it m" } ?: "Konum doğruluğu: bilinmiyor"
                        Column(
                            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap),
                            modifier = Modifier.padding(top = CanBagiTokens.Spacing.compactGap)
                        ) {
                            Text(stringResource(R.string.active_power_tip), style = CanBagiTokens.Type.secondary, color = colors.info)
                            Text(stringResource(R.string.label_sos_elapsed, elapsedMin), style = CanBagiTokens.Type.secondary, color = colors.textSecondary)
                            Text("Kişi sayısı: ${state.peopleCount}", style = CanBagiTokens.Type.secondary, color = colors.textSecondary)
                            if (state.triageTags.isNotEmpty()) {
                                Text(
                                    text = "Durum bilgisi: ${TriageNoteCodec.formatHumanTurkish(state.triageTags)}",
                                    style = CanBagiTokens.Type.secondary,
                                    color = colors.textSecondary
                                )
                            }
                            Text(runningMinutesText, style = CanBagiTokens.Type.secondary, color = colors.textSecondary)
                            Text(accText, style = CanBagiTokens.Type.secondary, color = colors.textSecondary)
                            Text(stringResource(R.string.details_airplane_tip), style = CanBagiTokens.Type.secondary, color = colors.textSecondary)
                        }
                    }
                }
            }

            // Yakın arama araçları (Düdük + Flaş + Çevrimdışı SMS Taslağı — "Ayrıntılar" kartının altında yer alır)
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_aux_tools_card")
            ) {
                Column(
                    modifier = Modifier.padding(if (isCompact) CanBagiTokens.Spacing.innerPadding else CanBagiTokens.Spacing.itemGap),
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    Text(
                        text = stringResource(R.string.active_aux_tools_title),
                        style = CanBagiTokens.Type.secondaryBold,
                        color = colors.textPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                    ) {
                        Button(
                            onClick = onToggleWhistle,
                            shape = CanBagiTokens.Shapes.actionRounded,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (auxState.whistleEnabled) colors.warning else colors.segmentedTrack,
                                contentColor = if (auxState.whistleEnabled) colors.onPrimaryAction else colors.textPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                .testTag("btn_aux_whistle")
                        ) {
                            Text(
                                text = stringResource(if (auxState.whistleEnabled) R.string.btn_aux_whistle_on else R.string.btn_aux_whistle),
                                style = CanBagiTokens.Type.secondaryBold,
                                textAlign = TextAlign.Center
                            )
                        }
                        Button(
                            onClick = onToggleFlash,
                            enabled = auxState.flashSupported,
                            shape = CanBagiTokens.Shapes.actionRounded,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (auxState.flashEnabled) colors.info else colors.segmentedTrack,
                                contentColor = if (auxState.flashEnabled) colors.onPrimaryAction else colors.textPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                .testTag("btn_aux_flash")
                        ) {
                            Text(
                                text = stringResource(if (auxState.flashEnabled) R.string.btn_aux_flash_on else R.string.btn_aux_flash),
                                style = CanBagiTokens.Type.secondaryBold,
                                textAlign = TextAlign.Center
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenSmsDraft,
                            shape = CanBagiTokens.Shapes.actionRounded,
                            border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                .testTag("btn_active_sms_draft")
                        ) {
                            Text(
                                text = stringResource(R.string.btn_aux_sms),
                                style = CanBagiTokens.Type.secondaryBold,
                                color = colors.textPrimary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    if (auxState.whistleAutoPausedForBattery || auxState.flashAutoPausedForBattery) {
                        Text(
                            text = stringResource(R.string.aux_battery_protected),
                            style = CanBagiTokens.Type.secondary,
                            color = colors.warning,
                            modifier = Modifier.testTag("aux_battery_protected_note")
                        )
                    }
                }
            }

            // Faz 9.4 G2: İlk açılışta 10 sn görünür bilgi kartı (kapatılabilir ve kendiliğinden kapanır)
            if (tipVisible) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.infoContainer),
                    shape = CanBagiTokens.Shapes.card,
                    elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("active_auto_dismiss_tip")
                ) {
                    Row(
                        modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                    ) {
                        Icon(CanBagiIcons.Info, contentDescription = null, tint = colors.info, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
                        Text(
                            text = stringResource(R.string.active_power_tip),
                            style = CanBagiTokens.Type.body,
                            color = colors.info,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { tipVisible = false },
                            modifier = Modifier
                                .size(CanBagiTokens.Sizes.minTouchTarget)
                                .semantics { contentDescription = "Güç önerisini kapat" }
                        ) {
                            Icon(CanBagiIcons.Close, contentDescription = "Kapat", tint = colors.info)
                        }
                    }
                }
            }
            } // end else (sheetStep == HIDDEN)
        }

        // Faz 9.4 G1: Alt eylem çubuğu — kaydırılan içeriğin DIŞINDA, alta sabitlenmiş, gölgesiz, üstte ince ayırıcı çizgi
        if (sheetStep == StopSheetStep.HIDDEN) {
            Surface(
                color = colors.background,
                shadowElevation = CanBagiTokens.Spacing.elevationNone,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_pinned_bottom_bar")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    HorizontalDivider(color = colors.outline)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = CanBagiTokens.Spacing.screenPadding,
                                vertical = CanBagiTokens.Spacing.itemGap
                            ),
                        verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                    ) {
                        Button(
                            onClick = onCall112,
                            shape = CanBagiTokens.Shapes.actionRounded,
                            border = BorderStroke(
                                CanBagiTokens.Spacing.borderWidth,
                                colors.primaryAction.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                            ),
                            elevation = ButtonDefaults.buttonElevation(
                                defaultElevation = CanBagiTokens.Spacing.elevationNone,
                                pressedElevation = CanBagiTokens.Spacing.elevationNone
                            ),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.errorContainer,
                                contentColor = colors.primaryAction
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                                .testTag("btn_call_112")
                                .semantics { contentDescription = "112 acil arama ekranını aç" }
                        ) {
                            Icon(CanBagiIcons.Call, contentDescription = null, tint = colors.primaryAction, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
                            Spacer(modifier = Modifier.width(CanBagiTokens.Spacing.compactGap))
                            Text(
                                text = stringResource(R.string.btn_call_112_short),
                                style = CanBagiTokens.Type.buttonLabel,
                                color = colors.primaryAction
                            )
                        }

                        OutlinedButton(
                            onClick = { sheetStep = StopSheetStep.WHY_STOP },
                            shape = CanBagiTokens.Shapes.actionRounded,
                            border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.surface,
                                contentColor = colors.textPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                                .testTag("btn_stop_call")
                                .semantics { contentDescription = "Çağrıyı durdur seçeneklerini aç" }
                        ) {
                            Text(
                                text = stringResource(R.string.btn_stop_call),
                                style = CanBagiTokens.Type.buttonLabel,
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun StatusListRow(
    leadingIcon: ImageVector,
    badgeBackground: Color,
    badgeSize: Dp,
    text: String,
    trailingIcon: ImageVector,
    tint: Color,
    textColor: Color,
    contentDesc: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = contentDesc }
    ) {
        Box(
            modifier = Modifier
                .width(CanBagiTokens.Spacing.accentBarWidth)
                .height(badgeSize)
                .clip(CanBagiTokens.Shapes.accentBar)
                .background(tint)
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(badgeSize)
                .clip(CanBagiTokens.Shapes.button)
                .background(badgeBackground)
        ) {
            Icon(leadingIcon, contentDescription = null, tint = tint, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
        }
        Text(
            text = text,
            style = CanBagiTokens.Type.body,
            color = textColor,
            modifier = Modifier.weight(1f)
        )
        Icon(trailingIcon, contentDescription = null, tint = tint, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
    }
}

/**
 * Faz 9.3 G3 — Alttan açılan Çağrıyı Durdurma onay sayfası (Bottom Sheet).
 * - "Vazgeç, çağrı sürsün" ÜSTTE, BASKIN (dolu bilgi renginde, 72dp) ve varsayılan odaktadır.
 * - %200 yazı boyutunda taşmaz (dikey kaydırmalı).
 */
@Composable
fun StopSosBottomSheetOverlay(
    step: StopSheetStep,
    onKeepRunning: () -> Unit,
    onChooseCancel: () -> Unit,
    onChooseSafe: () -> Unit,
    onConfirmCancel: () -> Unit,
    onConfirmSafe: () -> Unit
) {
    val colors = LocalCanBagiColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = CanBagiTokens.Spacing.sectionGap)
            .background(colors.surface, CanBagiTokens.Shapes.bottomSheet)
            .border(CanBagiTokens.Spacing.borderWidth, colors.outline, CanBagiTokens.Shapes.bottomSheet)
            .padding(CanBagiTokens.Spacing.screenPadding)
            .testTag("stop_sos_bottom_sheet")
            .semantics { contentDescription = "Çağrıyı durdurma onay sayfası" },
        verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
    ) {
            // Faz 10 G1/G2: Bottom sheet üst tutamaç çubuğu (grabber 36x5dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = CanBagiTokens.Spacing.tinyGap),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(CanBagiTokens.Sizes.grabberWidth)
                        .height(CanBagiTokens.Sizes.grabberHeight)
                        .clip(CanBagiTokens.Shapes.grabber)
                        .background(colors.outline)
                        .testTag("sheet_grabber")
                )
            }
            when (step) {
                StopSheetStep.WHY_STOP -> {
                    Text(
                        text = stringResource(R.string.sheet_why_stop_title),
                        style = CanBagiTokens.Type.statusTitle,
                        color = colors.textPrimary
                    )
                    // BASKIN (dolu bilgi renginde, 64dp+, EN ÜSTTE)
                    Button(
                        onClick = onKeepRunning,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.info,
                            contentColor = if (colors.isDark) colors.background else colors.onPrimaryAction
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.bottomSheetButtonHeight)
                            .testTag("sheet_primary_keep_running")
                            .semantics { contentDescription = "Vazgeç çağrı sürsün" }
                    ) {
                        Text(stringResource(R.string.sheet_btn_keep_running), style = CanBagiTokens.Type.buttonLabel)
                    }
                    OutlinedButton(
                        onClick = onChooseCancel,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.segmentedTrack,
                            contentColor = colors.textPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.bottomSheetButtonHeight)
                            .semantics { contentDescription = "Yardıma gerek kalmadı seçeneği" }
                    ) {
                        Text(stringResource(R.string.sheet_btn_no_longer_needed), style = CanBagiTokens.Type.buttonLabel, color = colors.textPrimary)
                    }
                    OutlinedButton(
                        onClick = onChooseSafe,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.segmentedTrack,
                            contentColor = colors.textPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.bottomSheetButtonHeight)
                            .semantics { contentDescription = "Güvendeyim seçeneği" }
                    ) {
                        Text(stringResource(R.string.sheet_btn_im_safe), style = CanBagiTokens.Type.buttonLabel, color = colors.textPrimary)
                    }
                }
                StopSheetStep.CONFIRM_CANCEL -> {
                    Text(stringResource(R.string.sheet_cancel_title), style = CanBagiTokens.Type.statusTitle, color = colors.textPrimary)
                    Text(stringResource(R.string.sheet_cancel_body), style = CanBagiTokens.Type.body, color = colors.textSecondary)
                    Button(
                        onClick = onKeepRunning,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.info,
                            contentColor = if (colors.isDark) colors.background else colors.onPrimaryAction
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.bottomSheetButtonHeight)
                            .testTag("sheet_primary_keep_running")
                            .semantics { contentDescription = "Vazgeç çağrı sürsün" }
                    ) {
                        Text(stringResource(R.string.sheet_btn_keep_running), style = CanBagiTokens.Type.buttonLabel)
                    }
                    OutlinedButton(
                        onClick = onConfirmCancel,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        border = BorderStroke(
                            CanBagiTokens.Spacing.borderWidth,
                            colors.error.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.errorContainer,
                            contentColor = colors.error
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.bottomSheetButtonHeight)
                            .semantics { contentDescription = "Evet çağrıyı durdur" }
                    ) {
                        Text(stringResource(R.string.sheet_cancel_confirm), style = CanBagiTokens.Type.buttonLabel, color = colors.error)
                    }
                }
                StopSheetStep.CONFIRM_SAFE -> {
                    Text(stringResource(R.string.sheet_safe_title), style = CanBagiTokens.Type.statusTitle, color = colors.textPrimary)
                    Text(stringResource(R.string.sheet_safe_body), style = CanBagiTokens.Type.body, color = colors.textSecondary)
                    Button(
                        onClick = onKeepRunning,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.info,
                            contentColor = if (colors.isDark) colors.background else colors.onPrimaryAction
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.bottomSheetButtonHeight)
                            .testTag("sheet_primary_keep_running")
                            .semantics { contentDescription = "Vazgeç" }
                    ) {
                        Text(stringResource(R.string.sheet_safe_dismiss), style = CanBagiTokens.Type.buttonLabel)
                    }
                    OutlinedButton(
                        onClick = onConfirmSafe,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        border = BorderStroke(
                            CanBagiTokens.Spacing.borderWidth,
                            colors.success.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.successContainer,
                            contentColor = colors.success
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.bottomSheetButtonHeight)
                            .semantics { contentDescription = "Evet güvendeyim" }
                    ) {
                        Text(stringResource(R.string.sheet_safe_confirm), style = CanBagiTokens.Type.buttonLabel, color = colors.success)
                    }
                }
                StopSheetStep.HIDDEN -> Unit
            }
    }
}

/**
 * Faz 9.3 — EKRAN 3: GÖNÜLLÜ ("Yakınımdakiler").
 * - "gözlem/güncelleme/seq" kelimeleri YASAK; "X dk önce duyuldu" + "N kez duyuldu".
 * - Sunucu/internet durum satırı + Bekleyen: N (G6d).
 */
@Composable
fun VolunteerNearbySection(
    records: List<StoredMessageRecord>,
    isInternetAvailable: Boolean = true,
    pendingCount: Int = records.count { !it.uploadedToServer },
    nowMonotonicMs: Long? = null
) {
    val colors = LocalCanBagiColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .padding(CanBagiTokens.Spacing.screenPadding),
        verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
    ) {
        // Sabit sakin bilgi kartı (bilgi renginde)
        Card(
            colors = CardDefaults.cardColors(containerColor = colors.infoContainer),
            shape = CanBagiTokens.Shapes.card,
            elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(CanBagiIcons.Info, contentDescription = null, tint = colors.info, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
                Text(
                    text = stringResource(R.string.volunteer_calm_info),
                    style = CanBagiTokens.Type.body,
                    color = colors.info
                )
            }
        }

        // Sunucu/internet durum satırı (G6d)
        Card(
            colors = CardDefaults.cardColors(containerColor = colors.surface),
            shape = CanBagiTokens.Shapes.card,
            elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    Icon(
                        imageVector = if (isInternetAvailable) CanBagiIcons.Wifi else CanBagiIcons.WifiOff,
                        contentDescription = null,
                        tint = if (isInternetAvailable) colors.success else colors.warning,
                        modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                    )
                    Text(
                        text = if (isInternetAvailable) {
                            stringResource(R.string.volunteer_online_status)
                        } else {
                            stringResource(R.string.volunteer_offline_status)
                        },
                        style = CanBagiTokens.Type.bodyBold,
                        color = colors.textPrimary
                    )
                }
                Text(
                    text = stringResource(R.string.volunteer_pending_count, pendingCount),
                    style = CanBagiTokens.Type.body,
                    color = colors.textSecondary
                )
            }
        }

        if (records.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                shape = CanBagiTokens.Shapes.card,
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(CanBagiTokens.Spacing.sectionGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
                ) {
                    Icon(
                        imageVector = CanBagiIcons.LocationOn,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(CanBagiTokens.Sizes.iconLarge)
                    )
                    Text(
                        text = stringResource(R.string.volunteer_empty_title),
                        style = CanBagiTokens.Type.statusTitle,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.volunteer_empty_sub),
                        style = CanBagiTokens.Type.body,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            for (rec in records) {
                VolunteerCallCard(record = rec, nowMonotonicMs = nowMonotonicMs)
            }
        }
    }
}

@Composable
private fun VolunteerCallCard(
    record: StoredMessageRecord,
    nowMonotonicMs: Long?
) {
    val colors = LocalCanBagiColors.current
    var expanded by remember { mutableStateOf(false) }
    val minsAgo = if (nowMonotonicMs != null && nowMonotonicMs >= record.lastUpdatedMs) {
        ((nowMonotonicMs - record.lastUpdatedMs) / 60_000L).toInt()
    } else {
        record.ageMinutes
    }
    val sent = record.uploadedToServer
    val badgeColor = if (sent) colors.success else colors.warning
    val badgeBg = if (sent) colors.successContainer else colors.warningContainer
    val badgeIcon = if (sent) CanBagiIcons.CheckCircle else CanBagiIcons.Info
    val badgeText = if (sent) stringResource(R.string.volunteer_badge_sent) else stringResource(R.string.volunteer_badge_saved)

    Card(
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        shape = CanBagiTokens.Shapes.card,
        elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
        ) {
            Text(
                text = stringResource(R.string.volunteer_heard_ago, minsAgo),
                style = CanBagiTokens.Type.bodyBold,
                color = colors.textPrimary
            )
            Text(
                text = stringResource(R.string.volunteer_heard_times, record.sightingCount),
                style = CanBagiTokens.Type.body,
                color = colors.textSecondary
            )
            Surface(color = badgeBg, shape = CanBagiTokens.Shapes.pill) {
                Row(
                    modifier = Modifier.padding(horizontal = CanBagiTokens.Spacing.itemGap, vertical = CanBagiTokens.Spacing.compactGap),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    Icon(badgeIcon, contentDescription = null, tint = badgeColor, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
                    Text(badgeText, style = CanBagiTokens.Type.bodyBold, color = badgeColor)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                    .clickable { expanded = !expanded }
                    .semantics { contentDescription = "Çağrı ayrıntılarını göster" }
            ) {
                Text(
                    text = stringResource(R.string.label_details_toggle),
                    style = CanBagiTokens.Type.secondaryBold,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) CanBagiIcons.ExpandLess else CanBagiIcons.ExpandMore,
                    contentDescription = null,
                    tint = colors.textSecondary
                )
            }
            if (expanded) {
                Text(
                    text = "Kısa kimlik: ${record.kisaIdHex.take(6)}",
                    style = CanBagiTokens.Type.secondary,
                    color = colors.textSecondary
                )
            }
        }
    }
}

/**
 * Faz 9 C3 / 9.3 — Seans Raporu (yalnızca geliştirici/test dişli menüsünde).
 */
@Composable
fun SessionReportSection(
    deviceSummaryLine: String,
    sessionSummary: SessionSummary,
    onRefreshSummary: () -> Unit,
    onShareReport: () -> Unit,
    userNote: String = "",
    onUserNoteChanged: (String) -> Unit = {},
    onResetSession: (() -> Unit)? = null,
    sessionRole: String = "",
    onSessionRoleChanged: (String) -> Unit = {},
    sessionRangeMeters: String = "",
    onSessionRangeMetersChanged: (String) -> Unit = {}
) {
    val colors = LocalCanBagiColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        shape = CanBagiTokens.Shapes.card,
        elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
        ) {
            Text(
                text = "Seans Raporu (Test)",
                style = CanBagiTokens.Type.statusTitle,
                color = colors.textPrimary
            )
            Text(
                text = deviceSummaryLine,
                style = CanBagiTokens.Type.secondary,
                color = colors.textSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
            ) {
                OutlinedTextField(
                    value = sessionRole,
                    onValueChange = onSessionRoleChanged,
                    label = { Text("Rol (Yayıncı / Alıcı)", style = CanBagiTokens.Type.secondary) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = sessionRangeMeters,
                    onValueChange = onSessionRangeMetersChanged,
                    label = { Text("Aralık (m)", style = CanBagiTokens.Type.secondary) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = userNote,
                onValueChange = onUserNoteChanged,
                label = { Text("Ölçüm notu (1-2 cümle)", style = CanBagiTokens.Type.secondary) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = sessionSummary.formatText(),
                style = CanBagiTokens.Type.secondary,
                color = colors.textPrimary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
            ) {
                OutlinedButton(
                    onClick = onRefreshSummary,
                    shape = CanBagiTokens.Shapes.button,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                        .semantics { contentDescription = "Seans özetini yenile" }
                ) { Text("Yenile", style = CanBagiTokens.Type.secondaryBold) }
                Button(
                    onClick = onShareReport,
                    shape = CanBagiTokens.Shapes.button,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                        .semantics { contentDescription = "Seans raporunu metin dosyası olarak paylaş" }
                ) { Text("Paylaş (.txt)", style = CanBagiTokens.Type.secondaryBold) }
            }
            if (onResetSession != null) {
                OutlinedButton(
                    onClick = onResetSession,
                    shape = CanBagiTokens.Shapes.button,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                        .semantics { contentDescription = "Seansı sıfırla" }
                ) { Text("Seansı sıfırla", style = CanBagiTokens.Type.secondaryBold) }
            }
        }
    }
}

/**
 * Faz 10 G1/G3 — Ana uygulama kabuğu 2 sekmeli alt gezinme çubuğu ("Yardım İste" / "Çevremde").
 * Seçili mavi (colors.info), zemin kart rengi %94 opak (BLUR YOK), yeni çağrıda kırmızı rozet (1–9 / "9+").
 * Aktif çağrı sırasında gizlenir; çağrı bitince geri gelir.
 */
@Composable
fun CanBagiBottomNavBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    nearbyBadgeCount: Int = 0
) {
    val colors = LocalCanBagiColors.current
    val dockBg = if (colors.isDark) colors.surface else colors.textPrimary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .navigationBarsPadding()
            .padding(
                horizontal = CanBagiTokens.Spacing.dockHorizontalInset,
                vertical = CanBagiTokens.Spacing.dockVerticalPadding
            )
            .testTag("canbagi_bottom_nav_bar")
    ) {
        Surface(
            color = dockBg,
            shape = CanBagiTokens.Shapes.dock,
            border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
            shadowElevation = CanBagiTokens.Spacing.elevationSubtle,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CanBagiTokens.Sizes.bottomBarHeight)
                    .padding(horizontal = CanBagiTokens.Spacing.compactGap),
                horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CanBagiBottomNavTab(
                    label = stringResource(R.string.nav_ask_help),
                    icon = CanBagiIcons.SosBeacon,
                    selected = selectedTab == 0,
                    badgeText = null,
                    onClick = { onSelectTab(0) },
                    modifier = Modifier.weight(1f)
                )
                CanBagiBottomNavTab(
                    label = stringResource(R.string.nav_nearby),
                    icon = CanBagiIcons.Radar,
                    selected = selectedTab == 1,
                    badgeText = com.canbagi.app.domain.NearbyBadgeTracker.formatBadge(nearbyBadgeCount),
                    onClick = { onSelectTab(1) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CanBagiBottomNavTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalCanBagiColors.current
    val selectedPillBg = if (colors.isDark) colors.infoContainer else colors.surface
    val unselectedContent = if (colors.isDark) colors.textSecondary else colors.outline
    val tint = if (selected) colors.info else unselectedContent

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap, Alignment.CenterHorizontally),
        modifier = modifier
            .height(CanBagiTokens.Sizes.bottomBarHeight - CanBagiTokens.Spacing.compactGap)
            .clip(CanBagiTokens.Shapes.dock)
            .background(if (selected) selectedPillBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = CanBagiTokens.Spacing.compactGap)
            .semantics { contentDescription = "$label sekmesi" }
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
        Text(
            text = label,
            style = if (selected) CanBagiTokens.Type.secondaryBold else CanBagiTokens.Type.secondary,
            color = tint,
            maxLines = 1
        )
        if (badgeText != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = CanBagiTokens.Sizes.badgeMinSize)
                    .clip(CanBagiTokens.Shapes.pill)
                    .background(colors.primaryAction)
                    .padding(horizontal = CanBagiTokens.Spacing.compactGap)
                    .testTag("nearby_tab_badge")
            ) {
                Text(
                    text = badgeText,
                    style = CanBagiTokens.Type.note,
                    color = colors.onPrimaryAction
                )
            }
        }
    }
}
