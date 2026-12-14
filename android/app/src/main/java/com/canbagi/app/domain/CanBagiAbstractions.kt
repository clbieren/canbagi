package com.canbagi.app.domain

import com.canbagi.core.MessageStore
import com.canbagi.protocol.BlePhyType
import com.canbagi.protocol.GeoPoint
import com.canbagi.protocol.PacketSigner

/**
 * Faz 2 B2: Android'den soyutlanmış çekirdek arayüzleri.
 * Gerçek Android uygulamaları ve birim test sahteleri (Fake) aynı sözleşmeyi uygular.
 */
enum class AdvertisingTransportMode {
    LEGACY_1M_ONLY,
    LEGACY_PLUS_EXTENDED_1M,
    LEGACY_PLUS_EXTENDED_CODED
}

data class BleHardwareProfile(
    val multiAdvSupported: Boolean,
    val extendedAdvSupported: Boolean,
    val codedPhySupported: Boolean,
    val maxAdvDataLen: Int
)

/**
 * Yapılandırma tabanlı çalışma zamanı yayın stratejisi seçici (bkz. ADR-012).
 * Faz 0 gerçek cihaz sonuçlarına göre [preferredOrder] değiştirilebilir.
 */
data class AdvertisingStrategyConfig(
    val preferredOrder: List<AdvertisingTransportMode> = listOf(
        AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_CODED,
        AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_1M,
        AdvertisingTransportMode.LEGACY_1M_ONLY
    ),
    val minExtendedPayloadBytes: Int = 204 // 4B AD/CompanyID + 200B max FullPacket
)

object AdvertisingStrategySelector {
    fun select(
        hardware: BleHardwareProfile,
        config: AdvertisingStrategyConfig = AdvertisingStrategyConfig()
    ): AdvertisingTransportMode {
        for (mode in config.preferredOrder) {
            val supported = when (mode) {
                AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_CODED ->
                    hardware.extendedAdvSupported && hardware.codedPhySupported &&
                        hardware.maxAdvDataLen >= config.minExtendedPayloadBytes
                AdvertisingTransportMode.LEGACY_PLUS_EXTENDED_1M ->
                    hardware.extendedAdvSupported &&
                        hardware.maxAdvDataLen >= config.minExtendedPayloadBytes
                AdvertisingTransportMode.LEGACY_1M_ONLY -> true
            }
            if (supported) return mode
        }
        return AdvertisingTransportMode.LEGACY_1M_ONLY
    }
}

/**
 * Faz 9.1 G1 — AdvertiseCallback.onStartFailure kodlarının Türkçe anlamı (sorun giderme için).
 * Değerler Android AdvertiseCallback.ADVERTISE_FAILED_* sabitleriyle aynıdır (1..5).
 */
object AdvertiseFailureCodes {
    fun describe(code: Int): String = when (code) {
        1 -> "DATA_TOO_LARGE: yayın verisi çok büyük"
        2 -> "TOO_MANY_ADVERTISERS: cihazda boş yayıncı yok (başka BLE uygulamalarını kapatın)"
        3 -> "ALREADY_STARTED: yayın zaten başlatılmış"
        4 -> "INTERNAL_ERROR: Bluetooth iç hatası (Bluetooth'u kapatıp açın)"
        5 -> "FEATURE_UNSUPPORTED: donanım bu yayın türünü desteklemiyor"
        else -> "UNKNOWN($code)"
    }
}

interface BleAdvertiser {
    fun startAdvertising(
        miniBeaconBytes: ByteArray,
        fullPacketBytes: ByteArray?,
        intervalMs: Long,
        mode: AdvertisingTransportMode
    ): Boolean

    fun stopAdvertising()
    fun isAdvertising(): Boolean
    /** Faz 9.3 G2: Son başarılı yayın/yenileme monotonik zamanı (ms). Hiç yayın yapılmadıysa null. */
    fun lastSuccessMonotonicMs(): Long? = null
    /** Faz 12.1 G2(a): Doğrulanabilir hata kodu / geri çağrı durması. */
    fun lastFailureCode(): Int? = null
    fun isStoppedByCallback(): Boolean = false
}

