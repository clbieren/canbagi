package com.canbagi.app.spike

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
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.canbagi.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FgsStatus(
    val isRunning: Boolean = false,
    val mode: String = "IDLE",
    val heartbeatCount: Int = 0,
    val elapsedSeconds: Long = 0L,
    val maxGapSeconds: Long = 0L,
    val isBatteryOptimizationIgnored: Boolean = false,
    val lastEvent: String = "FGS kapalı"
)

/**
 * Ekran kapalı FGS süreklilik nabız ve gecikme/duraklama hesaplayıcısı (birim testle doğrulanır).
 */
class FgsUptimeTracker(private val expectedIntervalSec: Long = 30L) {
    private var startTimeMs: Long = 0L
    private var lastTickMs: Long = 0L
    var heartbeatCount: Int = 0
        private set
    var maxGapSeconds: Long = 0L
        private set
    var stallCount: Int = 0
        private set

    fun start(nowElapsedMs: Long) {
        startTimeMs = nowElapsedMs
        lastTickMs = nowElapsedMs
        heartbeatCount = 0
        maxGapSeconds = 0L
        stallCount = 0
    }

    fun recordHeartbeat(nowElapsedMs: Long): Long {
        if (nowElapsedMs < lastTickMs) return 0L
        val gapSec = (nowElapsedMs - lastTickMs) / 1000L
        lastTickMs = nowElapsedMs
        heartbeatCount++
        if (gapSec > maxGapSeconds) {
            maxGapSeconds = gapSec
        }
        // Beklenen aralığın 2 katından fazla boşluk OEM Doze/kısıtlama işareti sayılır
        if (gapSec > expectedIntervalSec * 2) {
            stallCount++
        }
        return (nowElapsedMs - startTimeMs) / 1000L
    }
}

/**
 * Modül 4: Foreground Service (foregroundServiceType="connectedDevice") ile
 * ekran kapalı BLE yayın/tarama sürekliliği ölçüm servisi (R-02, R-08).
 */
class SpikeBleForegroundService : Service() {

    private var legacyTester: LegacyBleTester? = null
    private val handler = Handler(Looper.getMainLooper())
    private val tracker = FgsUptimeTracker(HEARTBEAT_INTERVAL_SEC)
    private var activeMode: String = MODE_ADV_AND_SCAN

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            val elapsedSec = tracker.recordHeartbeat(SystemClock.elapsedRealtime())
            val ignoringOpt = isIgnoringBatteryOptimizations(this@SpikeBleForegroundService)
            Log.i(
                SpikeConfig.LOG_TAG,
                "MODULE4_FGS_HEARTBEAT mode=$activeMode count=${tracker.heartbeatCount} " +
                    "elapsedSec=$elapsedSec maxGapSec=${tracker.maxGapSeconds} " +
                    "stalls=${tracker.stallCount} batteryOptIgnored=$ignoringOpt"
            )
            _status.value = _status.value.copy(
                isRunning = true,
                mode = activeMode,
                heartbeatCount = tracker.heartbeatCount,
                elapsedSeconds = elapsedSec,
                maxGapSeconds = tracker.maxGapSeconds,
                isBatteryOptimizationIgnored = ignoringOpt,
                lastEvent = "Nabız #${tracker.heartbeatCount} (${elapsedSec / 60} dk, maxBoşluk=${tracker.maxGapSeconds}s)"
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
            ACTION_START -> {
                activeMode = intent.getStringExtra(EXTRA_MODE) ?: MODE_ADV_AND_SCAN
                startForegroundSafe()
                startBleWork(activeMode)
            }
        }
        return START_STICKY
    }

    private fun startForegroundSafe() {
        createNotificationChannel()
        val notification = buildNotification(activeMode)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startBleWork(mode: String) {
        legacyTester?.release()
        val tester = LegacyBleTester(this) { /* FGS kendi nabız ve Logcat durumunu raporlar */ }
        legacyTester = tester

        when (mode) {
            MODE_ADV_ONLY -> tester.startLegacyAdvertising(includeScanResponse = true)
            MODE_SCAN_ONLY -> tester.startLegacyScan()
            else -> {
                tester.startLegacyAdvertising(includeScanResponse = true)
                tester.startLegacyScan()
            }
        }

        tracker.start(SystemClock.elapsedRealtime())
        handler.removeCallbacks(heartbeatRunnable)
        handler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_SEC * 1000L)

        val ignoringOpt = isIgnoringBatteryOptimizations(this)
        Log.i(SpikeConfig.LOG_TAG, "MODULE4_FGS_STARTED mode=$mode batteryOptIgnored=$ignoringOpt")
        _status.value = FgsStatus(
            isRunning = true,
            mode = mode,
            heartbeatCount = 0,
            elapsedSeconds = 0L,
            maxGapSeconds = 0L,
            isBatteryOptimizationIgnored = ignoringOpt,
            lastEvent = "FGS başlatıldı ($mode)"
        )
    }

    override fun onDestroy() {
        handler.removeCallbacks(heartbeatRunnable)
        legacyTester?.release()
        legacyTester = null
        Log.i(
            SpikeConfig.LOG_TAG,
            "MODULE4_FGS_STOPPED count=${tracker.heartbeatCount} maxGapSec=${tracker.maxGapSeconds}"
        )
        _status.value = _status.value.copy(
            isRunning = false,
            lastEvent = "FGS durduruldu (toplam nabız=${tracker.heartbeatCount})"
        )
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "CanBağı Spike BLE Test Servisi",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(mode: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Modül 4 FGS Testi Aktif ($mode) — TEST")
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "canbagi_spike_fgs"
        const val NOTIFICATION_ID = 4001
        const val ACTION_START = "com.canbagi.app.spike.FGS_START"
        const val ACTION_STOP = "com.canbagi.app.spike.FGS_STOP"
        const val EXTRA_MODE = "mode"
        const val MODE_ADV_ONLY = "ADV_ONLY"
        const val MODE_SCAN_ONLY = "SCAN_ONLY"
        const val MODE_ADV_AND_SCAN = "ADV_AND_SCAN"
        const val HEARTBEAT_INTERVAL_SEC = 30L

        private val _status = MutableStateFlow(FgsStatus())
        val status: StateFlow<FgsStatus> = _status.asStateFlow()

        fun start(context: Context, mode: String = MODE_ADV_AND_SCAN) {
            val intent = Intent(context, SpikeBleForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MODE, mode)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SpikeBleForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun isIgnoringBatteryOptimizations(context: Context): Boolean {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            return pm.isIgnoringBatteryOptimizations(context.packageName)
        }
    }
}
