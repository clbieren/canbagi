package com.canbagi.server

import com.canbagi.server.config.ServerConfig
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val port = System.getenv("CANBAGI_PORT")?.toIntOrNull() ?: 8080
    val allowInsecure = System.getenv("ALLOW_INSECURE_HTTP_TEST")?.equals("true", ignoreCase = true) == true
    val jwtSecret = System.getenv("CANBAGI_JWT_SECRET") ?: "canbagi-dev-only-jwt-secret-change-in-prod-32b"
    val config = ServerConfig(
        port = port,
        allowInsecureHttpTest = allowInsecure,
        jwtSecret = jwtSecret
    )
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        canBagiModule(ServerDependencies(config = config))
    }.start(wait = true)
}
