package com.canbagi.app.domain

import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Faz 14.5 — Kapatılmış veya yoğun yürütücüye düşen gecikmeli BLE callback'lerinin
 * RejectedExecutionException ile uygulamayı çökertmesini önler.
 */
fun safeDispatchToExecutor(
    executor: ExecutorService,
    onRejected: (Throwable) -> Unit = {},
    block: () -> Unit
): Boolean {
    if (executor.isShutdown || executor.isTerminated) return false
    return try {
        executor.execute(block)
        true
    } catch (ex: RejectedExecutionException) {
        onRejected(ex)
        false
    }
}

/**
 * Faz 14.5 — BLE yakalama, GATT ve Relay yürütücüleri Activity yeniden oluşumunda öldürülmez;
 * süreç ömrünce tekil çalışır.
 */
object ProcessBleExecutors {
    val captureExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    val gattExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    val relayExecutor: ExecutorService = Executors.newSingleThreadExecutor()
}

/**
 * Faz 14.4 M4 — Yakalanmayan son çökme bilgisini (koordinat/kişisel veri olmadan) diske yazar/okur.
 */
class CrashEvidenceStore(
    private val crashFile: File
) {
    private val decimalCoordRegex = Regex("""-?\d{1,2}\.\d{3,}""")

    fun saveCrash(throwable: Throwable) {
        val rawMsg = (throwable.message ?: "").replace('\n', ' ').replace('\r', ' ')
        val cleanMsg = decimalCoordRegex.replace(rawMsg, "[REDACTED]").take(120)
        val topFrame = throwable.stackTrace.firstOrNull()?.let { "${it.className.substringAfterLast('.')}:${it.lineNumber}" } ?: "NA"
        val line = "${throwable.javaClass.simpleName}: $cleanMsg @ $topFrame".take(200)
        runCatching {
            crashFile.parentFile?.mkdirs()
            crashFile.writeText(line, Charsets.UTF_8)
        }
    }

    fun readAndConsumeCrashSummary(): String? {
        if (!crashFile.exists() || crashFile.length() == 0L) return null
        val text = runCatching { crashFile.readText(Charsets.UTF_8).trim() }.getOrNull()
        runCatching { crashFile.delete() }
        return text?.takeIf { it.isNotBlank() }
    }
}

/**
 * Faz 14.4 M7 — Activity onDispose anında BLE tarama/GATT kaynaklarının durdurulup durdurulmayacağı kararı.
 */
object ActivityDisposePolicy {
    fun shouldStopBleResources(
        isChangingConfigurations: Boolean,
        volunteerFgsActive: Boolean,
        sosFgsActive: Boolean = false
    ): Boolean = !isChangingConfigurations && !volunteerFgsActive && !sosFgsActive
}
