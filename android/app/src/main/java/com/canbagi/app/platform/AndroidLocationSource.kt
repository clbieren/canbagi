package com.canbagi.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.canbagi.app.domain.LocationSnapshot
import com.canbagi.app.domain.LocationSource
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.protocol.GeoPoint
import kotlin.math.roundToInt

/**
 * Faz 9.2 Görev 1 — Android LocationManager üzerinde ince, test edilebilir soyutlama (GMS/Play Services YOK).
 * Koordinat değerleri hiçbir log satırına YAZILMAZ.
 */
data class RawLocationFix(
    val provider: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val elapsedRealtimeNanos: Long,
    val isMock: Boolean = false
)

interface LocationProviderGateway {
    fun hasFineLocationPermission(): Boolean
    fun isLocationEnabled(): Boolean
    fun getLastKnown(provider: String): RawLocationFix?
    fun requestCurrentFix(timeoutMs: Long, onResult: (RawLocationFix?) -> Unit)
    fun cancelPendingRequest()
    fun nowElapsedRealtimeNanos(): Long
}

class AndroidLocationManagerGateway(private val context: Context) : LocationProviderGateway {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeCancellation: CancellationSignal? = null
    private var activeListener: LocationListener? = null
    private var activeTimeout: Runnable? = null

    override fun hasFineLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    override fun isLocationEnabled(): Boolean {
        val lm = locationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            (lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
        }
    }

    @SuppressLint("MissingPermission")
    override fun getLastKnown(provider: String): RawLocationFix? {
        if (!hasFineLocationPermission()) return null
        val lm = locationManager ?: return null
        val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: return null
        return loc.toRawFix(provider)
    }

    @SuppressLint("MissingPermission")
    override fun requestCurrentFix(timeoutMs: Long, onResult: (RawLocationFix?) -> Unit) {
        if (!hasFineLocationPermission() || !isLocationEnabled()) {
            onResult(null)
            return
        }
        val lm = locationManager
        if (lm == null) {
            onResult(null)
            return
        }
        cancelPendingRequest()
        val provider = when {
            runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) -> LocationManager.GPS_PROVIDER
            runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) -> LocationManager.NETWORK_PROVIDER
            else -> {
                onResult(null)
                return
            }
        }

        var completed = false
        fun finishOnce(fix: RawLocationFix?) {
            mainHandler.post {
                if (completed) return@post
                completed = true
                cancelPendingRequest()
                onResult(fix)
            }
        }

        val timeoutRunnable = Runnable {
            Log.i(SpikeConfig.LOG_TAG, "LOC_FRESH_TIMEOUT provider=$provider timeoutMs=$timeoutMs")
            finishOnce(null)
        }
        activeTimeout = timeoutRunnable
        mainHandler.postDelayed(timeoutRunnable, timeoutMs)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cs = CancellationSignal()
            activeCancellation = cs
            runCatching {
                lm.getCurrentLocation(provider, cs, context.mainExecutor) { loc ->
                    finishOnce(loc?.toRawFix(provider))
                }
            }.onFailure {
                Log.w(SpikeConfig.LOG_TAG, "LOC_FRESH_ERR provider=$provider err=${it.javaClass.simpleName}")
                finishOnce(null)
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    finishOnce(location.toRawFix(provider))
                }
                @Deprecated("Deprecated in Android API")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            activeListener = listener
            runCatching {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }.onFailure {
                Log.w(SpikeConfig.LOG_TAG, "LOC_SINGLE_ERR provider=$provider err=${it.javaClass.simpleName}")
                finishOnce(null)
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun cancelPendingRequest() {
        activeTimeout?.let { mainHandler.removeCallbacks(it) }
        activeTimeout = null
        activeCancellation?.cancel()
        activeCancellation = null
        activeListener?.let { listener ->
            runCatching { locationManager?.removeUpdates(listener) }
        }
        activeListener = null
    }

    override fun nowElapsedRealtimeNanos(): Long = SystemClock.elapsedRealtimeNanos()

    private fun Location.toRawFix(fallbackProvider: String): RawLocationFix {
        val mockFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isMock
        } else {
            @Suppress("DEPRECATION")
            isFromMockProvider
        }
        return RawLocationFix(
            provider = provider ?: fallbackProvider,
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            elapsedRealtimeNanos = elapsedRealtimeNanos,
            isMock = mockFlag
        )
    }
}

