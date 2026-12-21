package com.canbagi.app.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.canbagi.app.BuildConfig
import com.canbagi.app.R
import com.canbagi.app.domain.SharedPrefsConsentStore
import com.canbagi.app.domain.UploadTrigger
import com.canbagi.app.domain.VerifiedOutboxSyncer
import com.canbagi.app.spike.FgsUptimeTracker
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.core.PowerStateMachine
import com.canbagi.core.PowerTier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class ProtectionServiceMode {
    SOS_BROADCAST,
    VOLUNTEER_LISTENING
}

data class ProtectionModeState(
    val isActive: Boolean = false,
    val powerTier: PowerTier = PowerTier.TIER_HIGH_50_PLUS,
    val heartbeatCount: Int = 0,
    val lastSummary: String = "Koruma modu kapalı",
    val mode: ProtectionServiceMode = ProtectionServiceMode.SOS_BROADCAST
)

/**
 * Faz 2 B3 — Koruma Modu Foreground Service (CİHAZ TESTİ BEKLİYOR).
 * - foregroundServiceType="connectedDevice" (Android 14+ uyumlu)
 * - PowerStateMachine ile entegre
 * - Faz 0 Modül 4 canlılık nabız yaklaşımını taşır
 * - BOOT_COMPLETED ile otomatik başlatma YOKTUR (sonraki faz)
 */
