package com.canbagi.app.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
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

data class ProtectionModeState(
    val isActive: Boolean = false,
    val powerTier: PowerTier = PowerTier.TIER_HIGH_50_PLUS,
    val heartbeatCount: Int = 0,
    val lastSummary: String = "Koruma modu kapalı"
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
    private var uploadTrigger: UploadTrigger? = null

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            val elapsedSec = uptimeTracker.recordHeartbeat(SystemClock.elapsedRealtime())
            val tier = powerMachine.currentTier
            Log.i(
                SpikeConfig.LOG_TAG,
                "PHASE2_PROTECTION_HB count=${uptimeTracker.heartbeatCount} elapsedSec=$elapsedSec tier=${tier.name}"
            )
            _state.value = ProtectionModeState(
                isActive = true,
                powerTier = tier,
                heartbeatCount = uptimeTracker.heartbeatCount,
                lastSummary = "Koruma aktif (${tier.name}, nabız #${uptimeTracker.heartbeatCount})"
            )
            handler.postDelayed(this, HEARTBEAT_INTERVAL_SEC * 1000L)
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
                startCount.incrementAndGet()
                startForegroundSafe()
                uptimeTracker.start(SystemClock.elapsedRealtime())
                handler.removeCallbacks(heartbeatRunnable)
                handler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_SEC * 1000L)
                setupConnectivityUploadObserver()
                _state.value = ProtectionModeState(
                    isActive = true,
                    powerTier = powerMachine.currentTier,
                    heartbeatCount = 0,
                    lastSummary = "Koruma modu başlatıldı (TEST)"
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

    private fun startForegroundSafe() {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "CanBağı Koruma Modu", NotificationManager.IMPORTANCE_LOW)
        )
        val policy = SosScreenPowerPolicy.forActiveSos()
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_protection_active))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(policy.lockScreenVisibility)
            .setOngoing(policy.ongoingNotification)
            .setAutoCancel(policy.autoCancelNotification)
            .setSilent(policy.silentNotification)
            .setForegroundServiceBehavior(policy.foregroundServiceBehavior)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        destroyCount.incrementAndGet()
        unobserveConnectivity?.invoke()
        unobserveConnectivity = null
        handler.removeCallbacks(heartbeatRunnable)
        uploadExecutor.shutdownNow()
        _state.value = _state.value.copy(isActive = false, lastSummary = "Koruma modu durduruldu")
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "canbagi_protection_mode"
        const val NOTIFICATION_ID = 2001
        const val ACTION_START = "com.canbagi.app.platform.PROTECTION_START"
        const val ACTION_STOP = "com.canbagi.app.platform.PROTECTION_STOP"
        const val ACTION_UPDATE_BATTERY = "com.canbagi.app.platform.PROTECTION_BATTERY"
        const val EXTRA_BATTERY_PCT = "battery_pct"
        private const val HEARTBEAT_INTERVAL_SEC = 60L

        val startCount = AtomicInteger(0)
        val destroyCount = AtomicInteger(0)

        private val _state = MutableStateFlow(ProtectionModeState())
        val state: StateFlow<ProtectionModeState> = _state.asStateFlow()

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ProtectionModeService::class.java).setAction(ACTION_START)
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ProtectionModeService::class.java).setAction(ACTION_STOP))
        }
    }
}
