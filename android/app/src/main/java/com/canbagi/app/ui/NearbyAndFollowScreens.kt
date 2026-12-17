package com.canbagi.app.ui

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.canbagi.app.R
import com.canbagi.app.domain.CarrierBeaconState
import com.canbagi.app.domain.FollowIndicatorState
import com.canbagi.app.domain.FollowSignalUiState
import com.canbagi.app.domain.NearbyCallItem
import com.canbagi.app.domain.NearbyCallSorter
import com.canbagi.app.domain.ServerReachability
import com.canbagi.app.domain.ServerStatusFormatter
import com.canbagi.app.domain.SignalStrengthLevel
import com.canbagi.app.ui.theme.CanBagiIcons
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.app.ui.theme.LocalCanBagiColors

/**
 * Faz 10 G3 — "Çevremde" sekmesi (Ekran 3'ün yeni tasarımı; "Yakınımdakiler" adı kaldırıldı).
 * - İnternetsiz ve sunucusuz olarak yakındaki yardım çağrılarını en güçlü güncel sinyal üstte olacak şekilde listeler.
 * - Mesafe, metre veya koordinat ASLA gösterilmez.
 */
@Composable
fun NearbyAroundMeScreen(
    items: List<NearbyCallItem>,
    isInternetAvailable: Boolean,
    pendingCount: Int,
    consentAccepted: Boolean = true,
    bluetoothEnabled: Boolean = true,
    hasRequiredPermissions: Boolean = true,
    serverUrl: String = "",
    serverReachability: ServerReachability = ServerReachability.REACHABLE,
    isScanRateLimited: Boolean = false,
    scanListeningActive: Boolean = true,
    scanNotStartedReason: String? = null,
    onRetryOrFixScan: () -> Unit = {},
    onSelectCall: (NearbyCallItem) -> Unit = {},
    onOpenBluetooth: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onRequestConsent: () -> Unit = {},
    topInsets: WindowInsets = WindowInsets.statusBars
) {
    val colors = LocalCanBagiColors.current
    val sorted = NearbyCallSorter.sort(items)
    var relayedInfoItem by remember { mutableStateOf<NearbyCallItem?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(topInsets)
            .padding(
                horizontal = CanBagiTokens.Spacing.screenPadding,
                vertical = CanBagiTokens.Spacing.compactGap
            ),
        verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
    ) {
        // Büyük Başlık "Çevremde" (34sp kalın)
        Text(
            text = stringResource(R.string.nearby_title),
            style = CanBagiTokens.Type.largeTitle,
            color = colors.textPrimary,
            modifier = Modifier.testTag("nearby_large_title")
        )

        // Rıza yoksa net kart + İzin Ver düğmesi
        if (!consentAccepted) {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.warningContainer),
                shape = CanBagiTokens.Shapes.card,
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("nearby_no_consent_card")
            ) {
                Column(
                    modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
                ) {
                    Text(
                        text = stringResource(R.string.nearby_no_consent),
                        style = CanBagiTokens.Type.bodyBold,
                        color = colors.warning
                    )
                    Button(
                        onClick = onRequestConsent,
                        shape = CanBagiTokens.Shapes.button,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.info,
                            contentColor = colors.onPrimaryAction
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .semantics { contentDescription = "Çevremde için izin ver" }
                    ) {
                        Text(
                            text = stringResource(R.string.nearby_action_grant_consent),
                            style = CanBagiTokens.Type.buttonLabel
                        )
                    }
                }
            }
        } else {
            // Özet kartı (sabit üst): üstte canlı enstrüman durum şeridi + büyük rakam birincil metin renginde (Faz 10.1 G3)
            val summaryAccentColor = if (!bluetoothEnabled || !hasRequiredPermissions || !scanListeningActive) {
                colors.warning
            } else {
                colors.success
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("nearby_summary_card")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(CanBagiTokens.Spacing.accentBarWidth)
                        .background(summaryAccentColor)
                )
                Column(
                    modifier = Modifier.padding(
                        horizontal = CanBagiTokens.Spacing.itemGap,
                        vertical = CanBagiTokens.Spacing.innerPadding
                    ),
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    if (sorted.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.tinyGap)
                            ) {
                                Text(
                                    text = stringResource(R.string.volunteer_empty_title),
                                    style = CanBagiTokens.Type.subtitle,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = stringResource(R.string.volunteer_empty_sub),
                                    style = CanBagiTokens.Type.secondary,
                                    color = colors.textSecondary
                                )
                            }
                            Spacer(modifier = Modifier.width(CanBagiTokens.Spacing.compactGap))
                            MiniScanningRadar(
                                isListening = bluetoothEnabled && hasRequiredPermissions && scanListeningActive
                            )
                        }
                    } else {
                        val activeCount = sorted.count { !it.isNotHeard && !it.isRelayed }
                        val relayedCount = sorted.count { it.isRelayed }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.tinyGap)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding)
                                ) {
                                    Surface(
                                        color = colors.segmentedTrack,
                                        shape = CanBagiTokens.Shapes.iconBadge,
                                        border = BorderStroke(CanBagiTokens.Spacing.hairlineWidth, colors.outline)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .heightIn(min = CanBagiTokens.Sizes.iconBadgeSize)
                                                .padding(
                                                    horizontal = CanBagiTokens.Spacing.itemGap,
                                                    vertical = CanBagiTokens.Spacing.tinyGap
                                                )
                                        ) {
                                            Text(
                                                text = activeCount.toString(),
                                                style = CanBagiTokens.Type.largeTitle,
                                                color = colors.textPrimary,
                                                modifier = Modifier.testTag("nearby_summary_count_number")
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(R.string.nearby_summary_count, activeCount),
                                        style = CanBagiTokens.Type.subtitle,
                                        color = colors.textPrimary
                                    )
                                }
                                if (relayedCount > 0) {
                                    Text(
                                        text = stringResource(R.string.nearby_summary_relayed_line, relayedCount),
                                        style = CanBagiTokens.Type.secondaryBold,
                                        color = colors.info,
                                        modifier = Modifier.testTag("nearby_summary_relayed_line")
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(CanBagiTokens.Spacing.compactGap))
                            MiniScanningRadar(
                                isListening = bluetoothEnabled && hasRequiredPermissions && scanListeningActive
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = CanBagiTokens.Spacing.hairlineWidth,
                        color = colors.outline
                    )

                    // Tek satır dinleme durumu: Dinleniyor / Bluetooth kapalı / İzin gerekli
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .testTag("nearby_listen_status_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap),
                            modifier = Modifier.weight(1f)
                        ) {
                            val statusIcon = when {
                                !bluetoothEnabled -> CanBagiIcons.Bluetooth
                                !hasRequiredPermissions -> CanBagiIcons.Warning
                                !scanListeningActive -> CanBagiIcons.Warning
                                else -> CanBagiIcons.Bluetooth
                            }
                            val statusColor = when {
                                !bluetoothEnabled || !hasRequiredPermissions || !scanListeningActive -> colors.warning
                                else -> colors.success
                            }
                            val statusText = when {
                                !bluetoothEnabled -> stringResource(R.string.nearby_status_bt_off)
                                !hasRequiredPermissions -> stringResource(R.string.nearby_status_perm_needed)
                                !scanListeningActive -> stringResource(
                                    R.string.nearby_status_not_started,
                                    scanNotStartedReason?.ifBlank { "bekleniyor" } ?: "bekleniyor"
                                )
                                else -> stringResource(R.string.nearby_status_listening)
                            }
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                            )
                            Text(
                                text = statusText,
                                style = CanBagiTokens.Type.secondaryBold,
                                color = statusColor
                            )
                        }
                        if (!bluetoothEnabled) {
                            OutlinedButton(
                                onClick = onOpenBluetooth,
                                shape = CanBagiTokens.Shapes.button,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.warning),
                                modifier = Modifier
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .testTag("nearby_btn_open_bt")
                            ) {
                                Text(
                                    text = stringResource(R.string.nearby_action_open),
                                    style = CanBagiTokens.Type.secondaryBold,
                                    color = colors.warning
                                )
                            }
                        } else if (!hasRequiredPermissions) {
                            OutlinedButton(
                                onClick = onOpenSettings,
                                shape = CanBagiTokens.Shapes.button,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.warning),
                                modifier = Modifier
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .testTag("nearby_btn_open_settings")
                            ) {
                                Text(
                                    text = stringResource(R.string.nearby_action_settings),
                                    style = CanBagiTokens.Type.secondaryBold,
                                    color = colors.warning
                                )
                            }
                        } else if (!scanListeningActive) {
                            OutlinedButton(
                                onClick = onRetryOrFixScan,
                                shape = CanBagiTokens.Shapes.button,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.warning),
                                modifier = Modifier
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .testTag("nearby_btn_retry_scan")
                            ) {
                                Text(
                                    text = stringResource(R.string.nearby_action_open),
                                    style = CanBagiTokens.Type.secondaryBold,
                                    color = colors.warning
                                )
                            }
                        }
                    }
                }
            }

            // Faz 10.1 G1: Güvenlik kartı özet kartının HEMEN ALTINDA, sabit (liste kaydırılır, kart sabit kalır; kompakt turuncu, maks 2 satır)
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.warningContainer),
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(
                    CanBagiTokens.Spacing.borderWidth,
                    colors.warning.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                ),
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("nearby_safety_info_card")
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = CanBagiTokens.Spacing.itemGap,
                        vertical = CanBagiTokens.Spacing.compactGap
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    Icon(
                        imageVector = CanBagiIcons.Warning,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                    )
                    Text(
                        text = stringResource(R.string.volunteer_calm_info),
                        style = CanBagiTokens.Type.secondary,
                        color = colors.warning,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Kaydırılabilir liste alanı (Faz 10.1 G5: 360x640dp'de en az 200dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("nearby_scrollable_content"),
                verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
            ) {
                if (sorted.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("nearby_calls_list_card"),
                        verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding)
                    ) {
                        sorted.forEach { item ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = colors.surface),
                                shape = CanBagiTokens.Shapes.card,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                NearbyCallRow(
                                    item = item,
                                    onClick = {
                                        if (item.isRelayed) {
                                            relayedInfoItem = item
                                        } else {
                                            onSelectCall(item)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // Faz 11 G1(d): ScanRestartGuard bekletme uyarısı
                if (isScanRateLimited) {
                    Text(
                        text = stringResource(R.string.nearby_scan_rate_limited),
                        style = CanBagiTokens.Type.secondaryBold,
                        color = colors.warning,
                        modifier = Modifier.testTag("nearby_scan_rate_limited_note")
                    )
                }

                // İnternet ve sunucu durumu satırı (listenin altında küçük, Faz 11 G9 iki durumu ayırır)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CanBagiTokens.Spacing.tinyGap)
                        .testTag("nearby_internet_row")
                ) {
                    Icon(
                        imageVector = if (isInternetAvailable) CanBagiIcons.Wifi else CanBagiIcons.WifiOff,
                        contentDescription = null,
                        tint = when {
                            !isInternetAvailable -> colors.warning
                            serverReachability == ServerReachability.REACHABLE -> colors.success
                            else -> colors.warning
                        },
                        modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                    )
                    val netStatusText = if (serverUrl.isNotBlank() || serverReachability != ServerReachability.REACHABLE) {
                        ServerStatusFormatter.formatNearbyNetworkAndServerStatus(
                            isInternetAvailable = isInternetAvailable,
                            serverUrl = serverUrl,
                            reachability = serverReachability,
                            pendingCount = pendingCount
                        )
                    } else {
                        val netText = if (isInternetAvailable) {
                            stringResource(R.string.volunteer_online_status)
                        } else {
                            stringResource(R.string.volunteer_offline_status)
                        }
                        "$netText · ${stringResource(R.string.volunteer_pending_count, pendingCount)}"
                    }
                    Text(
                        text = netStatusText,
                        style = CanBagiTokens.Type.secondary,
                        color = colors.textSecondary
                    )
                }
                Spacer(modifier = Modifier.height(CanBagiTokens.Spacing.itemGap))
            }
        }
    }

    relayedInfoItem?.let { info ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background.copy(alpha = 0.72f))
                .clickable(onClick = { relayedInfoItem = null }),
            contentAlignment = Alignment.BottomCenter
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                shape = CanBagiTokens.Shapes.card,
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(CanBagiTokens.Spacing.screenPadding)
                    .clickable(enabled = false, onClick = {})
                    .testTag("relayed_follow_info_sheet")
            ) {
                Column(
                    modifier = Modifier.padding(CanBagiTokens.Spacing.screenPadding),
                    verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = CanBagiTokens.Sizes.grabberWidth, height = CanBagiTokens.Sizes.grabberHeight)
                            .background(colors.outline, CanBagiTokens.Shapes.pill)
                            .testTag("sheet_grabber")
                    )
                    Text(
                        text = stringResource(R.string.nearby_relayed_sheet_title),
                        style = CanBagiTokens.Type.subtitle,
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(R.string.nearby_relayed_sheet_body),
                        style = CanBagiTokens.Type.body,
                        color = colors.textSecondary
                    )
                    if (info.peopleCount != null && info.peopleCount > 0) {
                        Text(
                            text = stringResource(R.string.nearby_relayed_people, info.peopleCount),
                            style = CanBagiTokens.Type.secondaryBold,
                            color = colors.textPrimary
                        )
                    }
                    Button(
                        onClick = { relayedInfoItem = null },
                        shape = CanBagiTokens.Shapes.button,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.info,
                            contentColor = colors.onPrimaryAction
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .testTag("btn_relayed_info_ok")
                    ) {
                        Text(
                            text = stringResource(R.string.nearby_relayed_sheet_ok),
                            style = CanBagiTokens.Type.buttonLabel
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
fun RelaySettingsSection(
    relayEnabled: Boolean,
    carrierState: CarrierBeaconState,
    onToggleRelay: (Boolean) -> Unit
) {
    val colors = LocalCanBagiColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        shape = CanBagiTokens.Shapes.card,
        elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("relay_settings_card")
    ) {
        Column(
            modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_relay_title),
                        style = CanBagiTokens.Type.statusTitle,
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(R.string.settings_relay_subtitle),
                        style = CanBagiTokens.Type.secondary,
                        color = colors.textSecondary
                    )
                }
                Switch(
                    checked = relayEnabled,
                    onCheckedChange = onToggleRelay,
                    modifier = Modifier.testTag("relay_toggle_switch")
                )
            }
            Text(
                text = carrierState.userStatusText,
                style = CanBagiTokens.Type.secondaryBold,
                color = if (carrierState.isActive) colors.success else colors.textSecondary
            )
        }
    }
}

