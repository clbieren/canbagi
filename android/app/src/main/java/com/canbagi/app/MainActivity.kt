package com.canbagi.app

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.canbagi.app.domain.AdvExperimentMode
import com.canbagi.app.domain.AdvExperimentState
import com.canbagi.app.domain.AdvertiseExperimentRunner
import com.canbagi.app.domain.AdvertiserApiStrategy
import com.canbagi.app.domain.BatteryLogThrottle
import com.canbagi.app.domain.BleErrorTracker
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.BluetoothStateRecoveryManager
import com.canbagi.app.domain.CarrierBeaconController
import com.canbagi.app.domain.CarrierBeaconState
import com.canbagi.app.domain.ConnectivityMonitor
import com.canbagi.app.domain.ConsentRecord
import com.canbagi.app.domain.EmergencySmsDraftBuilder
import com.canbagi.app.domain.ExperimentRunState
import com.canbagi.app.domain.FollowIndicatorState
import com.canbagi.app.domain.FollowEstimatorRepository
import com.canbagi.app.domain.FollowSignalController
import com.canbagi.app.domain.FollowSignalUiState
import com.canbagi.app.domain.ForegroundScanCoordinator
import com.canbagi.app.domain.NearbyCallItem
import com.canbagi.app.domain.NearbyCallsRepository
import com.canbagi.app.domain.OfflineReconnectSyncCoordinator
import com.canbagi.app.domain.OnboardingFlowTracker
import com.canbagi.app.domain.OutboxSyncSummary
import com.canbagi.app.domain.PermissionSnapshotBuilder
import com.canbagi.app.domain.PowerRuntimeController
import com.canbagi.app.domain.PriorityBannerKind
import com.canbagi.app.domain.ProcessDeathHintStore
import com.canbagi.app.domain.RawRadioMetricsTracker
import com.canbagi.app.domain.ReconnectUploadLatencyTracker
import com.canbagi.app.domain.RelayGattSessionHandler
import com.canbagi.app.domain.RelayScheduler
import com.canbagi.app.domain.RescueBeaconAuxController
import com.canbagi.app.domain.ScanBlockReason
import com.canbagi.app.domain.ScanExperimentRunner
import com.canbagi.app.domain.ScanOrchestrator
import com.canbagi.app.domain.ScanPrerequisites
import com.canbagi.app.domain.ScanPrerequisitesResolver
import com.canbagi.app.domain.ScanRestartGuard
import com.canbagi.app.domain.ScanTrigger
import com.canbagi.app.domain.ServerReachability
import com.canbagi.app.domain.ServerStatusFormatter
import com.canbagi.app.domain.SessionEventType
import com.canbagi.app.domain.SessionRecorder
import com.canbagi.app.domain.SharedPrefsConsentStore
import com.canbagi.app.domain.WizardEmergencyFlowState
import com.canbagi.app.domain.SharedPrefsSosUiStateStore
import com.canbagi.app.domain.SosActiveScanPolicy
import com.canbagi.app.domain.SystemChangeDetector
import com.canbagi.app.domain.ThrottledBeaconSummaryLogger
import com.canbagi.app.domain.TxPowerOverridePolicy
import com.canbagi.app.domain.UploadDiagnosticsCoordinator
import com.canbagi.app.domain.UploadErrorClassifier
import com.canbagi.app.domain.UploadFailureReason
import com.canbagi.app.domain.UploadTrigger
import com.canbagi.app.domain.VerifiedOutboxSyncer
import com.canbagi.app.domain.VictimSosController
import com.canbagi.app.domain.VolunteerCapturePipeline
import com.canbagi.app.domain.WarningBannerSelector
import com.canbagi.app.platform.AndroidBatterySource
import com.canbagi.app.platform.AndroidBleAdvertiser
import com.canbagi.app.platform.AndroidBleScanner
import com.canbagi.app.platform.AndroidBluetoothStateMonitor
import com.canbagi.app.platform.AndroidCarrierBeaconTransport
import com.canbagi.app.platform.AndroidConnectivityMonitor
import com.canbagi.app.platform.AndroidDeviceHealthChecker
import com.canbagi.app.platform.AndroidEmergencyDialer
import com.canbagi.app.platform.AndroidEmergencySmsLauncher
import com.canbagi.app.platform.AndroidGattClientTransport
import com.canbagi.app.platform.AndroidGattServerTransport
import com.canbagi.app.platform.AndroidRelayGattClientTransport
import com.canbagi.app.platform.AndroidKeystoreHmacStore
import com.canbagi.app.platform.AndroidLocationManagerGateway
import com.canbagi.app.platform.AndroidLocationSource
import com.canbagi.app.platform.AndroidSosWhistlePlayer
import com.canbagi.app.platform.AndroidTorchController
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.app.platform.AppLocalStoreProvider
import com.canbagi.app.platform.BatteryOptimizationHelper
import com.canbagi.app.platform.DeviceRegistrationClient
import com.canbagi.app.platform.HmacKeyStore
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
import com.canbagi.app.ui.TxPowerSettingsSection
import com.canbagi.app.ui.FollowSignalScreen
import com.canbagi.app.ui.NearbyAroundMeScreen
import com.canbagi.app.ui.OnboardingWizardScreen
import com.canbagi.app.ui.RelaySettingsSection
import com.canbagi.app.ui.SessionReportSection
import com.canbagi.app.ui.VictimSosSection
import com.canbagi.app.ui.theme.CanBagiTheme
import com.canbagi.app.ui.theme.CanBagiTokens
import com.canbagi.app.ui.theme.LocalCanBagiColors
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SyncEngine
import com.canbagi.core.sync.SyncEngineConfig
import com.canbagi.protocol.DeviceIdDeriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val scope = rememberCoroutineScope()

    val haptic = LocalHapticFeedback.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var selectedTab by remember { mutableStateOf(0) } // 0=Yardım İste, 1=Çevremde
    var selectedFollowCall by remember { mutableStateOf<NearbyCallItem?>(null) }
    var showDevPanel by remember { mutableStateOf(false) }
    fun isBluetoothEnabledLive(): Boolean {
        val btMgr = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btMgr?.adapter?.isEnabled == true
    }

    val bleCapabilityCache = remember { com.canbagi.app.spike.BleCapabilityCache() }
    var missingPermissions by remember { mutableStateOf(BlePermissions.missingPermissions(context)) }
    var capabilities by remember { mutableStateOf(bleCapabilityCache.merge(BleCapabilityProbe.probe(context))) }
    var liveBluetoothEnabled by remember { mutableStateOf(isBluetoothEnabledLive()) }

    val consentStore = remember { SharedPrefsConsentStore(appCtx) }
    var consentRecord by remember { mutableStateOf(consentStore.load()) }
    var wizardFlow by remember {
        mutableStateOf(WizardEmergencyFlowState(showWizard = !consentRecord.onboardingCompleted))
    }

    val smsLauncher = remember { AndroidEmergencySmsLauncher(appCtx) }
    val auxController = remember {
        RescueBeaconAuxController(
            audioSink = AndroidSosWhistlePlayer(),
            flashSink = AndroidTorchController(appCtx)
        )
    }
    var auxState by remember { mutableStateOf(auxController.state) }

    val batterySource = remember { AndroidBatterySource(appCtx) }
    val batteryLogThrottle = remember { BatteryLogThrottle(minIntervalMs = 30_000L) }
    val processDeathHintStore = remember {
        ProcessDeathHintStore(File(appCtx.cacheDir, "session_reports/process_state.properties"))
    }
    val previousProcessHint = remember {
        processDeathHintStore.readPreviousHintAndMarkStarting(
            screenOn = true,
            inForeground = true,
            fgsActive = ProtectionModeService.state.value.isActive
        )
    }
    val localStore = remember { AppLocalStoreProvider.get(appCtx) }
    val buildInfoLabel = remember { "v${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA})" }
    val lastExitInfoSummary = remember {
        com.canbagi.app.platform.AndroidExitDiagnostics.installCrashHandler(appCtx.cacheDir)
        com.canbagi.app.platform.AndroidExitDiagnostics.readLastExitInfoSummary(appCtx)
    }
    val lastCrashSummary = remember {
        com.canbagi.app.platform.AndroidExitDiagnostics.consumeLastCrashSummary(appCtx.cacheDir)
    }
    val anchorEpochMs = remember { System.currentTimeMillis() }
    val anchorMonotonicMs = remember { SystemClock.elapsedRealtime() }
    val resolvedPrevProcessHintLine = remember(previousProcessHint, lastExitInfoSummary) {
        com.canbagi.app.domain.ProcessDeathHintResolver.resolveEffectiveHint(previousProcessHint, lastExitInfoSummary)
    }
    val sessionRecorder = remember {
        val reportDir = File(appCtx.cacheDir, "session_reports")
        val logFile = File(reportDir, "session_events.jsonl")
        val buildMarkerFile = File(reportDir, "session_build.txt")
        SessionRecorder(
            logFile = logFile,
            enabled = BuildConfig.DEBUG
        ).also {
            val nowMs = SystemClock.elapsedRealtime()
            val prevBuild = runCatching { if (buildMarkerFile.exists()) buildMarkerFile.readText(Charsets.UTF_8).trim() else "" }.getOrDefault("")
            val hasSessionStart = it.readRawLines().any { ln -> ln.contains("\"ev\":\"SESSION_START\"") }
            if (prevBuild != BuildConfig.GIT_SHA || !hasSessionStart) {
                val sid = "s_${BuildConfig.GIT_SHA}_${nowMs % 100000}"
                it.record(nowMs, SessionEventType.SESSION_START, "session_id" to sid, "build" to BuildConfig.GIT_SHA)
                runCatching {
                    reportDir.mkdirs()
                    buildMarkerFile.writeText(BuildConfig.GIT_SHA, Charsets.UTF_8)
                }
            }
            if (com.canbagi.app.domain.ProcessSessionFlag.claimFirstProcessStart()) {
                it.record(
                    nowMs,
                    SessionEventType.APP_PROCESS_START,
                    "death_hint" to resolvedPrevProcessHintLine,
                    "prev_screen" to (previousProcessHint.prevScreenOn?.toString() ?: "NA"),
                    "prev_fg" to (previousProcessHint.prevInForeground?.toString() ?: "NA"),
                    "prev_fgs" to (previousProcessHint.prevFgsActive?.toString() ?: "NA"),
                    "store_backend" to AppLocalStoreProvider.activeStoreBackendLabel,
                    "exit_info" to lastExitInfoSummary.take(80),
                    "crash" to lastCrashSummary.take(80)
                )
            }
            val snap = batterySource.current()
            if (batteryLogThrottle.shouldLog(snap.percent, snap.isCharging, nowMs)) {
                it.record(nowMs, SessionEventType.BATTERY_PCT, "pct" to snap.percent, "charging" to snap.isCharging)
            }
        }
    }
    val uploadDiagnostics = remember { UploadDiagnosticsCoordinator(SystemClockImpl(), sessionRecorder) }
    val reconnectLatencyTracker = remember { ReconnectUploadLatencyTracker(SystemClockImpl(), targetMaxDelayMs = 15_000L) }
    val powerRuntimeController = remember { PowerRuntimeController(SystemClockImpl(), sessionRecorder) }
    val followEstimatorRepo = remember { FollowEstimatorRepository(SystemClockImpl(), ttlMs = 60_000L) }
    val onboardingFlowTracker = remember {
        OnboardingFlowTracker(
            SystemClockImpl(),
            sessionRecorder,
            persistenceFile = File(appCtx.cacheDir, "session_reports/onboarding_steps.txt")
        ).also { tracker ->
            if (consentStore.load().accepted) tracker.markConsentAccepted()
            if (missingPermissions.isEmpty()) tracker.markPermissionsGranted()
            if (liveBluetoothEnabled) tracker.markBluetoothEnabled()
        }
    }
    val sosUiStateStore = remember { SharedPrefsSosUiStateStore(appCtx) }
    val sharedSignerProvider = remember { AppCryptoProvider.createSignerProvider(appCtx) }
    val txPowerPolicy = remember { TxPowerOverridePolicy(isDebugBuild = BuildConfig.DEBUG) }
    var sosTxPower by remember { mutableStateOf(txPowerPolicy.effectiveSosTxPower()) }
    var carrierTxPower by remember { mutableStateOf(txPowerPolicy.effectiveCarrierTxPower()) }
    val bleAdvertiser = remember {
        AndroidBleAdvertiser(appCtx, sessionRecorder = sessionRecorder).apply {
            configuredTxPower = txPowerPolicy.effectiveSosTxPower()
        }
    }
    val sharedGattServer = remember { AndroidGattServerTransport(appCtx, sessionRecorder = sessionRecorder) }
    lateinit var onOwnFullPacketEmittedRef: (String, Int, String, Int, Int?, Boolean, ByteArray) -> Unit
    val victimController = remember {
        VictimSosController(
            deviceKey = AppCryptoProvider.loadDeviceKey(appCtx),
            signerProvider = sharedSignerProvider,
            advertiser = bleAdvertiser,
            gattServer = sharedGattServer,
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
            consentProvider = { consentStore.load().accepted },
            sessionRecorder = sessionRecorder,
            deviceKeyProvider = { AppCryptoProvider.loadDeviceKey(appCtx) },
            onFullPacketEmitted = { msgIdHex, seq, kisaIdHex, ageMin, batPct, isTombstone, encoded ->
                onOwnFullPacketEmittedRef(msgIdHex, seq, kisaIdHex, ageMin, batPct, isTombstone, encoded)
            },
            sosTxPowerCodeProvider = { txPowerPolicy.effectiveSosTxPower().reportCode },
            carrierTxPowerCodeProvider = { txPowerPolicy.effectiveCarrierTxPower().reportCode }
        ).also { ctrl ->
            val snap = batterySource.current()
            ctrl.updateBattery(snap.percent, snap.isCharging)
        }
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

    var sessionSummary by remember {
        mutableStateOf(
            sessionRecorder.computeSummary(
                configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                buildInfoLine = buildInfoLabel,
                anchorEpochMs = anchorEpochMs,
                anchorMonotonicMs = anchorMonotonicMs,
                lastExitInfoLine = lastExitInfoSummary,
                lastCrashLine = lastCrashSummary
            )
        )
    }

    fun evaluatePowerAndApplyAdv(percent: Int?, charging: Boolean, sosOn: Boolean, nowMs: Long) {
        val step = powerRuntimeController.evaluateStep(percent, charging, sosActive = sosOn, nowMs = nowMs)
        if (sosOn && step.advModeChanged) {
            victimController.applyAdvertiseModeDecision(step.advDecision, step.effectiveAdvIntervalMs)
        }
    }

    DisposableEffect(Unit) {
        val unobserveBat = batterySource.observe { snap ->
            victimUiState = victimController.updateBattery(snap.percent, snap.isCharging)
            auxState = auxController.onBatteryChanged(snap.percent, snap.isCharging)
            val nowMs = SystemClock.elapsedRealtime()
            val sosOn = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
            evaluatePowerAndApplyAdv(snap.percent, snap.isCharging, sosOn, nowMs)
            if (batteryLogThrottle.shouldLog(snap.percent, snap.isCharging, nowMs)) {
                sessionRecorder.record(
                    nowMs,
                    SessionEventType.BATTERY_PCT,
                    "pct" to snap.percent,
                    "charging" to snap.isCharging
                )
            }
        }
        ProtectionModeService.onServiceTickCallback = { pct, charging, tickMs ->
            val sosOn = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
            if (sosOn) {
                evaluatePowerAndApplyAdv(pct, charging, true, tickMs)
                victimController.refreshActiveMiniBeaconIfNeeded(tickMs)
            }
        }
        onDispose {
            ProtectionModeService.onServiceTickCallback = null
            auxState = auxController.stopAll()
            unobserveBat()
        }
    }

    var nowMonotonicMs by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var stoppedFeedbackVisible by remember { mutableStateOf(false) }

    val isSosActive = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
    LaunchedEffect(isSosActive) {
        while (isSosActive) {
            nowMonotonicMs = SystemClock.elapsedRealtime()
            val liveSos = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
            if (!liveSos) break
            evaluatePowerAndApplyAdv(victimUiState.batteryPercent, victimUiState.isCharging, true, nowMonotonicMs)
            victimController.refreshActiveMiniBeaconIfNeeded(nowMonotonicMs)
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

    val connectivityMonitor = remember {
        AndroidConnectivityMonitor(appCtx) { online ->
            sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.NETWORK_STATE, "online" to online)
        }
    }
    val isInternetAvailable by connectivityMonitor.isOnlineFlow.collectAsState()

    val rawMetricsTracker = remember {
        RawRadioMetricsTracker(
            clock = SystemClockImpl(),
            persistenceFile = File(appCtx.cacheDir, "session_reports/raw_radio_metrics.properties")
        )
    }
    var sessionUserNote by remember { mutableStateOf("") }
    var sessionRole by remember { mutableStateOf("") }
    var sessionRangeMeters by remember { mutableStateOf("") }
    var lastUploadDiagLine by remember { mutableStateOf("Son yükleme: henüz yapılmadı") }
    var advExperimentState by remember { mutableStateOf(AdvExperimentState()) }
    var configuredAdvStrategy by remember { mutableStateOf(bleAdvertiser.configuredStrategy) }
    var configuredSosScanPolicy by remember { mutableStateOf(SosActiveScanPolicy.P0_KEEP_LOW_LATENCY) }
    val captureExecutor = com.canbagi.app.domain.ProcessBleExecutors.captureExecutor
    val relayExecutor = com.canbagi.app.domain.ProcessBleExecutors.relayExecutor
    val gattExecutor = com.canbagi.app.domain.ProcessBleExecutors.gattExecutor
    val firstCarrierSeenMsByPeer = remember { java.util.concurrent.ConcurrentHashMap<String, Long>() }
    val directUploadBackoff = remember { com.canbagi.app.domain.DirectUploadBackoff(baseMs = 10_000L, capMs = 300_000L) }
    var relayEnabled by remember { mutableStateOf(BuildConfig.DEBUG) }
    val multiHopEnabled by remember { mutableStateOf(BuildConfig.DEBUG && BuildConfig.MULTI_HOP_ENABLED) }
    var carrierState by remember { mutableStateOf(CarrierBeaconState()) }
    lateinit var evaluateCarrierBeaconRef: () -> Unit
    lateinit var onRelayStoreUpdatedRef: () -> Unit
    val capturePipelineHolder = remember { arrayOfNulls<VolunteerCapturePipeline>(1) }

    val syncEngine = remember {
        val signer = sharedSignerProvider.getSigner()
        SyncEngine(
            localSigner = signer,
            serverPublicKeyX509 = ServerSettingsStore.getServerPublicKeyX509(appCtx) ?: ByteArray(0),
            store = localStore,
            config = SyncEngineConfig(
                multiHopEnabled = multiHopEnabled,
                ttlHop = if (multiHopEnabled) 3 else 1,
                maxTransferRecords = 5,
                maxTransferBytes = 4096
            ),
            canForwardMultiHop = {
                val pct = victimUiState.batteryPercent
                victimUiState.isCharging || (pct != null && pct > 20)
            },
            onHopForward = { msgShort, hop, peerShort ->
                sessionRecorder.record(
                    SystemClock.elapsedRealtime(),
                    SessionEventType.RELAY_HOP_FORWARD,
                    "msg_id" to msgShort.take(6),
                    "hop" to hop,
                    "peer" to peerShort.take(4)
                )
            },
            onHopDrop = { msgShort, hop, peerShort, reason ->
                sessionRecorder.record(
                    SystemClock.elapsedRealtime(),
                    SessionEventType.RELAY_HOP_DROP,
                    "msg_id" to msgShort.take(6),
                    "hop" to hop,
                    "peer" to peerShort.take(4),
                    "reason" to reason
                )
            }
        ).also { it.rehydrateFromStore() }
    }
    val carrierBeaconController = remember {
        CarrierBeaconController(
            transport = AndroidCarrierBeaconTransport(appCtx, sessionRecorder = sessionRecorder),
            clock = SystemClockImpl(),
            sessionRecorder = sessionRecorder,
            onStateChanged = { st -> carrierState = st }
        ).apply {
            configuredTxPower = txPowerPolicy.effectiveCarrierTxPower()
        }
    }
    val relayGattHandler = remember {
        RelayGattSessionHandler(
            clock = SystemClockImpl(),
            onReadSummary = { syncEngine.buildSummaryVectorBytes(0) },
            onSummaryWrittenComputeTransfer = { peerSum ->
                val synthPeerId = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("PEER:" + syncEngine.hashCode()).toByteArray(Charsets.UTF_8))
                    .copyOfRange(0, 8)
                syncEngine.buildTransferFrameBytes(
                    peerDeviceId = synthPeerId,
                    peerSummaryBytes = peerSum,
                    nowEpochSec = SystemClockImpl().epochSecondsHint()
                )
            },
            onSummaryWrittenComputeTransferForPeer = { peerSum, peerHash4 ->
                val peerId8 = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("PEER:" + peerHash4.lowercase()).toByteArray(Charsets.UTF_8))
                    .copyOfRange(0, 8)
                syncEngine.buildTransferFrameBytes(
                    peerDeviceId = peerId8,
                    peerSummaryBytes = peerSum,
                    nowEpochSec = SystemClockImpl().epochSecondsHint()
                )
            },
            onAckFrameWritten = { ackBytes ->
                runCatching {
                    syncEngine.receiveTransferFrameBytes(
                        frameBytes = ackBytes,
                        nowMs = SystemClock.elapsedRealtime(),
                        resolveSourcePublicKey = { null },
                        resolveCarrierPublicKey = { null },
                        allowUnverifiedSource = true
                    )
                }
                mainHandler.post { evaluateCarrierBeaconRef() }
            }
        ).also { sharedGattServer.attachSyncHandler(it) }
    }
    val relayScheduler = remember {
        RelayScheduler(
            syncEngine = syncEngine,
            observerSigner = sharedSignerProvider.getSigner(),
            store = localStore,
            clientTransport = AndroidRelayGattClientTransport(appCtx),
            clock = SystemClockImpl(),
            isGattBusy = {
                val volunteerBusy = capturePipelineHolder[0]?.isGattInFlight() == true
                volunteerBusy || relayGattHandler.hasActiveSession()
            },
            isFollowScreenOpen = { selectedFollowCall != null },
            isRawFlowDense = { (rawMetricsTracker.recentMedianIntervalMs() ?: 1_000L) <= 5_000L },
            sessionRecorder = sessionRecorder,
            dispatchRelay = { block ->
                com.canbagi.app.domain.safeDispatchToExecutor(relayExecutor) { block() }
            },
            onStoreUpdated = {
                mainHandler.post {
                    onRelayStoreUpdatedRef()
                }
            },
            allowUnverifiedSource = true,
            isTestBuild = AppCryptoProvider.isTestBuild
        )
    }
    evaluateCarrierBeaconRef = {
        val sosOnNow = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
        val wantsCarrier = !sosOnNow &&
            relayEnabled &&
            consentRecord.accepted &&
            liveBluetoothEnabled &&
            syncEngine.relayableRecordCount() > 0 &&
            (victimUiState.batteryPercent ?: -1) >= 20 &&
            (capabilities.isMultipleAdvertisementSupported == true)
        if (wantsCarrier && !sharedGattServer.areServicesReady()) {
            carrierBeaconController.stop("WAITING_GATT_SERVICES")
            if (!sharedGattServer.isRunning()) {
                sharedGattServer.attachSyncHandler(relayGattHandler)
                sharedGattServer.startServer(
                    fullPacketProvider = { victimController.latestFullPacketBytes },
                    onServicesReady = { mainHandler.post { evaluateCarrierBeaconRef() } }
                )
            }
        } else {
            val next = carrierBeaconController.evaluate(
                relayableRecordCount = syncEngine.relayableRecordCount(),
                batteryPercent = victimUiState.batteryPercent,
                relayEnabled = relayEnabled,
                consentAccepted = consentRecord.accepted,
                bluetoothEnabled = liveBluetoothEnabled,
                activeSos = sosOnNow
            )
            if (!sosOnNow && !next.isActive && sharedGattServer.isRunning()) {
                sharedGattServer.stopServer()
            }
        }
    }

    val throttledBeaconLogger = remember {
        ThrottledBeaconSummaryLogger(summaryIntervalMs = 1_000L) { tMs, kisaShort, avgRssi, rawCount ->
            sessionRecorder.record(
                tMs,
                SessionEventType.BEACON_CAPTURED,
                "kisa_id" to kisaShort,
                "rssi" to avgRssi,
                "ham_sayisi" to rawCount
            )
        }
    }
    var experimentState by remember { mutableStateOf(ExperimentRunState()) }
    lateinit var experimentRunnerRef: ScanExperimentRunner
    lateinit var scanCoordinatorRef: ForegroundScanCoordinator
    lateinit var scanOrchestratorRef: ScanOrchestrator
    lateinit var currentScanPrereqsRef: () -> ScanPrerequisites

    val bleScanner = remember {
        AndroidBleScanner(
            appCtx,
            useInternalGuard = false,
            rawMetricsTracker = rawMetricsTracker,
            onRawScanObserved = { _ ->
                scanOrchestratorRef.onRawScanActivity()
            },
            onCompanyMatchedRawObserved = { rssi ->
                experimentRunnerRef.onRawFrameObserved(rssi)
            },
            captureDispatcher = { r ->
                com.canbagi.app.domain.safeDispatchToExecutor(captureExecutor) { r.run() }
            },
            onSyncCarrierDiscovered = { peerHash4, peerHandle ->
                if (relayEnabled) {
                    val seenNow = SystemClock.elapsedRealtime()
                    val firstSeenMs = firstCarrierSeenMsByPeer.putIfAbsent(peerHash4, seenNow) ?: seenNow
                    relayScheduler.onCarrierDiscovered(peerHash4, peerHandle, firstSeenMs)
                }
            }
        )
    }
    val gattClient = remember { AndroidGattClientTransport(appCtx) }
    var volunteerScanActive by remember { mutableStateOf(false) }

    val nearbyRepo = remember {
        NearbyCallsRepository(
            store = localStore,
            postToMain = { block ->
                if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
            },
            rssiProvider = { kisaHex -> scanCoordinatorRef.latestRssiSnapshot()[kisaHex] },
            rawMetricsTracker = rawMetricsTracker,
            clock = SystemClockImpl(),
            sessionRecorder = sessionRecorder
        )
    }
    val nearbyCalls by nearbyRepo.calls.collectAsState()
    val outboxPendingCount by nearbyRepo.pendingUploadCount.collectAsState()
    val nearbyBadgeCount by nearbyRepo.unreadBadgeCount.collectAsState()

    val protectionState by ProtectionModeService.state.collectAsState()
    var deviceHealth by remember { mutableStateOf(AndroidDeviceHealthChecker.check(appCtx)) }
    var otaOrAppUpdated by remember {
        mutableStateOf(
            SystemChangeDetector(SharedPrefsSystemFingerprintStore(appCtx))
                .checkAndUpdate(Build.FINGERPRINT ?: "unknown", BuildConfig.VERSION_CODE.toLong())
        )
    }

    var serverUrl by remember { mutableStateOf(ServerSettingsStore.getServerUrl(context)) }
    var serverReachability by remember {
        mutableStateOf(if (serverUrl.isBlank()) ServerReachability.NOT_CONFIGURED else ServerReachability.UNREACHABLE)
    }
    var serverStatusLabel by remember { mutableStateOf(if (serverUrl.isBlank()) "sunucu: ayarlı değil" else "sunucu: bekleniyor") }
    var deviceRegLabel by remember { mutableStateOf("cihaz: kayıtsız (yerel mod)") }
    var demoErrorNote by remember { mutableStateOf<String?>(null) }
    var healthCheckNote by remember { mutableStateOf<String?>(null) }
    var isAppInForeground by remember { mutableStateOf(true) }
    val autoSyncInFlight = remember { java.util.concurrent.atomic.AtomicBoolean(false) }

    fun effectiveConnectivityMonitor(url: String, confirmedReachable: Boolean = false): ConnectivityMonitor = object : ConnectivityMonitor {
        override fun isInternetAvailable(): Boolean =
            confirmedReachable ||
                connectivityMonitor.isInternetAvailable() ||
                (ServerSettingsStore.hasExplicitUserUrl(appCtx) &&
                    OfflineReconnectSyncCoordinator.isDebugLoopbackUrl(url, BuildConfig.DEBUG))
        override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit =
            connectivityMonitor.observeConnectivity(onChanged)
    }

    fun registerDeviceBlocking(url: String): RegistrationResult = runCatching {
        val client = DeviceRegistrationClient(
            baseUrl = url,
            allowInsecureHttpForTest = BuildConfig.DEBUG,
            requireKeystoreBacked = !BuildConfig.DEBUG
        )
        val signer = sharedSignerProvider.getSigner()
        val ksStore = AndroidKeystoreHmacStore()
        val hmacStore = object : HmacKeyStore {
            override fun importDeviceKey(rawKey32: ByteArray) {
                val copy = rawKey32.copyOf()
                try {
                    AppCryptoProvider.saveRegisteredDeviceKey(appCtx, copy)
                    val ksRes = runCatching { ksStore.importDeviceKey(rawKey32) }
                    if (!BuildConfig.DEBUG) ksRes.getOrThrow()
                } finally {
                    copy.fill(0)
                }
            }
            override fun hasImportedKey(): Boolean = AppCryptoProvider.hasRegisteredDeviceKey(appCtx)
            override fun isKeystoreBacked(): Boolean = if (BuildConfig.DEBUG) true else ksStore.isKeystoreBacked()
            override fun computeHmacSha256(data: ByteArray): ByteArray = ksStore.computeHmacSha256(data)
        }
        client.register(signer, hmacStore)
    }.getOrElse { RegistrationResult.NetworkError(it.message ?: "Bağlantı hatası") }

    fun applyRegistrationResultUi(res: RegistrationResult) {
        when (res) {
            is RegistrationResult.Registered -> {
                serverStatusLabel = "sunucu: ulaşılıyor"
                serverReachability = ServerReachability.REACHABLE
                deviceRegLabel = "cihaz: kayıtlı (${res.deviceIdHex.take(6)}…)"
                demoErrorNote = null
            }
            is RegistrationResult.RateLimited429 -> {
                serverStatusLabel = "sunucu: yoğun (429)"
                serverReachability = ServerReachability.REACHABLE
                demoErrorNote = "Çok sık deneme yapıldı. Bir dakika bekleyin."
            }
            is RegistrationResult.NetworkError -> {
                serverStatusLabel = "sunucu: ulaşılamıyor"
                serverReachability = ServerReachability.UNREACHABLE
                demoErrorNote = "Sunucuya ulaşılamadı; çağrınız telefonda saklanır."
            }
            is RegistrationResult.InvalidResponse -> {
                serverStatusLabel = "sunucu: geçersiz yanıt"
                serverReachability = ServerReachability.UNREACHABLE
                demoErrorNote = res.detail
            }
        }
    }

    val uploadTrigger = remember {
        UploadTrigger(
            isProtectionServiceRunning = { ProtectionModeService.state.value.isActive || isAppInForeground },
            isInternetAvailable = {
                connectivityMonitor.isInternetAvailable() ||
                    (ServerSettingsStore.hasExplicitUserUrl(appCtx) &&
                        OfflineReconnectSyncCoordinator.isDebugLoopbackUrl(ServerSettingsStore.getServerUrl(appCtx), BuildConfig.DEBUG))
            },
            runDirectUpload = { onComplete ->
                scope.launch {
                    val prev = serverReachability
                    val url = ServerSettingsStore.getServerUrl(appCtx).trim()
                    if (url.isNotBlank()) serverReachability = ServerReachability.UPLOADING
                    try {
                        val snapBefore = uploadDiagnostics.snapshotOutbox(localStore)
                        val nowUploadMs = SystemClock.elapsedRealtime()
                        if (url.isNotBlank() && consentStore.load().accepted && snapBefore.pendingCount > 0 && directUploadBackoff.shouldAllow(nowUploadMs)) {
                            val attemptStartedMs = nowUploadMs
                            sessionRecorder.record(
                                attemptStartedMs,
                                SessionEventType.UPLOAD_ATTEMPT,
                                "reason" to "on_enqueue",
                                "pending" to snapBefore.pendingCount,
                                "result" to "STARTED"
                            )
                            var lastErr: String? = null
                            var regRes: RegistrationResult? = null
                            var lastHttpCode: Int? = null
                            var lastDurMs = 0L
                            var failReason = UploadFailureReason.NONE
                            val api = HttpUploadApi(
            baseUrl = url,
            allowInsecureHttpForTest = BuildConfig.DEBUG,
            onServerPublicKeyDiscovered = { pubX509 ->
                ServerSettingsStore.saveServerPublicKeyX509(appCtx, pubX509)
                syncEngine.updateServerPublicKey(pubX509)
            }
        )
                            val summary = withContext(Dispatchers.IO) {
                                val effConn = effectiveConnectivityMonitor(url, confirmedReachable = (serverReachability == ServerReachability.REACHABLE))
                                OfflineReconnectSyncCoordinator.executeReconnectSync(
                                    consentAccepted = true,
                                    serverUrl = url,
                                    isOnlineOrLoopback = effConn.isInternetAvailable(),
                                    isDeviceRegistered = { AppCryptoProvider.hasRegisteredDeviceKey(appCtx) },
                                    store = localStore,
                                    registerDevice = {
                                        val r = registerDeviceBlocking(url)
                                        regRes = r
                                        r is RegistrationResult.Registered
                                    },
                                    syncOutbox = {
                                        val syncer = VerifiedOutboxSyncer(localStore, api, effConn, SystemClockImpl())
                                        val s = syncer.syncOnce()
                                        lastErr = syncer.lastErrorNote
                                        lastHttpCode = api.lastHttpCode
                                        lastDurMs = api.lastDurationMs
                                        failReason = if (api.lastFailureReason != UploadFailureReason.NONE) {
                                            api.lastFailureReason
                                        } else {
                                            UploadErrorClassifier.fromSyncErrorNote(lastErr)
                                        }
                                        s
                                    }
                                )
                            }
                            regRes?.let { applyRegistrationResultUi(it) }
                            nearbyRepo.onStoreChanged()
                            val uploaded = summary?.uploadedCount ?: 0
                            val ok = uploaded > 0 && lastErr == null
                            val finishedUploadMs = SystemClock.elapsedRealtime()
                            if (ok) directUploadBackoff.onSuccess() else directUploadBackoff.onFailure(finishedUploadMs)
                            val pendingNow = uploadDiagnostics.snapshotOutbox(localStore).pendingCount
                            com.canbagi.app.domain.DirectUploadOutcomeRecorder.recordOutcome(
                                sessionRecorder = sessionRecorder,
                                nowMs = finishedUploadMs,
                                attemptMs = attemptStartedMs,
                                reason = "on_enqueue",
                                pendingCount = pendingNow,
                                ok = ok,
                                httpCode = lastHttpCode,
                                failureReason = if (ok) UploadFailureReason.NONE else failReason,
                                uploadedCount = uploaded,
                                detailNote = lastErr ?: "Tamam",
                                durationMs = (finishedUploadMs - attemptStartedMs).coerceAtLeast(lastDurMs),
                                isOnline = connectivityMonitor.isInternetAvailable(),
                                enqueueWorkManagerFallback = { OutboxSyncWorker.enqueueWhenConnected(appCtx) },
                                attemptAlreadyRecorded = true
                            )
                            serverReachability = if (lastErr == null) ServerReachability.REACHABLE else ServerReachability.UNREACHABLE
                        } else {
                            serverReachability = if (url.isBlank()) ServerReachability.NOT_CONFIGURED else prev
                        }
                    } finally {
                        onComplete()
                    }
                }
            },
            enqueueWorkManagerFallback = { OutboxSyncWorker.enqueueWhenConnected(appCtx) }
        )
    }

    onOwnFullPacketEmittedRef = { msgIdHex, seq, kisaIdHex, ageMin, batPct, isTombstone, encoded ->
        val nowMs = SystemClock.elapsedRealtime()
        val trust = if (AppCryptoProvider.hasRegisteredDeviceKey(appCtx)) TrustLevel.HIGH_REGISTERED else TrustLevel.LOW_UNREGISTERED
        localStore.upsert(
            StoredMessageRecord(
                key = "self:$msgIdHex:$seq",
                messageIdHex = msgIdHex,
                kisaIdHex = kisaIdHex,
                seq = seq,
                ageMinutes = ageMin,
                batteryPercent = batPct,
                payloadBytes = encoded.copyOf(),
                trustLevel = trust,
                isTombstone = isTombstone,
                firstSeenMs = nowMs,
                lastUpdatedMs = nowMs
            ),
            nowMs
        )
        nearbyRepo.onStoreChanged()
        uploadTrigger.triggerIfOnline()
    }
    onRelayStoreUpdatedRef = {
        nearbyRepo.onStoreChanged()
        uploadTrigger.triggerIfOnline()
        evaluateCarrierBeaconRef()
    }
    LaunchedEffect(isSosActive, relayEnabled, consentRecord.accepted, missingPermissions, liveBluetoothEnabled) {
        evaluateCarrierBeaconRef()
        val canVolunteerFgs = !isSosActive &&
            consentRecord.accepted &&
            missingPermissions.isEmpty() &&
            liveBluetoothEnabled &&
            relayEnabled
        if (canVolunteerFgs) {
            ProtectionModeService.startVolunteerListening(context)
        } else if (!isSosActive && ProtectionModeService.state.value.isActive &&
            ProtectionModeService.state.value.mode == com.canbagi.app.platform.ProtectionServiceMode.VOLUNTEER_LISTENING
        ) {
            ProtectionModeService.stop(context)
        }
    }

    val volunteerPipeline = remember {
        VolunteerCapturePipeline(
            observerSigner = sharedSignerProvider.getSigner(),
            store = localStore,
            gattClient = gattClient,
            clock = SystemClockImpl(),
            isTestBuild = AppCryptoProvider.isTestBuild,
            sessionRecorder = sessionRecorder,
            rawMetricsTracker = rawMetricsTracker,
            dispatchGatt = { block ->
                com.canbagi.app.domain.safeDispatchToExecutor(gattExecutor) { block() }
            },
            gattStartJitterMsProvider = { kotlin.random.Random.nextLong(50L, 350L) },
            scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
            onStoreUpdated = {
                nearbyRepo.onStoreChanged()
                uploadTrigger.triggerIfOnline()
                mainHandler.post { evaluateCarrierBeaconRef() }
            },
            onFullPacketResolved = { fullBytes, rec ->
                syncEngine.ingestDirectFullPacketUnverified(
                    sourcePayload = fullBytes,
                    batteryPercent = rec.batteryPercent,
                    isTombstone = rec.isTombstone,
                    nowMs = SystemClock.elapsedRealtime()
                )
                mainHandler.post { evaluateCarrierBeaconRef() }
            }
        )
    }
    capturePipelineHolder[0] = volunteerPipeline

    val experimentRunner = remember {
        ScanExperimentRunner(
            scanner = bleScanner,
            clock = SystemClockImpl(),
            scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
            setGattSuspended = { suspended ->
                scanOrchestratorRef.isExperimentRunning = suspended
                volunteerPipeline.experimentGattSuspended = suspended
                if (suspended) gattClient.cancelAll()
            },
            sessionRecorder = sessionRecorder,
            onStateUpdated = { st -> experimentState = st },
            onFinished = {
                mainHandler.post {
                    scanCoordinatorRef.stopAll()
                    scanOrchestratorRef.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, currentScanPrereqsRef())
                }
            }
        ).also { experimentRunnerRef = it }
    }

    val bleScannerWithRaw = bleScanner

    val scanCoordinator = remember {
        ForegroundScanCoordinator(
            scanner = bleScannerWithRaw,
            restartGuard = ScanRestartGuard(
                clock = SystemClockImpl(),
                persistenceFile = File(appCtx.cacheDir, "session_reports/scan_starts.txt")
            ),
            clock = SystemClockImpl(),
            scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
            postToMain = { block ->
                if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
            },
            sessionRecorder = sessionRecorder,
            rawMetricsTracker = rawMetricsTracker,
            isBluetoothEnabled = { isBluetoothEnabledLive() },
            onBeaconFrame = { frame, kisaIdHex ->
                scanOrchestratorRef.onRawScanActivity()
                if (!kisaIdHex.isNullOrBlank()) {
                    throttledBeaconLogger.onDecodedBeacon(
                        SystemClock.elapsedRealtime(),
                        kisaIdHex,
                        frame.rssiDbm
                    )
                    if (!scanCoordinatorRef.isFollowSubscribedTo(kisaIdHex)) {
                        followEstimatorRepo.recordBackgroundSampleIfTracked(
                            kisaIdHex = kisaIdHex,
                            rssiDbm = frame.rssiDbm,
                            nowMs = SystemClock.elapsedRealtime()
                        )
                    }
                }
                volunteerPipeline.onBleFrame(frame)
            }
        ).also { scanCoordinatorRef = it }
    }
    val scanOrchestrator = remember {
        ScanOrchestrator(
            scanCoordinator = scanCoordinator,
            clock = SystemClockImpl(),
            sessionRecorder = sessionRecorder,
            onboardingFlowTracker = onboardingFlowTracker
        ).also { scanOrchestratorRef = it }
    }
    val advExperimentRunner = remember {
        AdvertiseExperimentRunner(
            advertiser = bleAdvertiser.delegatingAdvertiser,
            clock = SystemClockImpl(),
            scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
            consentProvider = { consentStore.load().accepted },
            isRealSosActive = {
                victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
            },
            pauseOwnScan = {
                scanOrchestrator.isExperimentRunning = true
                scanCoordinator.stopAll()
            },
            resumeOwnScan = {
                scanOrchestrator.isExperimentRunning = false
                scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, currentScanPrereqsRef())
            },
            sessionRecorder = sessionRecorder,
            onStateUpdated = { st -> advExperimentState = st }
        )
    }
    val scanUiStatus by scanCoordinator.uiStatus.collectAsState()
    val scanListeningUi by scanOrchestrator.listeningUi.collectAsState()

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

    fun currentScanPrereqs(): ScanPrerequisites {
        liveBluetoothEnabled = isBluetoothEnabledLive()
        return ScanPrerequisitesResolver.resolve(
            consentAccepted = consentRecord.accepted,
            missingPermissions = missingPermissions,
            liveBluetoothEnabled = liveBluetoothEnabled,
            locationEnabled = isLocationEnabled(),
            locationRequiredForBle = Build.VERSION.SDK_INT < Build.VERSION_CODES.S,
            cachedCapabilitiesBtForReportOnly = capabilities.bluetoothEnabled
        )
    }
    currentScanPrereqsRef = { currentScanPrereqs() }

    val btRecoveryManager = remember {
        BluetoothStateRecoveryManager(
            isProtectionActive = { victimUiState.protectionModeActive || protectionState.isActive },
            restartAdvertising = {
                victimUiState = victimController.restartBroadcastWithoutTombstone { delayMs, action ->
                    mainHandler.postDelayed(action, delayMs)
                }
                powerRuntimeController.onSosBroadcastRestarted()
                victimUiState.protectionModeActive
            },
            restartScanning = {
                val prereqs = currentScanPrereqs()
                if (prereqs.bluetoothEnabled) onboardingFlowTracker.markBluetoothEnabled()
                scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.BLUETOOTH_ON, prereqs).isGreenListening
            },
            scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
            onStateTransition = { _ ->
                liveBluetoothEnabled = isBluetoothEnabledLive()
                if (liveBluetoothEnabled) onboardingFlowTracker.markBluetoothEnabled()
                deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
                scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.BLUETOOTH_ON, currentScanPrereqs())
            }
        )
    }
    val btStateMonitor = remember { AndroidBluetoothStateMonitor(appCtx, btRecoveryManager) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        btStateMonitor.register()
        val locationReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                mainHandler.post {
                    deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
                    scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.LOCATION_ON, currentScanPrereqs())
                }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                appCtx,
                locationReceiver,
                IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isAppInForeground = true
                    processDeathHintStore.updateState(true, true, ProtectionModeService.state.value.isActive)
                    scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.APP_LAUNCH, currentScanPrereqs())
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                    processDeathHintStore.updateState(false, false, ProtectionModeService.state.value.isActive)
                    if (!experimentState.isRunning && !advExperimentState.isRunning && isBluetoothEnabledLive()) {
                        scanCoordinator.onAppForegroundChanged(false)
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    liveBluetoothEnabled = isBluetoothEnabledLive()
                    if (liveBluetoothEnabled) onboardingFlowTracker.markBluetoothEnabled()
                    deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
                    missingPermissions = BlePermissions.missingPermissions(context)
                    if (missingPermissions.isEmpty()) onboardingFlowTracker.markPermissionsGranted()
                    capabilities = bleCapabilityCache.merge(BleCapabilityProbe.probe(context))
                    val snap = batterySource.current()
                    victimUiState = victimController.updateBattery(snap.percent, snap.isCharging)
                    scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, currentScanPrereqs())
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            btStateMonitor.unregister()
            runCatching { appCtx.unregisterReceiver(locationReceiver) }
        }
    }

    fun triggerOutboxSync() {
        if (!consentStore.load().accepted) return
        val url = serverUrl.trim()
        if (url.isBlank()) {
            serverReachability = ServerReachability.NOT_CONFIGURED
            sessionRecorder.record(
                SystemClock.elapsedRealtime(),
                SessionEventType.UPLOAD_ATTEMPT,
                "reason" to "manual",
                "pending" to outboxPendingCount,
                "result" to "NOT_CONFIGURED"
            )
            return
        }
        val api = HttpUploadApi(
            baseUrl = url,
            allowInsecureHttpForTest = BuildConfig.DEBUG,
            onServerPublicKeyDiscovered = { pubX509 ->
                ServerSettingsStore.saveServerPublicKeyX509(appCtx, pubX509)
                syncEngine.updateServerPublicKey(pubX509)
            }
        )
        val outboxBefore = uploadDiagnostics.snapshotOutbox(localStore)
        val latency = reconnectLatencyTracker.onUploadStarted()
        uploadDiagnostics.recordUploadAttempt(
            trigger = "manual",
            pendingCount = outboxBefore.pendingCount,
            reconnectDelayMs = latency?.delayMs,
            exceeded15s = latency?.exceededTarget == true,
            slowReason = latency?.slowReason
        )
        scope.launch {
            serverReachability = ServerReachability.UPLOADING
            var lastErr: String? = null
            var regRes: RegistrationResult? = null
            var lastHttpCode: Int? = null
            var lastDurMs = 0L
            var failReason = UploadFailureReason.NONE
            val effConn = effectiveConnectivityMonitor(url, confirmedReachable = (serverReachability == ServerReachability.REACHABLE))
            val summary = withContext(Dispatchers.IO) {
                OfflineReconnectSyncCoordinator.executeReconnectSync(
                    consentAccepted = true,
                    serverUrl = url,
                    isOnlineOrLoopback = effConn.isInternetAvailable(),
                    isDeviceRegistered = { AppCryptoProvider.hasRegisteredDeviceKey(appCtx) },
                    store = localStore,
                    registerDevice = {
                        val r = registerDeviceBlocking(url)
                        regRes = r
                        r is RegistrationResult.Registered
                    },
                    syncOutbox = {
                        val syncer = VerifiedOutboxSyncer(localStore, api, effConn, SystemClockImpl())
                        val res = syncer.syncOnce()
                        lastErr = syncer.lastErrorNote
                        lastHttpCode = api.lastHttpCode
                        lastDurMs = api.lastDurationMs
                        failReason = if (api.lastFailureReason != UploadFailureReason.NONE) api.lastFailureReason else UploadErrorClassifier.fromSyncErrorNote(lastErr)
                        res
                    }
                )
            }
            regRes?.let { applyRegistrationResultUi(it) }
            nearbyRepo.onStoreChanged()
            if ((summary?.uploadedCount ?: 0) > 0) {
                serverReachability = ServerReachability.REACHABLE
                uploadDiagnostics.recordUploadResult(true, lastHttpCode, lastDurMs, UploadFailureReason.NONE, summary?.uploadedCount ?: 0, "Tamam")
                lastUploadDiagLine = "Son yükleme: Başarılı (${summary?.uploadedCount ?: 0} kayıt, HTTP ${lastHttpCode ?: 200}, ${lastDurMs} ms)"
                demoErrorNote = null
            } else if (lastErr != null) {
                serverReachability = ServerReachability.UNREACHABLE
                uploadDiagnostics.recordUploadResult(false, lastHttpCode, lastDurMs, failReason, 0, lastErr)
                lastUploadDiagLine = "Son yükleme hatası: ${failReason.shortTr} (HTTP ${lastHttpCode ?: "-"}, ${lastDurMs} ms)"
                demoErrorNote = lastErr
            } else {
                serverReachability = if (effConn.isInternetAvailable()) ServerReachability.REACHABLE else ServerReachability.UNREACHABLE
                lastUploadDiagLine = "Son yükleme: bekleyen kayıt yok (${lastDurMs} ms)"
            }
        }
    }

    fun triggerRegistration() {
        val url = serverUrl.trim()
        if (url.isBlank()) {
            serverStatusLabel = "sunucu: ayarlı değil"
            serverReachability = ServerReachability.NOT_CONFIGURED
            return
        }
        scope.launch {
            if (!AppCryptoProvider.hasRegisteredDeviceKey(appCtx) && OfflineReconnectSyncCoordinator.hasPendingOwnSos(localStore)) {
                triggerOutboxSync()
                return@launch
            }
            val res = withContext(Dispatchers.IO) { registerDeviceBlocking(url) }
            applyRegistrationResultUi(res)
            if (res is RegistrationResult.Registered && outboxPendingCount > 0) {
                triggerOutboxSync()
            }
        }
    }

    fun runAutoReconnectSync(confirmedReachable: Boolean = false) {
        val url = ServerSettingsStore.getServerUrl(appCtx).trim()
        if (!consentStore.load().accepted || url.isBlank()) return
        if (!confirmedReachable && !connectivityMonitor.isInternetAvailable()) return
        val effConn = effectiveConnectivityMonitor(url, confirmedReachable = confirmedReachable)
        if (!effConn.isInternetAvailable()) return
        val outboxBefore = uploadDiagnostics.snapshotOutbox(localStore)
        if (outboxBefore.pendingCount <= 0) return
        if (!autoSyncInFlight.compareAndSet(false, true)) return
        scope.launch {
            try {
                var regRes: RegistrationResult? = null
                var lastErr: String? = null
                val api = HttpUploadApi(
            baseUrl = url,
            allowInsecureHttpForTest = BuildConfig.DEBUG,
            onServerPublicKeyDiscovered = { pubX509 ->
                ServerSettingsStore.saveServerPublicKeyX509(appCtx, pubX509)
                syncEngine.updateServerPublicKey(pubX509)
            }
        )
                val lat = reconnectLatencyTracker.onUploadStarted()
                uploadDiagnostics.recordUploadAttempt(
                    trigger = "reconnect",
                    pendingCount = outboxBefore.pendingCount,
                    reconnectDelayMs = lat?.delayMs,
                    exceeded15s = lat?.exceededTarget == true,
                    slowReason = lat?.slowReason
                )
                var lastHttpCode: Int? = null
                var lastDurMs = 0L
                var failReason = UploadFailureReason.NONE
                val summary = withContext(Dispatchers.IO) {
                    OfflineReconnectSyncCoordinator.executeReconnectSync(
                        consentAccepted = true,
                        serverUrl = url,
                        isOnlineOrLoopback = true,
                        isDeviceRegistered = { AppCryptoProvider.hasRegisteredDeviceKey(appCtx) },
                        store = localStore,
                        registerDevice = {
                            val r = registerDeviceBlocking(url)
                            regRes = r
                            r is RegistrationResult.Registered
                        },
                        syncOutbox = {
                            val syncer = VerifiedOutboxSyncer(localStore, api, effConn, SystemClockImpl())
                            val s = syncer.syncOnce()
                            lastErr = syncer.lastErrorNote
                            lastHttpCode = api.lastHttpCode
                            lastDurMs = api.lastDurationMs
                            failReason = if (api.lastFailureReason != UploadFailureReason.NONE) api.lastFailureReason else UploadErrorClassifier.fromSyncErrorNote(lastErr)
                            s
                        }
                    )
                }
                regRes?.let { applyRegistrationResultUi(it) }
                nearbyRepo.onStoreChanged()
                if ((summary?.uploadedCount ?: 0) > 0) {
                    serverReachability = ServerReachability.REACHABLE
                    uploadDiagnostics.recordUploadResult(true, lastHttpCode, lastDurMs, UploadFailureReason.NONE, summary?.uploadedCount ?: 0, "Tamam")
                    lastUploadDiagLine = "Son yükleme: Başarılı (${summary?.uploadedCount ?: 0} kayıt, HTTP ${lastHttpCode ?: 200}, ${lastDurMs} ms)"
                    demoErrorNote = null
                } else if (lastErr != null) {
                    serverReachability = ServerReachability.UNREACHABLE
                    uploadDiagnostics.recordUploadResult(false, lastHttpCode, lastDurMs, failReason, 0, lastErr)
                    lastUploadDiagLine = "Son yükleme hatası: ${failReason.shortTr} (HTTP ${lastHttpCode ?: "-"}, ${lastDurMs} ms)"
                    demoErrorNote = lastErr
                }
            } finally {
                autoSyncInFlight.set(false)
            }
        }
    }

    fun openBatteryOptSettings() {
        val meta = BatteryOptimizationHelper.createIntentWithMeta(context)
        val ok = runCatching { context.startActivity(meta.intent) }.isSuccess
        sessionRecorder.record(
            SystemClock.elapsedRealtime(),
            SessionEventType.BATTERY_OPT_INTENT,
            "action" to meta.action,
            "direct" to meta.resolvedDirect,
            "opened" to ok
        )
    }

    fun triggerHealthCheck() {
        val url = serverUrl.trim()
        if (url.isBlank()) {
            serverReachability = ServerReachability.NOT_CONFIGURED
            healthCheckNote = "Önce sunucu adresi girin."
            sessionRecorder.record(
                SystemClock.elapsedRealtime(),
                SessionEventType.SERVER_HEALTH_CHECK,
                "url_set" to false,
                "reachable" to false,
                "reason" to "NOT_CONFIGURED"
            )
            return
        }
        scope.launch {
            healthCheckNote = "Bağlantı deneniyor…"
            val res = withContext(Dispatchers.IO) {
                HttpUploadApi.checkHealth(url, allowInsecureHttpForTest = BuildConfig.DEBUG)
            }
            serverReachability = if (res.ok) ServerReachability.REACHABLE else ServerReachability.UNREACHABLE
            healthCheckNote = res.message
            uploadDiagnostics.recordHealthCheck(
                urlSet = true,
                ok = res.ok,
                httpCode = res.httpCode,
                durationMs = res.durationMs,
                reason = res.reason,
                detail = res.message
            )
            if (res.ok) runAutoReconnectSync(confirmedReachable = true)
        }
    }

    LaunchedEffect(Unit) {
        nearbyRepo.onStoreChanged()
        if (serverUrl.isNotBlank()) runAutoReconnectSync()
    }

    var prevOnlineForLatency by remember { mutableStateOf(isInternetAvailable) }
    LaunchedEffect(isInternetAvailable, serverUrl) {
        if (isInternetAvailable && !prevOnlineForLatency) {
            reconnectLatencyTracker.onNetworkBecameOnline(outboxPendingCount)
        } else if (!isInternetAvailable) {
            reconnectLatencyTracker.clear()
        }
        prevOnlineForLatency = isInternetAvailable
        if (isInternetAvailable && serverUrl.isNotBlank() && consentRecord.accepted) {
            runAutoReconnectSync()
        }
    }

    LaunchedEffect(consentRecord.accepted, missingPermissions, liveBluetoothEnabled) {
        val trigger = when {
            !liveBluetoothEnabled -> ScanTrigger.BLUETOOTH_ON
            consentRecord.accepted && missingPermissions.isNotEmpty() -> ScanTrigger.CONSENT_GRANTED
            consentRecord.accepted -> ScanTrigger.PERMISSION_GRANTED
            else -> ScanTrigger.APP_LAUNCH
        }
        scanOrchestrator.evaluateAndEnsureScanning(trigger, currentScanPrereqs())
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000L)
            if (!experimentState.isRunning) {
                scanOrchestrator.currentListeningState(currentScanPrereqs())
            }
            if (nearbyCalls.isNotEmpty()) {
                nearbyRepo.onStoreChanged()
            }
        }
    }

    DisposableEffect(Unit) {
        val unobserve = connectivityMonitor.observeConnectivity { online ->
            if (online) {
                reconnectLatencyTracker.onNetworkBecameOnline(outboxPendingCount)
                mainHandler.post { runAutoReconnectSync() }
            }
        }
        onDispose {
            processDeathHintStore.markCleanStop(
                screenOn = false,
                inForeground = false,
                fgsActive = ProtectionModeService.state.value.isActive
            )
            rawMetricsTracker.saveToPersistence()
            throttledBeaconLogger.flush()
            unobserve()
            val volunteerFgsRunning = ProtectionModeService.state.value.isActive &&
                ProtectionModeService.state.value.mode == com.canbagi.app.platform.ProtectionServiceMode.VOLUNTEER_LISTENING
            val changingConfigs = activityRef?.isChangingConfigurations == true
            if (com.canbagi.app.domain.ActivityDisposePolicy.shouldStopBleResources(changingConfigs, volunteerFgsRunning)) {
                scanCoordinator.stopAll()
                gattClient.cancelAll()
                carrierBeaconController.stop("ON_DISPOSE")
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        liveBluetoothEnabled = isBluetoothEnabledLive()
        deviceHealth = AndroidDeviceHealthChecker.check(appCtx)
        missingPermissions = BlePermissions.missingPermissions(context)
        if (missingPermissions.isEmpty()) onboardingFlowTracker.markPermissionsGranted()
        capabilities = bleCapabilityCache.merge(BleCapabilityProbe.probe(context))
        scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.PERMISSION_GRANTED, currentScanPrereqs())
        val sosWaitingOrActive = victimUiState.sosState == SosState.ACTIVE || victimUiState.sosState == SosState.PENDING_SEND
        if (sosWaitingOrActive && ProtectionModeService.hasConnectedDeviceFgsPermissions(context)) {
            ProtectionDesiredStore.setDesired(context, true)
            ProtectionModeService.start(context)
            if (!victimUiState.protectionModeActive) {
                victimUiState = victimController.restartBroadcastWithoutTombstone { delayMs, action ->
                    mainHandler.postDelayed(action, delayMs)
                }
                if (victimUiState.protectionModeActive) {
                    scanCoordinator.onSosActiveChanged(true)
                    powerRuntimeController.onSosStarted(victimUiState.batteryPercent, victimUiState.isCharging)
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
                            consentRecord = consentStore.saveConsent(accepted, System.currentTimeMillis() / 1000L)
                            if (accepted) onboardingFlowTracker.markConsentAccepted()
                            scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.CONSENT_GRANTED, currentScanPrereqs())
                            if (!accepted) {
                                victimUiState = victimController.stopIfConsentRevoked()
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
                        onRequestBatteryOptimization = { openBatteryOptSettings() },
                        onCall112 = { victimUiState = victimController.open112Dialer() },
                        onEmergencySkip = { step ->
                            selectedTab = 0
                            wizardFlow = wizardFlow.onEmergencySkipClicked(step)
                        },
                        onFinish = {
                            consentRecord = consentStore.markOnboardingCompleted(emergencySkipped = false)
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
            val liveness = victimController.evaluateBroadcastLiveness(
                nowMs = nowMonotonicMs,
                protectionServiceRunning = protectionState.isActive || !ProtectionDesiredStore.isDesired(context),
                bluetoothEnabled = liveBluetoothEnabled
            )

            // Faz 11 G1(b): Sekme değişimi yalnızca depo & koordinatör görünümünü bildirir; taramayı ASLA yeniden başlatmaz
            LaunchedEffect(selectedTab, selectedFollowCall) {
                scanCoordinator.onTabChanged(selectedTab)
                nearbyRepo.setNearbyTabOpen(selectedTab == 1 && selectedFollowCall == null)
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
                            sessionRecorder.record(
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
                            scanCoordinator.subscribeFollow(newKisaHex, followSampleHandler)
                        },
                        initialRssiDbm = followTarget.rssiDbm,
                        initialMedianIntervalMs = scanCoordinator.intervalTracker.statsFor(followTarget.kisaIdHex)?.medianIntervalMs,
                        estimatorRepository = followEstimatorRepo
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
                    scanCoordinator.subscribeFollow(followTarget.kisaIdHex, followSampleHandler)
                    while (true) {
                        delay(1_000L)
                        scanCoordinator.refreshFollowScanIfStalled()
                        val ticked = followCtrl.tick()
                        if (ticked.indicator != lastLoggedIndicator) {
                            sessionRecorder.record(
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
                    volunteerPipeline.isFollowScreenOpen = true
                    onDispose {
                        volunteerPipeline.isFollowScreenOpen = false
                        scanCoordinator.unsubscribeFollow()
                        val st = followCtrl.uiState
                        sessionRecorder.record(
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
                    onCall112 = { victimUiState = victimController.open112Dialer() },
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
                                            .onSuccess {
                                                serverUrl = it
                                                directUploadBackoff.reset()
                                                if (it.isBlank()) {
                                                    serverReachability = ServerReachability.NOT_CONFIGURED
                                                    serverStatusLabel = "sunucu: ayarlı değil"
                                                } else {
                                                    triggerRegistration()
                                                }
                                            }
                                    },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) { Text("Kaydet", style = CanBagiTokens.Type.secondaryBold) }
                                OutlinedButton(
                                    onClick = {
                                        directUploadBackoff.reset()
                                        triggerHealthCheck()
                                    },
                                    shape = CanBagiTokens.Shapes.button,
                                    modifier = Modifier.weight(1f).heightIn(min = CanBagiTokens.Sizes.minTouchTarget)
                                ) { Text("Bağlantıyı dene", style = CanBagiTokens.Type.secondaryBold) }
                            }
                            OutlinedButton(
                                onClick = {
                                    directUploadBackoff.reset()
                                    triggerOutboxSync()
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
                            val outboxDiag = uploadDiagnostics.snapshotOutbox(localStore)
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
                                    relayEnabled = next
                                    evaluateCarrierBeaconRef()
                                }
                            )

                            TxPowerSettingsSection(
                                isDebugBuild = txPowerPolicy.isSelectorVisible,
                                sosTxPower = sosTxPower,
                                carrierTxPower = carrierTxPower,
                                onSelectSosTxPower = { next ->
                                    txPowerPolicy.selectSosTxPower(next)
                                    val eff = txPowerPolicy.effectiveSosTxPower()
                                    sosTxPower = eff
                                    bleAdvertiser.configuredTxPower = eff
                                },
                                onSelectCarrierTxPower = { next ->
                                    txPowerPolicy.selectCarrierTxPower(next)
                                    val eff = txPowerPolicy.effectiveCarrierTxPower()
                                    carrierTxPower = eff
                                    carrierBeaconController.configuredTxPower = eff
                                    if (carrierBeaconController.state.isActive) {
                                        carrierBeaconController.stop("TX_POWER_CHANGED")
                                    }
                                    evaluateCarrierBeaconRef()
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
                                        scanCoordinator.sosActiveScanPolicy = next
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
                                        bleAdvertiser.configuredStrategy = next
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
                                    if (advExperimentState.isRunning) advExperimentRunner.cancelExperiment()
                                    else advExperimentRunner.startSequentialAll()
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
                                        onClick = { advExperimentRunner.startSingleMode(m) },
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
                                        experimentRunner.cancelExperiment()
                                    } else {
                                        scanCoordinator.stopAll()
                                        experimentRunner.startExperiment()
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

                            val outboxForSummary = uploadDiagnostics.snapshotOutbox(localStore)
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
                                    sessionRecorder.clear()
                                    rawMetricsTracker.resetSession()
                                    onboardingFlowTracker.reset()
                                    sessionUserNote = ""
                                    sessionRole = ""
                                    sessionRangeMeters = ""
                                    val nowMs = SystemClock.elapsedRealtime()
                                    val sid = "s_${BuildConfig.GIT_SHA}_${nowMs % 100000}"
                                    sessionRecorder.record(nowMs, SessionEventType.SESSION_START, "session_id" to sid, "build" to BuildConfig.GIT_SHA)
                                    sessionRecorder.record(
                                        nowMs,
                                        SessionEventType.APP_PROCESS_START,
                                        "store_backend" to AppLocalStoreProvider.activeStoreBackendLabel
                                    )
                                    sessionSummary = sessionRecorder.computeSummary(
                                        externalIntervalStats = scanCoordinator.intervalTracker.allStats(),
                                        externalTierDurationsMs = powerRuntimeController.tierDurationsMs(),
                                        serverConfigured = serverUrl.isNotBlank(),
                                        userNote = sessionUserNote,
                                        sosScanPolicyCode = configuredSosScanPolicy.code,
                                        sessionRole = sessionRole,
                                        sessionRangeMeters = sessionRangeMeters,
                                        isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                        scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                        previousProcessHintLine = resolvedPrevProcessHintLine,
                                        outboxPendingCount = outboxForSummary.pendingCount,
                                        outboxOldestAgeSec = outboxForSummary.oldestPendingAgeSec,
                                        configuredSosTxPower = txPowerPolicy.effectiveSosTxPower().reportCode,
                                        configuredCarrierTxPower = txPowerPolicy.effectiveCarrierTxPower().reportCode,
                                        configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                        buildInfoLine = buildInfoLabel,
                                        anchorEpochMs = anchorEpochMs,
                                        anchorMonotonicMs = anchorMonotonicMs,
                                        lastExitInfoLine = lastExitInfoSummary,
                                        lastCrashLine = lastCrashSummary
                                    )
                                },
                                onRefreshSummary = {
                                    val ob = uploadDiagnostics.snapshotOutbox(localStore)
                                    sessionSummary = sessionRecorder.computeSummary(
                                        externalIntervalStats = scanCoordinator.intervalTracker.allStats(),
                                        externalTierDurationsMs = powerRuntimeController.tierDurationsMs(),
                                        serverConfigured = serverUrl.isNotBlank(),
                                        userNote = sessionUserNote,
                                        sosScanPolicyCode = configuredSosScanPolicy.code,
                                        sessionRole = sessionRole,
                                        sessionRangeMeters = sessionRangeMeters,
                                        isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                        scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                        previousProcessHintLine = resolvedPrevProcessHintLine,
                                        outboxPendingCount = ob.pendingCount,
                                        outboxOldestAgeSec = ob.oldestPendingAgeSec,
                                        configuredSosTxPower = txPowerPolicy.effectiveSosTxPower().reportCode,
                                        configuredCarrierTxPower = txPowerPolicy.effectiveCarrierTxPower().reportCode,
                                        configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                        buildInfoLine = buildInfoLabel,
                                        anchorEpochMs = anchorEpochMs,
                                        anchorMonotonicMs = anchorMonotonicMs,
                                        lastExitInfoLine = lastExitInfoSummary,
                                        lastCrashLine = lastCrashSummary,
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
                                            androidx.core.content.ContextCompat.checkSelfPermission(context, p) ==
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
                                            bluetoothOffCount = btRecoveryManager.offEventCount,
                                            bluetoothOnCount = btRecoveryManager.onEventCount,
                                            fgsStartCount = ProtectionModeService.startCount.get(),
                                            fgsDestroyCount = ProtectionModeService.destroyCount.get(),
                                            permissionsSummaryLine = PermissionSnapshotBuilder.formatForReport(Build.VERSION.SDK_INT, grantedSet)
                                        )
                                        throttledBeaconLogger.flush()
                                        rawMetricsTracker.saveToPersistence()
                                        val ob = uploadDiagnostics.snapshotOutbox(localStore)
                                        sessionRecorder.exportReportTxt(
                                            targetFile = reportFile,
                                            deviceCapabilityBlock = block,
                                            diagnosticsBlock = diag,
                                            externalIntervalStats = scanCoordinator.intervalTracker.allStats(),
                                            rawRadioLines = rawMetricsTracker.snapshot().formatSummaryLines(),
                                            experimentTableText = experimentState.tableText,
                                            externalTierDurationsMs = powerRuntimeController.tierDurationsMs(),
                                            serverConfigured = serverUrl.isNotBlank(),
                                            userNote = sessionUserNote,
                                            sosScanPolicyCode = configuredSosScanPolicy.code,
                                            sessionRole = sessionRole,
                                            sessionRangeMeters = sessionRangeMeters,
                                            isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                            scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                            previousProcessHintLine = resolvedPrevProcessHintLine,
                                            outboxPendingCount = ob.pendingCount,
                                            outboxOldestAgeSec = ob.oldestPendingAgeSec,
                                            advExperimentTableText = advExperimentState.tableText,
                                            configuredSosTxPower = txPowerPolicy.effectiveSosTxPower().reportCode,
                                            configuredCarrierTxPower = txPowerPolicy.effectiveCarrierTxPower().reportCode,
                                            configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                            buildInfoLine = buildInfoLabel,
                                            anchorEpochMs = anchorEpochMs,
                                            anchorMonotonicMs = anchorMonotonicMs,
                                            lastExitInfoLine = lastExitInfoSummary,
                                            lastCrashLine = lastCrashSummary,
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
                            if (advExperimentState.isRunning) advExperimentRunner.cancelExperiment()
                            if (consentStore.load().accepted) {
                                ProtectionDesiredStore.setDesired(context, true)
                                ProtectionModeService.start(context)
                            }
                            victimUiState = victimController.triggerSos { updated -> victimUiState = updated }
                            if (victimUiState.protectionModeActive) {
                                scanCoordinator.onSosActiveChanged(true)
                                powerRuntimeController.onSosStarted(victimUiState.batteryPercent, victimUiState.isCharging)
                            }
                        }
                        VictimSosSection(
                            state = victimUiState,
                            onSelectPeople = { victimUiState = victimController.selectPeopleCount(it) },
                            onToggleTriageTag = { tag -> victimUiState = victimController.toggleTriageTag(tag) },
                            onTriggerSos = {
                                if (!consentStore.load().accepted) {
                                    wizardFlow = wizardFlow.onOpenEmergencySheetFromReady()
                                } else {
                                    launchSos()
                                }
                            },
                            showEmergencyConsentSheet = wizardFlow.showEmergencyConsentSheet,
                            onAcceptEmergencyConsent = {
                                val skipped = wizardFlow.wizardBypassPending || consentRecord.emergencySetupSkipped
                                consentRecord = consentStore.saveConsent(
                                    accepted = true,
                                    epochSec = System.currentTimeMillis() / 1000L,
                                    version = ConsentRecord.EMERGENCY_CONSENT_VERSION
                                )
                                consentRecord = consentStore.markOnboardingCompleted(emergencySkipped = skipped)
                                onboardingFlowTracker.markConsentAccepted()
                                wizardFlow = wizardFlow.onEmergencyConsentAccepted()
                                scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.CONSENT_GRANTED, currentScanPrereqs())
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
                            onToggleWhistle = { auxState = auxController.toggleWhistle() },
                            onToggleFlash = { auxState = auxController.toggleFlash() },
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
                                if (!smsLauncher.openSmsDraft(body)) {
                                    Toast.makeText(context, "SMS uygulaması bulunamadı", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onCall112 = { victimUiState = victimController.open112Dialer() },
                            onCancelSos = {
                                auxState = auxController.stopAll()
                                scanCoordinator.onSosActiveChanged(false)
                                victimUiState = victimController.cancelSosAndStop()
                                powerRuntimeController.onSosStopped()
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
                                stoppedFeedbackVisible = true
                            },
                            onMarkSafe = {
                                auxState = auxController.stopAll()
                                scanCoordinator.onSosActiveChanged(false)
                                victimUiState = victimController.markSafeAndStop()
                                powerRuntimeController.onSosStopped()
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
                                victimUiState = victimController.restartBroadcastWithoutTombstone { delayMs, action ->
                                    mainHandler.postDelayed(action, delayMs)
                                }
                                if (!wasActive && victimUiState.protectionModeActive) {
                                    scanCoordinator.onSosActiveChanged(true)
                                    powerRuntimeController.onSosStarted(victimUiState.batteryPercent, victimUiState.isCharging)
                                } else {
                                    powerRuntimeController.onSosBroadcastRestarted()
                                }
                            },
                            liveness = liveness,
                            nowMonotonicMs = nowMonotonicMs,
                            reduceMotion = reduceMotion,
                            stoppedFeedbackVisible = stoppedFeedbackVisible,
                            showDevGear = BuildConfig.DEBUG,
                            onOpenDevSettings = {
                                val ob = uploadDiagnostics.snapshotOutbox(localStore)
                                sessionSummary = sessionRecorder.computeSummary(
                                    externalIntervalStats = scanCoordinator.intervalTracker.allStats(),
                                    externalTierDurationsMs = powerRuntimeController.tierDurationsMs(),
                                    serverConfigured = serverUrl.isNotBlank(),
                                    userNote = sessionUserNote,
                                    sosScanPolicyCode = configuredSosScanPolicy.code,
                                    sessionRole = sessionRole,
                                    sessionRangeMeters = sessionRangeMeters,
                                    isNeverForLocationVariant = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT,
                                    scanStartedWithoutLocationPerm = SpikeConfig.IS_NEVER_FOR_LOCATION_VARIANT && scanUiStatus.isScanning,
                                    previousProcessHintLine = resolvedPrevProcessHintLine,
                                    outboxPendingCount = ob.pendingCount,
                                    outboxOldestAgeSec = ob.oldestPendingAgeSec,
                                    buildInfoLine = buildInfoLabel,
                                    anchorEpochMs = anchorEpochMs,
                                    anchorMonotonicMs = anchorMonotonicMs,
                                    lastExitInfoLine = lastExitInfoSummary,
                                    lastCrashLine = lastCrashSummary,
                                    configuredStoreBackend = AppLocalStoreProvider.activeStoreBackendLabel,
                                    configuredSosTxPower = txPowerPolicy.effectiveSosTxPower().reportCode,
                                    configuredCarrierTxPower = txPowerPolicy.effectiveCarrierTxPower().reportCode,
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
                                    else -> scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, currentScanPrereqs())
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
