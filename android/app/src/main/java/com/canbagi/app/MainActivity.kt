package com.canbagi.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.canbagi.app.domain.BleErrorTracker
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.BluetoothStateRecoveryManager
import com.canbagi.app.domain.FollowSignalController
import com.canbagi.app.domain.NearbyBadgeTracker
import com.canbagi.app.domain.NearbyCallItem
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.SessionEventType
import com.canbagi.app.domain.SessionRecorder
import com.canbagi.app.domain.SharedPrefsConsentStore
import com.canbagi.app.domain.SharedPrefsSosUiStateStore
import com.canbagi.app.domain.SystemChangeDetector
import com.canbagi.app.domain.UploadTrigger
import com.canbagi.app.domain.VerifiedOutboxSyncer
import com.canbagi.app.domain.VictimSosController
import com.canbagi.app.domain.VolunteerCapturePipeline
import com.canbagi.app.domain.WarningBannerSelector
import com.canbagi.app.platform.AndroidBleAdvertiser
import com.canbagi.app.platform.AndroidBleScanner
import com.canbagi.app.platform.AndroidBluetoothStateMonitor
import com.canbagi.app.platform.AndroidConnectivityMonitor
import com.canbagi.app.platform.AndroidDeviceHealthChecker
import com.canbagi.app.platform.AndroidEmergencyDialer
import com.canbagi.app.platform.AndroidGattClientTransport
import com.canbagi.app.platform.AndroidGattServerTransport
import com.canbagi.app.platform.AndroidKeystoreHmacStore
import com.canbagi.app.platform.AndroidLocationManagerGateway
import com.canbagi.app.platform.AndroidLocationSource
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.app.platform.AppLocalStoreProvider
import com.canbagi.app.platform.DeviceRegistrationClient
import com.canbagi.app.platform.HttpUploadApi
import com.canbagi.app.platform.OutboxSyncWorker
import com.canbagi.app.platform.ProtectionDesiredStore
import com.canbagi.app.platform.ProtectionModeService
import com.canbagi.app.platform.RegistrationResult
import com.canbagi.app.platform.ServerSettingsStore
import com.canbagi.app.platform.SharedPrefsSystemFingerprintStore
import com.canbagi.app.platform.SystemClockImpl
import com.canbagi.app.spike.BleCapabilityFormatter
import com.canbagi.app.spike.BleCapabilityProbe
import com.canbagi.app.spike.BlePermissions
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.app.ui.CanBagiBottomNavBar
import com.canbagi.app.ui.FollowSignalScreen
import com.canbagi.app.ui.NearbyAroundMeScreen
import com.canbagi.app.ui.OnboardingWizardScreen
import com.canbagi.app.ui.SessionReportSection
import com.canbagi.app.ui.VictimSosSection
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.app.ui.theme.LocalCanBagiColors
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CanBagiAppRoot()
        }
    }
}

