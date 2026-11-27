package com.canbagi.server

import com.canbagi.server.auth.Argon2PasswordHasher
import com.canbagi.server.auth.InMemoryOperatorUserRepository
import com.canbagi.server.auth.OperatorUserAccount
import com.canbagi.server.config.AppEnv
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.storage.PostGisDbscanClusterer
import com.canbagi.server.storage.PostgresAckRepository
import com.canbagi.server.storage.PostgresAuditLogRepository
import com.canbagi.server.storage.PostgresDatabaseFactory
import com.canbagi.server.storage.PostgresDeviceRepository
import com.canbagi.server.storage.PostgresIncidentStatusRepository
import com.canbagi.server.storage.PostgresSightingRepository
import com.canbagi.server.storage.PostgresSosMessageRepository
import com.canbagi.server.storage.PostgresUnresolvedSightingRepository
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val appEnv = AppEnv.parse(System.getenv("APP_ENV"))
    val port = System.getenv("CANBAGI_PORT")?.toIntOrNull() ?: 8080
    val allowInsecure = System.getenv("ALLOW_INSECURE_HTTP_TEST")?.equals("true", ignoreCase = true) == true
    val jwtSecret = System.getenv("CANBAGI_JWT_SECRET") ?: ""
    val dbUrl = System.getenv("CANBAGI_DB_URL")?.takeIf { it.isNotBlank() }
    val dbUser = System.getenv("CANBAGI_DB_USER") ?: "canbagi"
    val dbPass = System.getenv("CANBAGI_DB_PASSWORD") ?: ""
    val seedAdminUser = System.getenv("CANBAGI_SEED_ADMIN_USER")
    val seedAdminPass = System.getenv("CANBAGI_SEED_ADMIN_PASS")
    val seedAdminTotp = System.getenv("CANBAGI_SEED_ADMIN_TOTP_SECRET")

    val config = ServerConfig(
        appEnv = appEnv,
        port = port,
        allowInsecureHttpTest = allowInsecure,
        dbUrl = dbUrl,
        hasSeedAdminEnv = !seedAdminUser.isNullOrBlank() || !seedAdminPass.isNullOrBlank() || !seedAdminTotp.isNullOrBlank(),
        jwtSecret = jwtSecret
    )
    // Faz 4.1 A4: prod ortamında eksik sır, eksik DB URL, insecure HTTP veya SEED_ADMIN_* varsa BAŞLAMAZ!
    config.validateStartup()

    val userRepo = InMemoryOperatorUserRepository()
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

    // Faz 4.1 A4 (Seçenek A): CANBAGI_DB_URL verilince otomatik PostgresRepositories + PostGIS kullanılır
    val deps = if (dbUrl != null) {
        val ds = PostgresDatabaseFactory.createDataSource(dbUrl, dbUser, dbPass)
        PostgresDatabaseFactory.migrate(ds)
        ServerDependencies(
            config = config,
            deviceRepo = PostgresDeviceRepository(ds),
            messageRepo = PostgresSosMessageRepository(ds),
            sightingRepo = PostgresSightingRepository(ds),
            unresolvedSightingRepo = PostgresUnresolvedSightingRepository(ds),
            incidentStatusRepo = PostgresIncidentStatusRepository(ds),
            ackRepo = PostgresAckRepository(ds),
            auditRepo = PostgresAuditLogRepository(ds),
            userRepo = userRepo,
            clusterer = PostGisDbscanClusterer(ds)
        )
    } else {
        ServerDependencies(config = config, userRepo = userRepo)
    }

    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        canBagiModule(deps)
    }.start(wait = true)
}
