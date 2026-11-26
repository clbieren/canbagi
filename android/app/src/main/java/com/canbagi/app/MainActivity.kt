package com.canbagi.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.canbagi.app.spike.BleCapabilityFormatter
import com.canbagi.app.spike.BleCapabilityProbe
import com.canbagi.app.spike.BlePermissions
import com.canbagi.app.spike.DeviceCapabilities
import com.canbagi.app.spike.SpikeConfig

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFFB71C1C),
                    onPrimary = Color.White,
                    background = Color(0xFFFAFAFA),
                    surface = Color.White,
                    onSurface = Color(0xFF111111)
                )
            ) {
                CanBagiSpikeScreen()
            }
        }
    }
}

@Composable
private fun CanBagiSpikeScreen() {
    val context = LocalContext.current
    var missingPermissions by remember { mutableStateOf(BlePermissions.missingPermissions(context)) }
    var capabilities by remember { mutableStateOf(BleCapabilityProbe.probe(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        missingPermissions = BlePermissions.missingPermissions(context)
        capabilities = BleCapabilityProbe.probe(context)
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.spike_subtitle),
                style = MaterialTheme.typography.bodyMedium
            )

            // Güvenlik ve kapsam uyarısı
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.safety_notice),
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF4E2600)
                )
            }

            // İzinler Kartı
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.section_permissions),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (missingPermissions.isEmpty()) {
                        Text(
                            text = stringResource(R.string.status_all_permissions_granted),
                            color = Color(0xFF1B5E20),
                            fontWeight = FontWeight.Medium
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.status_permissions_missing),
                            color = Color(0xFFB71C1C)
                        )
                        Text(
                            text = "Eksik: ${missingPermissions.joinToString(", ") { it.substringAfterLast('.') }}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(
                            onClick = { permissionLauncher.launch(missingPermissions.toTypedArray()) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.btn_request_permissions))
                        }
                    }
                }
            }

            // Modül 1 Kartı
            CapabilityCard(
                capabilities = capabilities,
                onRefresh = {
                    missingPermissions = BlePermissions.missingPermissions(context)
                    capabilities = BleCapabilityProbe.probe(context)
                },
                onCopyCsv = {
                    val csv = BleCapabilityFormatter.toMatrixCsvRow(capabilities)
                    copyToClipboard(context, "CanBagi CSV", csv)
                    Toast.makeText(context, context.getString(R.string.msg_copied_csv), Toast.LENGTH_SHORT).show()
                },
                onCopyJson = {
                    val json = BleCapabilityFormatter.toJson(capabilities)
                    copyToClipboard(context, "CanBagi JSON", json)
                    Toast.makeText(context, context.getString(R.string.msg_copied_json), Toast.LENGTH_SHORT).show()
                },
                onDumpLogcat = {
                    val csv = BleCapabilityFormatter.toMatrixCsvRow(capabilities)
                    val json = BleCapabilityFormatter.toJson(capabilities)
                    Log.i(SpikeConfig.LOG_TAG, "MODULE1_CSV: $csv")
                    Log.i(SpikeConfig.LOG_TAG, "MODULE1_JSON: $json")
                    Toast.makeText(context, context.getString(R.string.msg_logged), Toast.LENGTH_SHORT).show()
                }
            )

            // Sıradaki Modüller
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.section_upcoming),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.upcoming_desc),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun CapabilityCard(
    capabilities: DeviceCapabilities,
    onRefresh: () -> Unit,
    onCopyCsv: () -> Unit,
    onCopyJson: () -> Unit,
    onDumpLogcat: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.section_module1),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            if (!capabilities.bluetoothAdapterPresent) {
                Text(
                    text = stringResource(R.string.status_bt_missing),
                    color = Color(0xFFB71C1C),
                    fontWeight = FontWeight.Medium
                )
            } else if (!capabilities.bluetoothEnabled) {
                Text(
                    text = stringResource(R.string.status_bt_disabled),
                    color = Color(0xFFE65100),
                    fontWeight = FontWeight.Medium
                )
            }

            CapabilityRow("Üretici / Model", "${capabilities.manufacturer} ${capabilities.model}")
            CapabilityRow("Android / API", "${capabilities.androidVersion} (API ${capabilities.apiLevel})")
            CapabilityRow("Varyant", capabilities.scanPolicyVariant)
            CapabilityRow("BLE Donanım Özelliği", boolLabel(capabilities.hasBleFeature))
            CapabilityRow("Bluetooth Açık", boolLabel(capabilities.bluetoothEnabled))
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            CapabilityRow("Multi-Adv (Peripheral)", nullableBoolLabel(capabilities.isMultipleAdvertisementSupported))
            CapabilityRow("Extended Advertising", nullableBoolLabel(capabilities.isLeExtendedAdvertisingSupported))
            CapabilityRow("Max Adv Data Uzunluğu", "${capabilities.leMaximumAdvertisingDataLength ?: "NA"} bayt")
            CapabilityRow("Coded PHY (Long Range)", nullableBoolLabel(capabilities.isLeCodedPhySupported))
            CapabilityRow("2M PHY", nullableBoolLabel(capabilities.isLe2MPhySupported))
            CapabilityRow("Donanım Filtreleme", nullableBoolLabel(capabilities.isOffloadedFilteringSupported))
            CapabilityRow("Donanım Batching", nullableBoolLabel(capabilities.isOffloadedScanBatchingSupported))

            Spacer(modifier = Modifier.height(6.dp))
            Button(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_refresh_probe))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onCopyCsv, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.btn_copy_csv))
                }
                OutlinedButton(onClick = onCopyJson, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.btn_copy_json))
                }
            }
            OutlinedButton(onClick = onDumpLogcat, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_logcat_dump))
            }
        }
    }
}

@Composable
private fun CapabilityRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

private fun boolLabel(value: Boolean): String = if (value) "EVET" else "HAYIR"

private fun nullableBoolLabel(value: Boolean?): String = when (value) {
    true -> "EVET"
    false -> "HAYIR"
    null -> "NA"
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
