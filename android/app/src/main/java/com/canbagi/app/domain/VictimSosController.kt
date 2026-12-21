package com.canbagi.app.domain

import com.canbagi.core.MessageStore
import com.canbagi.core.PowerStateMachine
import com.canbagi.core.PowerTier
import com.canbagi.core.SosLifecycle
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import com.canbagi.protocol.SeqWrapHelper
import java.security.SecureRandom

data class BroadcastLiveness(
    val hasEverBroadcast: Boolean,
    val secondsSinceLastSuccess: Long?,
    val isStalled: Boolean,
    val elapsedBroadcastMinutes: Int = 0
)

enum class PriorityBannerKind {
    NONE,
    NO_CONSENT,
    BLUETOOTH_OFF,
    MISSING_PERMISSIONS,
    LOCATION_OFF,
    OTA_RECHECK_BATTERY,
    BATTERY_OPT_DISABLED,
    NOTIFICATION_PERMISSION_MISSING
}

data class PriorityWarningBanner(
    val kind: PriorityBannerKind,
    val message: String,
    val actionLabel: String,
    val isBlocking: Boolean = true
)

/**
 * Faz 9.3 + Faz 9.5 G4/G5 — Ana ekranda aynı anda EN FAZLA 1 uyarı bandı seçer.
 * Öncelik sırası: rıza > Bluetooth > izinler > konum servisi > OTA pil kontrolü > pil ayarı kapalı > bildirim izni yok.
 * Engelleyici olmayan uyarılar (pil ayarı, OTA, bildirim izni) SOS'u ENGELLEMEZ.
 */
object WarningBannerSelector {
    fun select(
        consentAccepted: Boolean,
        consentAttemptedWithoutConsent: Boolean,
        bluetoothEnabled: Boolean,
        missingPermissions: List<String>,
        locationEnabled: Boolean,
        locationRequiredForBle: Boolean,
        ignoringBatteryOptimizations: Boolean = true,
        hasNotificationPermission: Boolean = true,
        otaOrAppUpdated: Boolean = false
    ): PriorityWarningBanner? {
        if (!consentAccepted) {
            val msg = if (consentAttemptedWithoutConsent) {
                "Çağrı için önce izin vermelisiniz. Şimdilik yalnızca 112'yi arayabilirsiniz."
            } else {
                "Çağrı için önce izin vermelisiniz."
            }
            return PriorityWarningBanner(PriorityBannerKind.NO_CONSENT, msg, "İzin Ver", isBlocking = true)
        }
        if (!bluetoothEnabled) {
            return PriorityWarningBanner(
                PriorityBannerKind.BLUETOOTH_OFF,
                "Bluetooth kapalı. Çağrı duyulamaz.",
                "Bluetooth'u Aç",
                isBlocking = true
            )
        }
        if (missingPermissions.isNotEmpty()) {
            val missingLoc = missingPermissions.any { it.endsWith("ACCESS_FINE_LOCATION") }
            val msg = if (missingLoc) {
                "Tarama için konum izni gerekli"
            } else {
                "İzinler eksik. Çağrı başlatılamaz."
            }
            return PriorityWarningBanner(
                PriorityBannerKind.MISSING_PERMISSIONS,
                msg,
                "İzinleri Ver",
                isBlocking = true
            )
        }
        if (locationRequiredForBle && !locationEnabled) {
            return PriorityWarningBanner(
                PriorityBannerKind.LOCATION_OFF,
                "Konum kapalı. Çevredeki çağrılar duyulamaz.",
                "Konumu Aç",
                isBlocking = true
            )
        }
        if (otaOrAppUpdated) {
            return PriorityWarningBanner(
                PriorityBannerKind.OTA_RECHECK_BATTERY,
                "Telefon güncellendi. Pil ayarlarını yeniden kontrol edin.",
                "Pil Ayarları",
                isBlocking = false
            )
        }
        if (!ignoringBatteryOptimizations) {
            return PriorityWarningBanner(
                PriorityBannerKind.BATTERY_OPT_DISABLED,
                "Pil kısıtlaması açık. Çağrı arka planda durabilir.",
                "Pil Ayarları",
                isBlocking = false
            )
        }
        if (!hasNotificationPermission) {
            return PriorityWarningBanner(
                PriorityBannerKind.NOTIFICATION_PERMISSION_MISSING,
                "Bildirim izni kapalı. Çağrı durumu ekranda görünmeyebilir.",
                "Bildirim İzni",
                isBlocking = false
            )
        }
        return null
    }
}

data class VictimSosUiState(
    val sosState: SosState = SosState.IDLE,
    val peopleCount: Int = 1,
    val triageTags: Set<TriageTag> = emptySet(),
    val batteryPercent: Int? = null,
    val isCharging: Boolean = false,
    val powerTier: PowerTier = PowerTier.TIER_HIGH_50_PLUS,
    val isLowBatteryThrottled: Boolean = false,
    val protectionModeActive: Boolean = false,
    val advertisingMode: AdvertisingTransportMode = AdvertisingTransportMode.LEGACY_1M_ONLY,
    val dialerOpenedCount: Int = 0,
    val statusNote: String = "Hazır",
    val hasLocation: Boolean = false,
    val isLocationStale: Boolean = false,
    val isLocationFetching: Boolean = false,
    val isMockLocation: Boolean = false,
    val locationAccuracyMeters: Int? = null,
    val locationAgeSeconds: Int? = null,
    val locationStatusNote: String = "",
    val lastKnownLatitude: Double? = null,
    val lastKnownLongitude: Double? = null,
    val sosStartedMonotonicMs: Long? = null,
    val lastBroadcastMonotonicMs: Long? = null,
    val broadcastStalled: Boolean = false,
    val consentBlockedAttempt: Boolean = false
)

