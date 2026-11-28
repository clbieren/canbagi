package com.canbagi.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.canbagi.app.domain.AdvertisingStrategyLabel
import com.canbagi.app.domain.PrerequisiteAction
import com.canbagi.app.domain.PrerequisiteChecker
import com.canbagi.app.domain.ProtectionWatchdog
import com.canbagi.app.domain.SessionEventType
import com.canbagi.app.domain.SessionRecorder
import com.canbagi.app.domain.SharedPrefsConsentStore
import com.canbagi.app.domain.SharedPrefsSosUiStateStore
import com.canbagi.app.domain.VerifiedOutboxSyncer
import com.canbagi.app.domain.VolunteerCapturePipeline
import com.canbagi.app.platform.AndroidBleScanner
import com.canbagi.app.platform.AndroidConnectivityMonitor
import com.canbagi.app.platform.AndroidGattClientTransport
import com.canbagi.app.platform.AndroidKeystoreHmacStore
import com.canbagi.app.platform.AndroidLocationManagerGateway
import com.canbagi.app.platform.AndroidLocationSource
import com.canbagi.app.platform.AppLocalStoreProvider
import com.canbagi.app.platform.DeviceRegistrationClient
import com.canbagi.app.platform.HttpUploadApi
import com.canbagi.app.platform.OutboxSyncWorker
import com.canbagi.app.platform.ProtectionDesiredStore
import com.canbagi.app.platform.RegistrationResult
import com.canbagi.app.platform.ServerSettingsStore
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.SignerProvider
import com.canbagi.app.domain.VictimSosController
import com.canbagi.app.platform.AndroidBleAdvertiser
import com.canbagi.app.platform.AndroidEmergencyDialer
import com.canbagi.app.platform.AndroidGattServerTransport
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.app.platform.PassiveNoOpLocationSource
import com.canbagi.app.platform.ProtectionModeService
import com.canbagi.app.platform.SystemClockImpl
import com.canbagi.app.spike.BatteryBenchmarkRecorder
import com.canbagi.app.spike.BleCapabilityFormatter
import com.canbagi.app.spike.BleCapabilityProbe
import com.canbagi.app.spike.BlePermissions
import com.canbagi.app.spike.DeviceCapabilities
import com.canbagi.app.spike.ExtendedBleStatus
import com.canbagi.app.spike.ExtendedBleTester
import com.canbagi.app.spike.ExtendedPhyMode
import com.canbagi.app.spike.GattSpikeStatus
import com.canbagi.app.spike.GattSpikeTester
import com.canbagi.app.spike.LegacyBleStatus
import com.canbagi.app.spike.LegacyBleTester
import com.canbagi.app.spike.PendingIntentScanManager
import com.canbagi.app.spike.SpikeBleForegroundService
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.app.ui.OnboardingWizardScreen
import com.canbagi.app.ui.VictimSosSection
import com.canbagi.app.ui.VolunteerNearbySection
import com.canbagi.core.StoredMessageRecord

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val isDark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (isDark) {
                    darkColorScheme(
                        primary = Color(0xFFB71C1C),
                        onPrimary = Color.White,
                        background = Color(0xFF121212),
                        surface = Color(0xFF1E1E1E),
                        onSurface = Color(0xFFF5F5F5)
                    )
                } else {
                    lightColorScheme(
                        primary = Color(0xFFB71C1C),
                        onPrimary = Color.White,
                        background = Color(0xFFFAFAFA),
                        surface = Color.White,
                        onSurface = Color(0xFF111111)
                    )
                }
            ) {
                CanBagiSpikeScreen()
            }
        }
    }
}

