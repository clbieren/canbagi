package com.canbagi.app.platform

import com.canbagi.app.domain.UploadApi
import com.canbagi.protocol.ProtocolConstants
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.zip.GZIPOutputStream

/**
 * Faz 3 B8 — Gerçek Android REST UploadApi istemcisi (gzip + TLS zorunluluğu + üstel geri çekilmeli yeniden deneme).
 * Durum: KODLANDI + JVM MOCK HTTP TESTİ GEÇTİ, CİHAZ TESTİ BEKLİYOR.
 * Günlüklere (log) ham koordinat veya kişisel veri ASLA yazmaz.
 */
class HttpUploadApi(
    private val baseUrl: String,
    private val allowInsecureHttpForTest: Boolean = false,
    private val maxRetries: Int = 3,
    private val initialBackoffMs: Long = 500L,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 10_000,
    private val sleepFn: (Long) -> Unit = { Thread.sleep(it) }
) : UploadApi {

    init {
        val normalized = baseUrl.trim().lowercase()
        if (!normalized.startsWith("https://")) {
            require(allowInsecureHttpForTest && normalized.startsWith("http://")) {
                "Üretimde yalnızca HTTPS (TLS) sunucu adresleri kullanılabilir: $baseUrl"
            }
        }
    }

    override fun uploadRecord(itemKey: String, payloadBytes: ByteArray): Boolean {
        val kind = inferKind(payloadBytes)
        val b64 = Base64.getEncoder().encodeToString(payloadBytes)
        val jsonBody = """{"records":[{"kind":"$kind","payload_b64":"$b64"}]}"""
        val gzipped = gzip(jsonBody.toByteArray(Charsets.UTF_8))

        val endpoint = baseUrl.trimEnd('/') + "/v1/uploads"
        var backoffMs = initialBackoffMs

        for (attempt in 1..maxRetries) {
            try {
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Content-Encoding", "gzip")
                }
                try {
                    conn.outputStream.use { it.write(gzipped) }
                    val code = conn.responseCode
                    if (code in 200..299) {
                        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        return body.contains("\"accepted\"") || body.contains("\"duplicate\"")
                    }
                    // 4xx (429 hariç) kalıcı istemci hatasıdır; yeniden deneme yapma
                    if (code in 400..499 && code != 429) {
                        return false
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (_: Exception) {
                // Geçici ağ hatası — üstel geri çekilme ile yeniden dene
            }

            if (attempt < maxRetries) {
                sleepFn(backoffMs)
                backoffMs *= 2L
            }
        }
        return false
    }

    private fun inferKind(payloadBytes: ByteArray): String = when {
        payloadBytes.size == ProtocolConstants.MINI_BEACON_PAYLOAD_BYTES -> "mini_beacon"
        payloadBytes.size >= ProtocolConstants.FULL_PACKET_MIN_BYTES -> "full_packet"
        else -> "sighting"
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bytes) }
        return baos.toByteArray()
    }
}