class ProtectionModeService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val powerMachine = PowerStateMachine()
    private val uptimeTracker = FgsUptimeTracker(HEARTBEAT_INTERVAL_SEC)
    private val uploadExecutor = Executors.newSingleThreadExecutor()
    private var unobserveConnectivity: (() -> Unit)? = null
    private var unobserveBattery: (() -> Unit)? = null
    private var uploadTrigger: UploadTrigger? = null

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            val nowMs = SystemClock.elapsedRealtime()
            val elapsedSec = uptimeTracker.recordHeartbeat(nowMs)
            val snap = AndroidBatterySource(applicationContext).current()
            val pct = (snap.percent ?: 100).coerceIn(0, 100)
            val profile = powerMachine.updateBattery(pct, isCharging = snap.isCharging)
            onServiceTickCallback?.invoke(snap.percent, snap.isCharging, nowMs)
            Log.i(
                SpikeConfig.LOG_TAG,
                "PHASE2_PROTECTION_HB count=${uptimeTracker.heartbeatCount} elapsedSec=$elapsedSec tier=${profile.tier.name}"
            )
            _state.value = ProtectionModeState(
                isActive = true,
                powerTier = profile.tier,
                heartbeatCount = uptimeTracker.heartbeatCount,
                lastSummary = "Koruma aktif (${profile.tier.name}, nabız #${uptimeTracker.heartbeatCount})",
                mode = _state.value.mode
            )
            handler.postDelayed(this, SERVICE_TICK_INTERVAL_SEC * 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_BATTERY -> {
                val pct = intent.getIntExtra(EXTRA_BATTERY_PCT, 100)
                val profile = powerMachine.updateBattery(pct)
                _state.value = _state.value.copy(powerTier = profile.tier)
            }
            else -> {
                val targetMode = if (intent?.action == ACTION_START_VOLUNTEER) {
                    ProtectionServiceMode.VOLUNTEER_LISTENING
                } else {
                    ProtectionServiceMode.SOS_BROADCAST
                }
                val current = _state.value
                if (current.isActive) {
                    if (current.mode != targetMode) {
                        startForegroundSafe(targetMode)
                        _state.value = current.copy(
                            lastSummary = if (targetMode == ProtectionServiceMode.VOLUNTEER_LISTENING) {
                                "Çevredeki çağrılar dinleniyor"
                            } else {
                                "Koruma modu başlatıldı (TEST)"
                            },
                            mode = targetMode
                        )
                    }
                    return START_STICKY
                }
                startCount.incrementAndGet()
                if (!startForegroundSafe(targetMode)) {
                    _state.value = _state.value.copy(
                        isActive = false,
                        lastSummary = "Koruma modu için Bluetooth izni gerekli"
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                uptimeTracker.start(SystemClock.elapsedRealtime())
                unobserveBattery?.invoke()
                val batSrc = AndroidBatterySource(applicationContext)
                val initialSnap = batSrc.current()
                val initProfile = powerMachine.updateBattery((initialSnap.percent ?: 100).coerceIn(0, 100), initialSnap.isCharging)
                unobserveBattery = batSrc.observe { snap ->
                    val p = powerMachine.updateBattery((snap.percent ?: 100).coerceIn(0, 100), snap.isCharging)
                    _state.value = _state.value.copy(powerTier = p.tier)
                    onServiceTickCallback?.invoke(snap.percent, snap.isCharging, SystemClock.elapsedRealtime())
                }
                handler.removeCallbacks(heartbeatRunnable)
                handler.postDelayed(heartbeatRunnable, SERVICE_TICK_INTERVAL_SEC * 1000L)
                setupConnectivityUploadObserver()
                _state.value = ProtectionModeState(
                    isActive = true,
                    powerTier = initProfile.tier,
                    heartbeatCount = 0,
                    lastSummary = if (targetMode == ProtectionServiceMode.VOLUNTEER_LISTENING) {
                        "Çevredeki çağrılar dinleniyor"
                    } else {
                        "Koruma modu başlatıldı (TEST)"
                    },
                    mode = targetMode
                )
            }
        }
        return START_STICKY
    }

    private fun setupConnectivityUploadObserver() {
        unobserveConnectivity?.invoke()
        val appCtx = applicationContext
        val connectivity = AndroidConnectivityMonitor(appCtx)
        val trigger = UploadTrigger(
            isProtectionServiceRunning = { _state.value.isActive },
            isInternetAvailable = { connectivity.isInternetAvailable() },
            runDirectUpload = { onComplete ->
                uploadExecutor.execute {
                    try {
                        if (!SharedPrefsConsentStore(appCtx).load().accepted) return@execute
                        val url = ServerSettingsStore.getServerUrl(appCtx).trim()
                        if (url.isBlank()) return@execute
                        val store = AppLocalStoreProvider.get(appCtx)
                        val api = HttpUploadApi(baseUrl = url, allowInsecureHttpForTest = BuildConfig.DEBUG)
                        VerifiedOutboxSyncer(store, api, connectivity, SystemClockImpl()).syncOnce()
                    } finally {
                        onComplete()
                    }
                }
            },
            enqueueWorkManagerFallback = { OutboxSyncWorker.enqueueWhenConnected(appCtx) }
        )
        uploadTrigger = trigger
        unobserveConnectivity = connectivity.observeConnectivity { online ->
            trigger.onConnectivityChanged(online)
        }
    }

    private fun startForegroundSafe(mode: ProtectionServiceMode = ProtectionServiceMode.SOS_BROADCAST): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "CanBağı Koruma Modu", NotificationManager.IMPORTANCE_LOW)
        )
        val policy = SosScreenPowerPolicy.forActiveSos()
        val notifText = if (mode == ProtectionServiceMode.VOLUNTEER_LISTENING) {
            getString(R.string.notification_volunteer_listening)
        } else {
            getString(R.string.notification_protection_active)
        }
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(notifText)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(policy.lockScreenVisibility)
            .setOngoing(policy.ongoingNotification)
            .setAutoCancel(policy.autoCancelNotification)
            .setSilent(policy.silentNotification)
            .setForegroundServiceBehavior(policy.foregroundServiceBehavior)
            .build()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: SecurityException) {
            Log.w(SpikeConfig.LOG_TAG, "ProtectionModeService startForeground SecurityException: ${e.message}")
            false
        } catch (e: RuntimeException) {
            Log.w(SpikeConfig.LOG_TAG, "ProtectionModeService startForeground RuntimeException: ${e.message}")
            false
        }
    }

    override fun onDestroy() {
        destroyCount.incrementAndGet()
        unobserveConnectivity?.invoke()
        unobserveConnectivity = null
        unobserveBattery?.invoke()
        unobserveBattery = null
        handler.removeCallbacks(heartbeatRunnable)
        uploadExecutor.shutdownNow()
        _state.value = _state.value.copy(isActive = false, lastSummary = "Koruma modu durduruldu")
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "canbagi_protection_mode"
        const val NOTIFICATION_ID = 2001
        const val ACTION_START = "com.canbagi.app.platform.PROTECTION_START"
        const val ACTION_START_VOLUNTEER = "canbagi_volunteer_listening"
        const val ACTION_STOP = "com.canbagi.app.platform.PROTECTION_STOP"
        const val ACTION_UPDATE_BATTERY = "com.canbagi.app.platform.PROTECTION_BATTERY"
        const val EXTRA_BATTERY_PCT = "battery_pct"
        private const val HEARTBEAT_INTERVAL_SEC = 60L
        private const val SERVICE_TICK_INTERVAL_SEC = 10L

        @Volatile
        var onServiceTickCallback: ((batteryPct: Int?, isCharging: Boolean, monotonicMs: Long) -> Unit)? = null

        val startCount = AtomicInteger(0)
        val destroyCount = AtomicInteger(0)

        private val _state = MutableStateFlow(ProtectionModeState())
        val state: StateFlow<ProtectionModeState> = _state.asStateFlow()

        fun hasConnectedDeviceFgsPermissions(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return true
            }
            return listOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            ).any { perm ->
                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
            }
        }

        fun start(context: Context) {
            if (!hasConnectedDeviceFgsPermissions(context)) {
                Log.w(SpikeConfig.LOG_TAG, "ProtectionModeService.start atlandı: Bluetooth çalışma zamanı izni yok")
                return
            }
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ProtectionModeService::class.java).setAction(ACTION_START)
                )
            }.onFailure { e ->
                Log.w(SpikeConfig.LOG_TAG, "ProtectionModeService.start başarısız: ${e.message}")
            }
        }

        fun startVolunteerListening(context: Context) {
            if (!hasConnectedDeviceFgsPermissions(context)) {
                Log.w(SpikeConfig.LOG_TAG, "ProtectionModeService.startVolunteerListening atlandı: Bluetooth izni yok")
                return
            }
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ProtectionModeService::class.java).setAction(ACTION_START_VOLUNTEER)
                )
            }.onFailure { e ->
                Log.w(SpikeConfig.LOG_TAG, "ProtectionModeService.startVolunteerListening başarısız: ${e.message}")
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ProtectionModeService::class.java).setAction(ACTION_STOP))
        }
    }
}
