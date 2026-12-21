package com.canbagi.server.config

enum class AppEnv(val value: String) {
    PROD("prod"),
    DEV("dev"),
    TEST("test");

    companion object {
        fun parse(raw: String?): AppEnv = when (raw?.trim()?.lowercase()) {
            "prod", "production" -> PROD
            "test" -> TEST
            "dev", "development", null, "" -> DEV
            else -> throw IllegalArgumentException("Geçersiz APP_ENV değeri: $raw (beklenen: prod, dev, test)")
        }
    }
}

/**
 * Faz 3 / 3.1 Sunucu yapılandırması.
 * Tüm güven skoru eşikleri, kayıt olgunluk süresi ve kümeleme parametreleri "başlangıç hipotezi"dir.
 * Kodda gömülü varsayılan sır (JWT secret vb.) BULUNMAZ; üretimde (APP_ENV=prod) eksik/zayıf sır sunucuyu başlatmaz.
 */
data class TrustScoreConfig(
    // "başlangıç hipotezi" — kural tabanlı şeffaf güven puanlama ağırlıkları
    val validSignatureBonus: Int = 35,
    val registeredDeviceBonus: Int = 20,
    val recentRegisteredDeviceBonus: Int = 5,            // <24 saat önce kayıtlı cihaz — "başlangıç hipotezi"
    val matureRegistrationAgeSeconds: Long = 24L * 3600L, // 24 saat — "başlangıç hipotezi"
    val observerDiminishingBonuses: List<Int> = listOf(15, 10, 7, 5, 3),
    val maxObserverBonus: Int = 40,
    val unregisteredPenalty: Int = -20,
    val inconsistentSightingPenalty: Int = -25,
    val mockLocationPenalty: Int = -30,
    val autoTriggerPenalty: Int = -15,
    val oldAgeThresholdMinutes: Int = 360,     // 6 saat — başlangıç hipotezi
    val oldAgePenalty: Int = -15,
    val veryOldAgeThresholdMinutes: Int = 1440, // 24 saat — başlangıç hipotezi
    val veryOldAgePenalty: Int = -25,
    // Seviye eşikleri — "başlangıç hipotezi"
    val lowThreshold: Int = 25,
    val mediumThreshold: Int = 50,
    val highThreshold: Int = 75
)

data class RateLimitConfig(
    val maxUploadsPerDevicePerMinute: Int = 60,
    val maxUploadsPerObserverPerMinute: Int = 120,
    val maxRegistrationsPerIpPerMinute: Int = 30,
    val maxRegistrationsGlobalPerMinute: Int = 200,
    val registrationBurstWarningPerMinute: Int = 100, // Toplu kayıt patlaması uyarı eşiği
    val maxLoginAttemptsPerIpPerMinute: Int = 10
)

data class ClusteringConfig(
    // "başlangıç hipotezi" — aynı enkaz/bina çevresi kümeleme yarıçapı (metre)
    val dbscanEpsMeters: Double = 50.0,
    val dbscanMinPoints: Int = 1,
    val unresolvedCandidateRadiusMeters: Double = 250.0,
    val unresolvedCandidateWindowSeconds: Long = 3600L,
    val unresolvedCandidateMinObservers: Int = 2
)

data class RetentionConfig(
    // ADR-016: "başlangıç hipotezi" — KVKK hukuki görüş bekliyor, onaylı DEĞİL
    val anonymizeClosedAfterDays: Int = 30,
    val deleteClosedAfterDays: Int = 180
)

