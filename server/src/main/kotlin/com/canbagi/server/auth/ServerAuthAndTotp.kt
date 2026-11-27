package com.canbagi.server.auth

import dev.samstevens.totp.code.DefaultCodeGenerator
import dev.samstevens.totp.code.DefaultCodeVerifier
import dev.samstevens.totp.code.HashingAlgorithm
import dev.samstevens.totp.secret.DefaultSecretGenerator
import dev.samstevens.totp.time.TimeProvider
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Faz 4 B0 — Hazır kütüphane tabanlı Argon2id parola özetleyici (BouncyCastle RFC 9106).
 * Kendi kriptosu YAZILMAZ.
 */
object Argon2PasswordHasher {
    private val random = SecureRandom()
    private const val SALT_LEN = 16
    private const val HASH_LEN = 32
    private const val ITERATIONS = 3
    private const val MEMORY_KB = 65536 // 64 MiB
    private const val PARALLELISM = 1

    fun hash(password: String): String {
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val hash = compute(password.toByteArray(Charsets.UTF_8), salt, ITERATIONS, MEMORY_KB, PARALLELISM)
        val b64 = Base64.getEncoder()
        return "argon2id\$v=19\$m=$MEMORY_KB,t=$ITERATIONS,p=$PARALLELISM\$${b64.encodeToString(salt)}\$${b64.encodeToString(hash)}"
    }

    fun verify(password: String, encoded: String): Boolean {
        val parts = encoded.split("$")
        if (parts.size != 5 || parts[0] != "argon2id") return false
        val params = parts[2].split(",").associate {
            val kv = it.split("=")
            kv[0] to kv[1].toInt()
        }
        val salt = Base64.getDecoder().decode(parts[3])
        val expected = Base64.getDecoder().decode(parts[4])
        val actual = compute(
            password.toByteArray(Charsets.UTF_8),
            salt,
            params["t"] ?: ITERATIONS,
            params["m"] ?: MEMORY_KB,
            params["p"] ?: PARALLELISM
        )
        return MessageDigest.isEqual(actual, expected)
    }

    private fun compute(password: ByteArray, salt: ByteArray, iterations: Int, memoryKb: Int, parallelism: Int): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withSalt(salt)
            .withIterations(iterations)
            .withMemoryAsKB(memoryKb)
            .withParallelism(parallelism)
            .build()
        val gen = Argon2BytesGenerator()
        gen.init(params)
        val out = ByteArray(HASH_LEN)
        gen.generateBytes(password, out)
        return out
    }
}

/**
 * Faz 4 B0 — Hazır kütüphane tabanlı RFC 6238 TOTP doğrulayıcı (dev.samstevens.totp).
 */
class TotpService(
    private val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    private val secretGenerator = DefaultSecretGenerator(32)
    private val codeGenerator = DefaultCodeGenerator(HashingAlgorithm.SHA1, 6)
    private val verifier = DefaultCodeVerifier(
        codeGenerator,
        TimeProvider { clockEpochSec() }
    ).apply {
        setTimePeriod(30)
        setAllowedTimePeriodDiscrepancy(1)
    }

    fun generateSecret(): String = secretGenerator.generate()

    fun generateCurrentCode(secret: String): String =
        codeGenerator.generate(secret, Math.floorDiv(clockEpochSec(), 30L))

    fun verifyCode(secret: String, code: String): Boolean {
        if (secret.isBlank() || code.length != 6 || !code.all { it.isDigit() }) return false
        return verifier.isValidCode(secret, code)
    }
}

data class OperatorUserAccount(
    val userId: String,
    val username: String,
    val role: com.canbagi.server.model.OperatorRole,
    val passwordHash: String,
    val totpSecret: String,
    val createdAtEpochSec: Long
)

interface OperatorUserRepository {
    fun save(user: OperatorUserAccount)
    fun findByUsername(username: String): OperatorUserAccount?
    fun findById(userId: String): OperatorUserAccount?
}

class InMemoryOperatorUserRepository : OperatorUserRepository {
    private val byUsername = ConcurrentHashMap<String, OperatorUserAccount>()
    private val byId = ConcurrentHashMap<String, OperatorUserAccount>()

