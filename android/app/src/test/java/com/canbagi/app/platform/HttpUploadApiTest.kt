package com.canbagi.app.platform

import com.canbagi.app.domain.Clock
import com.canbagi.app.domain.ConnectivityMonitor
import com.canbagi.app.domain.LocalStore
import com.canbagi.app.domain.OutboxUploader
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

/**
 * Faz 3 B8 — HttpUploadApi birim testi (yerel ServerSocket sahte HTTP sunucusuna karşı gzip, TLS kontrolü ve üstel geri çekilme).
 */
class HttpUploadApiTest {

    private class FakeLocalStore : LocalStore, MessageStore by InMemoryMessageStore() {
        private val acks = HashSet<String>()
        override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {}
        override fun pendingSightingIds(): List<String> = emptyList()
        override fun recordServerAck(itemKey: String, ackedAtMs: Long) { acks.add(itemKey) }
        override fun isAcked(itemKey: String): Boolean = itemKey in acks
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPlainHttpWhenTestFlagDisabled() {
        HttpUploadApi(baseUrl = "http://example.com", allowInsecureHttpForTest = false)
    }

    @Test
    fun gzipUploadWithExponentialBackoffRetriesAndOutboxIntegration() {
        val attempts = AtomicInteger(0)
        val lastDecompressedBody = AtomicReference("")
        val lastEncodingHeader = AtomicReference("")

        val serverSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            while (!serverSocket.isClosed) {
                val sock = try { serverSocket.accept() } catch (_: Exception) { break }
                sock.use { s ->
                    val ins = BufferedInputStream(s.getInputStream())
                    val headers = HashMap<String, String>()
                    var contentLength = 0
                    val sb = StringBuilder()
                    while (true) {
                        val b = ins.read()
                        if (b == -1) break
                        sb.append(b.toChar())
                        if (sb.endsWith("\r\n\r\n")) break
                    }
                    for (line in sb.toString().split("\r\n").drop(1)) {
                        val idx = line.indexOf(':')
                        if (idx > 0) {
                            val k = line.substring(0, idx).trim().lowercase()
                            val v = line.substring(idx + 1).trim()
                            headers[k] = v
                            if (k == "content-length") contentLength = v.toIntOrNull() ?: 0
                        }
                    }
                    val bodyBytes = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val r = ins.read(bodyBytes, read, contentLength - read)
                        if (r <= 0) break
                        read += r
                    }
                    val n = attempts.incrementAndGet()
                    lastEncodingHeader.set(headers["content-encoding"] ?: "")
                    lastDecompressedBody.set(GZIPInputStream(ByteArrayInputStream(bodyBytes)).bufferedReader().use { it.readText() })

                    val (statusLine, respJson) = if (n < 3) {
                        "HTTP/1.1 503 Service Unavailable" to """{"error_code":"ERR_INTERNAL","message":"busy"}"""
                    } else {
                        "HTTP/1.1 200 OK" to """{"results":[{"index":0,"status":"accepted","reason_code":"OK"}],"acks":[]}"""
                    }
                    val respBytes = respJson.toByteArray(Charsets.UTF_8)
                    val out = s.getOutputStream()
                    out.write(
                        ("$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${respBytes.size}\r\nConnection: close\r\n\r\n")
                            .toByteArray(Charsets.US_ASCII)
                    )
                    out.write(respBytes)
                    out.flush()
                }
            }
        }

        try {
            val backoffs = mutableListOf<Long>()
            val api = HttpUploadApi(
                baseUrl = "http://127.0.0.1:${serverSocket.localPort}",
                allowInsecureHttpForTest = true,
                maxRetries = 3,
                initialBackoffMs = 100L,
                sleepFn = { backoffs.add(it) }
            )
            val store = FakeLocalStore()
            store.upsert(
                StoredMessageRecord(
                    key = "k1",
                    messageIdHex = "00112233445566778899aabbccddeeff",
                    kisaIdHex = "deadbeef",
                    seq = 0,
                    ageMinutes = 1,
                    batteryPercent = 70,
                    payloadBytes = ByteArray(129) { 1 },
                    trustLevel = TrustLevel.HIGH_REGISTERED,
                    isTombstone = false,
                    firstSeenMs = 1000L,
                    lastUpdatedMs = 1000L
                ),
                nowMs = 1000L
            )
            val uploader = OutboxUploader(
                store = store,
                uploadApi = api,
                connectivity = object : ConnectivityMonitor {
                    override fun isInternetAvailable(): Boolean = true
                    override fun observeConnectivity(onChanged: (Boolean) -> Unit): () -> Unit = {}
                },
                clock = object : Clock {
                    override fun monotonicMs(): Long = 5000L
                    override fun epochSecondsHint(): Long = 1_760_000_000L
                }
            )

            val uploaded = uploader.syncOnce()
            assertEquals(1, uploaded)
            assertEquals(3, attempts.get())
            assertEquals(listOf(100L, 200L), backoffs)
            assertEquals("gzip", lastEncodingHeader.get())
            assertTrue(lastDecompressedBody.get().contains("\"kind\":\"full_packet\""))
            assertTrue(store.isAcked("k1"))
        } finally {
            serverSocket.close()
            serverThread.join(1000)
        }
    }
}
