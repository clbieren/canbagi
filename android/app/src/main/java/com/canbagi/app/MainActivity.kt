package com.canbagi.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.canbagi.app.domain.ActivityDisposePolicy
import com.canbagi.app.domain.AdvExperimentMode
import com.canbagi.app.domain.AdvertiserApiStrategy
import com.canbagi.app.domain.BleErrorTracker
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.EmergencySmsDraftBuilder
import com.canbagi.app.domain.FollowIndicatorState
import com.canbagi.app.domain.FollowSignalController
import com.canbagi.app.domain.FollowSignalUiState
import com.canbagi.app.domain.NearbyCallItem
import com.canbagi.app.domain.PermissionSnapshotBuilder
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.ScanBlockReason
import com.canbagi.app.domain.ScanTrigger
import com.canbagi.app.domain.ServerStatusFormatter
import com.canbagi.app.domain.SessionEventType
import com.canbagi.app.domain.SessionRecorder
import com.canbagi.app.domain.SosActiveScanPolicy
import com.canbagi.app.domain.SystemChangeDetector
import com.canbagi.app.domain.WarningBannerSelector
import com.canbagi.app.domain.WizardEmergencyFlowState
import com.canbagi.app.platform.AndroidDeviceHealthChecker
import com.canbagi.app.platform.AppLocalStoreProvider
import com.canbagi.app.platform.BatteryOptimizationHelper
import com.canbagi.app.platform.ProtectionDesiredStore
import com.canbagi.app.platform.ProtectionModeService
import com.canbagi.app.platform.ProtectionServiceMode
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
import com.canbagi.app.ui.RelaySettingsSection
import com.canbagi.app.ui.SessionReportSection
import com.canbagi.app.ui.TxPowerSettingsSection
import com.canbagi.app.ui.VictimSosSection
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.app.ui.theme.LocalCanBagiColors
import com.canbagi.core.SosState
import kotlinx.coroutines.delay
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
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
    val activityRef = context as? ComponentActivity
    val runtime = remember(appCtx) { AppProcessRuntime.getOrCreate(appCtx) }

    val haptic = LocalHapticFeedback.current
    var selectedTab by remember { mutableStateOf(0) } // 0=Yardım İste, 1=Çevremde
    var selectedFollowCall by remember { mutableStateOf<NearbyCallItem?>(null) }
    var showDevPanel by remember { mutableStateOf(false) }

    var missingPermissions by remember { mutableStateOf(BlePermissions.missingPermissions(context)) }
    var capabilities by remember { mutableStateOf(runtime.bleCapabilityCache.merge(BleCapabilityProbe.probe(context))) }
    var liveBluetoothEnabled by remember { mutableStateOf(runtime.isBluetoothEnabledLive()) }

    var consentRecord by remember { mutableStateOf(runtime.consentStore.load()) }
    var wizardFlow by remember {
        mutableStateOf(WizardEmergencyFlowState(showWizard = !consentRecord.onboardingCompleted))
    }

    val victimUiState by runtime.victimUiStateFlow.collectAsState()
    val auxState by runtime.auxStateFlow.collectAsState()
    val isInternetAvailable by runtime.connectivityMonitor.isOnlineFlow.collectAsState()
    val relayEnabled by runtime.relayEnabledFlow.collectAsState()
    val carrierState by runtime.carrierStateFlow.collectAsState()
    val experimentState by runtime.experimentStateFlow.collectAsState()
    val advExperimentState by runtime.advExperimentStateFlow.collectAsState()
    val nearbyCalls by runtime.nearbyRepo.calls.collectAsState()
    val outboxPendingCount by runtime.nearbyRepo.pendingUploadCount.collectAsState()
    val nearbyBadgeCount by runtime.nearbyRepo.unreadBadgeCount.collectAsState()
    val protectionState by ProtectionModeService.state.collectAsState()
    val scanUiStatus by runtime.scanCoordinator.uiStatus.collectAsState()
    val scanListeningUi by runtime.scanOrchestrator.listeningUi.collectAsState()
    val serverUrl by runtime.serverUrlFlow.collectAsState()
    val serverReachability by runtime.serverReachabilityFlow.collectAsState()
    val serverStatusLabel by runtime.serverStatusLabelFlow.collectAsState()
    val deviceRegLabel by runtime.deviceRegLabelFlow.collectAsState()
    val demoErrorNote by runtime.demoErrorNoteFlow.collectAsState()
    val healthCheckNote by runtime.healthCheckNoteFlow.collectAsState()
    val lastUploadDiagLine by runtime.lastUploadDiagLineFlow.collectAsState()

    var sosTxPower by remember { mutableStateOf(runtime.txPowerPolicy.effectiveSosTxPower()) }
    var carrierTxPower by remember { mutableStateOf(runtime.txPowerPolicy.effectiveCarrierTxPower()) }

    var sessionSummary by remember {
        mutableStateOf(
            runtime.sessionRecorder.computeSummary(
                configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                buildInfoLine = runtime.buildInfoLabel,
                anchorEpochMs = runtime.anchorEpochMs,
                anchorMonotonicMs = runtime.anchorMonotonicMs,
                lastExitInfoLine = runtime.lastExitInfoSummary,
                lastCrashLine = runtime.lastCrashSummary
            )
        )
    }

    var nowMonotonicMs by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var stoppedFeedbackVisible by remember { mutableStateOf(false) }

    val isSosActive = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
    LaunchedEffect(isSosActive) {
        while (isSosActive) {
            nowMonotonicMs = SystemClock.elapsedRealtime()
            val liveSos = runtime.isVictimSosActive()
            if (!liveSos) break
            val cur = runtime.victimUiStateFlow.value
            runtime.evaluatePowerAndApplyAdv(cur.batteryPercent, cur.isCharging, true, nowMonotonicMs)
            runtime.victimController.refreshActiveMiniBeaconIfNeeded(nowMonotonicMs)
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

    var sessionUserNote by remember { mutableStateOf("") }
    var sessionRole by remember { mutableStateOf("") }
    var sessionRangeMeters by remember { mutableStateOf("") }
    var configuredAdvStrategy by remember { mutableStateOf(runtime.bleAdvertiser.configuredStrategy) }
    var configuredSosScanPolicy by remember { mutableStateOf(runtime.scanCoordinator.sosActiveScanPolicy) }

    var deviceHealth by remember { mutableStateOf(AndroidDeviceHealthChecker.check(appCtx)) }
    var otaOrAppUpdated by remember {
        mutableStateOf(
            SystemChangeDetector(SharedPrefsSystemFingerprintStore(appCtx))
                .checkAndUpdate(Build.FINGERPRINT ?: "unknown", BuildConfig.VERSION_CODE.toLong())
        )
    }

    LaunchedEffect(isSosActive, relayEnabled, consentRecord.accepted, missingPermissions, liveBluetoothEnabled) {
        runtime.evaluateCarrierBeacon()
        val canVolunteerFgs = !isSosActive &&
            consentRecord.accepted &&
            missingPermissions.isEmpty() &&
            liveBluetoothEnabled &&
            relayEnabled
        if (canVolunteerFgs) {
            ProtectionModeService.startVolunteerListening(context)
        } else if (!isSosActive && ProtectionModeService.state.value.isActive &&
            ProtectionModeService.state.value.mode == ProtectionServiceMode.VOLUNTEER_LISTENING
        ) {
            ProtectionModeService.stop(context)
        }
    }

    fun openBatteryOptSettings() {
        val meta = BatteryOptimizationHelper.createIntentWithMeta(context)
        val ok = runCatching { context.startActivity(meta.intent) }.isSuccess
        runtime.sessionRecorder.record(
            SystemClock.elapsedRealtime(),
            SessionEventType.BATTERY_OPT_INTENT,
            "action" to meta.action,
            "direct" to meta.resolvedDirect,
            "opened" to ok
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, runtime) {
        runtime.onSystemStateChangedCallback = {
            liveBluetoothEnabled = runtime.isBluetoothEnabledLive()
            deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
        }
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    liveBluetoothEnabled = runtime.isBluetoothEnabledLive()
                    runtime.onActivityStarted(runtime.currentScanPrereqs())
                }
                Lifecycle.Event.ON_STOP -> {
                    runtime.onActivityStopped(activityRef?.isChangingConfigurations == true)
                }
                Lifecycle.Event.ON_RESUME -> {
                    liveBluetoothEnabled = runtime.isBluetoothEnabledLive()
                    if (liveBluetoothEnabled) runtime.onboardingFlowTracker.markBluetoothEnabled()
                    deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
                    missingPermissions = BlePermissions.missingPermissions(context)
                    if (missingPermissions.isEmpty()) runtime.onboardingFlowTracker.markPermissionsGranted()
                    capabilities = runtime.bleCapabilityCache.merge(BleCapabilityProbe.probe(context))
                    val snap = runtime.batterySource.current()
                    runtime.updateVictimUiState(runtime.victimController.updateBattery(snap.percent, snap.isCharging))
                    runtime.scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, runtime.currentScanPrereqs())
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            runtime.onSystemStateChangedCallback = null
        }
    }

    LaunchedEffect(runtime) {
        runtime.nearbyRepo.onStoreChanged()
        if (serverUrl.isNotBlank()) runtime.runAutoReconnectSync()
    }

    var prevOnlineForLatency by remember { mutableStateOf(isInternetAvailable) }
    LaunchedEffect(isInternetAvailable, serverUrl) {
        if (isInternetAvailable && !prevOnlineForLatency) {
            runtime.reconnectLatencyTracker.onNetworkBecameOnline(outboxPendingCount)
        } else if (!isInternetAvailable) {
            runtime.reconnectLatencyTracker.clear()
        }
        prevOnlineForLatency = isInternetAvailable
        if (isInternetAvailable && serverUrl.isNotBlank() && consentRecord.accepted) {
            runtime.runAutoReconnectSync()
        }
    }

    LaunchedEffect(consentRecord.accepted, missingPermissions, liveBluetoothEnabled) {
        val trigger = when {
            !liveBluetoothEnabled -> ScanTrigger.BLUETOOTH_ON
            consentRecord.accepted && missingPermissions.isNotEmpty() -> ScanTrigger.CONSENT_GRANTED
            consentRecord.accepted -> ScanTrigger.PERMISSION_GRANTED
            else -> ScanTrigger.APP_LAUNCH
        }
        runtime.scanOrchestrator.evaluateAndEnsureScanning(trigger, runtime.currentScanPrereqs())
    }

    LaunchedEffect(runtime) {
        while (true) {
            delay(5_000L)
            if (!runtime.experimentStateFlow.value.isRunning) {
                runtime.scanOrchestrator.currentListeningState(runtime.currentScanPrereqs())
            }
            if (nearbyCalls.isNotEmpty()) {
                runtime.nearbyRepo.onStoreChanged()
            }
        }
    }

    DisposableEffect(runtime) {
        onDispose {
            runtime.processDeathHintStore.markCleanStop(
                screenOn = false,
                inForeground = false,
                fgsActive = ProtectionModeService.state.value.isActive
            )
            runtime.rawMetricsTracker.saveToPersistence()
            runtime.throttledBeaconLogger.flush()
            val volunteerFgsRunning = ProtectionModeService.state.value.isActive &&
                ProtectionModeService.state.value.mode == ProtectionServiceMode.VOLUNTEER_LISTENING
            val sosFgsRunning = (ProtectionModeService.state.value.isActive &&
                ProtectionModeService.state.value.mode == ProtectionServiceMode.SOS_BROADCAST) ||
                runtime.victimController.uiState.protectionModeActive
            val changingConfigs = activityRef?.isChangingConfigurations == true
            if (!runtime.isAppInForeground &&
                ActivityDisposePolicy.shouldStopBleResources(changingConfigs, volunteerFgsRunning, sosFgsRunning)
            ) {
                runtime.stopIdleBleResourcesOnExit()
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        liveBluetoothEnabled = runtime.isBluetoothEnabledLive()
        deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
        missingPermissions = BlePermissions.missingPermissions(context)
        if (missingPermissions.isEmpty()) runtime.onboardingFlowTracker.markPermissionsGranted()
        capabilities = runtime.bleCapabilityCache.merge(BleCapabilityProbe.probe(context))
        runtime.scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.PERMISSION_GRANTED, runtime.currentScanPrereqs())
        val sosWaitingOrActive = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
        if (sosWaitingOrActive && ProtectionModeService.hasConnectedDeviceFgsPermissions(context)) {
            ProtectionDesiredStore.setDesired(context, true)
            ProtectionModeService.start(context)
            if (!victimUiState.protectionModeActive) {
                val updated = runtime.victimController.restartBroadcastWithoutTombstone { delayMs, action ->
                    runtime.mainHandler.postDelayed(action, delayMs)
                }
                runtime.updateVictimUiState(updated)
                if (updated.protectionModeActive) {
                    runtime.scanCoordinator.onSosActiveChanged(true)
                    runtime.powerRuntimeController.onSosStarted(updated.batteryPercent, updated.isCharging)
                }
            }
        }
    }

    // Aktif çağrıda koyu tema (#000000, pil dostu), aksi halde sistem teması
    val useDarkTheme = isSosActive || isSystemInDarkTheme()

    CanBagiTheme(darkTheme = useDarkTheme) {
        val colors = LocalCanBagiColors.current

        if (wizardFlow.showWizard) {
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
                        initialStep = wizardFlow.wizardInitialStep,
                        onConsentChanged = { accepted ->
                            consentRecord = runtime.consentStore.saveConsent(accepted, System.currentTimeMillis() / 1000L)
                            if (accepted) runtime.onboardingFlowTracker.markConsentAccepted()
                            runtime.scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.CONSENT_GRANTED, runtime.currentScanPrereqs())
                            if (!accepted) {
                                runtime.updateVictimUiState(runtime.victimController.stopIfConsentRevoked())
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
                        onRequestBatteryOptimization = { openBatteryOptSettings() },
                        onCall112 = { runtime.updateVictimUiState(runtime.victimController.open112Dialer()) },
                        onEmergencySkip = { step ->
                            selectedTab = 0
                            wizardFlow = wizardFlow.onEmergencySkipClicked(step)
                        },
                        onFinish = {
                            consentRecord = runtime.consentStore.markOnboardingCompleted(emergencySkipped = false)
                            wizardFlow = wizardFlow.onWizardFinished()
                        }
                    )
                }
            }
        } else {
            val warningBanner = WarningBannerSelector.select(
                consentAccepted = consentRecord.accepted,
                consentAttemptedWithoutConsent = victimUiState.consentBlockedAttempt,
                bluetoothEnabled = liveBluetoothEnabled,
                missingPermissions = missingPermissions,
                locationEnabled = deviceHealth.locationServiceEnabled,
                locationRequiredForBle = !SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                ignoringBatteryOptimizations = deviceHealth.ignoringBatteryOptimizations,
                hasNotificationPermission = deviceHealth.hasNotificationPermission,
                otaOrAppUpdated = otaOrAppUpdated
            )
            val liveness = runtime.victimController.evaluateBroadcastLiveness(
                nowMs = nowMonotonicMs,
                protectionServiceRunning = protectionState.isActive || !ProtectionDesiredStore.isDesired(context),
                bluetoothEnabled = liveBluetoothEnabled
            )

            // Faz 11 G1(b): Sekme değişimi yalnızca depo & koordinatör görünümünü bildirir; taramayı ASLA yeniden başlatmaz
            LaunchedEffect(selectedTab, selectedFollowCall) {
                runtime.scanCoordinator.onTabChanged(selectedTab)
                runtime.nearbyRepo.setNearbyTabOpen(selectedTab == 1 && selectedFollowCall == null)
            }

            val followTarget = selectedFollowCall
            if (followTarget != null) {
                val initialIds = remember(followTarget.recordKey) {
                    nearbyCalls.map { it.kisaIdHex }.toSet()
                }
                var followUi by remember(followTarget.recordKey) { mutableStateOf(FollowSignalUiState(followTarget.kisaIdHex.take(6))) }
                var lastLoggedIndicator by remember(followTarget.recordKey) { mutableStateOf(FollowIndicatorState.NO_SIGNAL) }
                lateinit var followCtrlRef: FollowSignalController
                val followSampleHandler: (Int) -> Unit = remember(followTarget.recordKey) {
                    { rssiDbm ->
                        val (nextUi, doHaptic) = followCtrlRef.onSignalSample(rssiDbm, reduceMotion = reduceMotion)
                        if (nextUi.indicator != lastLoggedIndicator) {
                            runtime.sessionRecorder.record(
                                SystemClock.elapsedRealtime(),
                                SessionEventType.FOLLOW_STATE_TRANSITION,
                                "kisa_id" to nextUi.targetKisaIdShort,
                                "from" to lastLoggedIndicator.name,
                                "to" to nextUi.indicator.name
                            )
                            lastLoggedIndicator = nextUi.indicator
                        }
                        followUi = nextUi
                        if (doHaptic) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                val followCtrl = remember(followTarget.recordKey) {
                    FollowSignalController(
                        targetKisaIdHex = followTarget.kisaIdHex,
                        clock = SystemClockImpl(),
                        targetSummaryLabel = followTarget.followSummaryLabel(),
                        initialActiveKisaIds = initialIds,
                        targetSenderDeviceIdHex = followTarget.senderDeviceIdHex,
                        onAutoTargetSwitched = { newKisaHex ->
                            runtime.scanCoordinator.subscribeFollow(newKisaHex, followSampleHandler)
                        },
                        initialRssiDbm = followTarget.rssiDbm,
                        initialMedianIntervalMs = runtime.scanCoordinator.intervalTracker.statsFor(followTarget.kisaIdHex)?.medianIntervalMs,
                        estimatorRepository = runtime.followEstimatorRepo
                    ).also {
                        followCtrlRef = it
                        followUi = it.uiState
                        lastLoggedIndicator = it.uiState.indicator
                    }
                }

                LaunchedEffect(nearbyCalls, followTarget.recordKey) {
                    followUi = followCtrl.onNearbyCallsSnapshot(nearbyCalls)
                }

                LaunchedEffect(followTarget.recordKey) {
                    // Faz 11 G1(b)+G3(d): Taramayı yeniden başlatmadan abone ol (geri çağrı ana thread'dedir)
                    runtime.scanCoordinator.subscribeFollow(followTarget.kisaIdHex, followSampleHandler)
                    while (true) {
                        delay(1_000L)
                        runtime.scanCoordinator.refreshFollowScanIfStalled()
                        val ticked = followCtrl.tick()
                        if (ticked.indicator != lastLoggedIndicator) {
                            runtime.sessionRecorder.record(
                                SystemClock.elapsedRealtime(),
                                SessionEventType.FOLLOW_STATE_TRANSITION,
                                "kisa_id" to ticked.targetKisaIdShort,
                                "from" to lastLoggedIndicator.name,
                                "to" to ticked.indicator.name
                            )
                            lastLoggedIndicator = ticked.indicator
                        }
                        followUi = ticked
                    }
                }
                DisposableEffect(followTarget.recordKey) {
                    runtime.volunteerPipeline.isFollowScreenOpen = true
                    onDispose {
                        runtime.volunteerPipeline.isFollowScreenOpen = false
                        runtime.scanCoordinator.unsubscribeFollow()
                        val st = followCtrl.uiState
                        runtime.sessionRecorder.record(
                            SystemClock.elapsedRealtime(),
                            SessionEventType.FOLLOW_SESSION,
                            "kisa_id" to st.targetKisaIdShort,
                            "warming" to st.warmingTransitions,
                            "cooling" to st.coolingTransitions,
                            "timeouts" to st.timeoutCount,
                            "avg_interval_ms" to (st.avgSampleIntervalMs ?: -1L),
                            "measuring_ms" to st.measuringDurationMs
                        )
                    }
                }

                FollowSignalScreen(
                    uiState = followUi,
                    onCall112 = { runtime.updateVictimUiState(runtime.victimController.open112Dialer()) },
                    onBack = { selectedFollowCall = null },
                    onKeepScreenOnChanged = { keepOn ->
                        val win = (context as? Activity)?.window
                        if (keepOn) win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    },
                    onSwitchToCandidate = {
                        followUi = followCtrl.switchToCandidateTarget()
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
                                    .statusBarsPadding()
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
                                Text(
                                    ServerStatusFormatter.formatNearbyNetworkAndServerStatus(
                                        isInternetAvailable = isInternetAvailable,
                                        serverUrl = serverUrl,
                                        reachability = serverReachability,
                                        pendingCount = outboxPendingCount
                                    ),
                                    style = CanBagiTokens.Type.secondary,
                                    color = colors.textSecondary
                                )
                                Text(
                                    "Tarama: ${if (scanUiStatus.isScanning) scanUiStatus.activeProfile?.name ?: "Açık" else "Kapalı"} · Pil: ${victimUiState.batteryPercent?.let { "%$it" } ?: "bilinmiyor"}",
                                    style = CanBagiTokens.Type.secondary,
                                    color = colors.textSecondary
                                )
                                if (scanUiStatus.statusNote.isNotBlank()) {
                                    Text(scanUiStatus.statusNote, style = CanBagiTokens.Type.secondaryBold, color = colors.warning)
                                }
                                demoErrorNote?.let { Text(it, style = CanBagiTokens.Type.secondary, color = colors.error) }
                                healthCheckNote?.let { Text(it, style = CanBagiTokens.Type.secondaryBold, color = colors.info) }
                                OutlinedTextField(
                                    value = serverUrl,
                                    onValueChange = { runtime.setServerUrlInput(it) },
                                    label = { Text("Demo Sunucu URL") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)) {
                                    OutlinedButton(
                                        onClick = {
                                            ServerSettingsStore.saveServerUrl(context, serverUrl)
                                                .onFailure { runtime.setDemoErrorNote(it.message) }
                                                .onSuccess {
                                                    runtime.setServerUrlInput(it)
                                                    runtime.directUploadBackoff.reset()
                                                    if (it.isBlank()) {
                                                        runtime.setServerNotConfigured()
                                                    } else {
                                                        runtime.triggerRegistration()
                                                    }
                                                }
                                        },
                                        shape = CanBagiTokens.Shapes.button,
                                        modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    ) { Text("Kaydet", style = CanBagiTokens.Type.secondaryBold) }
                                    OutlinedButton(
                                        onClick = {
                                            runtime.directUploadBackoff.reset()
                                            runtime.triggerHealthCheck()
                                        },
                                        shape = CanBagiTokens.Shapes.button,
                                        modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    ) { Text("Bağlantıyı dene", style = CanBagiTokens.Type.secondaryBold) }
                                }
                                OutlinedButton(
                                    onClick = {
                                        runtime.directUploadBackoff.reset()
                                        runtime.triggerOutboxSync()
                                    },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) { Text("Şimdi Yükle", style = CanBagiTokens.Type.secondaryBold) }
                                OutlinedButton(
                                    onClick = { openBatteryOptSettings() },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) { Text("Pil Ayarını Aç", style = CanBagiTokens.Type.secondaryBold) }

                                // Faz 13 G6(a): Sunucu Testi öz-teşhis özeti
                                val outboxDiag = runtime.uploadDiagnostics.snapshotOutbox(runtime.localStore)
                                Text(
                                    "Sunucu Testi · Durum: ${healthCheckNote ?: "denenmedi"}\n" +
                                        "Kayıt: $deviceRegLabel\n" +
                                        "Outbox: ${outboxDiag.pendingCount} bekleyen (en eski: ${outboxDiag.oldestPendingAgeSec ?: "-"} sn)\n" +
                                        lastUploadDiagLine,
                                    style = CanBagiTokens.Type.secondary,
                                    color = colors.textPrimary
                                )

                                // Faz 14 G6 / K7: Aktarım (relay) anahtarı (debug=Açık, release=Kapalı) ve taşıyıcı yayını durumu
                                RelaySettingsSection(
                                    relayEnabled = relayEnabled,
                                    carrierState = carrierState,
                                    onToggleRelay = { next ->
                                        runtime.setRelayEnabled(next)
                                    }
                                )

                                TxPowerSettingsSection(
                                    isDebugBuild = runtime.txPowerPolicy.isSelectorVisible,
                                    sosTxPower = sosTxPower,
                                    carrierTxPower = carrierTxPower,
                                    onSelectSosTxPower = { next ->
                                        runtime.txPowerPolicy.selectSosTxPower(next)
                                        val eff = runtime.txPowerPolicy.effectiveSosTxPower()
                                        sosTxPower = eff
                                        runtime.bleAdvertiser.configuredTxPower = eff
                                    },
                                    onSelectCarrierTxPower = { next ->
                                        runtime.txPowerPolicy.selectCarrierTxPower(next)
                                        val eff = runtime.txPowerPolicy.effectiveCarrierTxPower()
                                        carrierTxPower = eff
                                        runtime.carrierBeaconController.configuredTxPower = eff
                                        if (runtime.carrierBeaconController.state.isActive) {
                                            runtime.carrierBeaconController.stop("TX_POWER_CHANGED")
                                        }
                                        runtime.evaluateCarrierBeacon()
                                    }
                                )

                                // Faz 13 G2 + G3: Yapılandırılabilir SOS Tarama Politikası ve Yayın API Stratejisi
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.itemGap)) {
                                    OutlinedButton(
                                        onClick = {
                                            val next = if (configuredSosScanPolicy == SosActiveScanPolicy.P0_KEEP_LOW_LATENCY) {
                                                SosActiveScanPolicy.P1_THROTTLE_AND_STOP_SCREEN_OFF
                                            } else {
                                                SosActiveScanPolicy.P0_KEEP_LOW_LATENCY
                                            }
                                            configuredSosScanPolicy = next
                                            runtime.scanCoordinator.sosActiveScanPolicy = next
                                        },
                                        shape = CanBagiTokens.Shapes.button,
                                        modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    ) { Text("SOS Tarama: ${configuredSosScanPolicy.code}", style = CanBagiTokens.Type.secondaryBold) }
                                    OutlinedButton(
                                        onClick = {
                                            val next = if (configuredAdvStrategy == AdvertiserApiStrategy.LEGACY_START_ADVERTISING) {
                                                AdvertiserApiStrategy.ADVERTISING_SET_API26
                                            } else {
                                                AdvertiserApiStrategy.LEGACY_START_ADVERTISING
                                            }
                                            configuredAdvStrategy = next
                                            runtime.bleAdvertiser.configuredStrategy = next
                                        },
                                        shape = CanBagiTokens.Shapes.button,
                                        modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                    ) {
                                        val lbl = if (configuredAdvStrategy == AdvertiserApiStrategy.LEGACY_START_ADVERTISING) "M1 Legacy" else "M2 AdvSet"
                                        Text("Yayın API: $lbl", style = CanBagiTokens.Type.secondaryBold)
                                    }
                                }

                                // Faz 13 G1: Yayın Deneyi M1..M5 (sıralı veya tekil)
                                OutlinedButton(
                                    onClick = {
                                        if (advExperimentState.isRunning) runtime.advExperimentRunner.cancelExperiment()
                                        else runtime.advExperimentRunner.startSequentialAll()
                                    },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) {
                                    Text(
                                        if (advExperimentState.isRunning) {
                                            "Yayın Deneyini Durdur (${advExperimentState.activeMode?.code ?: ""})"
                                        } else {
                                            "Yayın Deneyi Başlat (M1..M5 5×60 sn)"
                                        },
                                        style = CanBagiTokens.Type.secondaryBold
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CanBagiTokens.Spacing.compactGap)) {
                                    for (m in AdvExperimentMode.entries) {
                                        OutlinedButton(
                                            onClick = { runtime.advExperimentRunner.startSingleMode(m) },
                                            enabled = !advExperimentState.isRunning,
                                            shape = CanBagiTokens.Shapes.button,
                                            modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                        ) { Text(m.code, style = CanBagiTokens.Type.secondaryBold) }
                                    }
                                }
                                advExperimentState.errorNote?.let { Text(it, style = CanBagiTokens.Type.secondaryBold, color = colors.error) }
                                if (advExperimentState.tableText.isNotBlank()) {
                                    Text(advExperimentState.tableText, style = CanBagiTokens.Type.secondary, color = colors.textPrimary)
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (experimentState.isRunning) {
                                            runtime.experimentRunner.cancelExperiment()
                                        } else {
                                            runtime.scanCoordinator.stopAll()
                                            runtime.experimentRunner.startExperiment()
                                        }
                                    },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) {
                                    Text(
                                        if (experimentState.isRunning) {
                                            "Tarama Deneyini Durdur (${experimentState.activeVariant?.label ?: ""})"
                                        } else {
                                            "Tarama Deneyi Başlat (A/B/C 3×60 sn)"
                                        },
                                        style = CanBagiTokens.Type.secondaryBold
                                    )
                                }
                                if (experimentState.tableText.isNotBlank()) {
                                    Text(experimentState.tableText, style = CanBagiTokens.Type.secondary, color = colors.textPrimary)
                                }
                                OutlinedButton(
                                    onClick = { wizardFlow = wizardFlow.onOpenWizardForSetup(1); showDevPanel = false },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) { Text("Kurulum Sihirbazını Aç", style = CanBagiTokens.Type.secondaryBold) }

                                val outboxForSummary = runtime.uploadDiagnostics.snapshotOutbox(runtime.localStore)
                                SessionReportSection(
                                    deviceSummaryLine = "${capabilities.manufacturer} ${capabilities.model} (API ${capabilities.apiLevel})",
                                    sessionSummary = sessionSummary,
                                    userNote = sessionUserNote,
                                    onUserNoteChanged = { sessionUserNote = it },
                                    sessionRole = sessionRole,
                                    onSessionRoleChanged = { sessionRole = it },
                                    sessionRangeMeters = sessionRangeMeters,
                                    onSessionRangeMetersChanged = { sessionRangeMeters = it },
                                    onResetSession = {
                                        runtime.sessionRecorder.clear()
                                        runtime.rawMetricsTracker.resetSession()
                                        runtime.onboardingFlowTracker.reset()
                                        sessionUserNote = ""
                                        sessionRole = ""
                                        sessionRangeMeters = ""
                                        val nowMs = SystemClock.elapsedRealtime()
                                        val sid = "s_${BuildConfig.GIT_SHA}_${nowMs % 100000}"
                                        runtime.sessionRecorder.record(nowMs, SessionEventType.SESSION_START, "session_id" to sid, "build" to BuildConfig.GIT_SHA)
                                        runtime.sessionRecorder.record(
                                            nowMs,
                                            SessionEventType.APP_PROCESS_START,
                                            "store_backend" to AppLocalStoreProvider.activeStoreBackendLabel
                                        )
                                        sessionSummary = runtime.sessionRecorder.computeSummary(
                                            externalIntervalStats = runtime.scanCoordinator.intervalTracker.allStats(),
                                            externalTierDurationsMs = runtime.powerRuntimeController.tierDurationsMs(),
                                            serverConfigured = serverUrl.isNotBlank(),
                                            userNote = sessionUserNote,
                                            sosScanPolicyCode = configuredSosScanPolicy.code,
                                            sessionRole = sessionRole,
                                            sessionRangeMeters = sessionRangeMeters,
                                            isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                            scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                            previousProcessHintLine = runtime.resolvedPrevProcessHintLine,
                                            outboxPendingCount = outboxForSummary.pendingCount,
                                            outboxOldestAgeSec = outboxForSummary.oldestPendingAgeSec,
                                            configuredSosTxPower = runtime.txPowerPolicy.effectiveSosTxPower().reportCode,
                                            configuredCarrierTxPower = runtime.txPowerPolicy.effectiveCarrierTxPower().reportCode,
                                            configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                            buildInfoLine = runtime.buildInfoLabel,
                                            anchorEpochMs = runtime.anchorEpochMs,
                                            anchorMonotonicMs = runtime.anchorMonotonicMs,
                                            lastExitInfoLine = runtime.lastExitInfoSummary,
                                            lastCrashLine = runtime.lastCrashSummary
                                        )
                                    },
                                    onRefreshSummary = {
                                        val ob = runtime.uploadDiagnostics.snapshotOutbox(runtime.localStore)
                                        sessionSummary = runtime.sessionRecorder.computeSummary(
                                            externalIntervalStats = runtime.scanCoordinator.intervalTracker.allStats(),
                                            externalTierDurationsMs = runtime.powerRuntimeController.tierDurationsMs(),
                                            serverConfigured = serverUrl.isNotBlank(),
                                            userNote = sessionUserNote,
                                            sosScanPolicyCode = configuredSosScanPolicy.code,
                                            sessionRole = sessionRole,
                                            sessionRangeMeters = sessionRangeMeters,
                                            isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                            scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                            previousProcessHintLine = runtime.resolvedPrevProcessHintLine,
                                            outboxPendingCount = ob.pendingCount,
                                            outboxOldestAgeSec = ob.oldestPendingAgeSec,
                                            configuredSosTxPower = runtime.txPowerPolicy.effectiveSosTxPower().reportCode,
                                            configuredCarrierTxPower = runtime.txPowerPolicy.effectiveCarrierTxPower().reportCode,
                                            configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                            buildInfoLine = runtime.buildInfoLabel,
                                            anchorEpochMs = runtime.anchorEpochMs,
                                            anchorMonotonicMs = runtime.anchorMonotonicMs,
                                            lastExitInfoLine = runtime.lastExitInfoSummary,
                                            lastCrashLine = runtime.lastCrashSummary,
                                            referenceNowMs = SystemClock.elapsedRealtime()
                                        )
                                    },
                                    onShareReport = {
                                        runCatching {
                                            val reportFile = File(context.cacheDir, "session_reports/canbagi_seans_raporu.txt")
                                            val block = BleCapabilityFormatter.toMatrixCsvRow(capabilities) + "\n" + BleCapabilityFormatter.toJson(capabilities)
                                            val grantedSet = listOf(
                                                "android.permission.BLUETOOTH_SCAN",
                                                "android.permission.BLUETOOTH_ADVERTISE",
                                                "android.permission.BLUETOOTH_CONNECT",
                                                "android.permission.ACCESS_FINE_LOCATION",
                                                "android.permission.POST_NOTIFICATIONS"
                                            ).filter { p ->
                                                ContextCompat.checkSelfPermission(context, p) ==
                                                    android.content.pm.PackageManager.PERMISSION_GRANTED
                                            }.toSet()
                                            val diag = SessionRecorder.formatDiagnosticsBlock(
                                                health = AndroidDeviceHealthChecker.check(appCtx),
                                                manufacturer = Build.MANUFACTURER ?: "unknown",
                                                model = Build.MODEL ?: "unknown",
                                                androidRelease = Build.VERSION.RELEASE ?: "unknown",
                                                apiLevel = Build.VERSION.SDK_INT,
                                                securityPatch = Build.VERSION.SECURITY_PATCH ?: "unknown",
                                                advertiseFailureCounts = BleErrorTracker.advertiseFailureCounts(),
                                                scanFailureCounts = BleErrorTracker.scanFailureCounts(),
                                                bluetoothOffCount = runtime.btRecoveryManager.offEventCount,
                                                bluetoothOnCount = runtime.btRecoveryManager.onEventCount,
                                                fgsStartCount = ProtectionModeService.startCount.get(),
                                                fgsDestroyCount = ProtectionModeService.destroyCount.get(),
                                                permissionsSummaryLine = PermissionSnapshotBuilder.formatForReport(Build.VERSION.SDK_INT, grantedSet)
                                            )
                                            runtime.throttledBeaconLogger.flush()
                                            runtime.rawMetricsTracker.saveToPersistence()
                                            val ob = runtime.uploadDiagnostics.snapshotOutbox(runtime.localStore)
                                            runtime.sessionRecorder.exportReportTxt(
                                                targetFile = reportFile,
                                                deviceCapabilityBlock = block,
                                                diagnosticsBlock = diag,
                                                externalIntervalStats = runtime.scanCoordinator.intervalTracker.allStats(),
                                                rawRadioLines = runtime.rawMetricsTracker.snapshot().formatSummaryLines(),
                                                experimentTableText = experimentState.tableText,
                                                externalTierDurationsMs = runtime.powerRuntimeController.tierDurationsMs(),
                                                serverConfigured = serverUrl.isNotBlank(),
                                                userNote = sessionUserNote,
                                                sosScanPolicyCode = configuredSosScanPolicy.code,
                                                sessionRole = sessionRole,
                                                sessionRangeMeters = sessionRangeMeters,
                                                isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                                scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                                previousProcessHintLine = runtime.resolvedPrevProcessHintLine,
                                                outboxPendingCount = ob.pendingCount,
                                                outboxOldestAgeSec = ob.oldestPendingAgeSec,
                                                advExperimentTableText = advExperimentState.tableText,
                                                configuredSosTxPower = runtime.txPowerPolicy.effectiveSosTxPower().reportCode,
                                                configuredCarrierTxPower = runtime.txPowerPolicy.effectiveCarrierTxPower().reportCode,
                                                configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                                buildInfoLine = runtime.buildInfoLabel,
                                                anchorEpochMs = runtime.anchorEpochMs,
                                                anchorMonotonicMs = runtime.anchorMonotonicMs,
                                                lastExitInfoLine = runtime.lastExitInfoSummary,
                                                lastCrashLine = runtime.lastCrashSummary,
                                                referenceNowMs = SystemClock.elapsedRealtime()
                                            )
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
                            val launchSos = {
                                if (advExperimentState.isRunning) runtime.advExperimentRunner.cancelExperiment()
                                if (runtime.consentStore.load().accepted) {
                                    ProtectionDesiredStore.setDesired(context, true)
                                    ProtectionModeService.start(context)
                                }
                                val updated = runtime.victimController.triggerSos { st -> runtime.updateVictimUiState(st) }
                                runtime.updateVictimUiState(updated)
                                if (updated.protectionModeActive) {
                                    runtime.scanCoordinator.onSosActiveChanged(true)
                                    runtime.powerRuntimeController.onSosStarted(updated.batteryPercent, updated.isCharging)
                                }
                            }
                            VictimSosSection(
                                state = victimUiState,
                                onSelectPeople = { runtime.updateVictimUiState(runtime.victimController.selectPeopleCount(it)) },
                                onToggleTriageTag = { tag -> runtime.updateVictimUiState(runtime.victimController.toggleTriageTag(tag)) },
                                onTriggerSos = {
                                    if (!runtime.consentStore.load().accepted) {
                                        wizardFlow = wizardFlow.onOpenEmergencySheetFromReady()
                                    } else {
                                        launchSos()
                                    }
                                },
                                showEmergencyConsentSheet = wizardFlow.showEmergencyConsentSheet,
                                onAcceptEmergencyConsent = {
                                    val skipped = wizardFlow.wizardBypassPending || consentRecord.emergencySetupSkipped
                                    consentRecord = runtime.consentStore.saveConsent(
                                        accepted = true,
                                        epochSec = System.currentTimeMillis() / 1000L,
                                        version = ConsentRecord.EMERGENCY_CONSENT_VERSION
                                    )
                                    consentRecord = runtime.consentStore.markOnboardingCompleted(emergencySkipped = skipped)
                                    runtime.onboardingFlowTracker.markConsentAccepted()
                                    wizardFlow = wizardFlow.onEmergencyConsentAccepted()
                                    runtime.scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.CONSENT_GRANTED, runtime.currentScanPrereqs())
                                    launchSos()
                                    val latestMissing = BlePermissions.missingPermissions(context)
                                    if (latestMissing.isNotEmpty()) {
                                        permissionLauncher.launch(latestMissing.toTypedArray())
                                    }
                                },
                                onDismissEmergencyConsent = {
                                    wizardFlow = wizardFlow.onEmergencyConsentDismissed(consentRecord.onboardingCompleted)
                                },
                                showSetupReminder = consentRecord.accepted &&
                                    consentRecord.emergencySetupSkipped &&
                                    (missingPermissions.isNotEmpty() || !deviceHealth.ignoringBatteryOptimizations),
                                onCompleteSetup = {
                                    wizardFlow = wizardFlow.onOpenWizardForSetup(if (missingPermissions.isNotEmpty()) 3 else 4)
                                },
                                auxState = auxState,
                                onToggleWhistle = { runtime.updateAuxState(runtime.auxController.toggleWhistle()) },
                                onToggleFlash = { runtime.updateAuxState(runtime.auxController.toggleFlash()) },
                                onOpenSmsDraft = {
                                    val body = EmergencySmsDraftBuilder.buildBody(
                                        peopleCount = victimUiState.peopleCount,
                                        triageTags = victimUiState.triageTags,
                                        latitude = victimUiState.lastKnownLatitude,
                                        longitude = victimUiState.lastKnownLongitude,
                                        accuracyMeters = victimUiState.locationAccuracyMeters,
                                        locationAgeSeconds = victimUiState.locationAgeSeconds,
                                        isMockLocation = victimUiState.isMockLocation
                                    )
                                    if (!runtime.smsLauncher.openSmsDraft(body)) {
                                        Toast.makeText(context, "SMS uygulaması bulunamadı", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onCall112 = { runtime.updateVictimUiState(runtime.victimController.open112Dialer()) },
                                onCancelSos = {
                                    runtime.updateAuxState(runtime.auxController.stopAll())
                                    runtime.scanCoordinator.onSosActiveChanged(false)
                                    runtime.updateVictimUiState(runtime.victimController.cancelSosAndStop())
                                    runtime.powerRuntimeController.onSosStopped()
                                    ProtectionDesiredStore.setDesired(context, false)
                                    val keepVolunteerFgs = consentRecord.accepted &&
                                        missingPermissions.isEmpty() &&
                                        liveBluetoothEnabled &&
                                        relayEnabled
                                    if (keepVolunteerFgs) {
                                        ProtectionModeService.startVolunteerListening(context)
                                    } else {
                                        ProtectionModeService.stop(context)
                                    }
                                    runtime.evaluateCarrierBeacon()
                                    stoppedFeedbackVisible = true
                                },
                                onMarkSafe = {
                                    runtime.updateAuxState(runtime.auxController.stopAll())
                                    runtime.scanCoordinator.onSosActiveChanged(false)
                                    runtime.updateVictimUiState(runtime.victimController.markSafeAndStop())
                                    runtime.powerRuntimeController.onSosStopped()
                                    ProtectionDesiredStore.setDesired(context, false)
                                    val keepVolunteerFgs = consentRecord.accepted &&
                                        missingPermissions.isEmpty() &&
                                        liveBluetoothEnabled &&
                                        relayEnabled
                                    if (keepVolunteerFgs) {
                                        ProtectionModeService.startVolunteerListening(context)
                                    } else {
                                        ProtectionModeService.stop(context)
                                    }
                                    runtime.evaluateCarrierBeacon()
                                    stoppedFeedbackVisible = true
                                },
                                warningBanner = warningBanner,
                                onWarningAction = {
                                    when (warningBanner?.kind) {
                                        PriorityBannerKind.NO_CONSENT -> wizardFlow = wizardFlow.onOpenWizardForSetup(1)
                                        PriorityBannerKind.BLUETOOTH_OFF -> runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                        PriorityBannerKind.MISSING_PERMISSIONS -> if (missingPermissions.isNotEmpty()) permissionLauncher.launch(missingPermissions.toTypedArray())
                                        PriorityBannerKind.LOCATION_OFF -> runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                                        PriorityBannerKind.OTA_RECHECK_BATTERY, PriorityBannerKind.BATTERY_OPT_DISABLED -> {
                                            otaOrAppUpdated = false
                                            openBatteryOptSettings()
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
                                    val wasActive = victimUiState.protectionModeActive
                                    ProtectionDesiredStore.setDesired(context, true)
                                    ProtectionModeService.start(context)
                                    val ctrlState = runtime.victimController.uiState.sosState
                                    val updated = if (ctrlState == SosState.IDLE &&
                                        (victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND)
                                    ) {
                                        runtime.victimController.triggerSos { st -> runtime.updateVictimUiState(st) }
                                    } else {
                                        runtime.victimController.restartBroadcastWithoutTombstone { delayMs, action ->
                                            runtime.mainHandler.postDelayed(action, delayMs)
                                        }
                                    }
                                    runtime.updateVictimUiState(updated)
                                    if (!wasActive && updated.protectionModeActive) {
                                        runtime.scanCoordinator.onSosActiveChanged(true)
                                        runtime.powerRuntimeController.onSosStarted(updated.batteryPercent, updated.isCharging)
                                    } else {
                                        runtime.powerRuntimeController.onSosBroadcastRestarted()
                                    }
                                },
                                liveness = liveness,
                                nowMonotonicMs = nowMonotonicMs,
                                reduceMotion = reduceMotion,
                                stoppedFeedbackVisible = stoppedFeedbackVisible,
                                showDevGear = BuildConfig.DEBUG,
                                onOpenDevSettings = {
                                    val ob = runtime.uploadDiagnostics.snapshotOutbox(runtime.localStore)
                                    sessionSummary = runtime.sessionRecorder.computeSummary(
                                        externalIntervalStats = runtime.scanCoordinator.intervalTracker.allStats(),
                                        externalTierDurationsMs = runtime.powerRuntimeController.tierDurationsMs(),
                                        serverConfigured = serverUrl.isNotBlank(),
                                        userNote = sessionUserNote,
                                        sosScanPolicyCode = configuredSosScanPolicy.code,
                                        sessionRole = sessionRole,
                                        sessionRangeMeters = sessionRangeMeters,
                                        isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                        scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                        previousProcessHintLine = runtime.resolvedPrevProcessHintLine,
                                        outboxPendingCount = ob.pendingCount,
                                        outboxOldestAgeSec = ob.oldestPendingAgeSec,
                                        buildInfoLine = runtime.buildInfoLabel,
                                        anchorEpochMs = runtime.anchorEpochMs,
                                        anchorMonotonicMs = runtime.anchorMonotonicMs,
                                        lastExitInfoLine = runtime.lastExitInfoSummary,
                                        lastCrashLine = runtime.lastCrashSummary,
                                        configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                        configuredSosTxPower = runtime.txPowerPolicy.effectiveSosTxPower().reportCode,
                                        configuredCarrierTxPower = runtime.txPowerPolicy.effectiveCarrierTxPower().reportCode,
                                        referenceNowMs = SystemClock.elapsedRealtime()
                                    )
                                    showDevPanel = true
                                }
                            )
                        } else {
                            NearbyAroundMeScreen(
                                items = nearbyCalls,
                                isInternetAvailable = isInternetAvailable,
                                pendingCount = outboxPendingCount,
                                consentAccepted = consentRecord.accepted,
                                bluetoothEnabled = liveBluetoothEnabled,
                                hasRequiredPermissions = missingPermissions.isEmpty(),
                                serverUrl = serverUrl,
                                serverReachability = serverReachability,
                                isScanRateLimited = scanUiStatus.isRateLimited,
                                scanListeningActive = scanListeningUi.isGreenListening,
                                scanNotStartedReason = scanListeningUi.shortReasonTr,
                                onRetryOrFixScan = {
                                    when (scanListeningUi.blockReason) {
                                        ScanBlockReason.LOCATION_OFF -> runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                                        ScanBlockReason.BLUETOOTH_OFF -> runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                        ScanBlockReason.MISSING_PERMISSION -> if (missingPermissions.isNotEmpty()) permissionLauncher.launch(missingPermissions.toTypedArray())
                                        ScanBlockReason.NO_CONSENT -> wizardFlow = wizardFlow.onOpenWizardForSetup(1)
                                        else -> runtime.scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, runtime.currentScanPrereqs())
                                    }
                                },
                                onSelectCall = { item -> if (!item.isRelayed) selectedFollowCall = item },
                                onOpenBluetooth = { runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } },
                                onOpenSettings = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                        )
                                    }
                                },
                                onRequestConsent = { wizardFlow = wizardFlow.onOpenWizardForSetup(1) }
                            )
                        }
                    }
                }
            }
        }
    }
}