/**
 * Faz 14.1 G1 — Yalnızca debug/test derlemelerinde görünen SOS ve Taşıyıcı yayın gücü seçicisi.
 * Release derlemesinde (`isDebugBuild = false`) hiçbir düğüm render edilmez.
 */
@Composable
fun TxPowerSettingsSection(
    isDebugBuild: Boolean,
    sosTxPower: com.canbagi.app.domain.AdvertiseTxPowerLevel,
    carrierTxPower: com.canbagi.app.domain.AdvertiseTxPowerLevel,
    onSelectSosTxPower: (com.canbagi.app.domain.AdvertiseTxPowerLevel) -> Unit,
    onSelectCarrierTxPower: (com.canbagi.app.domain.AdvertiseTxPowerLevel) -> Unit
) {
    if (!isDebugBuild) return
    val colors = LocalCanBagiColors.current
    val levels = com.canbagi.app.domain.AdvertiseTxPowerLevel.values().toList()
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        shape = CanBagiTokens.Shapes.card,
        elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tx_power_settings_card")
    ) {
        Column(
            modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
        ) {
            Text(
                text = "Yayın gücü (test)",
                style = CanBagiTokens.Type.statusTitle,
                color = colors.textPrimary
            )
            Text(
                text = "SOS yayın gücü (varsayılan: Yüksek)",
                style = CanBagiTokens.Type.secondary,
                color = colors.textSecondary
            )
            levels.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    pair.forEach { lvl ->
                        val selected = lvl == sosTxPower
                        if (selected) {
                            Button(
                                onClick = { onSelectSosTxPower(lvl) },
                                shape = CanBagiTokens.Shapes.button,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAction),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .testTag("tx_sos_${lvl.reportCode}")
                            ) {
                                Text(lvl.labelTr, style = CanBagiTokens.Type.secondaryBold, color = colors.onPrimaryAction)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onSelectSosTxPower(lvl) },
                                shape = CanBagiTokens.Shapes.button,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .testTag("tx_sos_${lvl.reportCode}")
                            ) {
                                Text(lvl.labelTr, style = CanBagiTokens.Type.secondaryBold, color = colors.textPrimary)
                            }
                        }
                    }
                }
            }
            Text(
                text = "Taşıyıcı yayın gücü (varsayılan: Orta)",
                style = CanBagiTokens.Type.secondary,
                color = colors.textSecondary
            )
            levels.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    pair.forEach { lvl ->
                        val selected = lvl == carrierTxPower
                        if (selected) {
                            Button(
                                onClick = { onSelectCarrierTxPower(lvl) },
                                shape = CanBagiTokens.Shapes.button,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAction),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .testTag("tx_carrier_${lvl.reportCode}")
                            ) {
                                Text(lvl.labelTr, style = CanBagiTokens.Type.secondaryBold, color = colors.onPrimaryAction)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onSelectCarrierTxPower(lvl) },
                                shape = CanBagiTokens.Shapes.button,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .testTag("tx_carrier_${lvl.reportCode}")
                            ) {
                                Text(lvl.labelTr, style = CanBagiTokens.Type.secondaryBold, color = colors.textPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NearbyCallRow(
    item: NearbyCallItem,
    onClick: () -> Unit
) {
    val colors = LocalCanBagiColors.current
    val rowAlpha = if (item.isStale || item.isNotHeard) CanBagiTokens.Motion.staleRowAlpha else 1f
    val rowAccentColor = when {
        item.isRelayed -> colors.info
        item.signalLevel == SignalStrengthLevel.STRONG -> colors.success
        item.signalLevel == SignalStrengthLevel.MEDIUM -> colors.info
        else -> colors.warning
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
            .alpha(rowAlpha)
            .clickable(onClick = onClick)
            .padding(CanBagiTokens.Spacing.itemGap)
            .testTag("nearby_call_row_${item.recordKey}")
            .semantics {
                contentDescription = if (item.isRelayed) {
                    "Aktarılan, ${item.ageMinutes} dk önce, ayrıntı için dokunun"
                } else {
                    "${item.ageMinutes} dk önce duyuldu, ${item.signalLevel.label}, takip etmek için dokunun"
                }
            }
    ) {
        Box(
            modifier = Modifier
                .width(CanBagiTokens.Spacing.accentBarWidth)
                .height(CanBagiTokens.Sizes.iconBadgeSize)
                .clip(CanBagiTokens.Shapes.accentBar)
                .background(rowAccentColor)
        )
        if (!item.isRelayed) {
            val badgeBg = when (item.signalLevel) {
                SignalStrengthLevel.STRONG -> colors.successContainer
                SignalStrengthLevel.MEDIUM -> colors.infoContainer
                SignalStrengthLevel.WEAK -> colors.warningContainer
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(CanBagiTokens.Sizes.iconBadgeSize)
                    .clip(CanBagiTokens.Shapes.iconBadge)
                    .background(badgeBg)
                    .testTag("signal_bars_${item.recordKey}")
            ) {
                SignalStrengthBars(level = item.signalLevel)
            }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(CanBagiTokens.Sizes.iconBadgeSize)
                    .clip(CanBagiTokens.Shapes.iconBadge)
                    .background(colors.infoContainer)
            ) {
                Icon(
                    imageVector = CanBagiIcons.Radar,
                    contentDescription = null,
                    tint = colors.info,
                    modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.tinyGap)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
            ) {
                Text(
                    text = if (item.isRelayed) {
                        stringResource(R.string.nearby_relayed_heard_ago, item.ageMinutes)
                    } else {
                        stringResource(R.string.volunteer_heard_ago, item.ageMinutes)
                    },
                    style = CanBagiTokens.Type.bodyBold,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (item.isNotHeard) {
                    Surface(
                        color = colors.segmentedTrack,
                        shape = CanBagiTokens.Shapes.pill
                    ) {
                        Text(
                            text = stringResource(R.string.nearby_badge_not_heard),
                            style = CanBagiTokens.Type.secondaryBold,
                            color = colors.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(
                                horizontal = CanBagiTokens.Spacing.compactGap,
                                vertical = CanBagiTokens.Spacing.tinyGap
                            )
                        )
                    }
                } else if (item.isStale) {
                    Surface(
                        color = colors.warningContainer,
                        shape = CanBagiTokens.Shapes.pill
                    ) {
                        Text(
                            text = stringResource(R.string.nearby_badge_stale),
                            style = CanBagiTokens.Type.secondaryBold,
                            color = colors.warning,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(
                                horizontal = CanBagiTokens.Spacing.compactGap,
                                vertical = CanBagiTokens.Spacing.tinyGap
                            )
                        )
                    }
                }
            }
            val subLine = when {
                item.isRelayed && item.peopleCount != null && item.peopleCount > 0 ->
                    stringResource(R.string.nearby_relayed_people, item.peopleCount)
                item.peopleCount != null && item.peopleCount > 0 ->
                    stringResource(R.string.nearby_heard_with_people, item.sightingCount, item.peopleCount)
                else ->
                    stringResource(R.string.volunteer_heard_times, item.sightingCount)
            }
            Text(
                text = subLine,
                style = CanBagiTokens.Type.secondary,
                color = colors.textSecondary
            )
            if (item.isRenewed && !item.isRelayed) {
                Text(
                    text = stringResource(R.string.nearby_badge_renewed),
                    style = CanBagiTokens.Type.secondaryBold,
                    color = colors.info
                )
            }
            if (!item.isRelayed) {
                val (sigFg, sigBg) = when (item.signalLevel) {
                    SignalStrengthLevel.STRONG -> colors.success to colors.successContainer
                    SignalStrengthLevel.MEDIUM -> colors.info to colors.infoContainer
                    SignalStrengthLevel.WEAK -> colors.textSecondary to colors.segmentedTrack
                }
                Surface(
                    color = sigBg,
                    shape = CanBagiTokens.Shapes.chip
                ) {
                    Text(
                        text = item.signalLevel.label,
                        style = CanBagiTokens.Type.secondaryBold,
                        color = sigFg,
                        modifier = Modifier.padding(
                            horizontal = CanBagiTokens.Spacing.compactGap,
                            vertical = CanBagiTokens.Spacing.tinyGap
                        )
                    )
                }
            }
            Text(
                text = if (item.uploadedToServer) {
                    stringResource(R.string.volunteer_badge_sent)
                } else {
                    stringResource(R.string.volunteer_badge_saved)
                },
                style = CanBagiTokens.Type.secondary,
                color = if (item.uploadedToServer) colors.success else colors.warning
            )
        }

        Icon(
            imageVector = CanBagiIcons.ChevronRight,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
        )
    }
}

@Composable
fun SignalStrengthBars(level: SignalStrengthLevel) {
    val colors = LocalCanBagiColors.current
    val activeColor = when (level) {
        SignalStrengthLevel.STRONG -> colors.success
        SignalStrengthLevel.MEDIUM -> colors.info
        SignalStrengthLevel.WEAK -> colors.warning
    }
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.tinyGap),
        modifier = Modifier.semantics { contentDescription = level.label }
    ) {
        Box(
            modifier = Modifier
                .width(CanBagiTokens.Sizes.signalBarWidth)
                .height(CanBagiTokens.Sizes.signalBarLowHeight)
                .clip(CanBagiTokens.Shapes.signalBar)
                .background(activeColor)
        )
        Box(
            modifier = Modifier
                .width(CanBagiTokens.Sizes.signalBarWidth)
                .height(CanBagiTokens.Sizes.signalBarMidHeight)
                .clip(CanBagiTokens.Shapes.signalBar)
                .background(if (level.bars >= 2) activeColor else colors.outline)
        )
        Box(
            modifier = Modifier
                .width(CanBagiTokens.Sizes.signalBarWidth)
                .height(CanBagiTokens.Sizes.signalBarHighHeight)
                .clip(CanBagiTokens.Shapes.signalBar)
                .background(if (level.bars >= 3) activeColor else colors.outline)
        )
    }
}

