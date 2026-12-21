package com.canbagi.app.domain

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Faz 13 G6 — Sunucu yükleme ve sağlık kontrolü Türkçe hata sınıfları + neden kodları.
 */
enum class UploadFailureReason(val code: String, val shortTr: String) {
    NONE("NONE", "Tamam"),
    URL_NOT_CONFIGURED("URL_NOT_CONFIGURED", "URL ayarlı değil"),
    DNS_ERROR("DNS_ERROR", "DNS çözümlenemedi"),
    CONNECT_REFUSED("CONNECT_REFUSED", "Bağlantı reddedildi"),
    DNS_OR_CONNECT_REFUSED("DNS_OR_CONNECT_REFUSED", "DNS/bağlantı reddedildi"),
    TIMEOUT("TIMEOUT", "Zaman aşımı"),
    AUTH_401_403("AUTH_401_403", "Yetki/oturum hatası (401/403)"),
    HTTP_4XX("HTTP_4XX", "İstemci hatası (4xx)"),
    HTTP_5XX("HTTP_5XX", "Sunucu hatası (5xx)"),
    SIGNATURE_REJECTED("SIGNATURE_REJECTED", "İmza/ACK reddi"),
    OTHER("OTHER", "Diğer ağ hatası")
}

object UploadErrorClassifier {
    fun fromHttpCode(httpCode: Int): UploadFailureReason = when {
        httpCode in 200..299 -> UploadFailureReason.NONE
        httpCode == 401 || httpCode == 403 -> UploadFailureReason.AUTH_401_403
        httpCode in 400..499 -> UploadFailureReason.HTTP_4XX
        httpCode in 500..599 -> UploadFailureReason.HTTP_5XX
        else -> UploadFailureReason.OTHER
    }

    fun fromException(e: Throwable, urlBlank: Boolean): UploadFailureReason {
        if (urlBlank) return UploadFailureReason.URL_NOT_CONFIGURED
        return when (e) {
            is SocketTimeoutException -> UploadFailureReason.TIMEOUT
            is UnknownHostException -> UploadFailureReason.DNS_ERROR
            is ConnectException -> UploadFailureReason.CONNECT_REFUSED
            else -> {
                val msg = (e.message ?: "").lowercase()
                when {
                    msg.contains("timed out") || msg.contains("timeout") -> UploadFailureReason.TIMEOUT
                    msg.contains("unknownhost") || msg.contains("resolve") || msg.contains("dns") ->
                        UploadFailureReason.DNS_ERROR
                    msg.contains("refused") || msg.contains("unreachable") ->
                        UploadFailureReason.CONNECT_REFUSED
                    else -> UploadFailureReason.OTHER
                }
            }
        }
    }

    fun fromSyncErrorNote(note: String?): UploadFailureReason {
        if (note.isNullOrBlank()) return UploadFailureReason.NONE
        val lower = note.lowercase()
        return when {
            lower.contains("ack") || lower.contains("imza") || lower.contains("crypto") -> UploadFailureReason.SIGNATURE_REJECTED
            lower.contains("http_401") || lower.contains("http_403") -> UploadFailureReason.AUTH_401_403
            lower.contains("http_4") || lower.contains("kalıcı ret") -> UploadFailureReason.HTTP_4XX
            lower.contains("http_5") -> UploadFailureReason.HTTP_5XX
            lower.contains("zaman aşımı") || lower.contains("timeout") -> UploadFailureReason.TIMEOUT
            lower.contains("dns") || lower.contains("çözümlenemedi") -> UploadFailureReason.DNS_ERROR
            lower.contains("reddedildi") || lower.contains("refused") -> UploadFailureReason.CONNECT_REFUSED
            lower.contains("ulaşılamadı") -> UploadFailureReason.DNS_OR_CONNECT_REFUSED
            else -> UploadFailureReason.OTHER
        }
    }
}

data class OutboxDiagnosticsSnapshot(
    val pendingCount: Int,
    val oldestPendingAgeSec: Long?
)

data class ReconnectLatencyMeasurement(
    val delayMs: Long,
    val exceededTarget: Boolean,
    val slowReason: String?
)

/**
 * Ağ geri gelince yükleme başlangıç gecikmesini (ms) ölçer; hedef ≤15 sn.
 */
class ReconnectUploadLatencyTracker(
    private val clock: Clock,
    val targetMaxDelayMs: Long = 15_000L
) {
    @Volatile
    private var becameOnlineWithPendingAtMs: Long? = null

    fun onNetworkBecameOnline(pendingCount: Int, nowMs: Long = clock.monotonicMs()) {
        if (pendingCount > 0 && becameOnlineWithPendingAtMs == null) {
            becameOnlineWithPendingAtMs = nowMs
        }
    }

    fun onUploadStarted(
        nowMs: Long = clock.monotonicMs(),
        slowReason: String? = null
    ): ReconnectLatencyMeasurement? {
        val onlineAt = becameOnlineWithPendingAtMs ?: return null
        becameOnlineWithPendingAtMs = null
        val delay = (nowMs - onlineAt).coerceAtLeast(0L)
        val exceeded = delay > targetMaxDelayMs
        return ReconnectLatencyMeasurement(
            delayMs = delay,
            exceededTarget = exceeded,
            slowReason = if (exceeded) (slowReason ?: "Debounced ağ doğrulaması veya kuyruk gecikmesi") else null
        )
    }

    fun clear() {
        becameOnlineWithPendingAtMs = null
    }
}

