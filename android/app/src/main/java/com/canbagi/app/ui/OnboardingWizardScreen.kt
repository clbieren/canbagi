package com.canbagi.app.ui

import android.Manifest
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.canbagi.app.R
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.OemBatteryGuidance
import com.canbagi.app.spike.BlePermissions
import com.canbagi.app.ui.theme.CanBagiIcons
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.app.ui.theme.LocalCanBagiColors

/**
 * Faz 9.3 — EKRAN 4: 4 Perdelik Sade Türkçe Kurulum Sihirbazı (RSSI / ADR jargonları YOK).
 * Her perdede: 4 ilerleme noktası, tek başlık (28sp), en çok 3 kısa madde, altta tek 64dp düğme.
 */
@Composable
fun OnboardingWizardScreen(
    consent: ConsentRecord,
    missingPermissions: List<String>,
    manufacturer: String,
    deviceRegLabel: String = "",
    initialStep: Int = 1,
    requiredPermissions: List<String> = BlePermissions.requiredPermissions(),
    onConsentChanged: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onCall112: () -> Unit,
    onFinish: () -> Unit
) {
    val colors = LocalCanBagiColors.current
    var step by remember { mutableStateOf(initialStep.coerceIn(1, 4)) }
    var detailsOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .statusBarsPadding()
            .padding(CanBagiTokens.Spacing.screenPadding)
            .semantics { contentDescription = "Kurulum sihirbazı adım $step" },
        verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
    ) {
        // Üstte 4 ilerleme noktası
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap, Alignment.CenterHorizontally)
        ) {
            for (i in 1..4) {
                Box(
                    modifier = Modifier
                        .size(CanBagiTokens.Sizes.progressDot)
                        .clip(CanBagiTokens.Shapes.button)
                        .background(if (i == step) colors.primaryAction else colors.outline)
                )
            }
        }

        when (step) {
            1 -> {
                Text(stringResource(R.string.wiz4_step1_title), style = CanBagiTokens.Type.largeTitle, color = colors.textPrimary)
                WizardItemRow(CanBagiIcons.Info, colors.info, stringResource(R.string.wiz4_step1_item1))
                WizardItemRow(CanBagiIcons.Warning, colors.warning, stringResource(R.string.wiz4_step1_item2))
                WizardItemRow(CanBagiIcons.Warning, colors.warning, stringResource(R.string.wiz4_step1_item3))
                WizardItemRow(CanBagiIcons.Info, colors.info, stringResource(R.string.wiz4_step1_android_only))
                Spacer(modifier = Modifier.height(CanBagiTokens.Spacing.itemGap))
                Button(
                    onClick = { step = 2 },
                    shape = CanBagiTokens.Shapes.button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAction, contentColor = colors.onPrimaryAction),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                        .semantics { contentDescription = "Anladım sonraki adım" }
                ) { Text(stringResource(R.string.wiz4_btn_understood), style = CanBagiTokens.Type.buttonLabel) }
            }

            2 -> {
                Text(stringResource(R.string.wiz4_step2_title), style = CanBagiTokens.Type.statusTitle, color = colors.textPrimary)
                Surface(color = colors.warningContainer, shape = CanBagiTokens.Shapes.card, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.wizard_step2_banner),
                        style = CanBagiTokens.Type.bodyBold,
                        color = colors.warning,
                        modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap)
                    )
                }
                WizardItemRow(CanBagiIcons.LocationOn, colors.info, stringResource(R.string.wiz4_step2_item1))
                WizardItemRow(CanBagiIcons.Close, colors.error, stringResource(R.string.wiz4_step2_item2))
                WizardItemRow(CanBagiIcons.Call, colors.success, stringResource(R.string.wiz4_step2_item3))

                // Açılır ayrıntılı metin (RSSI/ADR-016 YOK)
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    shape = CanBagiTokens.Shapes.card,
                    elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                .clickable { detailsOpen = !detailsOpen }
                                .semantics { contentDescription = "Ayrıntılı aydınlatma metnini aç" }
                        ) {
                            Text(
                                text = stringResource(R.string.wiz4_step2_read_details),
                                style = CanBagiTokens.Type.secondaryBold,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(if (detailsOpen) CanBagiIcons.ExpandLess else CanBagiIcons.ExpandMore, contentDescription = null, tint = colors.textPrimary)
                        }
                        if (detailsOpen) {
                            Text(
                                text = stringResource(R.string.wiz4_step2_details_body),
                                style = CanBagiTokens.Type.secondary,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(top = CanBagiTokens.Spacing.compactGap)
                            )
                        }
                    }
                }

                // 56dp onay kutusu
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                        .clickable { onConsentChanged(!consent.accepted) }
                        .semantics { contentDescription = "KVKK açık rıza onayı" }
                ) {
                    Checkbox(
                        checked = consent.accepted,
                        onCheckedChange = onConsentChanged,
                        modifier = Modifier.size(CanBagiTokens.Sizes.minTouchTarget)
                    )
                    Text(
                        text = stringResource(R.string.wiz4_step2_checkbox),
                        style = CanBagiTokens.Type.bodyBold,
                        color = colors.textPrimary
                    )
                }

                Button(
                    onClick = { step = 3 },
                    enabled = consent.accepted,
                    shape = CanBagiTokens.Shapes.button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAction, contentColor = colors.onPrimaryAction),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                        .semantics { contentDescription = "Devam et" }
                ) { Text(stringResource(R.string.wiz4_btn_continue), style = CanBagiTokens.Type.buttonLabel) }

                OutlinedButton(
                    onClick = onCall112,
                    shape = CanBagiTokens.Shapes.button,
                    border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                        .semantics { contentDescription = "İzin vermeden yalnızca 112'yi ara" }
                ) { Text(stringResource(R.string.wiz4_btn_only_112), style = CanBagiTokens.Type.bodyBold, color = colors.textPrimary) }
            }

            3 -> {
                Text(stringResource(R.string.wiz4_step3_title), style = CanBagiTokens.Type.statusTitle, color = colors.textPrimary)
                WizardItemRow(CanBagiIcons.Bluetooth, colors.info, stringResource(R.string.wiz4_step3_item1))
                WizardItemRow(CanBagiIcons.LocationOn, colors.info, stringResource(R.string.wiz4_step3_item2))
                WizardItemRow(CanBagiIcons.Info, colors.info, stringResource(R.string.wiz4_step3_item3))

                // Faz 13 G5: Her izin ayrı satır ve Verildi/Eksik durumuyla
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
                        val missingSet = missingPermissions.toSet()
                        for (perm in requiredPermissions) {
                            val granted = perm !in missingSet
                            val label = when (perm) {
                                Manifest.permission.BLUETOOTH_SCAN -> "Bluetooth tarama"
                                Manifest.permission.BLUETOOTH_ADVERTISE -> "Bluetooth yayın"
                                Manifest.permission.BLUETOOTH_CONNECT -> "Bluetooth bağlantı"
                                Manifest.permission.ACCESS_FINE_LOCATION -> "Konum izni"
                                Manifest.permission.POST_NOTIFICATIONS -> "Bildirim izni"
                                else -> perm.substringAfterLast('.')
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(label, style = CanBagiTokens.Type.secondary, color = colors.textPrimary)
                                Text(
                                    text = if (granted) "Verildi" else "Eksik",
                                    style = CanBagiTokens.Type.secondaryBold,
                                    color = if (granted) colors.success else colors.warning
                                )
                            }
                        }
                    }
                }

                val locationMissing = Manifest.permission.ACCESS_FINE_LOCATION in missingPermissions
                if (locationMissing) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = colors.warningContainer),
                        shape = CanBagiTokens.Shapes.card,
                        elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                        ) {
                            Text(
                                text = "Çevremdekileri duymak için konum izni gerekli. Konum bilginiz yalnızca çağrı bildirirken kullanılır.",
                                style = CanBagiTokens.Type.body,
                                color = colors.warning
                            )
                            OutlinedButton(
                                onClick = onRequestPermissions,
                                shape = CanBagiTokens.Shapes.button,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.warning),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .semantics { contentDescription = "Konum izni ver" }
                            ) { Text("İzin ver", style = CanBagiTokens.Type.bodyBold, color = colors.warning) }
                        }
                    }
                }

                if (missingPermissions.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = colors.warningContainer),
                        shape = CanBagiTokens.Shapes.card,
                        elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                        ) {
                            Text(
                                text = stringResource(R.string.wiz4_step3_denied_bt),
                                style = CanBagiTokens.Type.body,
                                color = colors.warning
                            )
                            OutlinedButton(
                                onClick = onOpenAppSettings,
                                shape = CanBagiTokens.Shapes.button,
                                border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.warning),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    .semantics { contentDescription = "Uygulama ayarlarını aç" }
                            ) { Text(stringResource(R.string.wiz4_btn_open_settings), style = CanBagiTokens.Type.bodyBold, color = colors.warning) }
                        }
                    }
                }

                Button(
                    onClick = {
                        if (missingPermissions.isNotEmpty()) onRequestPermissions() else step = 4
                    },
                    shape = CanBagiTokens.Shapes.button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAction, contentColor = colors.onPrimaryAction),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                        .semantics { contentDescription = "İzinleri ver" }
                ) { Text(stringResource(R.string.wiz4_btn_grant_perms), style = CanBagiTokens.Type.buttonLabel) }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)) {
                    OutlinedButton(
                        onClick = { step = 2 },
                        shape = CanBagiTokens.Shapes.button,
                        modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                    ) { Text(stringResource(R.string.wizard_btn_prev), style = CanBagiTokens.Type.bodyBold) }
                    OutlinedButton(
                        onClick = { step = 4 },
                        shape = CanBagiTokens.Shapes.button,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            .semantics { contentDescription = "Sonraki adım" }
                    ) { Text(stringResource(R.string.wiz4_btn_skip), style = CanBagiTokens.Type.bodyBold) }
                }
            }

            4 -> {
                Text(stringResource(R.string.wiz4_step4_title), style = CanBagiTokens.Type.statusTitle, color = colors.textPrimary)
                WizardItemRow(CanBagiIcons.Battery, colors.info, stringResource(R.string.wiz4_step4_item1))
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.infoContainer),
                    shape = CanBagiTokens.Shapes.card,
                    elevation = CardDefaults.cardElevation(CanBagiTokens.Spacing.elevationNone),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(CanBagiTokens.Spacing.itemGap),
                        verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)
                    ) {
                        Text(
                            text = OemBatteryGuidance.forManufacturer(manufacturer),
                            style = CanBagiTokens.Type.body,
                            color = colors.info
                        )
                        OemBatteryGuidance.extraLockOrSleepTip(manufacturer)?.let { tip ->
                            Text(
                                text = tip,
                                style = CanBagiTokens.Type.bodyBold,
                                color = colors.info
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onRequestBatteryOptimization,
                    shape = CanBagiTokens.Shapes.button,
                    border = BorderStroke(CanBagiTokens.Spacing.borderWidth, colors.info),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                        .semantics { contentDescription = "Pil ayarını aç" }
                ) { Text(stringResource(R.string.wiz4_btn_battery), style = CanBagiTokens.Type.buttonLabel, color = colors.info) }

                WizardItemRow(CanBagiIcons.CheckCircle, colors.success, stringResource(R.string.wiz4_step4_ready))

                Button(
                    onClick = onFinish,
                    shape = CanBagiTokens.Shapes.button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAction, contentColor = colors.onPrimaryAction),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = CanBagiTokens.Sizes.secondaryButtonHeight)
                        .semantics { contentDescription = "Kurulumu tamamla ve başla" }
                ) { Text(stringResource(R.string.wiz4_btn_start), style = CanBagiTokens.Type.buttonLabel) }
            }
        }
    }
}

@Composable
private fun WizardItemRow(icon: ImageVector, tint: Color, text: String) {
    val colors = LocalCanBagiColors.current
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(CanBagiTokens.Sizes.iconStandard))
        Text(text = text, style = CanBagiTokens.Type.body, color = colors.textPrimary)
    }
}
