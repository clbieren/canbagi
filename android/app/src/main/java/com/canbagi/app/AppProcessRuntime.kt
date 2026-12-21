package com.canbagi.app

import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.canbagi.app.domain.AdvExperimentState
import com.canbagi.app.domain.AdvertiseExperimentRunner
import com.canbagi.app.domain.BatteryLogThrottle
import com.canbagi.app.domain.BleHardwareProfile
import com.canbagi.app.domain.BluetoothStateRecoveryManager
import com.canbagi.app.domain.CarrierBeaconController
import com.canbagi.app.domain.CarrierBeaconState
import com.canbagi.app.domain.ConnectivityMonitor
import com.canbagi.app.domain.DirectUploadBackoff
import com.canbagi.app.domain.DirectUploadOutcomeRecorder
import com.canbagi.app.domain.ExperimentRunState
import com.canbagi.app.domain.FollowEstimatorRepository
import com.canbagi.app.domain.ForegroundScanCoordinator
import com.canbagi.app.domain.OfflineReconnectSyncCoordinator
import com.canbagi.app.domain.OnboardingFlowTracker
import com.canbagi.app.domain.PowerRuntimeController
import com.canbagi.app.domain.ProcessBleExecutors
import com.canbagi.app.domain.ProcessDeathHintResolver
import com.canbagi.app.domain.ProcessDeathHintStore
import com.canbagi.app.domain.ProcessSessionFlag
import com.canbagi.app.domain.RawRadioMetricsTracker
import com.canbagi.app.domain.ReconnectUploadLatencyTracker
import com.canbagi.app.domain.RelayGattSessionHandler
import com.canbagi.app.domain.RelayScheduler
import com.canbagi.app.domain.RescueBeaconAuxController
import com.canbagi.app.domain.RescueBeaconAuxState
import com.canbagi.app.domain.ScanExperimentRunner
import com.canbagi.app.domain.ScanOrchestrator
import com.canbagi.app.domain.ScanPrerequisites
import com.canbagi.app.domain.ScanPrerequisitesResolver
import com.canbagi.app.domain.ScanRestartGuard
import com.canbagi.app.domain.ScanTrigger
import com.canbagi.app.domain.ServerReachability
import com.canbagi.app.domain.SessionEventType
import com.canbagi.app.domain.SessionRecorder
import com.canbagi.app.domain.SharedPrefsConsentStore
import com.canbagi.app.domain.SharedPrefsSosUiStateStore
import com.canbagi.app.domain.ThrottledBeaconSummaryLogger
import com.canbagi.app.domain.TxPowerOverridePolicy
import com.canbagi.app.domain.UploadDiagnosticsCoordinator
import com.canbagi.app.domain.UploadErrorClassifier
import com.canbagi.app.domain.UploadFailureReason
import com.canbagi.app.domain.UploadTrigger
import com.canbagi.app.domain.VerifiedOutboxSyncer
import com.canbagi.app.domain.VictimSosController
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.app.domain.VolunteerCapturePipeline
import com.canbagi.app.domain.safeDispatchToExecutor
import com.canbagi.app.platform.AndroidBatterySource
import com.canbagi.app.platform.AndroidBleAdvertiser
import com.canbagi.app.platform.AndroidBleScanner
import com.canbagi.app.platform.AndroidBluetoothStateMonitor
import com.canbagi.app.platform.AndroidCarrierBeaconTransport
import com.canbagi.app.platform.AndroidConnectivityMonitor
import com.canbagi.app.platform.AndroidEmergencyDialer
import com.canbagi.app.platform.AndroidEmergencySmsLauncher
import com.canbagi.app.platform.AndroidExitDiagnostics
import com.canbagi.app.platform.AndroidGattClientTransport
import com.canbagi.app.platform.AndroidGattServerTransport
import com.canbagi.app.platform.AndroidKeystoreHmacStore
import com.canbagi.app.platform.AndroidLocationManagerGateway
import com.canbagi.app.platform.AndroidLocationSource
import com.canbagi.app.platform.AndroidRelayGattClientTransport
import com.canbagi.app.platform.AndroidSosWhistlePlayer
import com.canbagi.app.platform.AndroidTorchController
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.app.platform.AppLocalStoreProvider
import com.canbagi.app.platform.DeviceRegistrationClient
import com.canbagi.app.platform.HmacKeyStore
import com.canbagi.app.platform.HttpUploadApi
import com.canbagi.app.platform.OutboxSyncWorker
import com.canbagi.app.platform.ProtectionModeService
import com.canbagi.app.platform.RegistrationResult
import com.canbagi.app.platform.ServerSettingsStore
import com.canbagi.app.platform.SystemClockImpl
import com.canbagi.app.spike.BleCapabilityCache
import com.canbagi.app.spike.BleCapabilityProbe
import com.canbagi.app.spike.BlePermissions
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.sync.SyncEngine
import com.canbagi.core.sync.SyncEngineConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Süreç-ömrü tekil BLE ve alan mantığı çalışma zamanı.
 * Yalnızca applicationContext tutar; Activity referansı veya ekran açık tutma bayrağı içermez.
 * ProtectionModeService (VOLUNTEER_LISTENING / SOS_BROADCAST) süreci canlı tutarken
 * MainActivity'nin Geri tuşuyla kapatılıp yeniden açılmasında 2./3. paralel BLE yığını oluşmasını önler.
 */
class AppProcessRuntime private constructor(val appCtx: Context) {

