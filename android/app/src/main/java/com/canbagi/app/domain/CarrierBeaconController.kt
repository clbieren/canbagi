package com.canbagi.app.domain

import com.canbagi.app.spike.SpikeConfig
import java.util.UUID

interface CarrierBeaconTransport {
    fun isMultipleAdvertisementSupported(): Boolean
    fun startCarrierBeacon(
        serviceUuid: UUID,
        txPowerLevel: AdvertiseTxPowerLevel = AdvertiseTxPowerLevel.MEDIUM
    ): Boolean
    fun stopCarrierBeacon()
    fun isCarrierBeaconActive(): Boolean
}

data class CarrierBeaconState(
    val isActive: Boolean = false,
    val multiAdvSupported: Boolean = true,
    val reasonCode: String = "BASLATILMADI",
    val userStatusText: String = "Taşıyıcı yayını: kapalı"
)

/**
 * Faz 14 G3 — Tasiyici varlik yayini kontrolcusu (K2/K3):
 * Yalnızca: (a) taşınabilir kayıt >0 (ACK'siz, TTL içi, hop<1), (b) pil >=%20,
 * (c) relay açık, (d) rıza açık + BT açık + çoklu yayın destekli, (e) aktif SOS YOK.
 */
class CarrierBeaconController(
    private val transport: CarrierBeaconTransport,
    private val clock: Clock,
    private val sessionRecorder: SessionRecorder? = null,
    private val serviceUuid: UUID = SpikeConfig.SYNC_SERVICE_UUID,
    private val minBatteryPercent: Int = 20,
    private val onStateChanged: (CarrierBeaconState) -> Unit = {}
) {
    private val lock = Any()
    @Volatile
    var configuredTxPower: AdvertiseTxPowerLevel = AdvertiseTxPowerLevel.MEDIUM
    var state: CarrierBeaconState = CarrierBeaconState()
        private set

    fun evaluate(
        relayableRecordCount: Int,
        batteryPercent: Int?,
        relayEnabled: Boolean,
        consentAccepted: Boolean,
        bluetoothEnabled: Boolean,
        activeSos: Boolean
    ): CarrierBeaconState {
        synchronized(lock) {
            val multiAdv = transport.isMultipleAdvertisementSupported()
            val denyReason: Pair<String, String>? = when {
                !consentAccepted -> "RIZA_YOK" to "Taşıyıcı yayını: kapalı (rıza gerekli)"
                !relayEnabled -> "RELAY_KAPALI" to "Taşıyıcı yayını: kapalı (devre dışı)"
                !bluetoothEnabled -> "BT_KAPALI" to "Taşıyıcı yayını: kapalı (Bluetooth kapalı)"
                !multiAdv -> "MULTI_ADV_YOK" to "taşıyıcı: desteklenmiyor"
                activeSos -> "AKTIF_SOS" to "Taşıyıcı yayını: kapalı (SOS aktif)"
                batteryPercent == null || batteryPercent < minBatteryPercent ->
                    "PIL_DUSUK" to "Taşıyıcı yayını: kapalı (pil düşük)"
                relayableRecordCount <= 0 -> "KAYIT_YOK" to "Taşıyıcı yayını: kapalı (aktarılacak kayıt yok)"
                else -> null
            }

            val prevActive = state.isActive
            val nowMs = clock.monotonicMs()
            val next = if (denyReason == null) {
                val txForBeacon = configuredTxPower
                val started = if (transport.isCarrierBeaconActive()) {
                    true
                } else {
                    transport.startCarrierBeacon(serviceUuid, txForBeacon)
                }
                if (started) {
                    if (!prevActive) {
                        sessionRecorder?.record(
                            nowMs,
                            SessionEventType.CARRIER_BEACON_START,
                            "records" to relayableRecordCount,
                            "bat" to (batteryPercent ?: -1),
                            "tx_power" to txForBeacon.reportCode
                        )
                    }
                    CarrierBeaconState(
                        isActive = true,
                        multiAdvSupported = true,
                        reasonCode = "AKTIF",
                        userStatusText = "Taşıyıcı yayını: açık ($relayableRecordCount kayıt)"
                    )
                } else {
                    if (prevActive) {
                        sessionRecorder?.record(nowMs, SessionEventType.CARRIER_BEACON_STOP, "reason" to "START_FAILED")
                    }
                    CarrierBeaconState(
                        isActive = false,
                        multiAdvSupported = multiAdv,
                        reasonCode = "START_FAILED",
                        userStatusText = "Taşıyıcı yayını: kapalı (başlatılamadı)"
                    )
                }
            } else {
                if (transport.isCarrierBeaconActive()) {
                    transport.stopCarrierBeacon()
                }
                if (prevActive) {
                    sessionRecorder?.record(nowMs, SessionEventType.CARRIER_BEACON_STOP, "reason" to denyReason.first)
                }
                CarrierBeaconState(
                    isActive = false,
                    multiAdvSupported = multiAdv,
                    reasonCode = denyReason.first,
                    userStatusText = denyReason.second
                )
            }

            if (next != state) {
                state = next
                onStateChanged(next)
            }
            return next
        }
    }

    fun stop(reason: String = "DURDURULDU") {
        synchronized(lock) {
            val prevActive = state.isActive
            if (transport.isCarrierBeaconActive()) {
                transport.stopCarrierBeacon()
            }
            if (prevActive) {
                sessionRecorder?.record(clock.monotonicMs(), SessionEventType.CARRIER_BEACON_STOP, "reason" to reason)
            }
            val next = state.copy(isActive = false, reasonCode = reason, userStatusText = "Taşıyıcı yayını: kapalı")
            state = next
            onStateChanged(next)
        }
    }
}
