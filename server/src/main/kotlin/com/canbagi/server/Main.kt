package com.canbagi.server

import com.canbagi.server.auth.Argon2PasswordHasher
import com.canbagi.server.auth.InMemoryOperatorUserRepository
import com.canbagi.server.auth.OperatorUserAccount
import com.canbagi.server.auth.OperatorUserRepository
import com.canbagi.server.config.AppEnv
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.AesGcmKeyWrapper
import com.canbagi.server.crypto.EcdsaAckSigner
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.ratelimit.InMemorySlidingWindowRateLimiter
import com.canbagi.server.ratelimit.RedisSlidingWindowRateLimiter
import com.canbagi.server.retention.RetentionJob
import com.canbagi.server.storage.PostGisDbscanClusterer
import com.canbagi.server.storage.PostgresAckRepository
import com.canbagi.server.storage.PostgresAuditLogRepository
import com.canbagi.server.storage.PostgresDatabaseFactory
import com.canbagi.server.storage.PostgresDeviceRepository
import com.canbagi.server.storage.PostgresIncidentStatusRepository
import com.canbagi.server.storage.PostgresOperatorUserRepository
import com.canbagi.server.storage.PostgresSightingRepository
import com.canbagi.server.storage.PostgresSosMessageRepository
import com.canbagi.server.storage.PostgresUnresolvedSightingRepository
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import org.slf4j.LoggerFactory
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private val mainLog = LoggerFactory.getLogger("CanBagiMain")