    val mainHandler = Handler(Looper.getMainLooper())
    val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val bleCapabilityCache = BleCapabilityCache()
    val consentStore = SharedPrefsConsentStore(appCtx)
    val sosUiStateStore = SharedPrefsSosUiStateStore(appCtx)
    val sharedSignerProvider = AppCryptoProvider.createSignerProvider(appCtx)
    val txPowerPolicy = TxPowerOverridePolicy(isDebugBuild = BuildConfig.DEBUG)
    val localStore = AppLocalStoreProvider.get(appCtx)

    val smsLauncher = AndroidEmergencySmsLauncher(appCtx)
    val auxController = RescueBeaconAuxController(
        audioSink = AndroidSosWhistlePlayer(),
        flashSink = AndroidTorchController(appCtx)
    )
    private val _auxStateFlow = MutableStateFlow(auxController.state)
    val auxStateFlow: StateFlow<RescueBeaconAuxState> = _auxStateFlow.asStateFlow()

    val batterySource = AndroidBatterySource(appCtx)
    val batteryLogThrottle = BatteryLogThrottle(minIntervalMs = 30_000L)
    val processDeathHintStore = ProcessDeathHintStore(File(appCtx.cacheDir, "session_reports/process_state.properties"))
    val previousProcessHint = processDeathHintStore.readPreviousHintAndMarkStarting(
        screenOn = true,
        inForeground = true,
        fgsActive = ProtectionModeService.state.value.isActive
    )
    val buildInfoLabel = "v${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA})"
    val lastExitInfoSummary: String = run {
        AndroidExitDiagnostics.installCrashHandler(appCtx.cacheDir)
        AndroidExitDiagnostics.readLastExitInfoSummary(appCtx)
    }
    val lastCrashSummary: String = AndroidExitDiagnostics.consumeLastCrashSummary(appCtx.cacheDir)
    val anchorEpochMs = System.currentTimeMillis()
    val anchorMonotonicMs = SystemClock.elapsedRealtime()
    val resolvedPrevProcessHintLine = ProcessDeathHintResolver.resolveEffectiveHint(previousProcessHint, lastExitInfoSummary)

