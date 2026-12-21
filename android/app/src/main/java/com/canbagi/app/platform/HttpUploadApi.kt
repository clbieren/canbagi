package com.canbagi.app.platform

import com.canbagi.app.domain.ServerAckEnvelope
import com.canbagi.app.domain.UploadApi
import com.canbagi.app.domain.UploadErrorClassifier
import com.canbagi.app.domain.UploadFailureReason
import com.canbagi.app.domain.VerifiedUploadApi
import com.canbagi.app.domain.VerifiedUploadOutcome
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
    private val sleepFn: (Long) -> Unit = { Thread.sleep(it) },
    private val onServerPublicKeyDiscovered: ((ByteArray) -> Unit)? = null
) : UploadApi, VerifiedUploadApi {

    @Volatile
    private var cachedServerPublicKeyB64: String? = null

    @Volatile
    var lastHttpCode: Int? = null
        private set

    @Volatile
    var lastDurationMs: Long = 0L
        private set

    @Volatile
    var lastFailureReason: UploadFailureReason = UploadFailureReason.NONE
        private set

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

    override fun uploadWithAck(itemKey: String, payloadBytes: ByteArray): VerifiedUploadOutcome {
        val startMs = System.nanoTime()
        val kind = inferKind(payloadBytes)
        val b64 = Base64.getEncoder().encodeToString(payloadBytes)
        val jsonBody = """{"records":[{"kind":"$kind","payload_b64":"$b64"}]}"""
        val gzipped = gzip(jsonBody.toByteArray(Charsets.UTF_8))

        val endpoint = baseUrl.trimEnd('/') + "/v1/uploads"
        var backoffMs = initialBackoffMs
        lastHttpCode = null
        lastFailureReason = UploadFailureReason.NONE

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
                    lastHttpCode = code
                    lastDurationMs = (System.nanoTime() - startMs) / 1_000_000L
                    if (code in 200..299) {
                        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        if (body.contains("\"duplicate\"")) return VerifiedUploadOutcome.Duplicate
                        if (body.contains("\"rejected\"")) {
                            val reason = Regex(""""reason_code"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1) ?: "REJECTED"
                            lastFailureReason = if (reason.contains("CRYPTO", ignoreCase = true) || reason.contains("SIG", ignoreCase = true)) {
                                UploadFailureReason.SIGNATURE_REJECTED
                            } else {
                                UploadFailureReason.HTTP_4XX
                            }
                            return VerifiedUploadOutcome.PermanentRejected(reason)
                        }
                        if (body.contains("\"accepted\"")) {
                            val ack = resolveAckFromUploadResponse(itemKey, body)
                            return VerifiedUploadOutcome.Accepted(ack)
                        }
                        lastFailureReason = UploadFailureReason.OTHER
                        return VerifiedUploadOutcome.TransientError("Beklenmeyen sunucu yanıtı")
                    }
                    lastFailureReason = UploadErrorClassifier.fromHttpCode(code)
                    if (code in 400..499 && code != 429) {
                        return VerifiedUploadOutcome.PermanentRejected("HTTP_$code")
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                lastDurationMs = (System.nanoTime() - startMs) / 1_000_000L
                val classified = UploadErrorClassifier.fromException(e, urlBlank = false)
                lastFailureReason = classified
                val isTransportDown = classified == UploadFailureReason.CONNECT_REFUSED ||
                    classified == UploadFailureReason.DNS_ERROR ||
                    classified == UploadFailureReason.TIMEOUT
                if (attempt == maxRetries) {
                    return VerifiedUploadOutcome.TransientError(
                        detail = e.message ?: "Ağ hatası",
                        abortBatch = isTransportDown
                    )
                }
            }

            if (attempt < maxRetries) {
                sleepFn(backoffMs)
                backoffMs *= 2L
            }
        }
        lastDurationMs = (System.nanoTime() - startMs) / 1_000_000L
        val isTransportDown = lastFailureReason == UploadFailureReason.CONNECT_REFUSED ||
            lastFailureReason == UploadFailureReason.DNS_ERROR ||
            lastFailureReason == UploadFailureReason.TIMEOUT
        return VerifiedUploadOutcome.TransientError("Yükleme denemeleri tükendi", abortBatch = isTransportDown)
    }

    private fun resolveAckFromUploadResponse(itemKey: String, uploadBody: String): ServerAckEnvelope? {
        val recordId = Regex(""""record_id"\s*:\s*"([^"]+)"""").find(uploadBody)?.groupValues?.get(1)
        val inlineAcks = parseAckObjects(uploadBody)
        val inlineMatch = inlineAcks.firstOrNull { ack -> matchesTarget(ack.targetId, recordId, itemKey) }
        if (inlineMatch != null) {
            val pubB64 = cachedServerPublicKeyB64 ?: fetchServerPublicKeyB64() ?: return null
            return ServerAckEnvelope(
                ackId = inlineMatch.ackId,
                targetId = inlineMatch.targetId,
                issuedAtEpochSec = inlineMatch.issuedAtEpochSec,
                signatureB64 = inlineMatch.signatureB64,
                serverPublicKeyB64 = pubB64
            )
        }
        // Yalnızca POST yanıtında acks yoksa eski/yedek uç noktada sıkı target_id eşleşmesi ara
        if (inlineAcks.isEmpty()) {
            return fetchLatestAckFor(itemKey, recordId)
        }
        return null
    }

    private data class ParsedAck(
        val ackId: String,
        val targetId: String,
        val issuedAtEpochSec: Long,
        val signatureB64: String
    )

    private fun parseAckObjects(json: String): List<ParsedAck> = Regex(
        """"ack_id"\s*:\s*"([^"]+)"[^}]*"target_id"\s*:\s*"([^"]+)"[^}]*"issued_at_epoch_sec"\s*:\s*(\d+)[^}]*"signature_b64"\s*:\s*"([^"]+)""""
    ).findAll(json).mapNotNull { m ->
        val issued = m.groupValues[3].toLongOrNull() ?: return@mapNotNull null
        ParsedAck(
            ackId = m.groupValues[1],
            targetId = m.groupValues[2],
            issuedAtEpochSec = issued,
            signatureB64 = m.groupValues[4]
        )
    }.toList()

    private fun matchesTarget(targetId: String, recordId: String?, itemKey: String): Boolean {
        if (targetId.isBlank()) return false
        if (!recordId.isNullOrBlank() && targetId.equals(recordId, ignoreCase = true)) return true
        return targetId.equals(itemKey, ignoreCase = true) || itemKey.contains(targetId, ignoreCase = true)
    }

    private fun fetchServerPublicKeyB64(): String? {
        return runCatching {
            val conn = (URL(baseUrl.trimEnd('/') + "/v1/acks?since=999999999999").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val pub = Regex(""""server_public_key_b64"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1) ?: return null
                cacheAndNotifyServerPublicKey(pub)
                pub
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun cacheAndNotifyServerPublicKey(pubB64: String) {
        cachedServerPublicKeyB64 = pubB64
        onServerPublicKeyDiscovered?.let { cb ->
            runCatching { Base64.getDecoder().decode(pubB64) }.getOrNull()?.let { cb(it) }
        }
    }

    private fun fetchLatestAckFor(itemKey: String, recordId: String?): ServerAckEnvelope? {
        return runCatching {
            val conn = (URL(baseUrl.trimEnd('/') + "/v1/acks?since=0").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val pub = Regex(""""server_public_key_b64"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1) ?: return null
                cacheAndNotifyServerPublicKey(pub)
                val preferred = parseAckObjects(body).lastOrNull { ack ->
                    matchesTarget(ack.targetId, recordId, itemKey)
                } ?: return null
                ServerAckEnvelope(
                    ackId = preferred.ackId,
                    targetId = preferred.targetId,
                    issuedAtEpochSec = preferred.issuedAtEpochSec,
                    signatureB64 = preferred.signatureB64,
                    serverPublicKeyB64 = pub
                )
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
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

    data class HealthCheckResult(
        val ok: Boolean,
        val message: String,
        val httpCode: Int? = null,
        val durationMs: Long = 0L,
        val reason: UploadFailureReason = UploadFailureReason.NONE
    )

    companion object {
        /**
         * Faz 11 G9(c) + Faz 13 G6 — "Bağlantıyı dene" için GET /health kontrolü ve sınıflı Türkçe sonuç.
         */
        fun checkHealth(
            baseUrl: String,
            allowInsecureHttpForTest: Boolean,
            connectTimeoutMs: Int = 3_000
        ): HealthCheckResult {
            val trimmed = baseUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) {
                return HealthCheckResult(false, "Sunucu adresi boş", reason = UploadFailureReason.URL_NOT_CONFIGURED)
            }
            val lower = trimmed.lowercase()
            if (!lower.startsWith("https://") && !(allowInsecureHttpForTest && lower.startsWith("http://"))) {
                return HealthCheckResult(false, "Geçersiz adres şeması (yalnızca HTTPS veya debug HTTP)", reason = UploadFailureReason.OTHER)
            }
            val t0 = System.nanoTime()
            return try {
                val conn = (URL("$trimmed/health").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs
                    readTimeout = connectTimeoutMs
                }
                try {
                    val code = conn.responseCode
                    val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
                    if (code in 200..299) {
                        HealthCheckResult(true, "Tamam: sunucu yanıt veriyor (HTTP $code, ${elapsedMs} ms)", code, elapsedMs, UploadFailureReason.NONE)
                    } else {
                        HealthCheckResult(false, "Sunucu hata döndürdü: HTTP $code", code, elapsedMs, UploadErrorClassifier.fromHttpCode(code))
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: java.net.SocketTimeoutException) {
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
                HealthCheckResult(false, "Zaman aşımı (${elapsedMs} ms): güvenlik duvarı / port 8080 kontrol edin", null, elapsedMs, UploadFailureReason.TIMEOUT)
            } catch (e: java.net.ConnectException) {
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
                HealthCheckResult(false, "Bağlantı reddedildi: sunucu kapalı veya IP erişilemez", null, elapsedMs, UploadFailureReason.CONNECT_REFUSED)
            } catch (e: java.net.UnknownHostException) {
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
                HealthCheckResult(false, "DNS çözümlenemedi: sunucu adresini kontrol edin", null, elapsedMs, UploadFailureReason.DNS_ERROR)
            } catch (e: Exception) {
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
                HealthCheckResult(false, "Bağlantı hatası: ${e.message ?: e.javaClass.simpleName}", null, elapsedMs, UploadErrorClassifier.fromException(e, false))
            }
        }
    }
}
