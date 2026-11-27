package com.canbagi.server.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.model.OperatorRole
import io.ktor.server.auth.Principal
import java.util.Date

data class OperatorPrincipal(
    val userId: String,
    val role: OperatorRole,
    val totpVerified: Boolean
) : Principal

class JwtTokenService(private val config: ServerConfig) {
    private val algorithm: Algorithm = Algorithm.HMAC256(config.jwtSecret)

    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(config.jwtIssuer)
        .withAudience(config.jwtAudience)
        .build()

    fun issueToken(
        userId: String,
        role: OperatorRole,
        totpVerified: Boolean = false,
        ttlSeconds: Long = 3600L
    ): String {
        val nowMs = System.currentTimeMillis()
        return JWT.create()
            .withIssuer(config.jwtIssuer)
            .withAudience(config.jwtAudience)
            .withSubject(userId)
            .withClaim("role", role.value)
            .withClaim("totp_verified", totpVerified)
            .withIssuedAt(Date(nowMs))
            .withExpiresAt(Date(nowMs + ttlSeconds * 1000L))
            .sign(algorithm)
    }
}