    val sessionRecorder: SessionRecorder = run {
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
            if (ProcessSessionFlag.claimFirstProcessStart()) {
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

    val uploadDiagnostics = UploadDiagnosticsCoordinator(SystemClockImpl(), sessionRecorder)
    val reconnectLatencyTracker = ReconnectUploadLatencyTracker(SystemClockImpl(), targetMaxDelayMs = 15_000L)
    val powerRuntimeController = PowerRuntimeController(SystemClockImpl(), sessionRecorder)
    val followEstimatorRepo = FollowEstimatorRepository(SystemClockImpl(), ttlMs = 60_000L)
    val onboardingFlowTracker = OnboardingFlowTracker(
        SystemClockImpl(),
        sessionRecorder,
        persistenceFile = File(appCtx.cacheDir, "session_reports/onboarding_steps.txt")
    ).also { tracker ->
        if (consentStore.load().accepted) tracker.markConsentAccepted()
        if (BlePermissions.missingPermissions(appCtx).isEmpty()) tracker.markPermissionsGranted()
        if (isBluetoothEnabledLive()) tracker.markBluetoothEnabled()
    }

    private val initialCapabilities = bleCapabilityCache.merge(BleCapabilityProbe.probe(appCtx))

    val bleAdvertiser = AndroidBleAdvertiser(appCtx, sessionRecorder = sessionRecorder).apply {
        configuredTxPower = txPowerPolicy.effectiveSosTxPower()
    }
    val sharedGattServer = AndroidGattServerTransport(appCtx, sessionRecorder = sessionRecorder)

    val connectivityMonitor = AndroidConnectivityMonitor(appCtx) { online ->
        sessionRecorder.record(SystemClock.elapsedRealtime(), SessionEventType.NETWORK_STATE, "online" to online)
    }
    val rawMetricsTracker = RawRadioMetricsTracker(
        clock = SystemClockImpl(),
        persistenceFile = File(appCtx.cacheDir, "session_reports/raw_radio_metrics.properties")
    )
    private val firstCarrierSeenMsByPeer = ConcurrentHashMap<String, Long>()
    val directUploadBackoff = DirectUploadBackoff(baseMs = 10_000L, capMs = 300_000L)
    private val autoSyncInFlight = AtomicBoolean(false)

    val multiHopEnabled: Boolean = BuildConfig.DEBUG && BuildConfig.MULTI_HOP_ENABLED
    private val _relayEnabledFlow = MutableStateFlow(BuildConfig.DEBUG)
    val relayEnabledFlow: StateFlow<Boolean> = _relayEnabledFlow.asStateFlow()

    private val _carrierStateFlow = MutableStateFlow(CarrierBeaconState())
    val carrierStateFlow: StateFlow<CarrierBeaconState> = _carrierStateFlow.asStateFlow()

    private val _experimentStateFlow = MutableStateFlow(ExperimentRunState())
    val experimentStateFlow: StateFlow<ExperimentRunState> = _experimentStateFlow.asStateFlow()

    private val _advExperimentStateFlow = MutableStateFlow(AdvExperimentState())
    val advExperimentStateFlow: StateFlow<AdvExperimentState> = _advExperimentStateFlow.asStateFlow()

    private val initialServerUrl = ServerSettingsStore.getServerUrl(appCtx)
    private val _serverUrlFlow = MutableStateFlow(initialServerUrl)
    val serverUrlFlow: StateFlow<String> = _serverUrlFlow.asStateFlow()

    private val _serverReachabilityFlow = MutableStateFlow(
        if (initialServerUrl.isBlank()) ServerReachability.NOT_CONFIGURED else ServerReachability.UNREACHABLE
    )
    val serverReachabilityFlow: StateFlow<ServerReachability> = _serverReachabilityFlow.asStateFlow()

    private val _serverStatusLabelFlow = MutableStateFlow(
        if (initialServerUrl.isBlank()) "sunucu: ayarlı değil" else "sunucu: bekleniyor"
    )
    val serverStatusLabelFlow: StateFlow<String> = _serverStatusLabelFlow.asStateFlow()

    private val _deviceRegLabelFlow = MutableStateFlow("cihaz: kayıtsız (yerel mod)")
    val deviceRegLabelFlow: StateFlow<String> = _deviceRegLabelFlow.asStateFlow()

    private val _demoErrorNoteFlow = MutableStateFlow<String?>(null)
    val demoErrorNoteFlow: StateFlow<String?> = _demoErrorNoteFlow.asStateFlow()

    private val _healthCheckNoteFlow = MutableStateFlow<String?>(null)
    val healthCheckNoteFlow: StateFlow<String?> = _healthCheckNoteFlow.asStateFlow()

    private val _lastUploadDiagLineFlow = MutableStateFlow("Son yükleme: henüz yapılmadı")
    val lastUploadDiagLineFlow: StateFlow<String> = _lastUploadDiagLineFlow.asStateFlow()

    private val startedActivityCount = AtomicInteger(0)
    val isAppInForeground: Boolean get() = startedActivityCount.get() > 0

    private val _victimUiStateFlow: MutableStateFlow<VictimSosUiState>
    val victimUiStateFlow: StateFlow<VictimSosUiState>

    val victimController: VictimSosController = VictimSosController(
        deviceKey = AppCryptoProvider.loadDeviceKey(appCtx),
        signerProvider = sharedSignerProvider,
        advertiser = bleAdvertiser,
        gattServer = sharedGattServer,
        locationSource = AndroidLocationSource(AndroidLocationManagerGateway(appCtx)),
        clock = SystemClockImpl(),
        emergencyDialer = AndroidEmergencyDialer(appCtx),
        hardwareProfile = BleHardwareProfile(
            multiAdvSupported = initialCapabilities.isMultipleAdvertisementSupported == true,
            extendedAdvSupported = initialCapabilities.isLeExtendedAdvertisingSupported == true,
            codedPhySupported = initialCapabilities.isLeCodedPhySupported == true,
            maxAdvDataLen = initialCapabilities.leMaximumAdvertisingDataLength ?: 31
        ),
        isTestBuild = AppCryptoProvider.isTestBuild,
        consentProvider = { consentStore.load().accepted },
        sessionRecorder = sessionRecorder,
        deviceKeyProvider = { AppCryptoProvider.loadDeviceKey(appCtx) },
        onFullPacketEmitted = { msgIdHex, seq, kisaIdHex, ageMin, batPct, isTombstone, encoded ->
            onOwnFullPacketEmitted(msgIdHex, seq, kisaIdHex, ageMin, batPct, isTombstone, encoded)
        },
        sosTxPowerCodeProvider = { txPowerPolicy.effectiveSosTxPower().reportCode },
        carrierTxPowerCodeProvider = { txPowerPolicy.effectiveCarrierTxPower().reportCode }
    ).also { ctrl ->
        val snap = batterySource.current()
        ctrl.updateBattery(snap.percent, snap.isCharging)
    }

    init {
        val saved = sosUiStateStore.load()
        victimController.selectPeopleCount(saved.peopleCount)
        val restoredActiveButStopped =
            (saved.sosState == SosState.ACTIVE || saved.sosState == SosState.PENDING_SEND) &&
                !bleAdvertiser.isAdvertising()
        val initialVictimUi = victimController.uiState.copy(
            sosState = saved.sosState,
            peopleCount = saved.peopleCount,
            protectionModeActive = if (restoredActiveButStopped) false else saved.protectionModeActive,
            statusNote = saved.statusNote,
            locationStatusNote = saved.locationStatusNote
        )
        _victimUiStateFlow = MutableStateFlow(initialVictimUi)
        victimUiStateFlow = _victimUiStateFlow.asStateFlow()
    }

    val syncEngine: SyncEngine = SyncEngine(
        localSigner = sharedSignerProvider.getSigner(),
        serverPublicKeyX509 = ServerSettingsStore.getServerPublicKeyX509(appCtx) ?: ByteArray(0),
        store = localStore,
        config = SyncEngineConfig(
            multiHopEnabled = multiHopEnabled,
            ttlHop = if (multiHopEnabled) 3 else 1,
            maxTransferRecords = 5,
            maxTransferBytes = 4096
        ),
        canForwardMultiHop = {
            val st = victimUiStateFlow.value
            val pct = st.batteryPercent
            st.isCharging || (pct != null && pct > 20)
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

    val carrierBeaconController = CarrierBeaconController(
        transport = AndroidCarrierBeaconTransport(appCtx, sessionRecorder = sessionRecorder),
        clock = SystemClockImpl(),
        sessionRecorder = sessionRecorder,
        onStateChanged = { st -> _carrierStateFlow.value = st }
    ).apply {
        configuredTxPower = txPowerPolicy.effectiveCarrierTxPower()
    }

    val relayGattHandler = RelayGattSessionHandler(
        clock = SystemClockImpl(),
        onReadSummary = { syncEngine.buildSummaryVectorBytes(0) },
        onSummaryWrittenComputeTransfer = { peerSum ->
            val synthPeerId = MessageDigest.getInstance("SHA-256")
                .digest(("PEER:" + syncEngine.hashCode()).toByteArray(Charsets.UTF_8))
                .copyOfRange(0, 8)
            syncEngine.buildTransferFrameBytes(
                peerDeviceId = synthPeerId,
                peerSummaryBytes = peerSum,
                nowEpochSec = SystemClockImpl().epochSecondsHint()
            )
        },
        onSummaryWrittenComputeTransferForPeer = { peerSum, peerHash4 ->
            val peerId8 = MessageDigest.getInstance("SHA-256")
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
            mainHandler.post { evaluateCarrierBeacon() }
        }
    ).also { sharedGattServer.attachSyncHandler(it) }

    val gattClient = AndroidGattClientTransport(appCtx)

    val throttledBeaconLogger = ThrottledBeaconSummaryLogger(summaryIntervalMs = 1_000L) { tMs, kisaShort, avgRssi, rawCount ->
        sessionRecorder.record(
            tMs,
            SessionEventType.BEACON_CAPTURED,
            "kisa_id" to kisaShort,
            "rssi" to avgRssi,
            "ham_sayisi" to rawCount
        )
    }

    val uploadTrigger: UploadTrigger = UploadTrigger(
        isProtectionServiceRunning = { ProtectionModeService.state.value.isActive || isAppInForeground },
        isInternetAvailable = {
            connectivityMonitor.isInternetAvailable() ||
                (ServerSettingsStore.hasExplicitUserUrl(appCtx) &&
                    OfflineReconnectSyncCoordinator.isDebugLoopbackUrl(ServerSettingsStore.getServerUrl(appCtx), BuildConfig.DEBUG))
        },
        runDirectUpload = { onComplete ->
            runtimeScope.launch {
                val prev = _serverReachabilityFlow.value
                val url = ServerSettingsStore.getServerUrl(appCtx).trim()
                if (url.isNotBlank()) _serverReachabilityFlow.value = ServerReachability.UPLOADING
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
                        val api = createUploadApi(url)
                        val summary = withContext(Dispatchers.IO) {
                            val effConn = effectiveConnectivityMonitor(url, confirmedReachable = (_serverReachabilityFlow.value == ServerReachability.REACHABLE))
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
                        DirectUploadOutcomeRecorder.recordOutcome(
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
                        _serverReachabilityFlow.value = if (lastErr == null) ServerReachability.REACHABLE else ServerReachability.UNREACHABLE
                    } else {
                        _serverReachabilityFlow.value = if (url.isBlank()) ServerReachability.NOT_CONFIGURED else prev
                    }
                } finally {
                    onComplete()
                }
            }
        },
        enqueueWorkManagerFallback = { OutboxSyncWorker.enqueueWhenConnected(appCtx) }
    )

    val volunteerPipeline: VolunteerCapturePipeline = VolunteerCapturePipeline(
        observerSigner = sharedSignerProvider.getSigner(),
        store = localStore,
        gattClient = gattClient,
        clock = SystemClockImpl(),
        isTestBuild = AppCryptoProvider.isTestBuild,
        gattTimeoutMs = 10_000L,
        weakSignalGattTimeoutMs = 14_000L,
        weakSignalRssiThresholdDbm = -78,
        earlyRetryRssiGainDb = 8,
        sessionRecorder = sessionRecorder,
        rawMetricsTracker = rawMetricsTracker,
        dispatchGatt = { block ->
            safeDispatchToExecutor(ProcessBleExecutors.gattExecutor) { block() }
        },
        gattStartJitterMsProvider = { kotlin.random.Random.nextLong(50L, 350L) },
        scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
        onStoreUpdated = {
            nearbyRepo.onStoreChanged()
            uploadTrigger.triggerIfOnline()
            mainHandler.post { evaluateCarrierBeacon() }
        },
        onFullPacketResolved = { fullBytes, rec ->
            syncEngine.ingestDirectFullPacketUnverified(
                sourcePayload = fullBytes,
                batteryPercent = rec.batteryPercent,
                isTombstone = rec.isTombstone,
                nowMs = SystemClock.elapsedRealtime()
            )
            mainHandler.post { evaluateCarrierBeacon() }
        }
    )

    val relayScheduler: RelayScheduler = RelayScheduler(
        syncEngine = syncEngine,
        observerSigner = sharedSignerProvider.getSigner(),
        store = localStore,
        clientTransport = AndroidRelayGattClientTransport(appCtx),
        clock = SystemClockImpl(),
        isGattBusy = {
            volunteerPipeline.isGattInFlight() || relayGattHandler.hasActiveSession()
        },
        isFollowScreenOpen = { volunteerPipeline.isFollowScreenOpen },
        isRawFlowDense = { (rawMetricsTracker.recentMedianIntervalMs() ?: 1_000L) <= 5_000L },
        sessionRecorder = sessionRecorder,
        dispatchRelay = { block ->
            safeDispatchToExecutor(ProcessBleExecutors.relayExecutor) { block() }
        },
        onStoreUpdated = {
            mainHandler.post { onRelayStoreUpdated() }
        },
        allowUnverifiedSource = true,
        isTestBuild = AppCryptoProvider.isTestBuild
    )

    val bleScanner: AndroidBleScanner = AndroidBleScanner(
        appCtx,
        useInternalGuard = false,
        rawMetricsTracker = rawMetricsTracker,
        onRawScanObserved = { _ ->
            scanOrchestrator.onRawScanActivity()
        },
        onCompanyMatchedRawObserved = { rssi ->
            experimentRunner.onRawFrameObserved(rssi)
        },
        captureDispatcher = { r ->
            safeDispatchToExecutor(ProcessBleExecutors.captureExecutor) { r.run() }
        },
        onSyncCarrierDiscovered = { peerHash4, peerHandle ->
            if (_relayEnabledFlow.value) {
                val seenNow = SystemClock.elapsedRealtime()
                val firstSeenMs = firstCarrierSeenMsByPeer.putIfAbsent(peerHash4, seenNow) ?: seenNow
                relayScheduler.onCarrierDiscovered(peerHash4, peerHandle, firstSeenMs)
            }
        }
    )

    val nearbyRepo: com.canbagi.app.domain.NearbyCallsRepository = com.canbagi.app.domain.NearbyCallsRepository(
        store = localStore,
        postToMain = { block ->
            if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
        },
        rssiProvider = { kisaHex -> scanCoordinator.latestRssiSnapshot()[kisaHex] },
        rawMetricsTracker = rawMetricsTracker,
        clock = SystemClockImpl(),
        sessionRecorder = sessionRecorder
    )

    val scanCoordinator: ForegroundScanCoordinator = ForegroundScanCoordinator(
        scanner = bleScanner,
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
            scanOrchestrator.onRawScanActivity()
            if (!kisaIdHex.isNullOrBlank()) {
                throttledBeaconLogger.onDecodedBeacon(
                    SystemClock.elapsedRealtime(),
                    kisaIdHex,
                    frame.rssiDbm
                )
                if (!scanCoordinator.isFollowSubscribedTo(kisaIdHex)) {
                    followEstimatorRepo.recordBackgroundSampleIfTracked(
                        kisaIdHex = kisaIdHex,
                        rssiDbm = frame.rssiDbm,
                        nowMs = SystemClock.elapsedRealtime()
                    )
                }
            }
            volunteerPipeline.onBleFrame(frame)
        }
    )

    val scanOrchestrator: ScanOrchestrator = ScanOrchestrator(
        scanCoordinator = scanCoordinator,
        clock = SystemClockImpl(),
        sessionRecorder = sessionRecorder,
        onboardingFlowTracker = onboardingFlowTracker
    )

    val experimentRunner: ScanExperimentRunner = ScanExperimentRunner(
        scanner = bleScanner,
        clock = SystemClockImpl(),
        scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
        setGattSuspended = { suspended ->
            scanOrchestrator.isExperimentRunning = suspended
            volunteerPipeline.experimentGattSuspended = suspended
            if (suspended) gattClient.cancelAll()
        },
        sessionRecorder = sessionRecorder,
        onStateUpdated = { st -> _experimentStateFlow.value = st },
        onFinished = {
            mainHandler.post {
                scanCoordinator.stopAll()
                scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, currentScanPrereqs())
            }
        }
    )

    val advExperimentRunner: AdvertiseExperimentRunner = AdvertiseExperimentRunner(
        advertiser = bleAdvertiser.delegatingAdvertiser,
        clock = SystemClockImpl(),
        scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
        consentProvider = { consentStore.load().accepted },
        isRealSosActive = {
            val st = victimUiStateFlow.value.sosState
            st == SosState.ACTIVE || st == SosState.PENDING_SEND
        },
        pauseOwnScan = {
            scanOrchestrator.isExperimentRunning = true
            scanCoordinator.stopAll()
        },
        resumeOwnScan = {
            scanOrchestrator.isExperimentRunning = false
            scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.ON_RESUME, currentScanPrereqs())
        },
        sessionRecorder = sessionRecorder,
        onStateUpdated = { st -> _advExperimentStateFlow.value = st }
    )

    val btRecoveryManager: BluetoothStateRecoveryManager = BluetoothStateRecoveryManager(
        isProtectionActive = { victimUiStateFlow.value.protectionModeActive || ProtectionModeService.state.value.isActive },
        restartAdvertising = {
            val updated = victimController.restartBroadcastWithoutTombstone { delayMs, action ->
                mainHandler.postDelayed(action, delayMs)
            }
            updateVictimUiState(updated)
            powerRuntimeController.onSosBroadcastRestarted()
            updated.protectionModeActive
        },
        restartScanning = {
            val prereqs = currentScanPrereqs()
            if (prereqs.bluetoothEnabled) onboardingFlowTracker.markBluetoothEnabled()
            scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.BLUETOOTH_ON, prereqs).isGreenListening
        },
        scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
        onStateTransition = { _ ->
            if (isBluetoothEnabledLive()) onboardingFlowTracker.markBluetoothEnabled()
            scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.BLUETOOTH_ON, currentScanPrereqs())
            onSystemStateChangedCallback?.invoke()
        }
    )

    val btStateMonitor = AndroidBluetoothStateMonitor(appCtx, btRecoveryManager)

    @Volatile
    var onSystemStateChangedCallback: (() -> Unit)? = null

    private val locationReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            mainHandler.post {
                scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.LOCATION_ON, currentScanPrereqs())
                onSystemStateChangedCallback?.invoke()
            }
        }
    }

    private var unobserveBattery: (() -> Unit)? = null
    private var unobserveConnectivity: (() -> Unit)? = null

    init {
        unobserveBattery = batterySource.observe { snap ->
            updateVictimUiState(victimController.updateBattery(snap.percent, snap.isCharging))
            updateAuxState(auxController.onBatteryChanged(snap.percent, snap.isCharging))
            val nowMs = SystemClock.elapsedRealtime()
            val sosOn = isVictimSosActive()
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
            if (isVictimSosActive()) {
                evaluatePowerAndApplyAdv(pct, charging, true, tickMs)
                victimController.refreshActiveMiniBeaconIfNeeded(tickMs)
            }
        }
        unobserveConnectivity = connectivityMonitor.observeConnectivity { online ->
            if (online) {
                reconnectLatencyTracker.onNetworkBecameOnline(nearbyRepo.pendingUploadCount.value)
                mainHandler.post { runAutoReconnectSync() }
            }
        }
        btStateMonitor.register()
        runCatching {
            ContextCompat.registerReceiver(
                appCtx,
                locationReceiver,
                IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    fun updateVictimUiState(next: VictimSosUiState) {
        _victimUiStateFlow.value = next
        sosUiStateStore.save(next)
    }

    fun updateAuxState(next: RescueBeaconAuxState) {
        _auxStateFlow.value = next
    }

    fun setRelayEnabled(enabled: Boolean) {
        _relayEnabledFlow.value = enabled
        evaluateCarrierBeacon()
    }

    fun setServerUrlInput(url: String) {
        _serverUrlFlow.value = url
    }

    fun setServerNotConfigured() {
        _serverReachabilityFlow.value = ServerReachability.NOT_CONFIGURED
        _serverStatusLabelFlow.value = "sunucu: ayarlı değil"
    }

    fun setDemoErrorNote(note: String?) {
        _demoErrorNoteFlow.value = note
    }

    fun isVictimSosActive(): Boolean {
        val st = victimUiStateFlow.value.sosState
        return st == SosState.ACTIVE || st == SosState.PENDING_SEND
    }

    fun isBluetoothEnabledLive(): Boolean {
        val btMgr = appCtx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btMgr?.adapter?.isEnabled == true
    }

    fun isLocationEnabledLive(): Boolean {
        val locMgr = appCtx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locMgr?.isLocationEnabled == true
        } else {
            @Suppress("DEPRECATION")
            (locMgr?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                locMgr?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true)
        }
    }

    fun currentScanPrereqs(): ScanPrerequisites {
        val caps = bleCapabilityCache.merge(BleCapabilityProbe.probe(appCtx))
        return ScanPrerequisitesResolver.resolve(
            consentAccepted = consentStore.load().accepted,
            missingPermissions = BlePermissions.missingPermissions(appCtx),
            liveBluetoothEnabled = isBluetoothEnabledLive(),
            locationEnabled = isLocationEnabledLive(),
            locationRequiredForBle = Build.VERSION.SDK_INT < Build.VERSION_CODES.S,
            cachedCapabilitiesBtForReportOnly = caps.bluetoothEnabled
        )
    }

    fun evaluatePowerAndApplyAdv(percent: Int?, charging: Boolean, sosOn: Boolean, nowMs: Long) {
        val step = powerRuntimeController.evaluateStep(percent, charging, sosActive = sosOn, nowMs = nowMs)
        if (sosOn && step.advModeChanged) {
            victimController.applyAdvertiseModeDecision(step.advDecision, step.effectiveAdvIntervalMs)
        }
    }

    fun onActivityStarted(currentPrereqs: ScanPrerequisites) {
        val count = startedActivityCount.incrementAndGet()
        if (count == 1) {
            processDeathHintStore.updateState(true, true, ProtectionModeService.state.value.isActive)
            scanOrchestrator.evaluateAndEnsureScanning(ScanTrigger.APP_LAUNCH, currentPrereqs)
        }
    }

    fun onActivityStopped(changingConfigs: Boolean) {
        val remaining = startedActivityCount.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0 && !changingConfigs) {
            processDeathHintStore.updateState(false, false, ProtectionModeService.state.value.isActive)
            if (!_experimentStateFlow.value.isRunning && !_advExperimentStateFlow.value.isRunning && isBluetoothEnabledLive()) {
                scanCoordinator.onAppForegroundChanged(false)
            }
        }
    }

    fun stopIdleBleResourcesOnExit() {
        updateAuxState(auxController.stopAll())
        scanCoordinator.stopAll()
        gattClient.cancelAll()
        carrierBeaconController.stop("ON_DISPOSE")
    }

    private fun onOwnFullPacketEmitted(
        msgIdHex: String,
        seq: Int,
        kisaIdHex: String,
        ageMin: Int,
        batPct: Int?,
        isTombstone: Boolean,
        encoded: ByteArray
    ) {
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
        syncEngine.registerLocalEmissionMeta(
            sourcePayload = encoded,
            isTombstone = isTombstone,
            nowMs = nowMs
        )
        nearbyRepo.onStoreChanged()
        uploadTrigger.triggerIfOnline()
        if (isTombstone) {
            mainHandler.post { evaluateCarrierBeacon() }
        }
    }

    private fun onRelayStoreUpdated() {
        nearbyRepo.onStoreChanged()
        uploadTrigger.triggerIfOnline()
        evaluateCarrierBeacon()
    }

    fun evaluateCarrierBeacon() {
        val sosOnNow = isVictimSosActive()
        val caps = bleCapabilityCache.merge(BleCapabilityProbe.probe(appCtx))
        val consentAccepted = consentStore.load().accepted
        val btOn = isBluetoothEnabledLive()
        val relayOn = _relayEnabledFlow.value
        val batPct = victimUiStateFlow.value.batteryPercent
        val wantsCarrier = !sosOnNow &&
            relayOn &&
            consentAccepted &&
            btOn &&
            syncEngine.relayableRecordCount() > 0 &&
            (batPct ?: -1) >= 20 &&
            (caps.isMultipleAdvertisementSupported == true)
        if (wantsCarrier && !sharedGattServer.areServicesReady()) {
            carrierBeaconController.stop("WAITING_GATT_SERVICES")
            if (!sharedGattServer.isRunning()) {
                sharedGattServer.attachSyncHandler(relayGattHandler)
                sharedGattServer.startServer(
                    fullPacketProvider = { victimController.latestFullPacketBytes },
                    onServicesReady = { mainHandler.post { evaluateCarrierBeacon() } }
                )
            }
        } else {
            val next = carrierBeaconController.evaluate(
                relayableRecordCount = syncEngine.relayableRecordCount(),
                batteryPercent = batPct,
                relayEnabled = relayOn,
                consentAccepted = consentAccepted,
                bluetoothEnabled = btOn,
                activeSos = sosOnNow
            )
            if (!sosOnNow && !next.isActive && sharedGattServer.isRunning()) {
                sharedGattServer.stopServer()
            }
        }
    }

    private fun createUploadApi(url: String): HttpUploadApi = HttpUploadApi(
        baseUrl = url,
        allowInsecureHttpForTest = BuildConfig.DEBUG,
        onServerPublicKeyDiscovered = { pubX509 ->
            ServerSettingsStore.saveServerPublicKeyX509(appCtx, pubX509)
            syncEngine.updateServerPublicKey(pubX509)
        }
    )

    private fun effectiveConnectivityMonitor(url: String, confirmedReachable: Boolean = false): ConnectivityMonitor =
        object : ConnectivityMonitor {
            override fun isInternetAvailable(): Boolean =
                confirmedReachable ||
                    connectivityMonitor.isInternetAvailable() ||
                    (ServerSettingsStore.hasExplicitUserUrl(appCtx) &&
                        OfflineReconnectSyncCoordinator.isDebugLoopbackUrl(url, BuildConfig.DEBUG))

            override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit =
                connectivityMonitor.observeConnectivity(onChanged)
        }

    private fun registerDeviceBlocking(url: String): RegistrationResult = runCatching {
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

    private fun applyRegistrationResultUi(res: RegistrationResult) {
        when (res) {
            is RegistrationResult.Registered -> {
                _serverStatusLabelFlow.value = "sunucu: ulaşılıyor"
                _serverReachabilityFlow.value = ServerReachability.REACHABLE
                _deviceRegLabelFlow.value = "cihaz: kayıtlı (${res.deviceIdHex.take(6)}…)"
                _demoErrorNoteFlow.value = null
            }
            is RegistrationResult.RateLimited429 -> {
                _serverStatusLabelFlow.value = "sunucu: yoğun (429)"
                _serverReachabilityFlow.value = ServerReachability.REACHABLE
                _demoErrorNoteFlow.value = "Çok sık deneme yapıldı. Bir dakika bekleyin."
            }
            is RegistrationResult.NetworkError -> {
                _serverStatusLabelFlow.value = "sunucu: ulaşılamıyor"
                _serverReachabilityFlow.value = ServerReachability.UNREACHABLE
                _demoErrorNoteFlow.value = "Sunucuya ulaşılamadı; çağrınız telefonda saklanır."
            }
            is RegistrationResult.InvalidResponse -> {
                _serverStatusLabelFlow.value = "sunucu: geçersiz yanıt"
                _serverReachabilityFlow.value = ServerReachability.UNREACHABLE
                _demoErrorNoteFlow.value = res.detail
            }
        }
    }

    fun triggerOutboxSync() {
        if (!consentStore.load().accepted) return
        val url = _serverUrlFlow.value.trim()
        if (url.isBlank()) {
            _serverReachabilityFlow.value = ServerReachability.NOT_CONFIGURED
            sessionRecorder.record(
                SystemClock.elapsedRealtime(),
                SessionEventType.UPLOAD_ATTEMPT,
                "reason" to "manual",
                "pending" to nearbyRepo.pendingUploadCount.value,
                "result" to "NOT_CONFIGURED"
            )
            return
        }
        val api = createUploadApi(url)
        val outboxBefore = uploadDiagnostics.snapshotOutbox(localStore)
        val latency = reconnectLatencyTracker.onUploadStarted()
        uploadDiagnostics.recordUploadAttempt(
            trigger = "manual",
            pendingCount = outboxBefore.pendingCount,
            reconnectDelayMs = latency?.delayMs,
            exceeded15s = latency?.exceededTarget == true,
            slowReason = latency?.slowReason
        )
        runtimeScope.launch {
            _serverReachabilityFlow.value = ServerReachability.UPLOADING
            var lastErr: String? = null
            var regRes: RegistrationResult? = null
            var lastHttpCode: Int? = null
            var lastDurMs = 0L
            var failReason = UploadFailureReason.NONE
            val effConn = effectiveConnectivityMonitor(url, confirmedReachable = (_serverReachabilityFlow.value == ServerReachability.REACHABLE))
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
                _serverReachabilityFlow.value = ServerReachability.REACHABLE
                uploadDiagnostics.recordUploadResult(true, lastHttpCode, lastDurMs, UploadFailureReason.NONE, summary?.uploadedCount ?: 0, "Tamam")
                _lastUploadDiagLineFlow.value = "Son yükleme: Başarılı (${summary?.uploadedCount ?: 0} kayıt, HTTP ${lastHttpCode ?: 200}, ${lastDurMs} ms)"
                _demoErrorNoteFlow.value = null
            } else if (lastErr != null) {
                _serverReachabilityFlow.value = ServerReachability.UNREACHABLE
                uploadDiagnostics.recordUploadResult(false, lastHttpCode, lastDurMs, failReason, 0, lastErr)
                _lastUploadDiagLineFlow.value = "Son yükleme hatası: ${failReason.shortTr} (HTTP ${lastHttpCode ?: "-"}, ${lastDurMs} ms)"
                _demoErrorNoteFlow.value = lastErr
            } else {
                _serverReachabilityFlow.value = if (effConn.isInternetAvailable()) ServerReachability.REACHABLE else ServerReachability.UNREACHABLE
                _lastUploadDiagLineFlow.value = "Son yükleme: bekleyen kayıt yok (${lastDurMs} ms)"
            }
        }
    }

    fun triggerRegistration() {
        val url = _serverUrlFlow.value.trim()
        if (url.isBlank()) {
            setServerNotConfigured()
            return
        }
        runtimeScope.launch {
            if (!AppCryptoProvider.hasRegisteredDeviceKey(appCtx) && OfflineReconnectSyncCoordinator.hasPendingOwnSos(localStore)) {
                triggerOutboxSync()
                return@launch
            }
            val res = withContext(Dispatchers.IO) { registerDeviceBlocking(url) }
            applyRegistrationResultUi(res)
            if (res is RegistrationResult.Registered && nearbyRepo.pendingUploadCount.value > 0) {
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
        runtimeScope.launch {
            try {
                var regRes: RegistrationResult? = null
                var lastErr: String? = null
                val api = createUploadApi(url)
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
                    _serverReachabilityFlow.value = ServerReachability.REACHABLE
                    uploadDiagnostics.recordUploadResult(true, lastHttpCode, lastDurMs, UploadFailureReason.NONE, summary?.uploadedCount ?: 0, "Tamam")
                    _lastUploadDiagLineFlow.value = "Son yükleme: Başarılı (${summary?.uploadedCount ?: 0} kayıt, HTTP ${lastHttpCode ?: 200}, ${lastDurMs} ms)"
                    _demoErrorNoteFlow.value = null
                } else if (lastErr != null) {
                    _serverReachabilityFlow.value = ServerReachability.UNREACHABLE
                    uploadDiagnostics.recordUploadResult(false, lastHttpCode, lastDurMs, failReason, 0, lastErr)
                    _lastUploadDiagLineFlow.value = "Son yükleme hatası: ${failReason.shortTr} (HTTP ${lastHttpCode ?: "-"}, ${lastDurMs} ms)"
                    _demoErrorNoteFlow.value = lastErr
                }
            } finally {
                autoSyncInFlight.set(false)
            }
        }
    }

    fun triggerHealthCheck() {
        val url = _serverUrlFlow.value.trim()
        if (url.isBlank()) {
            _serverReachabilityFlow.value = ServerReachability.NOT_CONFIGURED
            _healthCheckNoteFlow.value = "Önce sunucu adresi girin."
            sessionRecorder.record(
                SystemClock.elapsedRealtime(),
                SessionEventType.SERVER_HEALTH_CHECK,
                "url_set" to false,
                "reachable" to false,
                "reason" to "NOT_CONFIGURED"
            )
            return
        }
        runtimeScope.launch {
            _healthCheckNoteFlow.value = "Bağlantı deneniyor…"
            val res = withContext(Dispatchers.IO) {
                HttpUploadApi.checkHealth(url, allowInsecureHttpForTest = BuildConfig.DEBUG)
            }
            _serverReachabilityFlow.value = if (res.ok) ServerReachability.REACHABLE else ServerReachability.UNREACHABLE
            _healthCheckNoteFlow.value = res.message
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

    private fun shutdownForTestReplacement() {
        runCatching { unobserveBattery?.invoke() }
        unobserveBattery = null
        runCatching { unobserveConnectivity?.invoke() }
        unobserveConnectivity = null
        runCatching { btStateMonitor.unregister() }
        runCatching { appCtx.unregisterReceiver(locationReceiver) }
        ProtectionModeService.onServiceTickCallback = null
        onSystemStateChangedCallback = null
        runCatching { stopIdleBleResourcesOnExit() }
        runCatching { runtimeScope.cancel() }
    }

    companion object {
        @Volatile
        private var instance: AppProcessRuntime? = null

        fun getOrCreate(context: Context): AppProcessRuntime {
            val app = context.applicationContext
            val existing = instance
            if (existing != null && existing.appCtx === app) return existing
            return synchronized(this) {
                val cur = instance
                if (cur != null && cur.appCtx === app) {
                    cur
                } else {
                    cur?.shutdownForTestReplacement()
                    AppProcessRuntime(app).also { instance = it }
                }
            }
        }

        fun resetForTest() {
            synchronized(this) {
                instance?.shutdownForTestReplacement()
                instance = null
            }
        }
    }
}
