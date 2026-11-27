package com.canbagi.server.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import com.auth0.jwt.interfaces.DecodedJWT
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.model.OperatorRole
import io.ktor.server.auth.Principal
import java.util.Date

data class OperatorPrincipal(
    val userId: String,
    val role: OperatorRole,
    val totpVerified: Boolean
) : Principal

/**
 * Faz 3.1 A5 sertleştirilmiş JWT hizmeti:
 * - Yalnızca HS256 kabul edilir; alg:none veya farklı algoritma açıkça reddedilir.
 * - exp ve nbf claim'leri zorunludur; küçük saat sapması toleransı (config.jwtClockSkewLeewaySeconds, varsayılan 5 sn).
 */
class JwtTokenService(
    private val config: ServerConfig,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val algorithm: Algorithm = Algorithm.HMAC256(config.jwtSecret)

    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(config.jwtIssuer)
        .withAudience(config.jwtAudience)
        .withClaimPresence("exp")
        .withClaimPresence("nbf")
        .acceptLeeway(config.jwtClockSkewLeewaySeconds)
        .build()

    fun verifyStrict(token: String): DecodedJWT {
        val decoded = verifier.verify(token)
        if (decoded.algorithm != "HS256") {
            throw JWTVerificationException("Beklenmeyen JWT algoritması: ${decoded.algorithm}")
        }
        val nowSec = clockMs() / 1000L
        val expSec = decoded.expiresAt?.time?.div(1000L)
            ?: throw JWTVerificationException("exp claim zorunludur")
        val nbfSec = decoded.notBefore?.time?.div(1000L)
            ?: throw JWTVerificationException("nbf claim zorunludur")
        if (nowSec > expSec + config.jwtClockSkewLeewaySeconds) {
            throw JWTVerificationException("JWT süresi dolmuş (exp)")
        }
        if (nowSec + config.jwtClockSkewLeewaySeconds < nbfSec) {
            throw JWTVerificationException("JWT henüz geçerli değil (nbf)")
        }
        return decoded
    }

    fun issueToken(
        userId: String,
        role: OperatorRole,
        totpVerified: Boolean = false,
        ttlSeconds: Long = 3600L,
        notBeforeOffsetSeconds: Long = 0L
    ): String {
        val nowMs = clockMs()
        return JWT.create()
            .withIssuer(config.jwtIssuer)
            .withAudience(config.jwtAudience)
            .withSubject(userId)
            .withClaim("role", role.value)
            .withClaim("totp_verified", totpVerified)
            .withIssuedAt(Date(nowMs))
            .withNotBefore(Date(nowMs + notBeforeOffsetSeconds * 1000L))
            .withExpiresAt(Date(nowMs + ttlSeconds * 1000L))
            .sign(algorithm)
    }
}