@Composable
private fun CanBagiSpikeScreen() {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) } // 0=Afetzede, 1=Gönüllü, 2=Faz 0 Spike
    var missingPermissions by remember { mutableStateOf(BlePermissions.missingPermissions(context)) }
    var capabilities by remember { mutableStateOf(BleCapabilityProbe.probe(context)) }

    val consentStore = remember { SharedPrefsConsentStore(context.applicationContext) }
    var consentRecord by remember { mutableStateOf(consentStore.load()) }
    var showWizard by remember { mutableStateOf(!consentRecord.onboardingCompleted) }

    val victimController = remember {
        val appCtx = context.applicationContext
        VictimSosController(
            deviceKey = AppCryptoProvider.loadDeviceKey(appCtx),
            signerProvider = AppCryptoProvider.createSignerProvider(appCtx),
            advertiser = AndroidBleAdvertiser(appCtx),
            gattServer = AndroidGattServerTransport(appCtx),
            locationSource = AndroidLocationSource(AndroidLocationManagerGateway(appCtx)),
            clock = SystemClockImpl(),
            emergencyDialer = AndroidEmergencyDialer(appCtx),
            hardwareProfile = BleHardwareProfile(
                multiAdvSupported = capabilities.isMultipleAdvertisementSupported == true,
                extendedAdvSupported = capabilities.isLeExtendedAdvertisingSupported == true,
                codedPhySupported = capabilities.isLeCodedPhySupported == true,
                maxAdvDataLen = capabilities.leMaximumAdvertisingDataLength ?: 31
            ),
            isTestBuild = AppCryptoProvider.isTestBuild,
            consentProvider = { consentStore.load().accepted }
        )
    }
    val sosUiStateStore = remember { SharedPrefsSosUiStateStore(context.applicationContext) }
    var victimUiState by remember {
        val saved = sosUiStateStore.load()
        mutableStateOf(
            victimController.uiState.copy(
                sosState = saved.sosState,
                peopleCount = saved.peopleCount,
                protectionModeActive = saved.protectionModeActive,
                statusNote = saved.statusNote,
                locationStatusNote = saved.locationStatusNote
            )
        )
    }
    LaunchedEffect(victimUiState) { sosUiStateStore.save(victimUiState) }
    var nearbyRecords by remember { mutableStateOf<List<StoredMessageRecord>>(emptyList()) }

    // Faz 8 A1/A2/A3/A5: Demo sunucu URL ayarı, cihaz kayıt durumu, outbox ve son yükleme bilgisi
    val scope = rememberCoroutineScope()
    var serverUrl by remember { mutableStateOf(ServerSettingsStore.getServerUrl(context)) }
    var serverStatusLabel by remember { mutableStateOf(if (serverUrl.isBlank()) "sunucu: ayarlı değil" else "sunucu: bekleniyor") }
    var deviceRegLabel by remember { mutableStateOf("cihaz: kayıtsız (yerel mod)") }
    var lastUploadLabel by remember { mutableStateOf("son yükleme: henüz yok") }
    var demoErrorNote by remember { mutableStateOf<String?>(null) }
    val localStore = remember { AppLocalStoreProvider.get(context.applicationContext) }
    val sessionRecorder = remember {
        SessionRecorder(
            logFile = File(context.applicationContext.cacheDir, "session_reports/session_events.jsonl"),
            enabled = BuildConfig.DEBUG
        ).also { it.record(SystemClock.elapsedRealtime(), SessionEventType.APP_PROCESS_START) }
    }
    var sessionSummary by remember { mutableStateOf(sessionRecorder.computeSummary()) }
    var outboxPendingCount by remember {
        mutableStateOf(localStore.allRecords().count { !it.uploadedToServer && !localStore.isAcked(it.key) })
    }
    val protectionState by ProtectionModeService.state.collectAsState()
    var protectionDesired by remember { mutableStateOf(ProtectionDesiredStore.isDesired(context)) }
    val watchdogStatus = ProtectionWatchdog.evaluate(protectionDesired, protectionState.isActive)

    val bleScanner = remember { AndroidBleScanner(context.applicationContext) }
    val gattClient = remember { AndroidGattClientTransport(context.applicationContext) }
    val volunteerPipeline = remember {
        VolunteerCapturePipeline(
            observerSigner = AppCryptoProvider.createSignerProvider(context.applicationContext).getSigner(),
            store = localStore,
            gattClient = gattClient,
            clock = SystemClockImpl(),
            isTestBuild = AppCryptoProvider.isTestBuild,
            onStoreUpdated = {
                nearbyRecords = localStore.allRecords()
                outboxPendingCount = localStore.allRecords().count { !it.uploadedToServer && !localStore.isAcked(it.key) }
                OutboxSyncWorker.enqueueWhenConnected(context.applicationContext)
            }
        )
    }
    var volunteerScanActive by remember { mutableStateOf(false) }

    fun refreshPrerequisites(): com.canbagi.app.domain.PrerequisiteStatus {
        val locMgr = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val locEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locMgr?.isLocationEnabled == true
        } else {
            @Suppress("DEPRECATION")
            (locMgr?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                locMgr?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true)
        }
        return PrerequisiteChecker.evaluate(
            bluetoothEnabled = capabilities.bluetoothEnabled,
            missingPermissions = missingPermissions,
            locationEnabled = locEnabled,
            locationRequiredForBle = !SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT
        )
    }
    var prerequisiteStatus by remember { mutableStateOf(refreshPrerequisites()) }

    fun triggerRegistration() {
        val url = serverUrl.trim()
        if (url.isBlank()) {
            serverStatusLabel = "sunucu: ayarlı değil"
            deviceRegLabel = "cihaz: kayıtsız (TLV 0x05 düşük güven)"
            return
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val client = DeviceRegistrationClient(
                        baseUrl = url,
                        allowInsecureHttpForTest = BuildConfig.DEBUG,
                        requireKeystoreBacked = !BuildConfig.DEBUG
                    )
                    val signer = AppCryptoProvider.createSignerProvider(context.applicationContext).getSigner()
                    val hmacStore = AndroidKeystoreHmacStore()
                    client.register(signer, hmacStore)
                }.getOrElse { RegistrationResult.NetworkError(it.message ?: "Bağlantı hatası") }
            }
            when (res) {
                is RegistrationResult.Registered -> {
                    serverStatusLabel = "sunucu: ulaşılıyor"
                    deviceRegLabel = "cihaz: kayıtlı (${res.deviceIdHex.take(6)}…)"
                    demoErrorNote = null
                }
                is RegistrationResult.RateLimited429 -> {
                    serverStatusLabel = "sunucu: yoğun (429)"
                    deviceRegLabel = "cihaz: kayıtsız (tekrar deneyin)"
                    demoErrorNote = "Kayıt hız sınırına ulaşıldı; kısa süre sonra tekrar deneyin."
                }
                is RegistrationResult.NetworkError -> {
                    serverStatusLabel = "sunucu: ulaşılamıyor"
                    deviceRegLabel = "cihaz: kayıtsız (TLV 0x05 yerel mod)"
                    demoErrorNote = "Sunucuya ulaşılamadı; SOS kayıtsız modda çalışmaya devam eder."
                }
                is RegistrationResult.InvalidResponse -> {
                    serverStatusLabel = "sunucu: geçersiz yanıt"
                    deviceRegLabel = "cihaz: kayıtsız"
                    demoErrorNote = res.detail
                }
            }
        }
    }

    fun triggerOutboxSync() {
        if (!consentStore.load().accepted) {
            demoErrorNote = "Açık rıza olmadan sunucuya yükleme yapılmaz."
            return
        }
        val url = serverUrl.trim()
        if (url.isBlank()) return
        scope.launch {
            val summary = withContext(Dispatchers.IO) {
                val api = HttpUploadApi(baseUrl = url, allowInsecureHttpForTest = BuildConfig.DEBUG)
                val syncer = VerifiedOutboxSyncer(
                    store = localStore,
                    uploadApi = api,
                    connectivity = AndroidConnectivityMonitor(context.applicationContext),
                    clock = SystemClockImpl()
                )
                val s = syncer.syncOnce()
                s to syncer.lastErrorNote
            }
            nearbyRecords = localStore.allRecords()
            outboxPendingCount = summary.first.pendingRemaining
            if (summary.first.uploadedCount > 0) {
                sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.UPLOAD_RESULT, "ok" to true, "count" to summary.first.uploadedCount)
                sessionSummary = sessionRecorder.computeSummary()
                serverStatusLabel = "sunucu: ulaşılıyor"
                lastUploadLabel = "son yükleme: az önce (${summary.first.uploadedCount} kayıt)"
                demoErrorNote = null
            } else if (summary.second != null) {
                sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.UPLOAD_RESULT, "ok" to false)
                sessionSummary = sessionRecorder.computeSummary()
                demoErrorNote = summary.second
            }
        }
    }

    LaunchedEffect(Unit) {
        nearbyRecords = localStore.allRecords()
        if (serverUrl.isNotBlank()) triggerRegistration()
    }

    var legacyStatus by remember { mutableStateOf(LegacyBleStatus()) }
    var extendedStatus by remember { mutableStateOf(ExtendedBleStatus()) }
    var gattStatus by remember { mutableStateOf(GattSpikeStatus()) }
    var pendingSummary by remember { mutableStateOf(PendingIntentScanManager.readSummary(context)) }
    var batteryActive by remember { mutableStateOf(BatteryBenchmarkRecorder.isSessionActive(context)) }
    var batterySummary by remember { mutableStateOf("Ölçüm başlatılmadı") }
    val fgsStatus by SpikeBleForegroundService.status.collectAsState()

    val legacyTester = remember { LegacyBleTester(context.applicationContext) { legacyStatus = it } }
    val extendedTester = remember { ExtendedBleTester(context.applicationContext) { extendedStatus = it } }
    val gattTester = remember { GattSpikeTester(context.applicationContext) { gattStatus = it } }

    DisposableEffect(Unit) {
        onDispose {
            bleScanner.stopScanning()
            gattClient.cancelAll()
            legacyTester.release()
            extendedTester.release()
            gattTester.release()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        missingPermissions = BlePermissions.missingPermissions(context)
        capabilities = BleCapabilityProbe.probe(context)
        prerequisiteStatus = refreshPrerequisites()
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

            OutlinedButton(
                onClick = { showWizard = !showWizard },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (showWizard) "Kurulum Sihirbazını Kapat" else stringResource(R.string.btn_open_wizard))
            }

            if (showWizard) {
                OnboardingWizardScreen(
                    consent = consentRecord,
                    missingPermissions = missingPermissions,
                    manufacturer = Build.MANUFACTURER ?: "Android",
                    deviceRegLabel = deviceRegLabel,
                    onConsentChanged = { accepted ->
                        consentRecord = consentStore.saveConsent(accepted, System.currentTimeMillis() / 1000L)
                        if (!accepted) {
                            victimUiState = victimController.stopIfConsentRevoked()
                            bleScanner.stopScanning()
                            volunteerScanActive = false
                            ProtectionDesiredStore.setDesired(context, false)
                            protectionDesired = false
                            ProtectionModeService.stop(context)
                        }
                    },
                    onRequestPermissions = {
                        if (missingPermissions.isNotEmpty()) {
                            permissionLauncher.launch(missingPermissions.toTypedArray())
                        }
                    },
                    onOpenAppSettings = {
                        runCatching {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            context.startActivity(intent)
                        }
                    },
                    onRequestBatteryOptimization = {
                        runCatching {
                            val intent = Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        }
                    },
                    onCall112 = { victimUiState = victimController.open112Dialer() },
                    onFinish = {
                        consentRecord = consentStore.markOnboardingCompleted()
                        showWizard = false
                    }
                )
            }

            // Güvenlik ve kapsam uyarısı + Faz 8 A5 Demo Durum Satırı
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (BuildConfig.DEBUG) "[TEST MODU — Gerçek 112/AFAD'a gönderim YAPMAZ] ${stringResource(R.string.safety_notice)}" else stringResource(R.string.safety_notice),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF4E2600)
                    )
                    Text(
                        text = "$serverStatusLabel · $deviceRegLabel",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1B5E20)
                    )
                    Text(
                        text = "Outbox bekleyen: $outboxPendingCount · $lastUploadLabel",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (demoErrorNote != null) {
                        Text(
                            text = demoErrorNote!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB71C1C)
                        )
                    }
                    if (BuildConfig.DEBUG) {
                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text("Demo Sunucu URL (ör. http://127.0.0.1:8080)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    ServerSettingsStore.saveServerUrl(context, serverUrl)
                                        .onFailure { demoErrorNote = it.message }
                                        .onSuccess {
                                            serverUrl = it
                                            triggerRegistration()
                                        }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Kaydet & Kayıt Ol") }
                            OutlinedButton(
                                onClick = { triggerOutboxSync() },
                                modifier = Modifier.weight(1f)
                            ) { Text("Şimdi Yükle") }
                        }
                    }
                }
            }

            // Faz 9 A2(f) — Koruma Modu beklenmedik durma uyarısı
            if (watchdogStatus.stoppedUnexpectedly && watchdogStatus.warningMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = watchdogStatus.warningMessage,
                            color = Color(0xFFB71C1C),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(
                            onClick = {
                                ProtectionDesiredStore.setDesired(context, true)
                                protectionDesired = true
                                ProtectionModeService.start(context)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Koruma Modunu Yeniden Başlat") }
                    }
                }
            }

            // Faz 9 A2(d) — Bluetooth / İzin / Konum önkoşul durumu
            if (prerequisiteStatus.action != PrerequisiteAction.READY) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = prerequisiteStatus.message,
                            color = Color(0xFFE65100),
                            fontWeight = FontWeight.Medium,
                            style = MaterialTheme.typography.bodySmall
                        )
                        prerequisiteStatus.buttonLabel?.let { btnLabel ->
                            OutlinedButton(
                                onClick = {
                                    when (prerequisiteStatus.action) {
                                        PrerequisiteAction.ENABLE_BLUETOOTH ->
                                            runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                        PrerequisiteAction.REQUEST_PERMISSIONS ->
                                            permissionLauncher.launch(missingPermissions.toTypedArray())
                                        PrerequisiteAction.ENABLE_LOCATION ->
                                            runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                                        PrerequisiteAction.READY -> Unit
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(btnLabel) }
                        }
                    }
                }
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

            // Sekme seçici: Afetzede / Gönüllü / Rapor / Spike
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to stringResource(R.string.tab_victim),
                    1 to stringResource(R.string.tab_volunteer),
                    3 to "Rapor",
                    2 to stringResource(R.string.tab_spike)
                ).forEach { (idx, label) ->
                    if (selectedTab == idx) {
                        Button(onClick = {
                            selectedTab = idx
                            if (idx == 3) sessionSummary = sessionRecorder.computeSummary()
                        }, modifier = Modifier.weight(1f)) { Text(label, maxLines = 1) }
                    } else {
                        OutlinedButton(onClick = {
                            selectedTab = idx
                            if (idx == 3) sessionSummary = sessionRecorder.computeSummary()
                        }, modifier = Modifier.weight(1f)) { Text(label, maxLines = 1) }
                    }
                }
            }

            if (selectedTab == 0) {
                Text(
                    text = AdvertisingStrategyLabel.describe(victimUiState.advertisingMode),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF0D47A1)
                )
                VictimSosSection(
                    state = victimUiState,
                    onSelectPeople = { victimUiState = victimController.selectPeopleCount(it) },
                    onTriggerSos = {
                        if (consentStore.load().accepted) {
                            ProtectionDesiredStore.setDesired(context, true)
                            protectionDesired = true
                            ProtectionModeService.start(context)
                        }
                        victimUiState = victimController.triggerSos()
                        if (victimUiState.protectionModeActive) {
                            sessionRecorder.record(
                                SystemClock.elapsedRealtime(),
                                SessionEventType.ADV_START,
                                "mode" to victimUiState.advertisingMode.name
                            )
                        }
                    },
                    onCall112 = { victimUiState = victimController.open112Dialer() },
                    onCancelSos = {
                        victimUiState = victimController.cancelSosAndStop()
                        sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.ADV_STOP, "reason" to "cancel")
                        ProtectionDesiredStore.setDesired(context, false)
                        protectionDesired = false
                        ProtectionModeService.stop(context)
                    },
                    onMarkSafe = {
                        victimUiState = victimController.markSafeAndStop()
                        sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.ADV_STOP, "reason" to "safe")
                        ProtectionDesiredStore.setDesired(context, false)
                        protectionDesired = false
                        ProtectionModeService.stop(context)
                    }
                )
            } else if (selectedTab == 1) {
                Button(
                    onClick = {
                        if (volunteerScanActive) {
                            bleScanner.stopScanning()
                            volunteerScanActive = false
                            sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.SCAN_STOP)
                        } else {
                            volunteerScanActive = bleScanner.startScanning(dutyCyclePercent = 25) { frame ->
                                sessionRecorder.record(
                                    SystemClock.elapsedRealtime(),
                                    SessionEventType.BEACON_CAPTURED,
                                    "rssi" to frame.rssiDbm,
                                    "phy" to frame.phy.name
                                )
                                volunteerPipeline.onBleFrame(frame)
                            }
                            if (volunteerScanActive) {
                                sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.SCAN_START)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (volunteerScanActive) "Gönüllü BLE Taramasını Durdur" else "Gönüllü BLE Taramasını Başlat")
                }
                VolunteerNearbySection(records = nearbyRecords)
            } else if (selectedTab == 3) {
                // Faz 9 C3 — Seans Raporu ve Tek Dokunuşla Paylaşım (.txt, adb gerektirmez)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Seans Raporu (Tanılama — Koordinatsız)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Cihaz: ${capabilities.manufacturer} ${capabilities.model} (API ${capabilities.apiLevel}) · " +
                                "ExtAdv=${nullableBoolLabel(capabilities.isLeExtendedAdvertisingSupported)} · " +
                                "CodedPHY=${nullableBoolLabel(capabilities.isLeCodedPhySupported)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = sessionSummary.formatText(),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { sessionSummary = sessionRecorder.computeSummary() },
                                modifier = Modifier.weight(1f)
                            ) { Text("Özeti Yenile") }
                            Button(
                                onClick = {
                                    runCatching {
                                        val reportFile = File(context.cacheDir, "session_reports/canbagi_seans_raporu.txt")
                                        val deviceBlock = BleCapabilityFormatter.toMatrixCsvRow(capabilities) + "\n" +
                                            BleCapabilityFormatter.toJson(capabilities)
                                        sessionRecorder.exportReportTxt(reportFile, deviceBlock)
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            reportFile
                                        )
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "CanBağı Seans Raporu")
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Seans Raporunu Paylaş"))
                                    }.onFailure {
                                        Toast.makeText(context, "Paylaşım hatası: ${it.message}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Raporu Paylaş (.txt)") }
                        }
                    }
                }
            } else {
            // Modül 1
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

            // Modül 2 — Legacy Adv + Scan Response + NFL
            SpikeModuleCard(title = "Modül 2 — Legacy Adv (≤31 B) ve Tarama") {
                Text("Yayın: ${legacyStatus.lastAdvEvent}", style = MaterialTheme.typography.bodySmall)
                Text("Tarama: ${legacyStatus.lastScanEvent}", style = MaterialTheme.typography.bodySmall)
                Text("Görülen beacon: ${legacyStatus.seenBeaconCount}", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (legacyStatus.isAdvertising) legacyTester.stopLegacyAdvertising()
                            else legacyTester.startLegacyAdvertising(includeScanResponse = true)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (legacyStatus.isAdvertising) "Yayını Durdur" else "Legacy Yayın")
                    }
                    OutlinedButton(
                        onClick = {
                            if (legacyStatus.isScanning) legacyTester.stopLegacyScan()
                            else legacyTester.startLegacyScan()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (legacyStatus.isScanning) "Taramayı Durdur" else "Legacy Tarama")
                    }
                }
            }

            // Modül 3 — Extended Adv & Coded PHY
            SpikeModuleCard(title = "Modül 3 — Extended Adv ve Coded PHY") {
                Text("Yayın: ${extendedStatus.lastAdvEvent}", style = MaterialTheme.typography.bodySmall)
                Text("Tarama: ${extendedStatus.lastScanEvent}", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { extendedTester.startExtendedAdvertising(ExtendedPhyMode.LE_1M_EXTENDED) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Ext 1M") }
                    Button(
                        onClick = { extendedTester.startExtendedAdvertising(ExtendedPhyMode.LE_CODED_LONG_RANGE) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Coded PHY") }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { extendedTester.stopExtendedAdvertising() },
                        modifier = Modifier.weight(1f)
                    ) { Text("Ext Durdur") }
                    OutlinedButton(
                        onClick = {
                            if (extendedStatus.isScanning) extendedTester.stopExtendedScan()
                            else extendedTester.startExtendedScan()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (extendedStatus.isScanning) "Taramayı Durdur" else "Ext Tarama") }
                }
            }

            // Modül 4 — Foreground Service (connectedDevice)
            SpikeModuleCard(title = "Modül 4 — FGS (connectedDevice) Ekran Kapalı") {
                Text("Durum: ${fgsStatus.lastEvent}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Pil Opt. Muafiyeti: ${boolLabel(fgsStatus.isBatteryOptimizationIgnored)}",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { SpikeBleForegroundService.start(context, SpikeBleForegroundService.MODE_ADV_AND_SCAN) },
                        modifier = Modifier.weight(1f)
                    ) { Text("FGS Başlat") }
                    OutlinedButton(
                        onClick = { SpikeBleForegroundService.stop(context) },
                        modifier = Modifier.weight(1f)
                    ) { Text("FGS Durdur") }
                }
            }

            // Modül 5 — PendingIntent Arka Plan Taraması
            SpikeModuleCard(title = "Modül 5 — PendingIntent Arka Plan Taraması") {
                Text(
                    "Kayıtlı: ${boolLabel(pendingSummary.isRegistered)} | Sayaç: ${pendingSummary.hitCount}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text("Son: ${pendingSummary.lastHitSummary}", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            PendingIntentScanManager.startPendingScan(context)
                            pendingSummary = PendingIntentScanManager.readSummary(context)
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Pending Başlat") }
                    OutlinedButton(
                        onClick = {
                            PendingIntentScanManager.stopPendingScan(context)
                            pendingSummary = PendingIntentScanManager.readSummary(context)
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Durdur") }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pendingSummary = PendingIntentScanManager.readSummary(context) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Yenile") }
                    OutlinedButton(
                        onClick = {
                            PendingIntentScanManager.resetCounter(context)
                            pendingSummary = PendingIntentScanManager.readSummary(context)
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Sıfırla") }
                }
            }

            // Modül 6 — GATT Bağlantı ve Hata 133/Status 8
            SpikeModuleCard(title = "Modül 6 — GATT Testi (10 Deneme / Hata 133)") {
                Text("Durum: ${gattStatus.lastEvent}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Başarı: ${gattStatus.stats.successCount}/${gattStatus.stats.totalAttempts} " +
                        "(%${gattStatus.stats.successPercent}), 133=${gattStatus.stats.err133Count}, " +
                        "st8=${gattStatus.stats.status8Count}, ort=${gattStatus.stats.avgSuccessMs}ms",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (gattStatus.isServerRunning) gattTester.stopGattServer()
                            else gattTester.startGattServer()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (gattStatus.isServerRunning) "Sunucu Kapat" else "GATT Sunucu") }
                    OutlinedButton(
                        onClick = {
                            if (gattStatus.isClientRunning) gattTester.stopClientBenchmark()
                            else gattTester.startClientBenchmark(trials = 10)
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (gattStatus.isClientRunning) "Testi Durdur" else "10x İstemci") }
                }
            }

            // Modül 7 — Pil Ölçümü (1 Saat)
            SpikeModuleCard(title = "Modül 7 — Pil Ölçümü (1 Saat, Ekran Kapalı)") {
                Text("Durum: $batterySummary", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val start = BatteryBenchmarkRecorder.startSession(context)
                            batteryActive = true
                            batterySummary = "Başladı: %${start.batteryPercent}, ${start.temperatureCelsius}°C, uçak=${start.airplaneModeOn}, ağ=${start.networkSummary}"
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Ölçümü Başlat") }
                    OutlinedButton(
                        onClick = {
                            val res = BatteryBenchmarkRecorder.finishSession(context)
                            batteryActive = false
                            batterySummary = res?.toMatrixNote() ?: "Aktif ölçüm bulunamadı"
                        },
                        enabled = batteryActive,
                        modifier = Modifier.weight(1f)
                    ) { Text("Bitir ve Hesapla") }
                }
            }
            } // end else (Faz 0 Spike tab)
        }
    }
}

@Composable
private fun SpikeModuleCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            content()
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
