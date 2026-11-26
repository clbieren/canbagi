package com.canbagi.app.spike

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.canbagi.protocol.MiniBeaconCodec

data class PendingScanSummary(
    val isRegistered: Boolean,
    val hitCount: Int,
    val lastHitSummary: String
)

object PendingScanLogFormatter {
    fun formatHit(
        hitCount: Int,
        callbackType: Int,
        resultCount: Int,
        firstSeq: Int?,
        firstRssi: Int?
    ): String {
        return "hit=#$hitCount cbType=$callbackType results=$resultCount " +
            "seq=${firstSeq ?: "NA"} rssi=${firstRssi ?: "NA"}"
    }
}

/**
 * Modül 5: PendingIntent tabanlı filtreli arka plan taraması alıcısı (R-06).
 * Explicit component Intent kullandığı için Android 14+ FLAG_MUTABLE güvenlik kuralıyla uyumludur.
 * Koordinat veya kişisel veri kaydetmez/loglamaz.
 */
class PendingScanReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PendingIntentScanManager.ACTION_PENDING_SCAN_RESULT) return

        val errorCode = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, -1)
        if (errorCode != -1) {
            Log.w(SpikeConfig.LOG_TAG, "MODULE5_PENDING_ERR code=$errorCode")
            PendingIntentScanManager.recordEvent(context, incrementHit = false, summary = "Hata kodu=$errorCode")
            return
        }

        val callbackType = intent.getIntExtra(BluetoothLeScanner.EXTRA_CALLBACK_TYPE, -1)
        val results: List<ScanResult> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT, ScanResult::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT)
        } ?: emptyList()

        val first = results.firstOrNull()
        val firstPayload = first?.scanRecord?.getManufacturerSpecificData(SpikeConfig.TEST_COMPANY_ID)
        val firstDecoded = firstPayload?.let { runCatching { MiniBeaconCodec.decode(it) }.getOrNull() }

        val newCount = PendingIntentScanManager.getHitCount(context) + 1
        val line = PendingScanLogFormatter.formatHit(
            hitCount = newCount,
            callbackType = callbackType,
            resultCount = results.size,
            firstSeq = firstDecoded?.seq,
            firstRssi = first?.rssi
        )
        Log.i(SpikeConfig.LOG_TAG, "MODULE5_PENDING_RX $line")
        PendingIntentScanManager.recordEvent(context, incrementHit = true, summary = line)
    }
}

object PendingIntentScanManager {
    const val ACTION_PENDING_SCAN_RESULT = "com.canbagi.app.spike.ACTION_PENDING_SCAN_RESULT"
    private const val REQUEST_CODE = 5001
    private const val PREFS_NAME = "canbagi_spike_module5"
    private const val KEY_REGISTERED = "registered"
    private const val KEY_HIT_COUNT = "hit_count"
    private const val KEY_LAST_SUMMARY = "last_summary"

    @SuppressLint("MissingPermission")
    fun startPendingScan(context: Context): String {
        if (BlePermissions.missingPermissions(context).isNotEmpty()) {
            return "Hata: BLE izinleri eksik"
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
            ?: return "Hata: BluetoothLeScanner kullanılamıyor"

        val filter = ScanFilter.Builder()
            .setManufacturerData(SpikeConfig.TEST_COMPANY_ID, byteArrayOf())
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()

        val pendingIntent = buildPendingIntent(context)
        val resultCode = runCatching {
            scanner.startScan(listOf(filter), settings, pendingIntent)
        }.getOrElse { err ->
            Log.e(SpikeConfig.LOG_TAG, "MODULE5_START_EXC: ${err.javaClass.simpleName}")
            return "İstisna: ${err.javaClass.simpleName}"
        }

        val ok = resultCode == 0
        prefs(context).edit()
            .putBoolean(KEY_REGISTERED, ok)
            .putString(KEY_LAST_SUMMARY, if (ok) "PendingIntent kayıtlı (LOW_POWER)" else "Kayıt hatası: $resultCode")
            .apply()
        Log.i(SpikeConfig.LOG_TAG, "MODULE5_START resultCode=$resultCode ok=$ok")
        return if (ok) "PendingIntent tarama başlatıldı" else "Başlatma hatası: $resultCode"
    }

    @SuppressLint("MissingPermission")
    fun stopPendingScan(context: Context): String {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val scanner = btManager?.adapter?.bluetoothLeScanner
        val pendingIntent = buildPendingIntent(context)
        runCatching { scanner?.stopScan(pendingIntent) }
        prefs(context).edit()
            .putBoolean(KEY_REGISTERED, false)
            .putString(KEY_LAST_SUMMARY, "PendingIntent durduruldu")
            .apply()
        Log.i(SpikeConfig.LOG_TAG, "MODULE5_STOP")
        return "PendingIntent tarama durduruldu"
    }

    fun readSummary(context: Context): PendingScanSummary {
        val p = prefs(context)
        return PendingScanSummary(
            isRegistered = p.getBoolean(KEY_REGISTERED, false),
            hitCount = p.getInt(KEY_HIT_COUNT, 0),
            lastHitSummary = p.getString(KEY_LAST_SUMMARY, "Henüz kayıt yok") ?: "Henüz kayıt yok"
        )
    }

    fun resetCounter(context: Context) {
        prefs(context).edit()
            .putInt(KEY_HIT_COUNT, 0)
            .putString(KEY_LAST_SUMMARY, "Sayaç sıfırlandı")
            .apply()
    }

    internal fun getHitCount(context: Context): Int = prefs(context).getInt(KEY_HIT_COUNT, 0)

    internal fun recordEvent(context: Context, incrementHit: Boolean, summary: String) {
        val p = prefs(context)
        val count = if (incrementHit) p.getInt(KEY_HIT_COUNT, 0) + 1 else p.getInt(KEY_HIT_COUNT, 0)
        p.edit()
            .putInt(KEY_HIT_COUNT, count)
            .putString(KEY_LAST_SUMMARY, summary)
            .apply()
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        // Explicit Intent: Android 14+ güvenlik kuralı gereği FLAG_MUTABLE yalnızca explicit Intent ile kullanılır.
        val intent = Intent(context, PendingScanReceiver::class.java).apply {
            action = ACTION_PENDING_SCAN_RESULT
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
