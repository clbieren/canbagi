package com.canbagi.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canbagi.app.R
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.OemBatteryGuidance

/**
 * Faz 9 B — 7 Adımlı Türkçe İlk Kurulum Sihirbazı (sade, işlevsel, erişilebilir).
 */
@Composable
fun OnboardingWizardScreen(
    consent: ConsentRecord,
    missingPermissions: List<String>,
    manufacturer: String,
    deviceRegLabel: String,
    onConsentChanged: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onCall112: () -> Unit,
    onFinish: () -> Unit
) {
    var step by remember { mutableStateOf(1) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "İlk kurulum sihirbazı adım $step" },
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.wizard_title, step),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            when (step) {
                1 -> {
                    Text(stringResource(R.string.wizard_step1_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.wizard_step1_body), fontSize = 15.sp)
                }
                2 -> {
                    Text(stringResource(R.string.wizard_step2_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))) {
                        Text(
                            text = stringResource(R.string.wizard_step2_banner),
                            modifier = Modifier.padding(8.dp),
                            color = Color(0xFF4E2600),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                    Text(stringResource(R.string.wizard_step2_body), fontSize = 14.sp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = consent.accepted,
                            onCheckedChange = onConsentChanged,
                            modifier = Modifier.semantics { contentDescription = "KVKK açık rıza onayı" }
                        )
                        Text(
                            text = stringResource(R.string.wizard_consent_checkbox),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (!consent.accepted) {
                        Text(
                            text = stringResource(R.string.wizard_consent_required_warning),
                            color = Color(0xFFB71C1C),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        OutlinedButton(
                            onClick = onCall112,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Rızasız 112 acil arama ekranını aç" }
                        ) { Text(stringResource(R.string.btn_call_112)) }
                    } else {
                        OutlinedButton(
                            onClick = { onConsentChanged(false) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "KVKK rızasını geri çek" }
                        ) { Text(stringResource(R.string.wizard_btn_revoke_consent)) }
                    }
                }
                3 -> {
                    Text(stringResource(R.string.wizard_step3_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.wizard_step3_body), fontSize = 14.sp)
                    if (missingPermissions.isNotEmpty()) {
                        Text(
                            text = "Eksik izinler: ${missingPermissions.joinToString(", ") { it.substringAfterLast('.') }}",
                            color = Color(0xFFB71C1C),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Button(
                            onClick = onRequestPermissions,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Sihirbazdan izinleri iste" }
                        ) { Text(stringResource(R.string.btn_request_permissions)) }
                    } else {
                        Text(
                            text = stringResource(R.string.status_all_permissions_granted),
                            color = Color(0xFF1B5E20),
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Uygulama ayarlarını aç" }
                    ) { Text(stringResource(R.string.wizard_btn_open_settings)) }
                }
                4 -> {
                    Text(stringResource(R.string.wizard_step4_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.wizard_step4_body), fontSize = 14.sp)
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD))) {
                        Text(
                            text = OemBatteryGuidance.forManufacturer(manufacturer),
                            modifier = Modifier.padding(10.dp),
                            fontSize = 14.sp,
                            color = Color(0xFF0D47A1)
                        )
                    }
                    Button(
                        onClick = onRequestBatteryOptimization,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Pil optimizasyonundan muaf tut" }
                    ) { Text(stringResource(R.string.wizard_btn_battery_opt)) }
                }
                5 -> {
                    Text(stringResource(R.string.wizard_step5_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.wizard_step5_body), fontSize = 15.sp)
                }
                6 -> {
                    Text(stringResource(R.string.wizard_step6_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.wizard_step6_body), fontSize = 15.sp)
                    Text("Mevcut durum: $deviceRegLabel", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                7 -> {
                    Text(stringResource(R.string.wizard_step7_title), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.wizard_step7_body), fontSize = 14.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (step > 1) {
                    OutlinedButton(
                        onClick = { step -= 1 },
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "Önceki adım" }
                    ) { Text(stringResource(R.string.wizard_btn_prev)) }
                }
                if (step < 7) {
                    Button(
                        onClick = { step += 1 },
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "Sonraki adım" }
                    ) { Text(stringResource(R.string.wizard_btn_next)) }
                } else {
                    Button(
                        onClick = onFinish,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "Kurulumu tamamla" }
                    ) { Text(stringResource(R.string.wizard_btn_finish)) }
                }
            }
        }
    }
}
