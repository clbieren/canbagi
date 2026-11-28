package com.canbagi.app.domain

import com.canbagi.core.MessageStore
import com.canbagi.core.PowerStateMachine
import com.canbagi.core.SosLifecycle
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.protocol.KisaIdDeriver
import com.canbagi.protocol.LocationPrivacyMode
import com.canbagi.protocol.MiniBeacon
import com.canbagi.protocol.MiniBeaconCodec
import java.security.SecureRandom

data class VictimSosUiState(
    val sosState: SosState = SosState.IDLE,
    val peopleCount: Int = 1,
    val batteryPercent: Int = 80,
    val protectionModeActive: Boolean = false,
    val advertisingMode: AdvertisingTransportMode = AdvertisingTransportMode.LEGACY_1M_ONLY,
    val dialerOpenedCount: Int = 0,
    val statusNote: String = "Hazır",
    val hasLocation: Boolean = false,
    val isLocationStale: Boolean = false,
    val locationStatusNote: String = ""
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
    private val consentProvider: () -> Boolean = { true }
) {
    private val random = SecureRandom()
    private val lifecycle = SosLifecycle(
        deviceKey = deviceKey,
        signer = signerProvider.getSigner(),
        isTestBuild = isTestBuild,
        privacyMode = privacyMode,
        monotonicMsProvider = { clock.monotonicMs() },
        epochSecHintProvider = { clock.epochSecondsHint() }
    )

    var latestFullPacketBytes: ByteArray? = null
        private set
    var lastTombstoneBytes: ByteArray? = null
        private set
    var uiState: VictimSosUiState = VictimSosUiState()
        private set

    fun selectPeopleCount(count: Int): VictimSosUiState {
        uiState = uiState.copy(peopleCount = count.coerceIn(1, 14))
        return uiState
    }

    fun updateBattery(percent: Int): VictimSosUiState {
        val pct = percent.coerceIn(0, 100)
        val profile = powerStateMachine.updateBattery(pct)
        uiState = uiState.copy(batteryPercent = pct)
        if (uiState.protectionModeActive && !profile.gattServerEnabled && gattServer.isRunning()) {
            gattServer.stopServer()
        }
        return uiState
    }

    /**
     * SOS çağrısını başlatır ve BLE yayınını 112'den bağımsız olarak hemen açar.
     * Faz 9 B: Açık rıza verilmeden SOS BLE yayını BAŞLATILMAZ (yalnızca 112 düğmesi çalışır).
     */
    fun triggerSos(): VictimSosUiState {
        if (!consentProvider()) {
            uiState = uiState.copy(
                protectionModeActive = false,
                statusNote = "Açık rıza olmadan SOS yayını başlatılamaz. Yalnızca 112 düğmesi çalışır."
            )
            return uiState
        }
        val rawLoc = locationSource.lastKnownLocation()
        // Faz 9.1 G4: (0.0, 0.0) Null Island asla geçerli konum olarak gönderilmez; konumsuz SOS YAYINLANIR.
        val loc = if (rawLoc != null && (rawLoc.point.latitude == 0.0 && rawLoc.point.longitude == 0.0)) null else rawLoc
        val fixAgeSec = loc?.fixAgeSeconds
        val staleLocation = loc != null && fixAgeSec != null && fixAgeSec > STALE_LOCATION_THRESHOLD_SEC
        val locNote = when {
            loc == null -> "Konum alınamadı — SOS konumsuz yayınlanıyor."
            staleLocation -> "Eski konum (${fixAgeSec!! / 60} dk önce) — güncel konum alınamadı."
            else -> "Konum eklendi (±${loc.accuracyMeters ?: "?"} m)."
        }

        val msgId = ByteArray(16).also { random.nextBytes(it) }
        val emission = lifecycle.startSos(
            messageId = msgId,
            peopleCount = uiState.peopleCount,
            batteryPercent = uiState.batteryPercent,
            location = loc?.point,
            accuracyMeters = loc?.accuracyMeters,
            note = if (isTestBuild) "TEST-SOS" else ""
        )
        latestFullPacketBytes = emission.encodedBytes

        val miniBeacon = MiniBeacon(
            isTest = isTestBuild,
            peopleCount = uiState.peopleCount,
            batteryPercent = uiState.batteryPercent,
            accuracyMeters = loc?.accuracyMeters,
            kisaId = KisaIdDeriver.derive(deviceKey, msgId),
            seq = emission.packet.seq,
            ageMinutes = emission.packet.ageMinutes,
            location = loc?.point,
            fullPacketAvailable = true
        )
        val miniBytes = MiniBeaconCodec.encode(miniBeacon, deviceKey, privacyMode)
        val mode = AdvertisingStrategySelector.select(hardwareProfile)
        val profile = powerStateMachine.updateBattery(uiState.batteryPercent)

        val advStarted = advertiser.startAdvertising(
            miniBeaconBytes = miniBytes,
            fullPacketBytes = emission.encodedBytes,
            intervalMs = profile.advIntervalMs,
            mode = mode
        )
        if (profile.gattServerEnabled) {
            gattServer.startServer { latestFullPacketBytes }
        }

        uiState = uiState.copy(
            sosState = emission.state,
            protectionModeActive = advStarted,
            advertisingMode = mode,
            statusNote = if (advStarted) "BLE SOS yayını aktif (TEST)" else "BLE yayını başlatılamadı",
            hasLocation = loc != null,
            isLocationStale = staleLocation,
            locationStatusNote = locNote
        )
        return uiState
    }

    companion object {
        /** 5 dakikadan eski konum taze sayılmaz ve kullanıcıya açıkça işaretlenir (Faz 9.1 G4). */
        const val STALE_LOCATION_THRESHOLD_SEC: Int = 300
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
            val tombstone = lifecycle.cancelSos(uiState.batteryPercent)
            latestFullPacketBytes = tombstone.encodedBytes
            lastTombstoneBytes = tombstone.encodedBytes
            advertiser.stopAdvertising()
            gattServer.stopServer()
            uiState = uiState.copy(
                sosState = tombstone.state,
                protectionModeActive = false,
                statusNote = "İptal edildi (imzalı tombstone üretildi)"
            )
        }
        return uiState
    }

    fun markSafeAndStop(): VictimSosUiState {
        if (lifecycle.state == SosState.ACTIVE || lifecycle.state == SosState.PENDING_SEND) {
            val tombstone = lifecycle.markSafeAndClose(uiState.batteryPercent)
            latestFullPacketBytes = tombstone.encodedBytes
            lastTombstoneBytes = tombstone.encodedBytes
            advertiser.stopAdvertising()
            gattServer.stopServer()
            uiState = uiState.copy(
                sosState = tombstone.state,
                protectionModeActive = false,
                statusNote = "Güvendeyim (imzalı tombstone üretildi)"
            )
        }
        return uiState
    }

    /**
     * Faz 9 B: Kullanıcı rızayı geri çektiğinde aktif SOS yayınını ve GATT sunucusunu derhal durdurur.
     */
    fun stopIfConsentRevoked(): VictimSosUiState {
        if (!consentProvider()) {
            advertiser.stopAdvertising()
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