/**
 * Faz 10 G4 — "Ara" (Çağrıyı takip et) tam ekran görünümü.
 * - YALNIZCA bu ekranda FLAG_KEEP_SCREEN_ON etkinleştirilir ve çıkınca temizlenir.
 * - Mesafe, metre, yön oku, koordinat veya harita ASLA gösterilmez.
 */
fun followIndicatorTextColor(
    indicator: FollowIndicatorState,
    colors: com.canbagi.app.ui.theme.CanBagiColorPalette
): androidx.compose.ui.graphics.Color = when (indicator) {
    FollowIndicatorState.WARMING -> colors.success
    FollowIndicatorState.COOLING -> colors.warning
    FollowIndicatorState.STEADY -> colors.textSecondary
    FollowIndicatorState.MEASURING -> colors.info
    FollowIndicatorState.NO_SIGNAL -> colors.textSecondary
}

@Composable
fun FollowSignalScreen(
    uiState: FollowSignalUiState,
    onCall112: () -> Unit,
    onBack: () -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit = {},
    topInsets: WindowInsets = WindowInsets.statusBars,
    onSwitchToCandidate: () -> Unit = {}
) {
    val colors = LocalCanBagiColors.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val isCompact = screenHeightDp < CanBagiTokens.Sizes.compactScreenHeightThreshold.value
    val circleDiameter = if (isCompact) {
        CanBagiTokens.Sizes.followCircleDiameterCompact
    } else {
        CanBagiTokens.Sizes.followCircleDiameter
    }

    // G4: FLAG_KEEP_SCREEN_ON yalnızca Ara ekranında açık, çıkınca mutlaka temizlenir
    DisposableEffect(Unit) {
        onKeepScreenOnChanged(true)
        onDispose { onKeepScreenOnChanged(false) }
    }

    val indicatorTextColor = followIndicatorTextColor(uiState.indicator, colors)
    val indicatorRingColor = when (uiState.indicator) {
        FollowIndicatorState.WARMING -> colors.success
        FollowIndicatorState.COOLING -> colors.warning
        FollowIndicatorState.STEADY -> colors.textSecondary
        FollowIndicatorState.MEASURING -> colors.info
        FollowIndicatorState.NO_SIGNAL -> colors.textSecondary
    }
    val indicatorLabel = when (uiState.indicator) {
        FollowIndicatorState.WARMING -> stringResource(R.string.follow_state_warming)
        FollowIndicatorState.COOLING -> stringResource(R.string.follow_state_cooling)
        FollowIndicatorState.STEADY -> stringResource(R.string.follow_state_steady)
        FollowIndicatorState.MEASURING -> stringResource(R.string.follow_state_measuring)
        FollowIndicatorState.NO_SIGNAL -> stringResource(R.string.follow_state_no_signal)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("follow_signal_screen")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        indicatorRingColor.copy(
                            alpha = if (colors.isDark) CanBagiTokens.Motion.ambientGlowDarkAlpha else CanBagiTokens.Motion.ambientGlowAlpha
                        ),
                        Color.Transparent
                    ),
                    center = Offset(size.width / 2f, size.height * 0.34f),
                    radius = size.width * 0.72f
                ),
                center = Offset(size.width / 2f, size.height * 0.34f),
                radius = size.width * 0.72f
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(topInsets)
        ) {
        // Üst başlık: dairesel geri düğmesi + "Çağrıyı takip et"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.innerPadding),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = CanBagiTokens.Spacing.itemGap,
                    vertical = CanBagiTokens.Spacing.compactGap
                )
        ) {
            Surface(
                color = colors.surface,
                shape = CanBagiTokens.Shapes.button,
                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(CanBagiTokens.Sizes.minTouchTarget)
                        .testTag("follow_top_back_btn")
                        .semantics { contentDescription = "Çevremde listesine geri dön" }
                ) {
                    Icon(
                        imageVector = CanBagiIcons.ArrowBack,
                        contentDescription = "Geri",
                        tint = colors.textPrimary
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.follow_title),
                    style = CanBagiTokens.Type.statusTitle,
                    color = colors.textPrimary
                )
                // Faz 10.1 G2: Takip edilen çağrının kimlik satırı (kısa kimlik YOK, mesafe YOK)
                if (uiState.targetSummaryLabel.isNotBlank()) {
                    Text(
                        text = uiState.targetSummaryLabel,
                        style = CanBagiTokens.Type.secondaryBold,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag("follow_target_summary")
                    )
                }
            }
        }

        // Kaydırılabilir orta alan (Faz 10.1 G5: 360x640dp'de >= 200dp)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CanBagiTokens.Spacing.screenPadding, vertical = CanBagiTokens.Spacing.compactGap)
                .testTag("follow_scrollable_content"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
        ) {
            if (uiState.autoRenewedNotice) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    shape = CanBagiTokens.Shapes.card,
                    elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("follow_auto_renewed_banner")
                ) {
                    Text(
                        text = stringResource(R.string.follow_auto_renewed_banner),
                        style = CanBagiTokens.Type.secondaryBold,
                        color = colors.success,
                        modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap)
                    )
                }
            }
            if (uiState.possibleRenewedCallBanner) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.warningContainer),
                    shape = CanBagiTokens.Shapes.card,
                    elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSwitchToCandidate() }
                        .testTag("follow_renewed_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                    ) {
                        Icon(
                            imageVector = CanBagiIcons.Warning,
                            contentDescription = null,
                            tint = colors.warning,
                            modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                        )
                        Text(
                            text = stringResource(R.string.follow_renewed_call_banner),
                            style = CanBagiTokens.Type.secondaryBold,
                            color = colors.warning
                        )
                    }
                }
            }

            // 36 çentikli oksüz akustik sonar göstergesi (metin rengi ASLA alpha ile soluklaştırılmaz!)
            SonarSignalVisualizer(
                uiState = uiState,
                circleDiameter = circleDiameter,
                isCompact = isCompact,
                indicatorLabel = indicatorLabel,
                indicatorTextColor = indicatorTextColor,
                indicatorRingColor = indicatorRingColor
            )

            // Yüksek kontrastlı Durum Telemetri Bandı ("Yaklaşıyorsunuz" / "Uzaklaşıyorsunuz" / "Aynı" / "Ölçülüyor" / "Sinyal yok")
            Surface(
                color = colors.surface,
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(
                    CanBagiTokens.Spacing.borderWidth,
                    indicatorRingColor.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = indicatorLabel,
                    style = CanBagiTokens.Type.statusTitle,
                    color = indicatorTextColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = CanBagiTokens.Spacing.itemGap,
                            vertical = CanBagiTokens.Spacing.innerPadding
                        )
                )
            }

            Text(
                text = stringResource(R.string.follow_walk_hint),
                style = CanBagiTokens.Type.body,
                color = colors.textPrimary,
                textAlign = TextAlign.Center
            )

            // Gerçek "Son duyulma" sayacı (zarif hap)
            val lastHeardText = if (uiState.secondsSinceLastSeen != null) {
                stringResource(R.string.follow_last_heard, uiState.secondsSinceLastSeen.toInt())
            } else {
                stringResource(R.string.follow_last_heard_none)
            }
            Surface(
                color = colors.surface,
                shape = CanBagiTokens.Shapes.pill,
                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline)
            ) {
                Text(
                    text = lastHeardText,
                    style = CanBagiTokens.Type.secondaryBold,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .padding(
                            horizontal = CanBagiTokens.Spacing.itemGap,
                            vertical = CanBagiTokens.Spacing.compactGap
                        )
                        .testTag("follow_last_heard")
                )
            }

            // Sabit uyarı kartı (17sp — 14sp DEĞİL)
            Card(
                colors = CardDefaults.cardColors(containerColor = colors.warningContainer),
                shape = CanBagiTokens.Shapes.card,
                border = BorderStroke(
                    CanBagiTokens.Spacing.borderWidth,
                    colors.warning.copy(alpha = CanBagiTokens.Motion.subtleBorderAlpha)
                ),
                elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("follow_caveat_card")
            ) {
                Row(
                    modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                ) {
                    Icon(
                        imageVector = CanBagiIcons.Warning,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard)
                    )
                    Text(
                        text = stringResource(R.string.follow_caveat),
                        style = CanBagiTokens.Type.secondary,
                        color = colors.warning
                    )
                }
            }

            // Faz 12 G9(d): "Ayrıntılar" -> ham paket sıklığı
            var showFollowDetails by remember { mutableStateOf(false) }
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(
                    onClick = { showFollowDetails = !showFollowDetails },
                    modifier = Modifier
                        .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                        .testTag("follow_details_toggle")
                ) {
                    Text(
                        text = stringResource(R.string.label_details_toggle),
                        style = CanBagiTokens.Type.secondaryBold,
                        color = colors.info
                    )
                }
                if (showFollowDetails && uiState.medianIntervalSec != null) {
                    Text(
                        text = stringResource(R.string.follow_signal_frequency, uiState.medianIntervalSec),
                        style = CanBagiTokens.Type.secondary,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag("follow_details_frequency")
                    )
                }
            }
        }

        // Altta sabit çubuk: kapsül "112'yi Ara" + ikincil "Geri"
        Surface(
            color = colors.background,
            shadowElevation = CanBagiTokens.Spacing.elevationNone,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("follow_pinned_bottom_bar")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(
                    thickness = CanBagiTokens.Spacing.borderWidth,
                    color = colors.outline
                )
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

                    OutlinedButton(
                        onClick = onBack,
                        shape = CanBagiTokens.Shapes.actionRounded,
                        border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.surface,
                            contentColor = colors.textPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .testTag("btn_follow_back")
                            .semantics { contentDescription = "Takibi kapat ve geri dön" }
                    ) {
                        Text(
                            text = stringResource(R.string.follow_btn_back),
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