data class ServerConfig(
    val appEnv: AppEnv = AppEnv.TEST,
    val port: Int = 8080,
    val allowInsecureHttpTest: Boolean = false,
    val dbUrl: String? = null,
    val hasSeedAdminEnv: Boolean = false,
    val maxEnvelopeCompressedBytes: Int = 256 * 1024,     // 256 KiB
    val maxEnvelopeDecompressedBytes: Int = 2 * 1024 * 1024, // 2 MiB (gzip bombası koruması)
    val maxRecordsPerEnvelope: Int = 500,
    val maxPageLimit: Int = 200,
    val maxTtlMinutes: Int = 7 * 24 * 60,                 // 7 gün (10080 dk)
    val observerConsistencyThresholdMeters: Double = 250.0, // Varsayılan 250 m
    val sightingDedupWindowMinutes: Int = 5,
    val jwtSecret: String = "",                           // Kodda gömülü varsayılan sır YOK!
    val keyWrapMasterKeyB64: String? = null,
    val ackSignerPrivateKeyPkcs8B64: String? = null,
    val jwtIssuer: String = "canbagi-server",
    val jwtAudience: String = "canbagi-panel",
    val jwtClockSkewLeewaySeconds: Long = 5L,             // Küçük saat sapması toleransı (5 sn)
    val require2faForMutations: Boolean = false,
    val trustConfig: TrustScoreConfig = TrustScoreConfig(),
    val rateLimitConfig: RateLimitConfig = RateLimitConfig(),
    val clusteringConfig: ClusteringConfig = ClusteringConfig(),
    val retentionConfig: RetentionConfig = RetentionConfig()
) {
    /**
     * Faz 3.1 A5 + Faz 4.1 A4: Üretim profilinde (APP_ENV=prod) eksik/zayıf sır,
     * ALLOW_INSECURE_HTTP_TEST, eksik CANBAGI_DB_URL veya CANBAGI_SEED_ADMIN_* varsa sunucu BAŞLAMAZ.
     */
    fun validateStartup() {
        val forbiddenWeakFragments = listOf("replace_with", "changeme", "dev-only", "example", "secret123")
        if (jwtSecret.isBlank()) {
            throw IllegalStateException("CANBAGI_JWT_SECRET ortam değişkeni zorunludur (kodda varsayılan sır yoktur)")
        }
        if (appEnv == AppEnv.PROD) {
            if (jwtSecret.length < 32) {
                throw IllegalStateException("APP_ENV=prod için CANBAGI_JWT_SECRET en az 32 karakter olmalıdır")
            }
            if (forbiddenWeakFragments.any { jwtSecret.contains(it, ignoreCase = true) }) {
                throw IllegalStateException("APP_ENV=prod için örnek/zayıf JWT sırrı kullanılamaz")
            }
            if (allowInsecureHttpTest) {
                throw IllegalStateException("ALLOW_INSECURE_HTTP_TEST yalnızca APP_ENV=test ortamında etkinleştirilebilir; prod'da yasaktır")
            }
            if (dbUrl.isNullOrBlank()) {
                throw IllegalStateException("APP_ENV=prod için CANBAGI_DB_URL zorunludur (bellek-içi depo üretimde yasaktır)")
            }
            if (hasSeedAdminEnv) {
                throw IllegalStateException("APP_ENV=prod ortamında CANBAGI_SEED_ADMIN_* kullanılamaz; CLI ile kullanıcı oluşturun")
            }
            val wrapKeyB64 = keyWrapMasterKeyB64?.trim()
            if (wrapKeyB64.isNullOrBlank()) {
                throw IllegalStateException("APP_ENV=prod için CANBAGI_KEY_WRAP_MASTER_KEY_B64 zorunludur (32 bayt Base64)")
            }
            val wrapKeyBytes = try {
                java.util.Base64.getDecoder().decode(wrapKeyB64)
            } catch (_: IllegalArgumentException) {
                throw IllegalStateException("CANBAGI_KEY_WRAP_MASTER_KEY_B64 geçerli Base64 olmalıdır")
            }
            if (wrapKeyBytes.size != 32) {
                throw IllegalStateException("CANBAGI_KEY_WRAP_MASTER_KEY_B64 tam 32 bayt olmalıdır")
            }
            if (wrapKeyBytes.contentEquals(com.canbagi.server.crypto.AesGcmKeyWrapper.INSECURE_DEV_DEFAULT_KEY)) {
                throw IllegalStateException("APP_ENV=prod için sabit geliştirme KeyWrapper anahtarı kullanılamaz")
            }
            val ackKeyB64 = ackSignerPrivateKeyPkcs8B64?.trim()
            if (ackKeyB64.isNullOrBlank()) {
                throw IllegalStateException("APP_ENV=prod için CANBAGI_ACK_SIGNER_PKCS8_B64 zorunludur")
            }
            try {
                com.canbagi.server.crypto.EcdsaAckSigner.fromPkcs8Base64(ackKeyB64)
            } catch (e: Exception) {
                throw IllegalStateException("CANBAGI_ACK_SIGNER_PKCS8_B64 geçerli P-256 PKCS#8 anahtarı olmalıdır: ${e.message}")
            }
        } else if (allowInsecureHttpTest && appEnv != AppEnv.TEST) {
            throw IllegalStateException("ALLOW_INSECURE_HTTP_TEST yalnızca APP_ENV=test ortamında etkinleştirilebilir (mevcut=${appEnv.value})")
        }
    }

    companion object {
        fun testDefault(
            allowInsecureHttpTest: Boolean = true,
            maxEnvelopeDecompressedBytes: Int = 2 * 1024 * 1024,
            maxTtlMinutes: Int = 7 * 24 * 60,
            observerConsistencyThresholdMeters: Double = 250.0,
            rateLimitConfig: RateLimitConfig = RateLimitConfig(),
            trustConfig: TrustScoreConfig = TrustScoreConfig(),
            clusteringConfig: ClusteringConfig = ClusteringConfig()
        ): ServerConfig = ServerConfig(
            appEnv = AppEnv.TEST,
            allowInsecureHttpTest = allowInsecureHttpTest,
            maxEnvelopeDecompressedBytes = maxEnvelopeDecompressedBytes,
            maxTtlMinutes = maxTtlMinutes,
            observerConsistencyThresholdMeters = observerConsistencyThresholdMeters,
            jwtSecret = "test-suite-ephemeral-signing-key-not-for-production-0123456789",
            rateLimitConfig = rateLimitConfig,
            trustConfig = trustConfig,
            clusteringConfig = clusteringConfig
        )
    }
}