@Composable
private fun CanBagiAppRoot() {
    val context = LocalContext.current
    val appCtx = context.applicationContext
    val scope = rememberCoroutineScope()

    val haptic = LocalHapticFeedback.current
    var selectedTab by remember { mutableStateOf(0) } // 0=Yardım İste, 1=Çevremde
    var selectedFollowCall by remember { mutableStateOf<NearbyCallItem?>(null) }
    val nearbyBadgeTracker = remember { NearbyBadgeTracker() }
    var nearbyBadgeCount by remember { mutableStateOf(0) }
    var latestRssiByKisaId by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var showDevPanel by remember { mutableStateOf(false) }
    var missingPermissions by remember { mutableStateOf(BlePermissions.missingPermissions(context)) }
    var capabilities by remember { mutableStateOf(BleCapabilityProbe.probe(context)) }

    val consentStore = remember { SharedPrefsConsentStore(appCtx) }
    var consentRecord by remember { mutableStateOf(consentStore.load()) }
    var showWizard by remember { mutableStateOf(!consentRecord.onboardingCompleted) }

    val sosUiStateStore = remember { SharedPrefsSosUiStateStore(appCtx) }
    val victimController = remember {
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

    var nowMonotonicMs by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var stoppedFeedbackVisible by remember { mutableStateOf(false) }

    val isSosActive = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
    LaunchedEffect(isSosActive) {
        while (isSosActive) {
            nowMonotonicMs = SystemClock.elapsedRealtime()
            delay(1_000L)
        }
    }
    LaunchedEffect(stoppedFeedbackVisible) {
        if (stoppedFeedbackVisible) {
            delay(CanBagiTokens.Motion.stoppedBannerDurationMs)
            stoppedFeedbackVisible = false
        }
    }

    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f) == 0f
        }.getOrDefault(false)
    }

    val localStore = remember { AppLocalStoreProvider.get(appCtx) }
    val connectivityMonitor = remember { AndroidConnectivityMonitor(appCtx) }
    var isInternetAvailable by remember { mutableStateOf(connectivityMonitor.isInternetAvailable()) }
    var nearbyRecords by remember { mutableStateOf<List<StoredMessageRecord>>(emptyList()) }
    var outboxPendingCount by remember {
        mutableStateOf(localStore.allRecords().count { !it.uploadedToServer && !localStore.isAcked(it.key) })
    }

    val sessionRecorder = remember {
        SessionRecorder(
            logFile = File(appCtx.cacheDir, "session_reports/session_events.jsonl"),
            enabled = BuildConfig.DEBUG
        ).also { it.record(SystemClock.elapsedRealtime(), SessionEventType.APP_PROCESS_START) }
    }
    var sessionSummary by remember { mutableStateOf(sessionRecorder.computeSummary()) }

    val protectionState by ProtectionModeService.state.collectAsState()
    val bleScanner = remember { AndroidBleScanner(appCtx) }
    val gattClient = remember { AndroidGattClientTransport(appCtx) }
    var deviceHealth by remember { mutableStateOf(AndroidDeviceHealthChecker.check(appCtx)) }
    var otaOrAppUpdated by remember {
        mutableStateOf(
            SystemChangeDetector(SharedPrefsSystemFingerprintStore(appCtx))
                .checkAndUpdate(Build.FINGERPRINT ?: "unknown", BuildConfig.VERSION_CODE.toLong())
        )
    }
    var volunteerScanActive by remember { mutableStateOf(false) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val btRecoveryManager = remember {
        BluetoothStateRecoveryManager(
            isProtectionActive = { victimUiState.protectionModeActive || protectionState.isActive },
            restartAdvertising = {
                victimUiState = victimController.cancelSosAndStop()
                victimUiState = victimController.triggerSos { updated -> victimUiState = updated }
                victimUiState.protectionModeActive
            },
            restartScanning = {
                if (!volunteerScanActive) true
                else bleScanner.startScanning(dutyCyclePercent = 25) { _ -> }
            },
            scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
            onStateTransition = { _ -> deviceHealth = AndroidDeviceHealthChecker.check(appCtx) }
        )
    }
    val btStateMonitor = remember { AndroidBluetoothStateMonitor(appCtx, btRecoveryManager) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        btStateMonitor.register()
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
                missingPermissions = BlePermissions.missingPermissions(context)
                capabilities = BleCapabilityProbe.probe(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            btStateMonitor.unregister()
        }
    }

    val uploadTrigger = remember {
        UploadTrigger(
            isProtectionServiceRunning = { ProtectionModeService.state.value.isActive },
            isInternetAvailable = { connectivityMonitor.isInternetAvailable() },
            runDirectUpload = { onComplete ->
                scope.launch {
                    try {
                        val url = ServerSettingsStore.getServerUrl(appCtx).trim()
                        if (url.isNotBlank() && consentStore.load().accepted) {
                            withContext(Dispatchers.IO) {
                                val api = HttpUploadApi(baseUrl = url, allowInsecureHttpForTest = BuildConfig.DEBUG)
                                VerifiedOutboxSyncer(localStore, api, connectivityMonitor, SystemClockImpl()).syncOnce()
                            }
                        }
                    } finally {
                        onComplete()
                    }
                }
            },
            enqueueWorkManagerFallback = { OutboxSyncWorker.enqueueWhenConnected(appCtx) }
        )
    }

    val volunteerPipeline = remember {
        VolunteerCapturePipeline(
            observerSigner = AppCryptoProvider.createSignerProvider(appCtx).getSigner(),
            store = localStore,
            gattClient = gattClient,
            clock = SystemClockImpl(),
            isTestBuild = AppCryptoProvider.isTestBuild,
            onStoreUpdated = {
                nearbyRecords = localStore.allRecords()
                outboxPendingCount = localStore.allRecords().count { !it.uploadedToServer && !localStore.isAcked(it.key) }
                uploadTrigger.triggerIfOnline()
            }
        )
    }

    var serverUrl by remember { mutableStateOf(ServerSettingsStore.getServerUrl(context)) }
    var serverStatusLabel by remember { mutableStateOf(if (serverUrl.isBlank()) "sunucu: ayarlı değil" else "sunucu: bekleniyor") }
    var deviceRegLabel by remember { mutableStateOf("cihaz: kayıtsız (yerel mod)") }
    var demoErrorNote by remember { mutableStateOf<String?>(null) }

    fun isLocationEnabled(): Boolean {
        val locMgr = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locMgr?.isLocationEnabled == true
        } else {
            @Suppress("DEPRECATION")
            (locMgr?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                locMgr?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true)
        }
    }

    fun triggerRegistration() {
        val url = serverUrl.trim()
        if (url.isBlank()) {
            serverStatusLabel = "sunucu: ayarlı değil"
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
                    val signer = AppCryptoProvider.createSignerProvider(appCtx).getSigner()
                    client.register(signer, AndroidKeystoreHmacStore())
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
                    demoErrorNote = "Çok sık deneme yapıldı. Bir dakika bekleyin."
                }
                is RegistrationResult.NetworkError -> {
                    serverStatusLabel = "sunucu: ulaşılamıyor"
                    demoErrorNote = "Sunucuya ulaşılamadı; çağrınız telefonda saklanır."
                }
                is RegistrationResult.InvalidResponse -> {
                    serverStatusLabel = "sunucu: geçersiz yanıt"
                    demoErrorNote = res.detail
                }
            }
        }
    }

    fun triggerOutboxSync() {
        if (!consentStore.load().accepted) return
        val url = serverUrl.trim()
        if (url.isBlank()) return
        scope.launch {
            val summary = withContext(Dispatchers.IO) {
                val api = HttpUploadApi(baseUrl = url, allowInsecureHttpForTest = BuildConfig.DEBUG)
                val syncer = VerifiedOutboxSyncer(
                    store = localStore,
                    uploadApi = api,
                    connectivity = connectivityMonitor,
                    clock = SystemClockImpl()
                )
                syncer.syncOnce() to syncer.lastErrorNote
            }
            nearbyRecords = localStore.allRecords()
            outboxPendingCount = summary.first.pendingRemaining
            if (summary.first.uploadedCount > 0) {
                sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.UPLOAD_RESULT, "ok" to true)
                demoErrorNote = null
            } else if (summary.second != null) {
                sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.UPLOAD_RESULT, "ok" to false)
                demoErrorNote = summary.second
            }
        }
    }

    LaunchedEffect(Unit) {
        nearbyRecords = localStore.allRecords()
        if (serverUrl.isNotBlank()) triggerRegistration()
    }

    DisposableEffect(Unit) {
        val unobserve = connectivityMonitor.observeConnectivity { online -> isInternetAvailable = online }
        onDispose {
            unobserve()
            bleScanner.stopScanning()
            gattClient.cancelAll()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        missingPermissions = BlePermissions.missingPermissions(context)
        capabilities = BleCapabilityProbe.probe(context)
    }

    // Aktif çağrıda koyu tema (#000000, pil dostu), aksi halde sistem teması
    val useDarkTheme = isSosActive || isSystemInDarkTheme()

    CanBagiTheme(darkTheme = useDarkTheme) {
        val colors = LocalCanBagiColors.current

        if (showWizard) {
            Scaffold(containerColor = colors.background) { inner ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(inner)
                        .verticalScroll(rememberScrollState())
                ) {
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
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                )
                            }
                        },
                        onRequestBatteryOptimization = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                                )
                            }
                        },
                        onCall112 = { victimUiState = victimController.open112Dialer() },
                        onFinish = {
                            consentRecord = consentStore.markOnboardingCompleted()
                            showWizard = false
                        }
                    )
                }
            }
        } else {
            val warningBanner = WarningBannerSelector.select(
                consentAccepted = consentRecord.accepted,
                consentAttemptedWithoutConsent = victimUiState.consentBlockedAttempt,
                bluetoothEnabled = deviceHealth.bluetoothEnabled && capabilities.bluetoothEnabled,
                missingPermissions = missingPermissions,
                locationEnabled = deviceHealth.locationServiceEnabled,
                locationRequiredForBle = !SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                ignoringBatteryOptimizations = deviceHealth.ignoringBatteryOptimizations,
                hasNotificationPermission = deviceHealth.hasNotificationPermission,
                otaOrAppUpdated = otaOrAppUpdated
            )
            val liveness = victimController.evaluateBroadcastLiveness(
                nowMs = nowMonotonicMs,
                protectionServiceRunning = protectionState.isActive || !ProtectionDesiredStore.isDesired(context)
            )

            // Faz 10 G3: Çevremde sekmesindeyken ön plan taramasını yüksek görev döngüsüyle aç, çıkınca normale döndür
            LaunchedEffect(selectedTab, selectedFollowCall, consentRecord.accepted) {
                if (selectedTab == 1 && selectedFollowCall == null && consentRecord.accepted) {
                    nearbyBadgeTracker.onNearbyTabOpened(nearbyRecords.map { it.key }.toSet())
                    nearbyBadgeCount = nearbyBadgeTracker.unreadCount
                    bleScanner.startScanning(dutyCyclePercent = 50) { frame ->
                        sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.BEACON_CAPTURED, "rssi" to frame.rssiDbm)
                        volunteerPipeline.onBleFrame(frame)
                        val recKey = localStore.allRecords().lastOrNull()?.kisaIdHex
                        if (recKey != null) {
                            latestRssiByKisaId = latestRssiByKisaId + (recKey to frame.rssiDbm)
                        }
                    }
                } else if (selectedFollowCall == null && !volunteerScanActive) {
                    bleScanner.stopScanning()
                }
            }

            // Yeni çağrılarda rozet güncelle (Çevremde kapalıysa)
            LaunchedEffect(nearbyRecords, selectedTab) {
                nearbyBadgeTracker.onCallsUpdated(nearbyRecords.map { it.key }.toSet(), isNearbyTabOpen = (selectedTab == 1))
                nearbyBadgeCount = nearbyBadgeTracker.unreadCount
            }

            val followTarget = selectedFollowCall
            if (followTarget != null) {
                val followCtrl = remember(followTarget.recordKey) {
                    FollowSignalController(
                        targetKisaIdHex = followTarget.kisaIdHex,
                        clock = SystemClockImpl(),
                        targetSummaryLabel = followTarget.followSummaryLabel()
                    )
                }
                var followUi by remember(followTarget.recordKey) { mutableStateOf(followCtrl.uiState) }

                LaunchedEffect(followTarget.recordKey) {
                    bleScanner.startTargetedScan(followTarget.kisaIdHex) { frame ->
                        val (nextUi, doHaptic) = followCtrl.onSignalSample(frame.rssiDbm, reduceMotion = reduceMotion)
                        followUi = nextUi
                        if (doHaptic) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    while (true) {
                        delay(1_000L)
                        followUi = followCtrl.tick()
                    }
                }
                DisposableEffect(followTarget.recordKey) {
                    onDispose {
                        bleScanner.stopScanning()
                        val st = followCtrl.uiState
                        sessionRecorder.record(
                            SystemClock.elapsedRealtime(),
                            SessionEventType.FOLLOW_SESSION,
                            "kisa_id" to st.targetKisaIdShort,
                            "warming" to st.warmingTransitions,
                            "cooling" to st.coolingTransitions,
                            "timeouts" to st.timeoutCount,
                            "avg_interval_ms" to (st.avgSampleIntervalMs ?: -1L)
                        )
                    }
                }

                FollowSignalScreen(
                    uiState = followUi,
                    onCall112 = { victimUiState = victimController.open112Dialer() },
                    onBack = { selectedFollowCall = null },
                    onKeepScreenOnChanged = { keepOn ->
                        val win = (context as? Activity)?.window
                        if (keepOn) win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                )
            } else {
            Scaffold(
                containerColor = colors.background,
                bottomBar = {
                    // Faz 9.4 G3 + Faz 10 G1: Aktif çağrı sırasında alt gezinme çubuğu gizlenir
                    if (!isSosActive) {
                        CanBagiBottomNavBar(
                            selectedTab = selectedTab,
                            nearbyBadgeCount = nearbyBadgeCount,
                            onSelectTab = { tab ->
                                selectedTab = tab
                                showDevPanel = false
                                if (tab == 1) {
                                    nearbyBadgeTracker.onNearbyTabOpened(nearbyRecords.map { it.key }.toSet())
                                    nearbyBadgeCount = nearbyBadgeTracker.unreadCount
                                }
                            }
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    if (showDevPanel && BuildConfig.DEBUG) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(CanBagiTokens.Spacing.screenPadding),
                            verticalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)
                        ) {
                            OutlinedButton(
                                onClick = { showDevPanel = false },
                                shape = CanBagiTokens.Shapes.button,
                                modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            ) { Text("Ana Ekrana Dön", style = CanBagiTokens.Type.bodyBold) }

                            Text("$serverStatusLabel · $deviceRegLabel", style = CanBagiTokens.Type.secondary, color = colors.textSecondary)
                            demoErrorNote?.let { Text(it, style = CanBagiTokens.Type.secondary, color = colors.error) }
                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                label = { Text("Demo Sunucu URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)) {
                                OutlinedButton(
                                    onClick = {
                                        ServerSettingsStore.saveServerUrl(context, serverUrl)
                                            .onFailure { demoErrorNote = it.message }
                                            .onSuccess { serverUrl = it; triggerRegistration() }
                                    },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) { Text("Kaydet", style = CanBagiTokens.Type.secondaryBold) }
                                OutlinedButton(
                                    onClick = { triggerOutboxSync() },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) { Text("Yükle", style = CanBagiTokens.Type.secondaryBold) }
                            }
                            OutlinedButton(
                                onClick = { showWizard = true; showDevPanel = false },
                                shape = CanBagiTokens.Shapes.button,
                                modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            ) { Text("Kurulum Sihirbazını Aç", style = CanBagiTokens.Type.secondaryBold) }
                            Button(
                                onClick = {
                                    if (volunteerScanActive) {
                                        bleScanner.stopScanning()
                                        volunteerScanActive = false
                                    } else {
                                        volunteerScanActive = bleScanner.startScanning(dutyCyclePercent = 25) { frame ->
                                            sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.BEACON_CAPTURED, "rssi" to frame.rssiDbm)
                                            volunteerPipeline.onBleFrame(frame)
                                        }
                                    }
                                },
                                shape = CanBagiTokens.Shapes.button,
                                modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                            ) { Text(if (volunteerScanActive) "Taramayı Durdur" else "Gönüllü Taramayı Başlat", style = CanBagiTokens.Type.secondaryBold) }

                            SessionReportSection(
                                deviceSummaryLine = "${capabilities.manufacturer} ${capabilities.model} (API ${capabilities.apiLevel})",
                                sessionSummary = sessionSummary,
                                onRefreshSummary = { sessionSummary = sessionRecorder.computeSummary() },
                                onShareReport = {
                                    runCatching {
                                        val reportFile = File(context.cacheDir, "session_reports/canbagi_seans_raporu.txt")
                                        val block = BleCapabilityFormatter.toMatrixCsvRow(capabilities) + "\n" + BleCapabilityFormatter.toJson(capabilities)
                                        val diag = SessionRecorder.formatDiagnosticsBlock(
                                            health = AndroidDeviceHealthChecker.check(appCtx),
                                            manufacturer = Build.MANUFACTURER ?: "unknown",
                                            model = Build.MODEL ?: "unknown",
                                            androidRelease = Build.VERSION.RELEASE ?: "unknown",
                                            apiLevel = Build.VERSION.SDK_INT,
                                            securityPatch = Build.VERSION.SECURITY_PATCH ?: "unknown",
                                            advertiseFailureCounts = BleErrorTracker.advertiseFailureCounts(),
                                            scanFailureCounts = BleErrorTracker.scanFailureCounts(),
                                            bluetoothOffCount = btRecoveryManager.offEventCount,
                                            bluetoothOnCount = btRecoveryManager.onEventCount,
                                            fgsStartCount = ProtectionModeService.startCount.get(),
                                            fgsDestroyCount = ProtectionModeService.destroyCount.get()
                                        )
                                        sessionRecorder.exportReportTxt(reportFile, block, diag)
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", reportFile)
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "CanBağı Seans Raporu")
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Seans Raporunu Paylaş"))
                                    }.onFailure {
                                        Toast.makeText(context, "Paylaşım hatası", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    } else if (selectedTab == 0) {
                        VictimSosSection(
                            state = victimUiState,
                            onSelectPeople = { victimUiState = victimController.selectPeopleCount(it) },
                            onTriggerSos = {
                                if (consentStore.load().accepted) {
                                    ProtectionDesiredStore.setDesired(context, true)
                                    ProtectionModeService.start(context)
                                }
                                victimUiState = victimController.triggerSos { updated -> victimUiState = updated }
                                if (victimUiState.protectionModeActive) {
                                    sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.ADV_START)
                                }
                            },
                            onCall112 = { victimUiState = victimController.open112Dialer() },
                            onCancelSos = {
                                victimUiState = victimController.cancelSosAndStop()
                                sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.ADV_STOP, "reason" to "cancel")
                                ProtectionDesiredStore.setDesired(context, false)
                                ProtectionModeService.stop(context)
                                stoppedFeedbackVisible = true
                            },
                            onMarkSafe = {
                                victimUiState = victimController.markSafeAndStop()
                                sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.ADV_STOP, "reason" to "safe")
                                ProtectionDesiredStore.setDesired(context, false)
                                ProtectionModeService.stop(context)
                                stoppedFeedbackVisible = true
                            },
                            warningBanner = warningBanner,
                            onWarningAction = {
                                when (warningBanner?.kind) {
                                    PriorityBannerKind.NO_CONSENT -> showWizard = true
                                    PriorityBannerKind.BLUETOOTH_OFF -> runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                    PriorityBannerKind.MISSING_PERMISSIONS -> if (missingPermissions.isNotEmpty()) permissionLauncher.launch(missingPermissions.toTypedArray())
                                    PriorityBannerKind.LOCATION_OFF -> runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                                    PriorityBannerKind.OTA_RECHECK_BATTERY, PriorityBannerKind.BATTERY_OPT_DISABLED -> {
                                        otaOrAppUpdated = false
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                                            )
                                        }
                                    }
                                    PriorityBannerKind.NOTIFICATION_PERMISSION_MISSING -> {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            )
                                        }
                                    }
                                    else -> Unit
                                }
                            },
                            criticalHealthWarning = deviceHealth.activeCriticalWarning(),
                            onRestartBroadcast = {
                                ProtectionDesiredStore.setDesired(context, true)
                                ProtectionModeService.start(context)
                                victimUiState = victimController.cancelSosAndStop()
                                victimUiState = victimController.triggerSos { updated -> victimUiState = updated }
                            },
                            liveness = liveness,
                            nowMonotonicMs = nowMonotonicMs,
                            reduceMotion = reduceMotion,
                            stoppedFeedbackVisible = stoppedFeedbackVisible,
                            showDevGear = BuildConfig.DEBUG,
                            onOpenDevSettings = {
                                sessionSummary = sessionRecorder.computeSummary()
                                showDevPanel = true
                            }
                        )
                    } else {
                        val callItems = nearbyRecords.map { rec ->
                            NearbyCallItem(
                                recordKey = rec.key,
                                kisaIdHex = rec.kisaIdHex,
                                ageMinutes = rec.ageMinutes,
                                sightingCount = rec.sightingCount,
                                rssiDbm = latestRssiByKisaId[rec.kisaIdHex],
                                uploadedToServer = rec.uploadedToServer
                            )
                        }
                        NearbyAroundMeScreen(
                            items = callItems,
                            isInternetAvailable = isInternetAvailable,
                            pendingCount = outboxPendingCount,
                            consentAccepted = consentRecord.accepted,
                            bluetoothEnabled = deviceHealth.bluetoothEnabled && capabilities.bluetoothEnabled,
                            hasRequiredPermissions = missingPermissions.isEmpty(),
                            onSelectCall = { item -> selectedFollowCall = item },
                            onOpenBluetooth = { runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } },
                            onOpenSettings = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                    )
                                }
                            },
                            onRequestConsent = { showWizard = true }
                        )
                    }
                }
            }
            }
        }
    }
}
