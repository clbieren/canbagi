package com.canbagi.server

import com.canbagi.server.config.RateLimitConfig
import com.canbagi.server.config.ServerConfig
import com.canbagi.server.crypto.HexUtils
import com.canbagi.server.crypto.P256KeyUtils
import com.canbagi.server.model.RegisteredDevice
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket

/**
 * Faz 3 B7 — Bağımsız Python HTTP sözleşme testini (tools/verify_py/verify_server_contract.py)
 * gerçek çalışan bir yerel Ktor/Netty sunucusuna karşı koşar.
 */
class PythonContractIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun independentPythonContractVerifier_passesAll70GoldenVectorsOverLiveHttp() {
        val repoRoot = listOf(File(".."), File(".")).first { File(it, "docs/golden/golden_vectors.json").exists() }
        val vectorsFile = File(repoRoot, "docs/golden/golden_vectors.json")
        val scriptFile = File(repoRoot, "tools/verify_py/verify_server_contract.py")
        assertTrue("verify_server_contract.py bulunmalı", scriptFile.exists())

        val root = json.parseToJsonElement(vectorsFile.readText(Charsets.UTF_8)).jsonObject
        val keys = root["test_only_keys"]!!.jsonObject
        val kCihaz = HexUtils.fromHex(keys["device_key_hex"]!!.jsonPrimitive.content)
        val pubX509 = HexUtils.fromHex(keys["ecdsa_p256_public_key_x509_hex"]!!.jsonPrimitive.content)
        val parsed = P256KeyUtils.parsePublicKey(pubX509)

        val deps = ServerDependencies(
            config = ServerConfig.testDefault(
                allowInsecureHttpTest = true,
                maxTtlMinutes = 65_535,
                rateLimitConfig = RateLimitConfig(maxUploadsPerDevicePerMinute = 1000, maxUploadsPerObserverPerMinute = 1000)
            ),
            clockEpochSec = { 1_760_000_000L }
        )
        deps.deviceRepo.save(
            RegisteredDevice(
                deviceIdHex = HexUtils.toHex(parsed.deviceIdFromSpki),
                altDeviceIdHex = HexUtils.toHex(parsed.deviceIdFromCompressed),
                publicKeyX509 = parsed.x509Spki,
                publicKeyCompressed33 = parsed.compressed33,
                wrappedKCihaz = deps.keyWrapper.wrap(kCihaz),
                keyVersion = deps.keyWrapper.keyVersion,
                platform = "android",
                appVersion = "golden-seed",
                registeredAtEpochSec = 1_760_000_000L
            )
        )

        val port = ServerSocket(0).use { it.localPort }
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") {
            canBagiModule(deps)
        }.start(wait = false)

        try {
            val proc = ProcessBuilder("python", scriptFile.absolutePath, "http://127.0.0.1:$port")
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            val exitCode = proc.waitFor()
            println(output)
            assertEquals("Python HTTP sözleşme testi 0 dönmeli:\n$output", 0, exitCode)
            assertTrue("70/70 altın vektör geçmeli:\n$output", output.contains("passed=70 failed=0 total=70"))
        } finally {
            server.stop(200, 500)
        }
    }
}