/**
 * Afetzede SOS ve 112 paralel orkestratörü (B3/B4 — Android bağımsız, birim testle kanıtlanır).
 * ADR-002: 112 düğmesi yalnızca ACTION_DIAL açar; BLE yayını 112'den BAĞIMSIZ ve PARALEL çalışır.
 */
class VictimSosController(
    private val deviceKey: ByteArray,
    private val signerProvider: SignerProvider,
    private val advertiser: BleAdvertiser,
    private val gattServer: GattServerTransport,
    private val locationSource: LocationSource,
    private val clock: Clock,
    private val emergencyDialer: EmergencyDialer,
    private val hardwareProfile: BleHardwareProfile,
    private val isTestBuild: Boolean = true,
    private val privacyMode: LocationPrivacyMode = LocationPrivacyMode.PRECISE_PLAIN,
    private val powerStateMachine: PowerStateMachine = PowerStateMachine(),
    private val consentProvider: () -> Boolean = { true },
    private val accuracyConfig: LocationAccuracyConfig = LocationAccuracyConfig(),
    private val sessionRecorder: SessionRecorder? = null,
    private val reuseMessageIdWindowMs: Long = 30L * 60_000L,
    private val deviceKeyProvider: () -> ByteArray = { deviceKey },
    private val onFullPacketEmitted: (
        messageIdHex: String,
        seq: Int,
        kisaIdHex: String,
        ageMinutes: Int,
        batteryPercent: Int?,
        isTombstone: Boolean,
        encodedBytes: ByteArray
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    private val sosTxPowerCodeProvider: () -> String = { "HIGH" },
    private val carrierTxPowerCodeProvider: () -> String = { "MEDIUM" }
) {
    private val random = SecureRandom()
    private val lifecycle = SosLifecycle(
        deviceKey = deviceKey,
        signer = signerProvider.getSigner(),
        isTestBuild = isTestBuild,
        privacyMode = privacyMode,
        monotonicMsProvider = { clock.monotonicMs() },
        epochSecHintProvider = { clock.epochSecondsHint() },
        deviceKeyProvider = deviceKeyProvider
    )

    var latestFullPacketBytes: ByteArray? = null
        private set
    var lastTombstoneBytes: ByteArray? = null
        private set
    var uiState: VictimSosUiState = VictimSosUiState()
        private set
    var freshFixRequestCount: Int = 0
        private set

    val currentSeq: Int get() = lifecycle.currentSeq

    private var activeLocation: LocationSnapshot? = null
    private var sosStartedMs: Long = 0L
    private var lastLocationPacketUpdateMs: Long = 0L
    private var latestMiniBytes: ByteArray? = null
    private var lastMiniAgeMinutes: Int = 0
    private var lastMiniBatteryStep: Int? = null
    private var lastEffectiveAccMeters: Int? = null
    private var lastCancelledMessageId: ByteArray? = null
    private var lastCancelledSeq: Int = 0
    private var lastCancelledMonotonicMs: Long? = null
    private var everStartedInSession: Boolean = false
    private var advSessionOpen: Boolean = false
    var isCharging: Boolean = false
        private set
    var currentAdvModeDecision: AdvertiseModeDecision = AdvertiseModeDecision(BleAdvPowerMode.LOW_LATENCY, "fast_discovery")
        private set
    val advModeConfig: AdvertiseModePolicyConfig = AdvertiseModePolicyConfig()

    fun selectPeopleCount(count: Int): VictimSosUiState {
        uiState = uiState.copy(peopleCount = count.coerceIn(1, 14))
        return uiState
    }

    fun toggleTriageTag(tag: TriageTag): VictimSosUiState {
        val next = if (tag in uiState.triageTags) {
            uiState.triageTags - tag
        } else {
            uiState.triageTags + tag
        }
        uiState = uiState.copy(triageTags = next)
        return uiState
    }

    fun updateBattery(percent: Int?, isCharging: Boolean = false): VictimSosUiState {
        this.isCharging = isCharging
        if (percent == null) {
            val profile = if (isCharging) powerStateMachine.updateBattery(100, isCharging = true) else powerStateMachine.currentProfile()
            uiState = uiState.copy(
                batteryPercent = null,
                isCharging = isCharging,
                powerTier = profile.tier,
                isLowBatteryThrottled = !isCharging && profile.tier.rank <= PowerTier.TIER_VERY_LOW_5_15.rank
            )
            return uiState
        }
        val pct = percent.coerceIn(0, 100)
        val profile = powerStateMachine.updateBattery(pct, isCharging = isCharging)
        val lowThrottled = !isCharging && profile.tier.rank <= PowerTier.TIER_VERY_LOW_5_15.rank
        uiState = uiState.copy(
            batteryPercent = pct,
            isCharging = isCharging,
            powerTier = profile.tier,
            isLowBatteryThrottled = lowThrottled
        )
        if (uiState.protectionModeActive && !profile.gattServerEnabled && gattServer.isRunning()) {
            gattServer.stopServer()
        }
        return uiState
    }

    /**
     * Faz 12.1 G2(a): Yayın canlılığı ZAMANA DAYALI değildir (Android callback başlangıçta bir kez gelir).
     * Yalnızca doğrulanabilir işaretlerle durmuş sayılır: Bluetooth kapandı, onStartFailure, geri çağrı durması,
     * advertiser durması veya Koruma Modu servisinin ölmesi.
     */
    fun evaluateBroadcastLiveness(
        nowMs: Long,
        protectionServiceRunning: Boolean = true,
        bluetoothEnabled: Boolean = true
    ): BroadcastLiveness {
        if (!uiState.protectionModeActive) {
            return BroadcastLiveness(hasEverBroadcast = false, secondsSinceLastSuccess = null, isStalled = false, elapsedBroadcastMinutes = 0)
        }
        val lastMs = advertiser.lastSuccessMonotonicMs() ?: uiState.lastBroadcastMonotonicMs
        val startMs = uiState.sosStartedMonotonicMs ?: sosStartedMs.takeIf { it > 0L } ?: lastMs ?: nowMs
        val elapsedMinutes = ((nowMs - startMs).coerceAtLeast(0L) / 60_000L).toInt()
        if (lastMs == null) {
            return BroadcastLiveness(hasEverBroadcast = false, secondsSinceLastSuccess = null, isStalled = true, elapsedBroadcastMinutes = elapsedMinutes)
        }
        val elapsedMs = (nowMs - lastMs).coerceAtLeast(0L)
        val watchdog = ProtectionWatchdog.evaluate(protectionDesired = true, serviceRunning = protectionServiceRunning)
        val advFailure = advertiser.lastFailureCode() != null || advertiser.isStoppedByCallback()
        val stalled = !bluetoothEnabled || !advertiser.isAdvertising() || advFailure || watchdog.stoppedUnexpectedly
        return BroadcastLiveness(
            hasEverBroadcast = true,
            secondsSinceLastSuccess = elapsedMs / 1_000L,
            isStalled = stalled,
            elapsedBroadcastMinutes = elapsedMinutes
        )
    }

    /**
     * Faz 12.1 G2(c)(d): İmzalı CANCEL/tombstone ÜRETMEDEN ve seq ARTIRMADAN yalnızca BLE yayınını yeniden başlatır.
     * Aktif GATT bağlantısı varsa en çok 8 sn erteler ve GATT sunucusunu gereksiz kapatmaz.
     */
    fun restartBroadcastWithoutTombstone(
        scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit = { _, a -> a() }
    ): VictimSosUiState {
        if (lifecycle.state != SosState.ACTIVE && lifecycle.state != SosState.PENDING_SEND) {
            return uiState
        }
        val mini = latestMiniBytes ?: return uiState
        val full = latestFullPacketBytes ?: return uiState

        fun performRestart() {
            if (lifecycle.state != SosState.ACTIVE && lifecycle.state != SosState.PENDING_SEND) {
                return
            }
            val nowMs = clock.monotonicMs()
            val mode = AdvertisingStrategySelector.select(hardwareProfile)
            val profile = powerStateMachine.updateBattery(uiState.batteryPercent ?: 50, isCharging = uiState.isCharging)
            val elapsedMs = (nowMs - sosStartedMs).coerceAtLeast(0L)
            val intervalMs = if (profile.tier.rank <= PowerTier.TIER_LOW_15_30.rank && elapsedMs >= advModeConfig.fastDiscoveryDurationMs && !isCharging) {
                profile.advIntervalMs
            } else {
                currentAdvModeDecision.mode.approxIntervalMs
            }
            if (profile.gattServerEnabled && !gattServer.isRunning()) {
                gattServer.startServer { latestFullPacketBytes }
            }
            val advStarted = advertiser.startAdvertising(
                miniBeaconBytes = mini,
                fullPacketBytes = full,
                intervalMs = intervalMs,
                mode = mode
            )
            if (advStarted) {
                recordAdvStartIfNeeded(nowMs, intervalMs)
            }
            val msgHex = lifecycle.activeMessageId?.take(3)?.joinToString("") { "%02x".format(it) } ?: "none"
            sessionRecorder?.record(
                nowMs,
                SessionEventType.SOS_LIFECYCLE,
                "action" to "restart_broadcast",
                "msg_id" to msgHex,
                "seq" to lifecycle.currentSeq
            )
            uiState = uiState.copy(
                protectionModeActive = advStarted,
                statusNote = if (advStarted) "Çağrınız yayında" else "Yayın başlatılamadı; Bluetooth'u kontrol edin",
                lastBroadcastMonotonicMs = if (advStarted) (advertiser.lastSuccessMonotonicMs() ?: nowMs) else uiState.lastBroadcastMonotonicMs,
                broadcastStalled = !advStarted
            )
        }

        if (!gattServer.hasActiveConnections()) {
            performRestart()
            return uiState
        }

        val deadlineMs = clock.monotonicMs() + 8_000L
        fun checkAndRestart() {
            if (lifecycle.state != SosState.ACTIVE && lifecycle.state != SosState.PENDING_SEND) {
                return
            }
            if (!gattServer.hasActiveConnections() || clock.monotonicMs() >= deadlineMs) {
                performRestart()
            } else {
                scheduleDelayed(500L) { checkAndRestart() }
            }
        }
        scheduleDelayed(500L) { checkAndRestart() }
        return uiState
    }

    /**
     * Faz 12.1 G3: PowerRuntimeController'dan gelen tekil mod kararını reklamcıya uygular (ADV_MODE_CHANGE loglamaz).
     */
    fun applyAdvertiseModeDecision(decision: AdvertiseModeDecision, effectiveIntervalMs: Long = decision.mode.approxIntervalMs) {
        if (!uiState.protectionModeActive) return
        val full = latestFullPacketBytes ?: return
        val mini = rebuildMiniBeaconBytes(clock.monotonicMs()) ?: latestMiniBytes ?: return
        latestMiniBytes = mini
        currentAdvModeDecision = decision
        val mode = AdvertisingStrategySelector.select(hardwareProfile)
        advertiser.startAdvertising(
            miniBeaconBytes = mini,
            fullPacketBytes = full,
            intervalMs = effectiveIntervalMs,
            mode = mode
        )
    }

    /**
     * Donanım duplicate-filter önbelleğini kırmak ve yayınlanan age_min/pil değerlerini canlı tutmak için
     * aktif SOS sırasında seq artırmadan veya tombstone üretmeden mini-beacon baytlarını yeniler.
     */
    fun refreshActiveMiniBeaconIfNeeded(nowMs: Long = clock.monotonicMs()): Boolean {
        if (!uiState.protectionModeActive) return false
        if (lifecycle.state != SosState.ACTIVE && lifecycle.state != SosState.PENDING_SEND) return false
        val full = latestFullPacketBytes ?: return false
        val ageMin = SeqWrapHelper.saturateAgeMinutes(((nowMs - sosStartedMs).coerceAtLeast(0L)) / 60_000L)
        val batteryStep = uiState.batteryPercent?.let {
            kotlin.math.round(it / com.canbagi.protocol.ProtocolConstants.MINI_BATTERY_STEP_PERCENT.toDouble())
                .toInt()
                .coerceIn(0, com.canbagi.protocol.ProtocolConstants.MINI_BATTERY_STEP_MAX)
        }
        if (ageMin == lastMiniAgeMinutes && batteryStep == lastMiniBatteryStep) return false
        val mini = rebuildMiniBeaconBytes(nowMs) ?: return false
        latestMiniBytes = mini
        val profile = powerStateMachine.updateBattery(uiState.batteryPercent ?: 50, isCharging = uiState.isCharging)
        val elapsedMs = (nowMs - sosStartedMs).coerceAtLeast(0L)
        val intervalMs = if (profile.tier.rank <= PowerTier.TIER_LOW_15_30.rank && elapsedMs >= advModeConfig.fastDiscoveryDurationMs && !isCharging) {
            profile.advIntervalMs
        } else {
            currentAdvModeDecision.mode.approxIntervalMs
        }
        val mode = AdvertisingStrategySelector.select(hardwareProfile)
        return advertiser.startAdvertising(
            miniBeaconBytes = mini,
            fullPacketBytes = full,
            intervalMs = intervalMs,
            mode = mode
        )
    }

    private fun rebuildMiniBeaconBytes(nowMs: Long): ByteArray? {
        val mid = lifecycle.activeMessageId ?: return null
        val key = deviceKeyProvider()
        val kisaId = KisaIdDeriver.derive(key, mid)
        val ageMin = SeqWrapHelper.saturateAgeMinutes(((nowMs - sosStartedMs).coerceAtLeast(0L)) / 60_000L)
        val miniBeacon = MiniBeacon(
            isTest = isTestBuild,
            peopleCount = uiState.peopleCount,
            batteryPercent = uiState.batteryPercent,
            accuracyMeters = lastEffectiveAccMeters,
            kisaId = kisaId,
            seq = lifecycle.currentSeq,
            ageMinutes = ageMin,
            location = activeLocation?.point,
            fullPacketAvailable = true
        )
        lastMiniAgeMinutes = ageMin
        lastMiniBatteryStep = uiState.batteryPercent?.let {
            kotlin.math.round(it / com.canbagi.protocol.ProtocolConstants.MINI_BATTERY_STEP_PERCENT.toDouble())
                .toInt()
                .coerceIn(0, com.canbagi.protocol.ProtocolConstants.MINI_BATTERY_STEP_MAX)
        }
        return MiniBeaconCodec.encode(miniBeacon, key, privacyMode)
    }

    /**
     * SOS çağrısını başlatır ve BLE yayınını 112'den bağımsız olarak hemen açar.
     * Faz 9 B / 9.3 G4: Açık rıza verilmeden SOS yayını BAŞLATILMAZ (yalnızca 112 düğmesi çalışır).
     * Faz 9.3 G5: Aktif çağrı varken ikinci SOS başlatılamaz.
     */
    fun triggerSos(onUiUpdated: (VictimSosUiState) -> Unit = {}): VictimSosUiState {
        if (!consentProvider()) {
            uiState = uiState.copy(
                protectionModeActive = false,
                consentBlockedAttempt = true,
                statusNote = "Çağrı için önce izin vermelisiniz. Şimdilik yalnızca 112'yi arayabilirsiniz."
            )
            return uiState
        }
        if (lifecycle.state == SosState.ACTIVE || lifecycle.state == SosState.PENDING_SEND) {
            return uiState
        }
        val nowMs = clock.monotonicMs()
        sosStartedMs = nowMs
        lastLocationPacketUpdateMs = nowMs

        val hasPerm = locationSource.hasLocationPermission()
        val locServiceOn = locationSource.isLocationServiceEnabled()
        val rawLoc = if (hasPerm && locServiceOn) locationSource.lastKnownLocation() else null
        // Faz 9.1 G4 / 9.2 G1: (0.0, 0.0), NaN ve aralık dışı değerler reddedilir; konumsuz SOS YAYINLANIR.
        val loc = sanitizeLocation(rawLoc)
        activeLocation = loc

        val fixAgeSec = loc?.let { LocationAccuracyExpander.effectiveAgeSeconds(it.fixAgeSeconds, it.isLastKnown, accuracyConfig) }
        val effectiveAcc = loc?.let {
            LocationAccuracyExpander.effectiveAccuracyMeters(it.accuracyMeters, it.fixAgeSeconds, it.isLastKnown, accuracyConfig)
        }
        val staleLocation = loc != null && fixAgeSec != null && fixAgeSec > STALE_LOCATION_THRESHOLD_SEC
        val needsFreshFix = hasPerm && locServiceOn && (loc == null || fixAgeSec == null || fixAgeSec > FRESH_FIX_THRESHOLD_SEC)

        val locNote = buildLocationNote(hasPerm, locServiceOn, loc, effectiveAcc, fixAgeSec, staleLocation, needsFreshFix)

        // Faz 12 G8(a): İptal sonrası 30 dk içinde yeniden başlatmada AYNI message_id + seq+1;
        // "Güvendeyim" sonrası veya 30 dk aşımında YENİ message_id (seq=0).
        // G8(b) Kısıtı: Protokol baytları değişmez; alıcılar durmuş çağrıyı 2 dk sonra Duyulmuyor görür.
        val savedMsgId = lastCancelledMessageId
        val cancelledAt = lastCancelledMonotonicMs
        val canReuseSameId = savedMsgId != null && cancelledAt != null && (nowMs - cancelledAt) <= reuseMessageIdWindowMs
        val msgId: ByteArray
        val initialSeq: Int
        val lifecycleAction: String
        if (canReuseSameId) {
            msgId = savedMsgId!!.copyOf()
            initialSeq = SeqWrapHelper.nextSeq(lastCancelledSeq)
            lifecycleAction = "restart_same_id"
        } else {
            msgId = ByteArray(16).also { random.nextBytes(it) }
            initialSeq = 0
            lifecycleAction = if (everStartedInSession) "restart_new_id" else "start"
        }
        everStartedInSession = true
        lastCancelledMessageId = null
        lastCancelledMonotonicMs = null

        val emission = lifecycle.startSos(
            messageId = msgId,
            peopleCount = uiState.peopleCount,
            batteryPercent = uiState.batteryPercent,
            location = loc?.point,
            accuracyMeters = effectiveAcc,
            note = TriageNoteCodec.encodeNote(uiState.triageTags, isTestBuild),
            initialSeq = initialSeq
        )
        sessionRecorder?.record(
            nowMs,
            SessionEventType.SOS_LIFECYCLE,
            "action" to lifecycleAction,
            "msg_id" to msgId.take(3).joinToString("") { "%02x".format(it) },
            "seq" to emission.packet.seq
        )
        latestFullPacketBytes = emission.encodedBytes
        notifyFullPacketEmitted(emission)

        val advStarted = startBroadcastForEmission(emission, effectiveAcc)

        val profile = powerStateMachine.updateBattery(uiState.batteryPercent ?: 50, isCharging = uiState.isCharging)
        uiState = uiState.copy(
            sosState = emission.state,
            powerTier = profile.tier,
            isLowBatteryThrottled = profile.tier.rank <= PowerTier.TIER_VERY_LOW_5_15.rank,
            protectionModeActive = advStarted,
            advertisingMode = AdvertisingStrategySelector.select(hardwareProfile),
            statusNote = if (advStarted) "Çağrınız yayında" else "Yayın başlatılamadı; Bluetooth'u kontrol edin",
            hasLocation = loc != null,
            isLocationStale = staleLocation,
            isLocationFetching = needsFreshFix,
            isMockLocation = loc?.isMock == true,
            locationAccuracyMeters = effectiveAcc,
            locationAgeSeconds = fixAgeSec,
            locationStatusNote = locNote,
            lastKnownLatitude = loc?.point?.latitude,
            lastKnownLongitude = loc?.point?.longitude,
            sosStartedMonotonicMs = nowMs,
            lastBroadcastMonotonicMs = if (advStarted) (advertiser.lastSuccessMonotonicMs() ?: nowMs) else null,
            broadcastStalled = !advStarted,
            consentBlockedAttempt = false
        )

        // Faz 9.2 G1(c): Son bilinen konum yok veya 2 dakikadan eskiyse SOS'u BEKLETMEDEN taze konum dene (10 sn)
        if (needsFreshFix) {
            freshFixRequestCount++
            locationSource.requestFreshLocation(timeoutMs = FRESH_FIX_TIMEOUT_MS) { fresh ->
                if (fresh != null) {
                    onFreshLocationUpdate(fresh, bypassThrottleForInitialFix = (activeLocation == null))
                } else {
                    val curAge = activeLocation?.let { LocationAccuracyExpander.effectiveAgeSeconds(it.fixAgeSeconds, it.isLastKnown, accuracyConfig) }
                    val curAcc = activeLocation?.let { LocationAccuracyExpander.effectiveAccuracyMeters(it.accuracyMeters, it.fixAgeSeconds, it.isLastKnown, accuracyConfig) }
                    uiState = uiState.copy(
                        isLocationFetching = false,
                        locationStatusNote = buildLocationNote(
                            hasPerm = hasPerm,
                            locServiceOn = locServiceOn,
                            loc = activeLocation,
                            effectiveAcc = curAcc,
                            fixAgeSec = curAge,
                            stale = activeLocation != null && (curAge ?: 0) > STALE_LOCATION_THRESHOLD_SEC,
                            fetching = false
                        )
                    )
                }
                onUiUpdated(uiState)
            }
        }
        return uiState
    }

    /**
     * Faz 9.2 G1(d): SOS aktifken daha dar doğruluklu veya daha taze konum gelirse paketi seq+1 ile günceller.
     * Sıklık sınırı: ilk 10 dk en fazla dakikada 1, sonra 5 dk'da 1; düşük pilde daha seyrek.
     */
    fun onFreshLocationUpdate(
        candidate: LocationSnapshot?,
        bypassThrottleForInitialFix: Boolean = false
    ): Boolean {
        if (lifecycle.state != SosState.ACTIVE && lifecycle.state != SosState.PENDING_SEND) return false
        val valid = sanitizeLocation(candidate) ?: return false
        val nowMs = clock.monotonicMs()
        val prev = activeLocation

        val minIntervalMs = locationUpdateMinIntervalMs(nowMs)
        if (!bypassThrottleForInitialFix && prev != null && (nowMs - lastLocationPacketUpdateMs) < minIntervalMs) {
            return false
        }

        val isBetter = when {
            prev == null -> true
            (valid.accuracyMeters ?: Int.MAX_VALUE) < (prev.accuracyMeters ?: Int.MAX_VALUE) -> true
            (valid.fixAgeSeconds ?: Int.MAX_VALUE) < (prev.fixAgeSeconds ?: Int.MAX_VALUE) -> true
            else -> false
        }
        if (!isBetter) return false

        activeLocation = valid
        lastLocationPacketUpdateMs = nowMs
        val fixAgeSec = LocationAccuracyExpander.effectiveAgeSeconds(valid.fixAgeSeconds, valid.isLastKnown, accuracyConfig)
        val effectiveAcc = LocationAccuracyExpander.effectiveAccuracyMeters(valid.accuracyMeters, valid.fixAgeSeconds, valid.isLastKnown, accuracyConfig)
        val emission = lifecycle.updateActiveSos(
            peopleCount = uiState.peopleCount,
            batteryPercent = uiState.batteryPercent,
            location = valid.point,
            accuracyMeters = effectiveAcc,
            note = TriageNoteCodec.encodeNote(uiState.triageTags, isTestBuild)
        )
        latestFullPacketBytes = emission.encodedBytes
        notifyFullPacketEmitted(emission)
        val advStarted = startBroadcastForEmission(emission, effectiveAcc)
        val stale = fixAgeSec != null && fixAgeSec > STALE_LOCATION_THRESHOLD_SEC

        uiState = uiState.copy(
            sosState = emission.state,
            protectionModeActive = advStarted,
            hasLocation = true,
            isLocationStale = stale,
            isLocationFetching = false,
            isMockLocation = valid.isMock,
            locationAccuracyMeters = effectiveAcc,
            locationAgeSeconds = fixAgeSec,
            locationStatusNote = buildLocationNote(true, true, valid, effectiveAcc, fixAgeSec, stale, false),
            lastKnownLatitude = valid.point.latitude,
            lastKnownLongitude = valid.point.longitude,
            lastBroadcastMonotonicMs = if (advStarted) nowMs else uiState.lastBroadcastMonotonicMs
        )
        return true
    }

    private fun locationUpdateMinIntervalMs(nowMs: Long): Long {
        val elapsedMs = (nowMs - sosStartedMs).coerceAtLeast(0L)
        val baseInterval = if (elapsedMs < FIRST_TEN_MIN_MS) ONE_MIN_MS else FIVE_MIN_MS
        return when (powerStateMachine.currentTier) {
            PowerTier.TIER_EMERGENCY_UNDER_3,
            PowerTier.TIER_CRITICAL_3_5 -> maxOf(baseInterval, FIFTEEN_MIN_MS)
            PowerTier.TIER_VERY_LOW_5_15,
            PowerTier.TIER_LOW_15_30 -> maxOf(baseInterval, TEN_MIN_MS)
            else -> baseInterval
        }
    }

    private fun startBroadcastForEmission(
        emission: com.canbagi.core.SignedSosEmission,
        effectiveAccuracyMeters: Int?
    ): Boolean {
        val miniBeacon = MiniBeacon(
            isTest = isTestBuild,
            peopleCount = uiState.peopleCount,
            batteryPercent = uiState.batteryPercent,
            accuracyMeters = effectiveAccuracyMeters,
            kisaId = emission.packet.kisaId,
            seq = emission.packet.seq,
            ageMinutes = emission.packet.ageMinutes,
            location = emission.packet.plainLocation,
            fullPacketAvailable = true
        )
        val miniBytes = MiniBeaconCodec.encode(miniBeacon, deviceKeyProvider(), privacyMode)
        latestMiniBytes = miniBytes
        lastMiniAgeMinutes = emission.packet.ageMinutes
        lastMiniBatteryStep = uiState.batteryPercent?.let {
            kotlin.math.round(it / com.canbagi.protocol.ProtocolConstants.MINI_BATTERY_STEP_PERCENT.toDouble())
                .toInt()
                .coerceIn(0, com.canbagi.protocol.ProtocolConstants.MINI_BATTERY_STEP_MAX)
        }
        lastEffectiveAccMeters = effectiveAccuracyMeters
        val mode = AdvertisingStrategySelector.select(hardwareProfile)
        val profile = powerStateMachine.updateBattery(uiState.batteryPercent ?: 50, isCharging = uiState.isCharging)
        val elapsedMs = (clock.monotonicMs() - sosStartedMs).coerceAtLeast(0L)
        val advDecision = AdvertiseModePolicy.decide(
            elapsedSinceSosStartMs = elapsedMs,
            tier = profile.tier,
            isCharging = isCharging,
            config = advModeConfig
        )
        currentAdvModeDecision = advDecision
        val effectiveIntervalMs = if (profile.tier.rank <= PowerTier.TIER_LOW_15_30.rank && elapsedMs >= advModeConfig.fastDiscoveryDurationMs && !isCharging) {
            profile.advIntervalMs
        } else {
            advDecision.mode.approxIntervalMs
        }
        if (profile.gattServerEnabled && !gattServer.isRunning()) {
            gattServer.startServer { latestFullPacketBytes }
        }
        val advStarted = advertiser.startAdvertising(
            miniBeaconBytes = miniBytes,
            fullPacketBytes = emission.encodedBytes,
            intervalMs = effectiveIntervalMs,
            mode = mode
        )
        if (advStarted) {
            recordAdvStartIfNeeded(clock.monotonicMs(), effectiveIntervalMs)
        }
        return advStarted
    }

    private fun recordAdvStartIfNeeded(nowMs: Long, effectiveIntervalMs: Long) {
        if (!advSessionOpen) {
            advSessionOpen = true
            val dec = currentAdvModeDecision
            sessionRecorder?.record(
                nowMs,
                SessionEventType.ADV_START,
                "adv_mode" to dec.mode.phaseLabel,
                "tx_power" to sosTxPowerCodeProvider(),
                "carrier_tx_power" to carrierTxPowerCodeProvider(),
                "interval_ms" to effectiveIntervalMs,
                "phase" to dec.phase
            )
        }
    }

    private fun recordAdvStopIfNeeded(nowMs: Long, reason: String) {
        if (advSessionOpen) {
            advSessionOpen = false
            sessionRecorder?.record(nowMs, SessionEventType.ADV_STOP, "reason" to reason)
        }
    }

    /**
     * Faz 11 G2 — Aktif SOS sırasında ilk 60 sn hızlı keşif -> 5 dk BALANCED -> kademe inişini uygular.
     * Mod değiştiyse yeni aralıkla yayını günceller ve yeni kararı döner; değişmediyse null döner.
     */
    fun evaluateAdvertiseModeTransition(nowMs: Long = clock.monotonicMs()): AdvertiseModeDecision? {
        if (!uiState.protectionModeActive) return null
        val mini = latestMiniBytes ?: return null
        val full = latestFullPacketBytes ?: return null
        val profile = powerStateMachine.updateBattery(uiState.batteryPercent ?: 50, isCharging = uiState.isCharging)
        val next = AdvertiseModePolicy.decide(
            elapsedSinceSosStartMs = (nowMs - sosStartedMs).coerceAtLeast(0L),
            tier = profile.tier,
            isCharging = isCharging,
            config = advModeConfig
        )
        if (next == currentAdvModeDecision) return null
        currentAdvModeDecision = next
        val mode = AdvertisingStrategySelector.select(hardwareProfile)
        advertiser.startAdvertising(
            miniBeaconBytes = mini,
            fullPacketBytes = full,
            intervalMs = next.mode.approxIntervalMs,
            mode = mode
        )
        return next
    }

    private fun sanitizeLocation(raw: LocationSnapshot?): LocationSnapshot? {
        if (raw == null) return null
        val lat = raw.point.latitude
        val lon = raw.point.longitude
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return null
        if (lat == 0.0 && lon == 0.0) return null
        if (raw.accuracyMeters != null && raw.accuracyMeters < 0) return null
        return raw
    }

    private fun buildLocationNote(
        hasPerm: Boolean,
        locServiceOn: Boolean,
        loc: LocationSnapshot?,
        effectiveAcc: Int?,
        fixAgeSec: Int?,
        stale: Boolean,
        fetching: Boolean
    ): String = when {
        !hasPerm -> "Konum izni yok — çağrı konumsuz yayınlanıyor."
        !locServiceOn -> "Konum servisi kapalı — çağrı konumsuz yayınlanıyor."
        loc == null && fetching -> "Konum alınıyor…"
        loc == null -> "Konum alınamadı, çağrı konumsuz yayınlanıyor."
        loc.isMock -> "Sahte konum algılandı — yaklaşık ${effectiveAcc ?: "?"} m."
        stale -> "Konum eski (${(fixAgeSec ?: 0) / 60} dk önce alındı, yaklaşık ${effectiveAcc ?: "?"} m)."
        else -> {
            val mins = (fixAgeSec ?: 0) / 60
            if (mins > 0) "Konum $mins dk önce alındı, yaklaşık ${effectiveAcc ?: "?"} m."
            else "Konum alındı, yaklaşık ±${effectiveAcc ?: "?"} m."
        }
    }

    companion object {
        /** 2 dakikadan eski veya eksik konumda arka planda taze konum denenir (Faz 9.2 G1). */
        const val FRESH_FIX_THRESHOLD_SEC: Int = 120
        const val FRESH_FIX_TIMEOUT_MS: Long = 10_000L
        /** 5 dakikadan eski konum taze sayılmaz ve kullanıcıya açıkça işaretlenir (Faz 9.1 G4). */
        const val STALE_LOCATION_THRESHOLD_SEC: Int = 300
        const val ONE_MIN_MS: Long = 60_000L
        const val FIVE_MIN_MS: Long = 300_000L
        const val TEN_MIN_MS: Long = 600_000L
        const val FIFTEEN_MIN_MS: Long = 900_000L
        const val FIRST_TEN_MIN_MS: Long = 600_000L
    }

    /**
     * ADR-002: 112 arayüzünü ACTION_DIAL ile açar. BLE yayınını KESİNLİKLE durdurmaz veya etkilemez.
     */
    fun open112Dialer(): VictimSosUiState {
        val opened = emergencyDialer.open112Dialer()
        if (opened) {
            uiState = uiState.copy(dialerOpenedCount = uiState.dialerOpenedCount + 1)
        }
        return uiState
    }

    fun cancelSosAndStop(): VictimSosUiState {
        if (lifecycle.state == SosState.ACTIVE || lifecycle.state == SosState.PENDING_SEND) {
            val nowMs = clock.monotonicMs()
            val prevMsgId = lifecycle.activeMessageId?.copyOf()
            val tombstone = lifecycle.cancelSos(uiState.batteryPercent)
            lastCancelledMessageId = prevMsgId
            lastCancelledSeq = tombstone.packet.seq
            lastCancelledMonotonicMs = nowMs
            sessionRecorder?.record(
                nowMs,
                SessionEventType.SOS_LIFECYCLE,
                "action" to "cancel",
                "msg_id" to (prevMsgId?.take(3)?.joinToString("") { "%02x".format(it) } ?: "none"),
                "seq" to tombstone.packet.seq
            )
            latestFullPacketBytes = tombstone.encodedBytes
            lastTombstoneBytes = tombstone.encodedBytes
            notifyFullPacketEmitted(tombstone)
            advertiser.stopAdvertising()
            recordAdvStopIfNeeded(nowMs, "cancel")
            gattServer.stopServer()
            uiState = uiState.copy(
                sosState = tombstone.state,
                protectionModeActive = false,
                lastKnownLatitude = null,
                lastKnownLongitude = null,
                statusNote = "İptal edildi (imzalı tombstone üretildi)"
            )
        }
        return uiState
    }

    fun markSafeAndStop(): VictimSosUiState {
        if (lifecycle.state == SosState.ACTIVE || lifecycle.state == SosState.PENDING_SEND) {
            val nowMs = clock.monotonicMs()
            val prevMsgId = lifecycle.activeMessageId?.copyOf()
            val tombstone = lifecycle.markSafeAndClose(uiState.batteryPercent)
            // Güvendeyim sonrası message_id sıfırlanır; sonraki SOS yeni message_id ile başlar
            lastCancelledMessageId = null
            lastCancelledSeq = 0
            lastCancelledMonotonicMs = null
            sessionRecorder?.record(
                nowMs,
                SessionEventType.SOS_LIFECYCLE,
                "action" to "safe",
                "msg_id" to (prevMsgId?.take(3)?.joinToString("") { "%02x".format(it) } ?: "none"),
                "seq" to tombstone.packet.seq
            )
            latestFullPacketBytes = tombstone.encodedBytes
            lastTombstoneBytes = tombstone.encodedBytes
            notifyFullPacketEmitted(tombstone)
            advertiser.stopAdvertising()
            recordAdvStopIfNeeded(nowMs, "safe")
            gattServer.stopServer()
            uiState = uiState.copy(
                sosState = tombstone.state,
                protectionModeActive = false,
                lastKnownLatitude = null,
                lastKnownLongitude = null,
                statusNote = "Güvendeyim (imzalı tombstone üretildi)"
            )
        }
        return uiState
    }

    private fun notifyFullPacketEmitted(emission: com.canbagi.core.SignedSosEmission) {
        val pkt = emission.packet
        val msgIdHex = pkt.messageId.joinToString("") { "%02x".format(it) }
        val kisaIdHex = pkt.kisaId.joinToString("") { "%02x".format(it) }
        onFullPacketEmitted(
            msgIdHex,
            pkt.seq,
            kisaIdHex,
            pkt.ageMinutes,
            pkt.batteryPercent,
            emission.isTombstone,
            emission.encodedBytes
        )
    }

    /**
     * Faz 9 B: Kullanıcı rızayı geri çektiğinde aktif SOS yayınını ve GATT sunucusunu derhal durdurur.
     */
    fun stopIfConsentRevoked(): VictimSosUiState {
        if (!consentProvider()) {
            advertiser.stopAdvertising()
            recordAdvStopIfNeeded(clock.monotonicMs(), "consent_revoked")
            gattServer.stopServer()
            uiState = uiState.copy(
                sosState = SosState.IDLE,
                protectionModeActive = false,
                statusNote = "Rıza geri çekildi; SOS yayını durduruldu."
            )
        }
        return uiState
    }
}

/**
 * İnternet geldiğinde outbox kayıtlarını sahte/soyut [UploadApi] üzerinden yükleyen senkronizatör.
 */
class OutboxUploader(
    private val store: LocalStore,
    private val uploadApi: UploadApi,
    private val connectivity: ConnectivityMonitor,
    private val clock: Clock
) {
    fun syncOnce(): Int {
        if (!connectivity.isInternetAvailable()) return 0
        var uploaded = 0
        val pending: List<StoredMessageRecord> = store.allRecords().filter { !it.uploadedToServer && !store.isAcked(it.key) }
        for (rec in pending) {
            if (uploadApi.uploadRecord(rec.key, rec.payloadBytes)) {
                store.markUploaded(rec.key)
                store.recordServerAck(rec.key, clock.monotonicMs())
                uploaded++
            }
        }
        return uploaded
    }
}