/**
 * Faz 9.2 Görev 1 — Android LocationManager tabanlı gerçek konum sağlayıcı (GMS YOK).
 * - GPS, NETWORK, PASSIVE arasından en taze ve en doğru geçerli konumu seçer.
 * - (0,0), NaN, Sonsuz, aralık dışı ve negatif doğruluk değerlerini reddeder.
 * - Koordinat loglamaz.
 */
class AndroidLocationSource(
    private val gateway: LocationProviderGateway
) : LocationSource {

    override fun hasLocationPermission(): Boolean = gateway.hasFineLocationPermission()

    override fun isLocationServiceEnabled(): Boolean = gateway.isLocationEnabled()

    override fun lastKnownLocation(): LocationSnapshot? {
        if (!gateway.hasFineLocationPermission() || !gateway.isLocationEnabled()) return null
        val nowNanos = gateway.nowElapsedRealtimeNanos()
        val candidates = PROVIDERS.mapNotNull { provider ->
            gateway.getLastKnown(provider)?.let { toValidSnapshot(it, nowNanos, isLastKnown = true) }
        }
        if (candidates.isEmpty()) return null
        return selectBest(candidates)
    }

    override fun requestFreshLocation(timeoutMs: Long, onResult: (LocationSnapshot?) -> Unit) {
        if (!gateway.hasFineLocationPermission() || !gateway.isLocationEnabled()) {
            onResult(null)
            return
        }
        gateway.requestCurrentFix(timeoutMs) { raw ->
            val snap = raw?.let { toValidSnapshot(it, gateway.nowElapsedRealtimeNanos(), isLastKnown = false) }
            onResult(snap)
        }
    }

    override fun cancelFreshLocationRequest() {
        gateway.cancelPendingRequest()
    }

    companion object {
        const val FRESH_THRESHOLD_SEC: Int = 120 // 2 dakika
        private const val SIGNIFICANT_FRESHNESS_DIFF_SEC: Int = 30
        private val PROVIDERS = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        fun isValidCoordinate(lat: Double, lon: Double, accuracyMeters: Float?): Boolean {
            if (!lat.isFinite() || !lon.isFinite()) return false
            if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return false
            if (lat == 0.0 && lon == 0.0) return false
            if (accuracyMeters != null && (!accuracyMeters.isFinite() || accuracyMeters < 0f)) return false
            return true
        }

        fun toValidSnapshot(raw: RawLocationFix, nowNanos: Long, isLastKnown: Boolean): LocationSnapshot? {
            if (!isValidCoordinate(raw.latitude, raw.longitude, raw.accuracyMeters)) return null
            val ageSec = if (raw.elapsedRealtimeNanos > 0L && nowNanos >= raw.elapsedRealtimeNanos) {
                ((nowNanos - raw.elapsedRealtimeNanos) / 1_000_000_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                null
            }
            val accInt = raw.accuracyMeters?.roundToInt()?.coerceAtLeast(1)
            return LocationSnapshot(
                point = GeoPoint(raw.latitude, raw.longitude),
                accuracyMeters = accInt,
                fixAgeSeconds = ageSec,
                isMock = raw.isMock,
                isLastKnown = isLastKnown
            )
        }

        fun selectBest(candidates: List<LocationSnapshot>): LocationSnapshot {
            return candidates.reduce { best, cur ->
                val bestAge = best.fixAgeSeconds ?: Int.MAX_VALUE
                val curAge = cur.fixAgeSeconds ?: Int.MAX_VALUE
                when {
                    // Önemli ölçüde (>30 sn) daha taze olan kazanır
                    bestAge - curAge > SIGNIFICANT_FRESHNESS_DIFF_SEC -> cur
                    curAge - bestAge > SIGNIFICANT_FRESHNESS_DIFF_SEC -> best
                    // Benzer tazelikte daha dar doğruluk yarıçapı kazanır
                    else -> {
                        val bestAcc = best.accuracyMeters ?: Int.MAX_VALUE
                        val curAcc = cur.accuracyMeters ?: Int.MAX_VALUE
                        if (curAcc < bestAcc) cur else best
                    }
                }
            }
        }
    }
}