data class ScannedBleFrame(
    val deviceAddressHash: String, // MAC ham olarak iş mantığına verilmez
    val rssiDbm: Int,
    val phy: BlePhyType,
    val manufacturerData: ByteArray,
    val hasGattServiceHint: Boolean,
    val gattAddress: String? = null, // Yalnızca yerel GATT bağlantısı için; loglanmaz / sunucuya gönderilmez
    val companyIdMatched: Boolean = true,
    val isConnectable: Boolean? = null
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is ScannedBleFrame && deviceAddressHash == other.deviceAddressHash &&
            rssiDbm == other.rssiDbm && phy == other.phy &&
            manufacturerData.contentEquals(other.manufacturerData) &&
            hasGattServiceHint == other.hasGattServiceHint &&
            gattAddress == other.gattAddress &&
            companyIdMatched == other.companyIdMatched &&
            isConnectable == other.isConnectable)

    override fun hashCode(): Int = 31 * deviceAddressHash.hashCode() + manufacturerData.contentHashCode()
}

/**
 * Faz 11 G1 — Tarama profili (ön planda sıfır gecikmeli anlık teslim, arka planda güç korumalı toplu tarama).
 */
enum class ScanProfile {
    FOREGROUND_REALTIME,
    BACKGROUND_LOW_POWER
}

enum class ScanFilterStrategy {
    HARDWARE_COMPANY_ID,
    UNFILTERED_SW_COMPANY_ID,
    HARDWARE_COMPANY_ID_MAX_MATCHES
}

data class ScanStartParams(
    val profile: ScanProfile,
    val dutyCyclePercent: Int,
    val reportDelayMs: Long,
    val filterKind: String,
    val filterStrategy: ScanFilterStrategy = ScanFilterStrategy.HARDWARE_COMPANY_ID
)

interface BleScanner {
    fun startScanning(dutyCyclePercent: Int, onFrame: (ScannedBleFrame) -> Unit): Boolean
    fun startScanningWithProfile(
        params: ScanStartParams,
        onFrame: (ScannedBleFrame) -> Unit
    ): Boolean = startScanning(params.dutyCyclePercent, onFrame)
    fun stopScanning()
    fun isScanning(): Boolean
}

interface GattServerTransport {
    fun startServer(fullPacketProvider: () -> ByteArray?): Boolean
    fun stopServer()
    fun isRunning(): Boolean
    fun hasActiveConnections(): Boolean = false
}

interface GattClientTransport {
    fun fetchFullPacket(
        deviceHandle: String,
        timeoutMs: Long,
        onResult: (Result<ByteArray>) -> Unit
    )

    fun cancelAll()
}

interface LocalStore : MessageStore {
    fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long)
    fun pendingSightingIds(): List<String>
    fun recordServerAck(itemKey: String, ackedAtMs: Long)
    fun isAcked(itemKey: String): Boolean
}

interface SignerProvider {
    fun getSigner(): PacketSigner
}

data class LocationSnapshot(
    val point: GeoPoint,
    val accuracyMeters: Int?,
    val fixAgeSeconds: Int?,
    val isMock: Boolean = false,
    val isLastKnown: Boolean = true
)

interface LocationSource {
    fun lastKnownLocation(): LocationSnapshot?
    fun hasLocationPermission(): Boolean = true
    fun isLocationServiceEnabled(): Boolean = true
    fun requestFreshLocation(timeoutMs: Long = 10_000L, onResult: (LocationSnapshot?) -> Unit) {
        onResult(null)
    }
    fun cancelFreshLocationRequest() {}
}

interface Clock {
    fun monotonicMs(): Long
    fun epochSecondsHint(): Long
}

data class BatterySnapshot(
    val percent: Int?,
    val isCharging: Boolean = false
)

interface BatterySource {
    fun current(): BatterySnapshot
    fun observe(onChanged: (BatterySnapshot) -> Unit): () -> Unit = {}
}

interface ConnectivityMonitor {
    fun isInternetAvailable(): Boolean
    fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit
}

/**
 * Faz 3'te gerçek sunucu REST istemcisiyle değiştirilecek sahte/soyut yükleme arayüzü.
 */
interface UploadApi {
    fun uploadRecord(itemKey: String, payloadBytes: ByteArray): Boolean
}

/**
 * 112 arayüz açıcı (ADR-002): Yalnızca ACTION_DIAL kullanır; otomatik arama YOKTUR.
 */
interface EmergencyDialer {
    fun open112Dialer(): Boolean
}
