package com.canbagi.server

import com.canbagi.server.config.AppEnv
import com.canbagi.server.config.ServerConfig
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
    // Faz 3.1 A5: Kodda gömülü sır yok; üretimde eksik/zayıf sır veya insecure HTTP varsa sunucu BAŞLAMAZ.
    config.validateStartup()
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        canBagiModule(ServerDependencies(config = config))
    }.start(wait = true)
}
