package com.canbagi.app.platform

import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.PacketSigner
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

sealed class RegistrationResult {
    data class Registered(val deviceIdHex: String, val registeredAtEpochSec: Long) : RegistrationResult()
    data object RateLimited429 : RegistrationResult()
    data class NetworkError(val detail: String) : RegistrationResult()
    data class InvalidResponse(val detail: String) : RegistrationResult()
}

interface RegistrationHttpTransport {
    fun postRegister(endpointUrl: String, jsonBody: String): Pair<Int, String>
}

class UrlConnectionRegistrationTransport(
    private val connectTimeoutMs: Int = 6_000,
    private val readTimeoutMs: Int = 8_000
) : RegistrationHttpTransport {
    override fun postRegister(endpointUrl: String, jsonBody: String): Pair<Int, String> {
        val conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        return try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Faz 8 A1 (ADR-010 & ADR-017) — Cihaz Kayıt İstemcisi.
 * - Sıkıştırılmış 33 B P-256 açık anahtarı POST /v1/devices/register ile kaydeder.
 * - Sunucudan dönen device_id_hex değerini yerel açık anahtarla doğrular.
 * - Dönen 32 B k_cihaz'ı Android Keystore HMAC deposuna içe aktarır (bellekte ham tutmaz).
 */
class DeviceRegistrationClient(
    private val baseUrl: String,
    private val allowInsecureHttpForTest: Boolean = false,
    private val requireKeystoreBacked: Boolean = true,
    private val transport: RegistrationHttpTransport = UrlConnectionRegistrationTransport()
) {
    init {
        val norm = baseUrl.trim().lowercase()
        if (!norm.startsWith("https://")) {
            require(allowInsecureHttpForTest && norm.startsWith("http://")) {
                "Üretimde yalnızca HTTPS (TLS) kayıt sunucusu kullanılabilir: $baseUrl"
            }
        }
    }

    fun register(
        signer: PacketSigner,
        hmacKeyStore: HmacKeyStore,
        appVersion: String = "0.8.0-demo"
    ): RegistrationResult {
        if (requireKeystoreBacked && !hmacKeyStore.isKeystoreBacked()) {
            return RegistrationResult.InvalidResponse("k_cihaz yalnızca Android Keystore destekli depoya aktarılabilir")
        }

        val pubX509 = signer.publicKeyX509()
        val compressed33 = compressP256Spki(pubX509)
        val expectedDeviceIdHex = DeviceIdDeriver.derive(pubX509).joinToString("") { "%02x".format(it) }
        val pubB64 = Base64.getEncoder().encodeToString(compressed33)

        val jsonBody = """{"public_key_b64":"$pubB64","device_id_hex":"$expectedDeviceIdHex","platform":"android","app_version":"$appVersion"}"""
        val endpoint = baseUrl.trimEnd('/') + "/v1/devices/register"

        val (code, body) = try {
            transport.postRegister(endpoint, jsonBody)
        } catch (e: Exception) {
            return RegistrationResult.NetworkError(e.message ?: "Sunucuya ulaşılamıyor")
        }

        if (code == 429) return RegistrationResult.RateLimited429
        if (code !in 200..299) return RegistrationResult.NetworkError("Sunucu yanıtı HTTP $code")

        val returnedId = extractJsonString(body, "device_id_hex")
            ?: return RegistrationResult.InvalidResponse("Yanıtta device_id_hex eksik")
        if (!returnedId.equals(expectedDeviceIdHex, ignoreCase = true)) {
            return RegistrationResult.InvalidResponse("Sunucu device_id_hex yerel anahtarla uyuşmuyor")
        }

        val kCihazB64 = extractJsonString(body, "k_cihaz_b64")
            ?: return RegistrationResult.InvalidResponse("Yanıtta k_cihaz_b64 eksik")
        val rawKey = runCatching { Base64.getDecoder().decode(kCihazB64) }.getOrNull()
        if (rawKey == null || rawKey.size != 32) {
            return RegistrationResult.InvalidResponse("Geçersiz k_cihaz uzunluğu")
        }

        return try {
            hmacKeyStore.importDeviceKey(rawKey)
            val regAt = extractJsonLong(body, "registered_at_epoch_sec") ?: 0L
            RegistrationResult.Registered(expectedDeviceIdHex, regAt)
        } finally {
            rawKey.fill(0)
        }
    }

    companion object {
        fun compressP256Spki(x509Spki: ByteArray): ByteArray {
            val ecPub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(x509Spki)) as ECPublicKey
            val x = unsigned32(ecPub.w.affineX.toByteArray())
            val yParity = ecPub.w.affineY.testBit(0)
            val out = ByteArray(33)
            out[0] = if (yParity) 0x03 else 0x02
            System.arraycopy(x, 0, out, 1, 32)
            return out
        }

        private fun unsigned32(bytes: ByteArray): ByteArray {
            val out = ByteArray(32)
            if (bytes.size >= 32) {
                System.arraycopy(bytes, bytes.size - 32, out, 0, 32)
            } else {
                System.arraycopy(bytes, 0, out, 32 - bytes.size, bytes.size)
            }
            return out
        }

        private fun extractJsonString(json: String, field: String): String? {
            val match = Regex(""""$field"\s*:\s*"([^"]+)"""").find(json) ?: return null
            return match.groupValues[1]
        }

        private fun extractJsonLong(json: String, field: String): Long? {
            val match = Regex(""""$field"\s*:\s*(\d+)""").find(json) ?: return null
            return match.groupValues[1].toLongOrNull()
        }
    }
}
