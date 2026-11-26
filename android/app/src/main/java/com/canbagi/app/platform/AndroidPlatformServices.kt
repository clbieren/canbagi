package com.canbagi.app.platform

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.ConnectivityMonitor
import com.canbagi.app.domain.EmergencyDialer
import com.canbagi.app.domain.LocationSnapshot
import com.canbagi.app.domain.LocationSource
import com.canbagi.app.domain.UploadApi
import com.canbagi.app.spike.SpikeConfig
import java.util.concurrent.CopyOnWriteArrayList

class SystemClockImpl : Clock {
    override fun monotonicMs(): Long = SystemClock.elapsedRealtime()
    override fun epochSecondsHint(): Long = System.currentTimeMillis() / 1000L
}

/**
 * ADR-002: 112 acil araması YALNIZCA Intent.ACTION_DIAL ile telefon arayüzünü açar.
 * CALL_PHONE ve otomatik arama KESİNLİKLE YOKTUR.
 */
class AndroidEmergencyDialer(private val context: Context) : EmergencyDialer {
    override fun open112Dialer(): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

class AndroidConnectivityMonitor(private val context: Context) : ConnectivityMonitor {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    override fun isInternetAvailable(): Boolean {
        val active = cm?.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit {
        val manager = cm ?: return {}
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onChanged(true)
            override fun onLost(network: Network) = onChanged(isInternetAvailable())
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        return { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
}

/**
 * Faz 2 B3: Sunucu/REST istemcisi YOKTUR (Faz 3). Bellek içi sahte UploadApi.
 */
class FakeInMemoryUploadApi : UploadApi {
    val uploadedKeys = CopyOnWriteArrayList<String>()
    override fun uploadRecord(itemKey: String, payloadBytes: ByteArray): Boolean {
        uploadedKeys.add(itemKey)
        return true
    }
}

/**
 * Faz 2 B3: İnternet geldiğinde outbox senkronizasyonu için WorkManager işçisi (CİHAZ TESTİ BEKLİYOR).
 * Gerçek REST istemcisi çağırmaz; Faz 3'te UploadApi gerçek sunucu istemcisiyle değiştirilir.
 */
class OutboxSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        Log.i(SpikeConfig.LOG_TAG, "PHASE2_WORKMANAGER_OUTBOX_TICK (fake UploadApi — Faz 3 bekliyor)")
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "canbagi_outbox_sync"

        fun enqueueWhenConnected(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<OutboxSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, req)
        }
    }
}

/**
 * Faz 2 B3: Konum kaynağı soyutlaması (koordinat loglama YOK).
 */
class PassiveNoOpLocationSource : LocationSource {
    override fun lastKnownLocation(): LocationSnapshot? = null
}
