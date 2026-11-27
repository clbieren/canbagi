package com.canbagi.server.config

/**
 * Faz 3 Sunucu yapılandırması.
 * Tüm güven skoru eşikleri ve tutarlılık/kümeleme parametreleri "başlangıç hipotezi"dir;
 * saha verisiyle kalibre edilmek üzere yapılandırılabilir tutulur.
 */
data class TrustScoreConfig(
    // "başlangıç hipotezi" — kural tabanlı şeffaf güven puanlama ağırlıkları
    val validSignatureBonus: Int = 35,
    val registeredDeviceBonus: Int = 20,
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
    val maxRegistrationsPerIpPerMinute: Int = 30
)

data class ClusteringConfig(
    // "başlangıç hipotezi" — aynı enkaz/bina çevresi kümeleme yarıçapı (metre)
    val dbscanEpsMeters: Double = 50.0,
    val dbscanMinPoints: Int = 1
)

data class ServerConfig(
    val port: Int = 8080,
    val allowInsecureHttpTest: Boolean = false,
    val maxEnvelopeCompressedBytes: Int = 256 * 1024,     // 256 KiB
    val maxEnvelopeDecompressedBytes: Int = 2 * 1024 * 1024, // 2 MiB (gzip bombası koruması)
    val maxRecordsPerEnvelope: Int = 500,
    val maxTtlMinutes: Int = 7 * 24 * 60,                 // 7 gün (10080 dk)
    val observerConsistencyThresholdMeters: Double = 250.0, // Varsayılan 250 m
    val sightingDedupWindowMinutes: Int = 5,
    val jwtSecret: String = "canbagi-dev-only-jwt-secret-change-in-prod-32b",
    val jwtIssuer: String = "canbagi-server",
    val jwtAudience: String = "canbagi-panel",
    val require2faForMutations: Boolean = false,          // 2FA yer tutucu bayrağı
    val trustConfig: TrustScoreConfig = TrustScoreConfig(),
    val rateLimitConfig: RateLimitConfig = RateLimitConfig(),
    val clusteringConfig: ClusteringConfig = ClusteringConfig()
)
