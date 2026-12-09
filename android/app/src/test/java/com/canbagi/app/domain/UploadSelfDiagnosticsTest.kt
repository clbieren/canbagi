package com.canbagi.app.domain

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Faz 13 G6 — Yükleme öz-teşhisi testleri:
 * - Hata sınıflama (URL yok, DNS/bağlantı reddi, zaman aşımı, 401/403, 4xx/5xx, imza reddi)
 * - SERVER_HEALTH_CHECK, UPLOAD_ATTEMPT, UPLOAD_RESULT olayları Seans Raporuna yazılır
 * - Outbox bekleyen sayısı ve en eski yaş raporda yer alır
 * - Ağ geri gelince yükleme başlangıç gecikmesi ölçülüp raporda (ve >15 sn ise neden) gösterilir
 */
class UploadSelfDiagnosticsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun g6_classifiesAllFailureReasonsAndRecordsUploadEventsAndOutboxAgeAndLatency() {
        var nowMs = 10_000L
        val clock = object : Clock {
            override fun monotonicMs() = nowMs
            override fun epochSecondsHint() = 1_770_000_000L
        }
        val store = object : LocalStore {
            private val d = InMemoryMessageStore()
            private val acks = LinkedHashMap<String, Long>()
            override fun upsert(record: StoredMessageRecord, nowMs: Long) = d.upsert(record, nowMs)
            override fun findByKey(key: String) = d.findByKey(key)
            override fun allRecords() = d.allRecords()
            override fun pruneExpired(nowMs: Long) = d.pruneExpired(nowMs)
            override fun markUploaded(key: String) = d.markUploaded(key)
            override fun count() = d.count()
            override fun totalPayloadBytes() = d.totalPayloadBytes()
            override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
            override fun pendingSightingIds(): List<String> = emptyList()
            override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks[itemKey] = ackedAtMs }
            override fun isAcked(itemKey: String): Boolean = acks.containsKey(itemKey)
        }
        store.upsert(
            StoredMessageRecord("self:a1:0", "a1", "11223344", 0, 1, 75, ByteArray(150), TrustLevel.LOW_UNREGISTERED, false, 10_000L, 10_000L),
            10_000L
        )

        // Tüm hata sınıfları
        assertEquals("URL bos iken URL_NOT_CONFIGURED donmelidir", UploadFailureReason.URL_NOT_CONFIGURED, UploadErrorClassifier.fromException(IllegalArgumentException("empty"), urlBlank = true))
        assertEquals("UnknownHost DNS_OR_CONNECT_REFUSED olmalidir", UploadFailureReason.DNS_OR_CONNECT_REFUSED, UploadErrorClassifier.fromException(UnknownHostException("host"), urlBlank = false))
        assertEquals("ConnectException DNS_OR_CONNECT_REFUSED olmalidir", UploadFailureReason.DNS_OR_CONNECT_REFUSED, UploadErrorClassifier.fromException(ConnectException("refused"), urlBlank = false))
        assertEquals("SocketTimeout TIMEOUT olmalidir", UploadFailureReason.TIMEOUT, UploadErrorClassifier.fromException(SocketTimeoutException("timeout"), urlBlank = false))
        assertEquals("401 AUTH_401_403 olmalidir", UploadFailureReason.AUTH_401_403, UploadErrorClassifier.fromHttpCode(401))
        assertEquals("403 AUTH_401_403 olmalidir", UploadFailureReason.AUTH_401_403, UploadErrorClassifier.fromHttpCode(403))
        assertEquals("400 HTTP_4XX olmalidir", UploadFailureReason.HTTP_4XX, UploadErrorClassifier.fromHttpCode(400))
        assertEquals("503 HTTP_5XX olmalidir", UploadFailureReason.HTTP_5XX, UploadErrorClassifier.fromHttpCode(503))

        val logFile = tmp.newFile("g6_upload.jsonl")
        val recorder = SessionRecorder(logFile, enabled = true)
        val diag = UploadDiagnosticsCoordinator(clock, recorder)
        val latencyTracker = ReconnectUploadLatencyTracker(clock, targetMaxDelayMs = 15_000L)

        // Ağ t=12_000 ms'de geldi; yükleme t=30_000 ms'de başladı -> 18_000 ms (>15 sn!)
        latencyTracker.onNetworkBecameOnline(pendingCount = 1, nowMs = 12_000L)
        nowMs = 30_000L
        val lat = latencyTracker.onUploadStarted(nowMs = nowMs, slowReason = "WorkManager veya cihaz beklemesi")
        assertEquals("Ag donusu gecikmesi 18000 ms olmalidir", 18_000L, lat?.delayMs)
        assertTrue("15 sn asimi bayragi true olmalidir", lat?.exceededTarget == true)

        diag.recordHealthCheck(urlSet = true, ok = false, httpCode = null, durationMs = 3_010L, reason = UploadFailureReason.TIMEOUT, detail = "Zaman asimi")
        diag.recordUploadAttempt(trigger = "reconnect", pendingCount = 1, reconnectDelayMs = lat?.delayMs, exceeded15s = true, slowReason = "WorkManager")
        diag.recordUploadResult(ok = false, httpCode = 502, durationMs = 240L, reason = UploadFailureReason.HTTP_5XX, uploadedCount = 0, detail = "HTTP 502")
        diag.recordUploadResult(ok = false, httpCode = null, durationMs = 150L, reason = UploadFailureReason.SIGNATURE_REJECTED, uploadedCount = 0, detail = "Imza reddi")

        val outboxSnap = diag.snapshotOutbox(store, nowMs = 30_000L)
        assertEquals("Outbox bekleyen sayisi 1 olmalidir", 1, outboxSnap.pendingCount)
        assertEquals("En eski bekleyen yas 20 sn olmalidir", 20L, outboxSnap.oldestPendingAgeSec)

        val summary = recorder.computeSummary(
            serverConfigured = true,
            outboxPendingCount = outboxSnap.pendingCount,
            outboxOldestAgeSec = outboxSnap.oldestPendingAgeSec
        ).formatText()
        assertTrue("Raporda outbox bekleyen sayisi ve en eski yas bulunmalidir", summary.contains("Outbox durumu: bekleyen=1, en_eski_yas_sn=20"))
        assertTrue("Raporda ag donusu yukleme gecikmesi bulunmalidir", summary.contains("Ag donusu yukleme gecikmesi (ms): 18000"))
        assertTrue("Raporda yukleme hata neden kodlari bulunmalidir", summary.contains("HTTP_5XX") && summary.contains("SIGNATURE_REJECTED"))
        assertFalse("Bos degerlerle sahte basari yazilmamalidir", summary.contains("Yukleme: basarili=1"))
    }
}
