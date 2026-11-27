package com.canbagi.server.cli

import com.canbagi.server.auth.Argon2PasswordHasher
import com.canbagi.server.auth.TotpService
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.storage.PostgresDatabaseFactory
import java.util.UUID

/**
 * Faz 4 B0 — Yalnızca CLI üzerinden operatör/admin kullanıcı oluşturma aracı (UI'dan kullanıcı yönetimi YOKTUR).
 * Kullanım: CreateUserCli <username> <password> <role:viewer|operator|admin> [jdbcUrl] [dbUser] [dbPass]
 */
fun main(args: Array<String>) {
    if (args.size < 3) {
        println("Kullanım: CreateUserCli <username> <password> <viewer|operator|admin> [jdbcUrl] [dbUser] [dbPass]")
        return
    }
    val username = args[0].trim()
    val password = args[1]
    val role = OperatorRole.fromString(args[2])
        ?: error("Geçersiz rol: ${args[2]} (viewer|operator|admin)")
    val totpSecret = TotpService().generateSecret()
    val passwordHash = Argon2PasswordHasher.hash(password)
    val userId = "usr-${UUID.randomUUID().toString().take(8)}"
    val now = System.currentTimeMillis() / 1000L

    if (args.size >= 6) {
        PostgresDatabaseFactory.createDataSource(args[3], args[4], args[5]).use { ds ->
            PostgresDatabaseFactory.migrate(ds)
            ds.connection.use { conn ->
                conn.prepareStatement(
                    """
                    INSERT INTO operator_users (user_id, username, role, password_hash, created_at_epoch_sec, totp_enabled)
                    VALUES (?, ?, ?, ?, ?, TRUE)
                    ON CONFLICT (username) DO UPDATE SET role = EXCLUDED.role, password_hash = EXCLUDED.password_hash
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, userId)
                    ps.setString(2, username)
                    ps.setString(3, role.value)
                    ps.setString(4, passwordHash)
                    ps.setLong(5, now)
                    ps.executeUpdate()
                }
            }
        }
    }
    println("Kullanıcı oluşturuldu: user_id=$userId username=$username role=${role.value}")
    println("TOTP Gizli Anahtarı (RFC 6238 — doğrulayıcı uygulamaya girin): $totpSecret")
}