class UploadDiagnosticsCoordinator(
    private val clock: Clock,
    private val sessionRecorder: SessionRecorder? = null
) {
    fun snapshotOutbox(store: LocalStore, nowMs: Long = clock.monotonicMs()): OutboxDiagnosticsSnapshot {
        val pending = store.allRecords().filter {
            (!it.key.startsWith("sight:") && !it.isTombstone || it.key.startsWith("self:")) &&
                !it.uploadedToServer &&
                !store.isAcked(it.key)
        }
        if (pending.isEmpty()) return OutboxDiagnosticsSnapshot(0, null)
        val oldestMs = pending.minOf { it.firstSeenMs }
        val ageSec = ((nowMs - oldestMs).coerceAtLeast(0L)) / 1_000L
        return OutboxDiagnosticsSnapshot(pending.size, ageSec)
    }

    fun recordHealthCheck(
        urlSet: Boolean,
        ok: Boolean,
        httpCode: Int?,
        durationMs: Long,
        reason: UploadFailureReason,
        detail: String
    ) {
        sessionRecorder?.record(
            clock.monotonicMs(),
            SessionEventType.SERVER_HEALTH_CHECK,
            "url_set" to urlSet,
            "reachable" to ok,
            "http_code" to (httpCode?.toString() ?: "none"),
            "duration_ms" to durationMs,
            "reason_code" to reason.code,
            "reason" to detail.take(60)
        )
    }

    fun recordUploadAttempt(
        trigger: String,
        pendingCount: Int,
        reconnectDelayMs: Long? = null,
        exceeded15s: Boolean = false,
        slowReason: String? = null
    ) {
        sessionRecorder?.record(
            clock.monotonicMs(),
            SessionEventType.UPLOAD_ATTEMPT,
            "reason" to trigger,
            "pending" to pendingCount,
            "reconnect_delay_ms" to reconnectDelayMs,
            "exceeded_15s" to if (reconnectDelayMs != null) exceeded15s else null,
            "slow_reason" to slowReason,
            "result" to "STARTED"
        )
    }

    fun recordUploadResult(
        ok: Boolean,
        httpCode: Int?,
        durationMs: Long,
        reason: UploadFailureReason,
        uploadedCount: Int,
        detail: String?
    ) {
        sessionRecorder?.record(
            clock.monotonicMs(),
            SessionEventType.UPLOAD_RESULT,
            "ok" to ok,
            "http_code" to (httpCode?.toString() ?: "none"),
            "duration_ms" to durationMs,
            "reason_code" to reason.code,
            "uploaded" to uploadedCount,
            "reason" to detail?.take(80)
        )
    }
}

/**
 * Faz 14.5 — Kuyruğa ekleme anındaki otomatik yükleme fırtınasını önleyen üstel bekleme (10s -> 300s).
 */
class DirectUploadBackoff(
    private val baseMs: Long = 10_000L,
    private val capMs: Long = 300_000L
) {
    private var consecutiveFailures: Int = 0
    private var nextAllowedMs: Long = 0L

    @Synchronized
    fun shouldAllow(nowMs: Long): Boolean = nowMs >= nextAllowedMs

    @Synchronized
    fun onFailure(nowMs: Long) {
        consecutiveFailures++
        val shift = (consecutiveFailures - 1).coerceIn(0, 5)
        val delay = (baseMs * (1L shl shift)).coerceAtMost(capMs)
        nextAllowedMs = nowMs + delay
    }

    @Synchronized
    fun onSuccess() {
        reset()
    }

    @Synchronized
    fun reset() {
        consecutiveFailures = 0
        nextAllowedMs = 0L
    }
}

/**
 * Faz 14.4 M2 — Doğrudan/kuyrukta yükleme tetiklemelerinde deneme+sonuç kaydı
 * ve çevrimiçi başarısızlıkta WorkManager backoff yedeğini tetikler.
 */
object DirectUploadOutcomeRecorder {
    fun recordOutcome(
        sessionRecorder: SessionRecorder?,
        nowMs: Long,
        attemptMs: Long? = null,
        reason: String,
        pendingCount: Int,
        ok: Boolean,
        httpCode: Int? = null,
        failureReason: UploadFailureReason = UploadFailureReason.NONE,
        uploadedCount: Int = 0,
        detailNote: String? = null,
        durationMs: Long = 0L,
        isOnline: Boolean = true,
        enqueueWorkManagerFallback: () -> Unit = {},
        attemptAlreadyRecorded: Boolean = false
    ) {
        if (!attemptAlreadyRecorded) {
            val resolvedAttemptMs = attemptMs ?: (nowMs - durationMs).coerceAtLeast(0L)
            sessionRecorder?.record(
                resolvedAttemptMs,
                SessionEventType.UPLOAD_ATTEMPT,
                "reason" to reason,
                "pending" to pendingCount,
                "result" to "STARTED"
            )
        }
        sessionRecorder?.record(
            nowMs,
            SessionEventType.UPLOAD_RESULT,
            "ok" to ok,
            "http_code" to (httpCode?.toString() ?: "none"),
            "duration_ms" to durationMs,
            "reason_code" to failureReason.code,
            "uploaded" to uploadedCount,
            "reason" to detailNote?.take(80)
        )
        if (!ok && isOnline) {
            enqueueWorkManagerFallback()
        }
    }
}