    override fun save(user: OperatorUserAccount) {
        byUsername[user.username.lowercase()] = user
        byId[user.userId] = user
    }

    override fun findByUsername(username: String): OperatorUserAccount? = byUsername[username.lowercase()]
    override fun findById(userId: String): OperatorUserAccount? = byId[userId]
}

data class ActiveSession(
    val sessionId: String,
    val userId: String,
    val username: String,
    val role: com.canbagi.server.model.OperatorRole,
    val csrfToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long,
    val refreshExpiresAtEpochSec: Long
)

/**
 * Kısa ömürlü oturum, yenileme (refresh), CSRF jetonu ve başarısız giriş kilitleme yöneticisi.
 */
class SessionAndLockoutManager(
    private val sessionTtlSec: Long = 900L,         // 15 dk kısa ömürlü oturum
    private val refreshTtlSec: Long = 8 * 3600L,    // 8 saat yenileme ömrü
    private val maxFailedAttempts: Int = 5,
    private val lockoutDurationSec: Long = 300L,    // 5 dk kilitleme
    private val clockEpochSec: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    private val random = SecureRandom()
    private val sessionsById = ConcurrentHashMap<String, ActiveSession>()
    private val sessionsByRefresh = ConcurrentHashMap<String, ActiveSession>()
    private val failedAttempts = ConcurrentHashMap<String, MutableList<Long>>()
    private val lockedUntil = ConcurrentHashMap<String, Long>()

    fun isLockedOut(key: String): Boolean {
        val now = clockEpochSec()
        val until = lockedUntil[key] ?: return false
        if (now >= until) {
            lockedUntil.remove(key)
            return false
        }
        return true
    }

    fun recordFailedLogin(key: String) {
        val now = clockEpochSec()
        val list = failedAttempts.computeIfAbsent(key) { mutableListOf() }
        synchronized(list) {
            list.removeAll { it < now - lockoutDurationSec }
            list.add(now)
            if (list.size >= maxFailedAttempts) {
                lockedUntil[key] = now + lockoutDurationSec
                list.clear()
            }
        }
    }

    fun clearFailedLogins(key: String) {
        failedAttempts.remove(key)
        lockedUntil.remove(key)
    }

    fun createSession(user: OperatorUserAccount): ActiveSession {
        val now = clockEpochSec()
        val session = ActiveSession(
            sessionId = randomToken(32),
            userId = user.userId,
            username = user.username,
            role = user.role,
            csrfToken = randomToken(24),
            refreshToken = randomToken(32),
            expiresAtEpochSec = now + sessionTtlSec,
            refreshExpiresAtEpochSec = now + refreshTtlSec
        )
        sessionsById[session.sessionId] = session
        sessionsByRefresh[session.refreshToken] = session
        return session
    }

    fun validateSession(sessionId: String?): ActiveSession? {
        if (sessionId.isNullOrBlank()) return null
        val s = sessionsById[sessionId] ?: return null
        if (clockEpochSec() > s.expiresAtEpochSec) {
            sessionsById.remove(sessionId)
            return null
        }
        return s
    }

    fun refreshSession(refreshToken: String?): ActiveSession? {
        if (refreshToken.isNullOrBlank()) return null
        val old = sessionsByRefresh.remove(refreshToken) ?: return null
        sessionsById.remove(old.sessionId)
        if (clockEpochSec() > old.refreshExpiresAtEpochSec) return null
        val now = clockEpochSec()
        val renewed = old.copy(
            sessionId = randomToken(32),
            csrfToken = randomToken(24),
            refreshToken = randomToken(32),
            expiresAtEpochSec = now + sessionTtlSec,
            refreshExpiresAtEpochSec = now + refreshTtlSec
        )
        sessionsById[renewed.sessionId] = renewed
        sessionsByRefresh[renewed.refreshToken] = renewed
        return renewed
    }

    fun revokeSession(sessionId: String?) {
        if (sessionId.isNullOrBlank()) return
        val s = sessionsById.remove(sessionId)
        if (s != null) sessionsByRefresh.remove(s.refreshToken)
    }

    private fun randomToken(bytes: Int): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(bytes).also { random.nextBytes(it) })
}
