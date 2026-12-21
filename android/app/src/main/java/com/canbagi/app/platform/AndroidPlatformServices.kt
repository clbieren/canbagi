package com.canbagi.app.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.canbagi.app.BuildConfig
import com.canbagi.app.domain.BatterySnapshot
import com.canbagi.app.domain.BatterySource
import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.ConnectivityMonitor
import com.canbagi.app.domain.EmergencyDialer
import com.canbagi.app.domain.LocalStore
import com.canbagi.app.domain.LocationSnapshot
import com.canbagi.app.domain.LocationSource
import com.canbagi.app.domain.NetworkStateTracker
import com.canbagi.app.domain.VerifiedOutboxSyncer
import kotlinx.coroutines.flow.StateFlow
import com.canbagi.app.spike.SpikeConfig
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.StoredMessageRecord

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

/**
 * Çevrimdışı/GSM ara sıra geldiğinde kullanıcının kendi SMS uygulamasını koordinatlı taslakla açar.
 * `SEND_SMS` izni İSTEMEZ ve kullanıcı onayı olmadan gizli gönderim YAPMAZ.
 */
class AndroidEmergencySmsLauncher(private val context: Context) {
    fun openSmsDraft(body: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                putExtra("sms_body", body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

class AndroidConnectivityMonitor(
    private val context: Context,
    debounceMs: Long = 1_000L,
    onTransition: (Boolean) -> Unit = {}
) : ConnectivityMonitor {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val tracker = NetworkStateTracker(
        clock = SystemClockImpl(),
        scheduleDelayed = { delayMs, action -> mainHandler.postDelayed(action, delayMs) },
        postToMain = { block ->
            if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
        },
        debounceMs = debounceMs,
        onTransition = onTransition
    )
    val isOnlineFlow: StateFlow<Boolean> get() = tracker.isOnline

    init {
        runCatching {
            val activeNet = cm?.activeNetwork
            val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
            if (activeNet != null && caps != null) {
                tracker.seedInitialNetwork(
                    networkId = activeNet.networkHandle,
                    hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                    isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                )
            }
        }
    }

    override fun isInternetAvailable(): Boolean = tracker.isOnlineNow()

    override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit {
        val manager = cm ?: return {}
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                tracker.onAvailable(network.networkHandle)
                onChanged(tracker.isOnlineNow())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val validated = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                tracker.onCapabilitiesChanged(network.networkHandle, hasInternet, validated)
                onChanged(tracker.isOnlineNow())
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                tracker.onBlockedStatusChanged(network.networkHandle, blocked)
                onChanged(tracker.isOnlineNow())
            }

            override fun onLost(network: Network) {
                tracker.onLost(network.networkHandle)
                onChanged(tracker.isOnlineNow())
            }

            override fun onUnavailable() {
                tracker.onUnavailable()
                onChanged(false)
            }
        }
        runCatching { manager.registerNetworkCallback(request, callback) }
        return { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
}

/**
 * Faz 9 A1 — Kalıcı yerel depo sağlayıcısı: Gerçek Android cihazda Room + SQLCipher açar.
 * Yalnızca SQLCipher yerli kütüphanesinin yüklenemediği JVM test ortamında bellek içi yedek kullanılır.
 */
object AppLocalStoreProvider {
    @Volatile
    private var cachedStore: LocalStore? = null

    @Volatile
    var lastFallbackUserMessage: String? = null
        private set

    @Volatile
    var activeStoreBackendLabel: String = "BILINMIYOR"
        private set

    fun get(context: Context): LocalStore {
        cachedStore?.let { return it }
        synchronized(this) {
            cachedStore?.let { return it }
            var fallbackReason: String? = null
            val outcome = com.canbagi.app.domain.ResilientLocalStoreOpener(
                openEncryptedStore = {
                    val db = CanBagiDatabase.openEncrypted(context.applicationContext)
                    RoomSqlCipherLocalStore(db)
                },
                createInMemoryFallback = { FallbackInMemoryLocalStore() },
                onStoreFallbackLogged = { detail ->
                    fallbackReason = detail
                    Log.w(SpikeConfig.LOG_TAG, "RoomSqlCipher açılamadı ($detail); bellek içi yedek etkin")
                }
            ).openSafely()
            lastFallbackUserMessage = outcome.userMessage
            activeStoreBackendLabel = if (outcome.isPersistentEncrypted) {
                "ROOM_SQLCIPHER"
            } else {
                "IN_MEMORY_FALLBACK (${fallbackReason ?: "unknown"})"
            }
            cachedStore = outcome.store
            return outcome.store
        }
    }

    internal fun resetForTest() {
        cachedStore = null
        lastFallbackUserMessage = null
        activeStoreBackendLabel = "BILINMIYOR"
    }
}

internal class FallbackInMemoryLocalStore : LocalStore {
    private val delegate = InMemoryMessageStore()
    private val acks = LinkedHashMap<String, Long>()
    private val sightings = LinkedHashMap<String, ByteArray>()
    override fun upsert(record: StoredMessageRecord, nowMs: Long) = delegate.upsert(record, nowMs)
    override fun findByKey(key: String) = delegate.findByKey(key)
    override fun allRecords() = delegate.allRecords()
    override fun pruneExpired(nowMs: Long) = delegate.pruneExpired(nowMs)
    override fun markUploaded(key: String) = delegate.markUploaded(key)
    override fun remove(key: String): Boolean = delegate.remove(key)
    override fun count() = delegate.count()
    override fun totalPayloadBytes() = delegate.totalPayloadBytes()
    override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {
        sightings[sightingId] = canonicalBytes
    }
    override fun pendingSightingIds(): List<String> = sightings.keys.filter { !acks.containsKey(it) }
    override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
    override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
}

/**
 * Faz 9 A2(e)(f) — Koruma Modu niyetini kalıcı olarak saklar (BOOT_COMPLETED YOKTUR).
 * Sistem FGS'yi kapattığında uygulama tekrar açılınca "Koruma Modu durdu" uyarısı göstermek için kullanılır.
 */
object ProtectionDesiredStore {
    private const val PREFS_NAME = "canbagi_protection_prefs"
    private const val KEY_DESIRED = "protection_desired"

    fun isDesired(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_DESIRED, false)

    fun setDesired(context: Context, desired: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DESIRED, desired)
            .apply()
    }
}

/**
 * Faz 9 A1 — Gerçek Outbox senkronizasyon işçisi (Room+SQLCipher -> HttpUploadApi -> VerifiedOutboxSyncer).
 * İnternet bağlantısı geldiğinde bekleyen kayıtları sunucuya yükler ve imzalı ACK olmadan silmez.
 */
class OutboxSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        if (!com.canbagi.app.domain.SharedPrefsConsentStore(applicationContext).load().accepted) {
            return Result.success()
        }
        val url = ServerSettingsStore.getServerUrl(applicationContext).trim()
        if (url.isBlank()) {
            Log.i(SpikeConfig.LOG_TAG, "OUTBOX_SYNC_SKIP server_url_empty")
            return Result.success()
        }
        val store = AppLocalStoreProvider.get(applicationContext)
        val api = HttpUploadApi(baseUrl = url, allowInsecureHttpForTest = BuildConfig.DEBUG)
        // WorkManager NetworkType.CONNECTED kısıtı ağı zaten doğrular; dinlenmeyen AndroidConnectivityMonitor hep false dönerdi.
        val workerConnectivity = object : ConnectivityMonitor {
            override fun isInternetAvailable(): Boolean = true
            override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit = {}
        }
        val syncer = VerifiedOutboxSyncer(
            store = store,
            uploadApi = api,
            connectivity = workerConnectivity,
            clock = SystemClockImpl()
        )
        val summary = syncer.syncOnce()
        Log.i(
            SpikeConfig.LOG_TAG,
            "OUTBOX_SYNC_DONE uploaded=${summary.uploadedCount} permRej=${summary.permanentRejectedCount} " +
                "transient=${summary.transientFailedCount} pending=${summary.pendingRemaining}"
        )
        return if (summary.transientFailedCount > 0) Result.retry() else Result.success()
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
 * Faz 11 G7 — Gerçek pil seviyesi ve şarj durumunu BatteryManager + ACTION_BATTERY_CHANGED üzerinden okur.
 */
class AndroidBatterySource(private val context: Context) : BatterySource {
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun current(): BatterySnapshot {
        val sticky = runCatching {
            ContextCompat.registerReceiver(
                context,
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.getOrNull()
        val fromSticky = parseIntent(sticky)
        if (fromSticky.percent != null) return fromSticky

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val propPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        val charging = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            bm?.isCharging == true
        } else false
        return BatterySnapshot(percent = propPct, isCharging = charging)
    }

    override fun observe(onChanged: (BatterySnapshot) -> Unit): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val snap = parseIntent(intent)
                mainHandler.post { onChanged(snap) }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
        return { runCatching { context.unregisterReceiver(receiver) } }
    }

    private fun parseIntent(intent: Intent?): BatterySnapshot {
        if (intent == null) return BatterySnapshot(percent = null, isCharging = false)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return BatterySnapshot(percent = pct, isCharging = charging)
    }
}

/**
 * Faz 2 B3: Konum kaynağı soyutlaması (koordinat loglama YOK).
 */
class PassiveNoOpLocationSource : LocationSource {
    override fun lastKnownLocation(): LocationSnapshot? = null
}
