package com.canbagi.app.sdk

import android.content.Context
import com.canbagi.app.BuildConfig
import com.canbagi.app.domain.LocalStore
import com.canbagi.app.domain.OutboxSyncSummary
import com.canbagi.app.domain.VerifiedOutboxSyncer
import com.canbagi.app.platform.AndroidConnectivityMonitor
import com.canbagi.app.platform.AppCryptoProvider
import com.canbagi.app.platform.AppLocalStoreProvider
import com.canbagi.app.platform.DeviceRegistrationClient
import com.canbagi.app.platform.HmacKeyStore
import com.canbagi.app.platform.HttpUploadApi
import com.canbagi.app.platform.RegistrationResult
import com.canbagi.app.platform.ServerSettingsStore
import com.canbagi.app.platform.SystemClockImpl
import java.util.concurrent.atomic.AtomicReference

/**
 * B2B / operatör entegrasyonu için Activity bağımsız CanBağı SDK yapılandırması.
 */
data class CanBagiSdkConfig(
    val serverBaseUrl: String,
    val allowInsecureHttpForTest: Boolean = BuildConfig.DEBUG,
    val maxUploadRetries: Int = 3
)

data class CanBagiSdkStatus(
    val initialized: Boolean,
    val serverBaseUrl: String,
    val deviceRegistered: Boolean,
    val pendingOutboxCount: Int,
    val lastErrorNote: String?
)

/**
 * MainActivity'den bağımsız, gömülebilir CanBağı SDK cephesi.
 * Kurum/operatör uygulamaları bu tek giriş noktasıyla cihaz kaydı ve imzalı ACK doğrulamalı outbox eşitleme yapabilir.
 */
class CanBagiSdk {
    private data class Runtime(
        val appContext: Context,
        val config: CanBagiSdkConfig,
        val store: LocalStore,
        val syncer: VerifiedOutboxSyncer,
        val registrationClient: DeviceRegistrationClient,
        val unobserveConnectivity: () -> Unit
    )

    private val runtimeRef = AtomicReference<Runtime?>(null)

    fun initialize(context: Context, config: CanBagiSdkConfig) {
        val appCtx = context.applicationContext
        val validated = ServerSettingsStore.validateUrl(
            rawUrl = config.serverBaseUrl,
            allowHttp = config.allowInsecureHttpForTest
        ).getOrThrow()
        if (validated.isNotBlank()) {
            ServerSettingsStore.saveServerUrl(appCtx, validated)
        }
        val cleanConfig = config.copy(serverBaseUrl = validated)
        val store = AppLocalStoreProvider.get(appCtx)
        val connectivity = AndroidConnectivityMonitor(appCtx)
        val unobserveConnectivity = connectivity.observeConnectivity {}
        val uploadApi = HttpUploadApi(
            baseUrl = cleanConfig.serverBaseUrl,
            allowInsecureHttpForTest = cleanConfig.allowInsecureHttpForTest,
            maxRetries = cleanConfig.maxUploadRetries,
            onServerPublicKeyDiscovered = { pubX509 ->
                ServerSettingsStore.saveServerPublicKeyX509(appCtx, pubX509)
            }
        )
        val syncer = VerifiedOutboxSyncer(
            store = store,
            uploadApi = uploadApi,
            connectivity = connectivity,
            clock = SystemClockImpl()
        )
        val regClient = DeviceRegistrationClient(
            baseUrl = cleanConfig.serverBaseUrl,
            allowInsecureHttpForTest = cleanConfig.allowInsecureHttpForTest
        )
        val prev = runtimeRef.getAndSet(Runtime(appCtx, cleanConfig, store, syncer, regClient, unobserveConnectivity))
        prev?.unobserveConnectivity?.invoke()
    }

    fun status(): CanBagiSdkStatus {
        val rt = runtimeRef.get()
            ?: return CanBagiSdkStatus(
                initialized = false,
                serverBaseUrl = "",
                deviceRegistered = false,
                pendingOutboxCount = 0,
                lastErrorNote = null
            )
        return CanBagiSdkStatus(
            initialized = true,
            serverBaseUrl = rt.config.serverBaseUrl,
            deviceRegistered = AppCryptoProvider.hasRegisteredDeviceKey(rt.appContext),
            pendingOutboxCount = rt.syncer.pendingCount(),
            lastErrorNote = rt.syncer.lastErrorNote
        )
    }

    fun registerDevice(
        hmacKeyStore: HmacKeyStore,
        appVersion: String = BuildConfig.VERSION_NAME
    ): RegistrationResult {
        val rt = checkNotNull(runtimeRef.get()) { "CanBagiSdk.initialize() önce çağrılmalıdır" }
        val signer = AppCryptoProvider.createSignerProvider(rt.appContext).getSigner()
        return rt.registrationClient.register(signer = signer, hmacKeyStore = hmacKeyStore, appVersion = appVersion)
    }

    fun syncOutbox(): OutboxSyncSummary {
        val rt = checkNotNull(runtimeRef.get()) { "CanBagiSdk.initialize() önce çağrılmalıdır" }
        return rt.syncer.syncOnce()
    }

    fun shutdown() {
        runtimeRef.getAndSet(null)?.unobserveConnectivity?.invoke()
    }
}