fun main() {
    val appEnv = AppEnv.parse(System.getenv("APP_ENV"))
    val port = System.getenv("CANBAGI_PORT")?.toIntOrNull() ?: 8080
    val allowInsecure = System.getenv("ALLOW_INSECURE_HTTP_TEST")?.equals("true", ignoreCase = true) == true
    val jwtSecret = System.getenv("CANBAGI_JWT_SECRET") ?: ""
    val keyWrapB64 = System.getenv("CANBAGI_KEY_WRAP_MASTER_KEY_B64")?.takeIf { it.isNotBlank() }
    val ackSignerB64 = System.getenv("CANBAGI_ACK_SIGNER_PKCS8_B64")?.takeIf { it.isNotBlank() }
    val dbUrl = System.getenv("CANBAGI_DB_URL")?.takeIf { it.isNotBlank() }
    val dbUser = System.getenv("CANBAGI_DB_USER") ?: "canbagi"
    val dbPass = System.getenv("CANBAGI_DB_PASSWORD") ?: ""
    val redisHost = System.getenv("CANBAGI_REDIS_HOST")?.takeIf { it.isNotBlank() }
    val redisPort = System.getenv("CANBAGI_REDIS_PORT")?.toIntOrNull() ?: 6379
    val seedAdminUser = System.getenv("CANBAGI_SEED_ADMIN_USER")
    val seedAdminPass = System.getenv("CANBAGI_SEED_ADMIN_PASS")
    val seedAdminTotp = System.getenv("CANBAGI_SEED_ADMIN_TOTP_SECRET")

    val config = ServerConfig(
        appEnv = appEnv,
        port = port,
        allowInsecureHttpTest = allowInsecure,
        dbUrl = dbUrl,
        hasSeedAdminEnv = !seedAdminUser.isNullOrBlank() || !seedAdminPass.isNullOrBlank() || !seedAdminTotp.isNullOrBlank(),
        jwtSecret = jwtSecret,
        keyWrapMasterKeyB64 = keyWrapB64,
        ackSignerPrivateKeyPkcs8B64 = ackSignerB64
    )
    // Faz 4.1 A4 + P2: prod ortamında eksik sır, eksik DB URL, eksik KeyWrapper/AckSigner, insecure HTTP veya SEED_ADMIN_* varsa BAŞLAMAZ!
    config.validateStartup()

    val keyWrapper = if (keyWrapB64 != null) {
        AesGcmKeyWrapper(Base64.getDecoder().decode(keyWrapB64.trim()), keyVersion = "env-aes256-v1")
    } else {
        mainLog.warn("CANBAGI_KEY_WRAP_MASTER_KEY_B64 is not set; using insecure development KeyWrapper (non-prod only)")
        AesGcmKeyWrapper(AesGcmKeyWrapper.INSECURE_DEV_DEFAULT_KEY, keyVersion = "dev-aes256-v1")
    }
    val ackSigner = if (ackSignerB64 != null) {
        EcdsaAckSigner.fromPkcs8Base64(ackSignerB64)
    } else {
        mainLog.warn("CANBAGI_ACK_SIGNER_PKCS8_B64 is not set; generating ephemeral AckSigner (non-prod only)")
        EcdsaAckSigner()
    }

    val redisRateLimiter = if (redisHost != null) {
        mainLog.info("Connecting Redis rate limiter at {}:{}", redisHost, redisPort)
        RedisSlidingWindowRateLimiter(host = redisHost, port = redisPort)
    } else {
        null
    }
    val rateLimiter = redisRateLimiter ?: InMemorySlidingWindowRateLimiter()

    val dataSource = if (dbUrl != null) {
        PostgresDatabaseFactory.createDataSource(dbUrl, dbUser, dbPass).also {
            PostgresDatabaseFactory.migrate(it)
        }
    } else {
        null
    }

    val userRepo: OperatorUserRepository = if (dataSource != null) {
        PostgresOperatorUserRepository(dataSource)
    } else {
        InMemoryOperatorUserRepository()
    }

    if (!seedAdminUser.isNullOrBlank() && !seedAdminPass.isNullOrBlank() && !seedAdminTotp.isNullOrBlank()) {
        val now = System.currentTimeMillis() / 1000L
        userRepo.save(
            OperatorUserAccount(
                userId = "usr-admin-1",
                username = seedAdminUser.trim(),
                role = OperatorRole.ADMIN,
                passwordHash = Argon2PasswordHasher.hash(seedAdminPass),
                totpSecret = seedAdminTotp.trim(),
                createdAtEpochSec = now
            )
        )
    }
    val seedViewerUser = System.getenv("CANBAGI_SEED_VIEWER_USER")
    val seedViewerPass = System.getenv("CANBAGI_SEED_VIEWER_PASS")
    val seedViewerTotp = System.getenv("CANBAGI_SEED_VIEWER_TOTP_SECRET")
    if (!seedViewerUser.isNullOrBlank() && !seedViewerPass.isNullOrBlank() && !seedViewerTotp.isNullOrBlank()) {
        val now = System.currentTimeMillis() / 1000L
        userRepo.save(
            OperatorUserAccount(
                userId = "usr-viewer-1",
                username = seedViewerUser.trim(),
                role = OperatorRole.VIEWER,
                passwordHash = Argon2PasswordHasher.hash(seedViewerPass),
                totpSecret = seedViewerTotp.trim(),
                createdAtEpochSec = now
            )
        )
    }

    val retentionScheduler = if (dataSource != null) {
        val retentionJob = RetentionJob(dataSource, config.retentionConfig)
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "canbagi-retention").apply { isDaemon = true }
        }.also { exec ->
            exec.scheduleAtFixedRate({
                runCatching {
                    val res = retentionJob.runOnce(System.currentTimeMillis() / 1000L)
                    mainLog.info(
                        "KVKK retention run: anonymizedMsg={} deletedMsg={} deletedSightings={} anonymizedUnresolved={} deletedUnresolved={}",
                        res.anonymizedMessageCount,
                        res.deletedMessageCount,
                        res.deletedSightingCount,
                        res.anonymizedUnresolvedSightingCount,
                        res.deletedUnresolvedSightingCount
                    )
                }.onFailure { err ->
                    mainLog.warn("KVKK retention job failed: {}", err.javaClass.simpleName)
                }
            }, 60L, 6L * 3600L, TimeUnit.SECONDS)
        }
    } else {
        null
    }

    Runtime.getRuntime().addShutdownHook(Thread {
        retentionScheduler?.shutdownNow()
        redisRateLimiter?.close()
        dataSource?.close()
    })

    // Faz 4.1 A4 (Seçenek A): CANBAGI_DB_URL verilince otomatik PostgresRepositories + PostGIS kullanılır
    val deps = if (dataSource != null) {
        ServerDependencies(
            config = config,
            deviceRepo = PostgresDeviceRepository(dataSource),
            messageRepo = PostgresSosMessageRepository(dataSource),
            sightingRepo = PostgresSightingRepository(dataSource),
            unresolvedSightingRepo = PostgresUnresolvedSightingRepository(dataSource),
            incidentStatusRepo = PostgresIncidentStatusRepository(dataSource),
            ackRepo = PostgresAckRepository(dataSource),
            auditRepo = PostgresAuditLogRepository(dataSource),
            userRepo = userRepo,
            keyWrapper = keyWrapper,
            ackSigner = ackSigner,
            rateLimiter = rateLimiter,
            clusterer = PostGisDbscanClusterer(dataSource)
        )
    } else {
        ServerDependencies(
            config = config,
            userRepo = userRepo,
            keyWrapper = keyWrapper,
            ackSigner = ackSigner,
            rateLimiter = rateLimiter
        )
    }

    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        canBagiModule(deps)
    }.start(wait = true)
}
