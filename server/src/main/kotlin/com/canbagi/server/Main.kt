package com.canbagi.server

import com.canbagi.server.auth.Argon2PasswordHasher
import com.canbagi.server.auth.InMemoryOperatorUserRepository
import com.canbagi.server.auth.OperatorUserAccount
import com.canbagi.server.config.AppEnv
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.model.OperatorRole
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val appEnv = AppEnv.parse(System.getenv("APP_ENV"))
    val port = System.getenv("CANBAGI_PORT")?.toIntOrNull() ?: 8080
    val allowInsecure = System.getenv("ALLOW_INSECURE_HTTP_TEST")?.equals("true", ignoreCase = true) == true
    val jwtSecret = System.getenv("CANBAGI_JWT_SECRET") ?: ""
    val config = ServerConfig(
        appEnv = appEnv,
        port = port,
        allowInsecureHttpTest = allowInsecure,
        jwtSecret = jwtSecret
    )
    config.validateStartup()

    val userRepo = InMemoryOperatorUserRepository()
    // Yalnızca CLI/env üzerinden başlangıç kullanıcısı (UI'dan kullanıcı yönetimi YOK)
    val seedAdminUser = System.getenv("CANBAGI_SEED_ADMIN_USER")
    val seedAdminPass = System.getenv("CANBAGI_SEED_ADMIN_PASS")
    val seedAdminTotp = System.getenv("CANBAGI_SEED_ADMIN_TOTP_SECRET")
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

    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        canBagiModule(ServerDependencies(config = config, userRepo = userRepo))
    }.start(wait = true)
}
