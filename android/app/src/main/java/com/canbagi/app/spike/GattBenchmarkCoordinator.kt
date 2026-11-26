package com.canbagi.app.spike

/**
 * Modül 6 GATT durum makinesi için Android bağımsız seri yürütücü soyutlaması.
 * Android'de Handler(Looper.getMainLooper()), testte deterministik veya tek-thread yürütücü kullanılır.
 */
fun interface Cancellable {
    fun cancel()
}

interface GattSerialScheduler {
    fun post(task: Runnable)
    fun postDelayed(delayMs: Long, task: Runnable): Cancellable
}

interface GattAttemptConnector {
    fun startAttempt(attemptToken: Int)
    fun closeCurrent()
}

interface GattBenchmarkListener {
    fun onAttemptStarted(attemptIndex: Int)
    fun onAttemptFinished(outcome: GattTrialOutcome, snapshot: GattStatsSnapshot)
    fun onBenchmarkCompleted(snapshot: GattStatsSnapshot)
    fun onBenchmarkStopped(snapshot: GattStatsSnapshot)
}

/**
 * Düzeltme Turu 1 (Madde 3): Android'den bağımsız, tek seri yürütücü üzerinde çalışan
 * GATT deneme koordinatörü.
 *
 * Tüm Binder geri çağrıları, zaman aşımları ve stop() çağrıları [scheduler] üzerine sıraya alınır.
 * Her deneme benzersiz bir [activeAttemptToken] taşır; böylece aynı deneme için zaman aşımı ile
 * callback yarışında veya çift callback / geç gelen kopma olaylarında çift kayıt (double-finish)
 * yapısal olarak imkânsızdır.
 */
class GattBenchmarkCoordinator(
    private val scheduler: GattSerialScheduler,
    private val connector: GattAttemptConnector,
    private val listener: GattBenchmarkListener,
    private val elapsedMsProvider: () -> Long,
    private val attemptTimeoutMs: Long = 10_000L
) {
    private val statsTracker = GattStatsTracker()

    private var running: Boolean = false
    private var remainingTrials: Int = 0
    private var currentAttemptIndex: Int = 0
    private var nextToken: Int = 0
    private var activeAttemptToken: Int = -1
    private var attemptActive: Boolean = false
    private var consecutiveFailures: Int = 0
    private var attemptStartMs: Long = 0L

    private var timeoutHandle: Cancellable? = null
    private var nextTrialHandle: Cancellable? = null

    fun start(trials: Int) {
        scheduler.post {
            stopInternal(notifyStop = false)
            statsTracker.reset()
            if (trials <= 0) {
                listener.onBenchmarkCompleted(statsTracker.snapshot())
                return@post
            }
            running = true
            remainingTrials = trials
            currentAttemptIndex = 0
            consecutiveFailures = 0
            launchNextAttemptInternal()
        }
    }

    fun stop() {
        scheduler.post {
            stopInternal(notifyStop = true)
        }
    }

    /**
     * Binder thread dahil herhangi bir iş parçacığından güvenle çağrılabilir.
     */
    fun onAttemptSucceeded(attemptToken: Int, payloadBytes: Int) {
        scheduler.post {
            finishAttemptInternal(
                attemptToken = attemptToken,
                success = true,
                statusCode = 0,
                payloadBytes = payloadBytes
            )
        }
    }

    /**
     * Binder thread dahil herhangi bir iş parçacığından güvenle çağrılabilir.
     */
    fun onAttemptFailed(attemptToken: Int, statusCode: Int) {
        scheduler.post {
            finishAttemptInternal(
                attemptToken = attemptToken,
                success = false,
                statusCode = statusCode,
                payloadBytes = 0
            )
        }
    }

    private fun launchNextAttemptInternal() {
        if (!running) return
        if (remainingTrials <= 0) {
            running = false
            attemptActive = false
            listener.onBenchmarkCompleted(statsTracker.snapshot())
            return
        }

        currentAttemptIndex++
        remainingTrials--
        val token = ++nextToken
        activeAttemptToken = token
        attemptActive = true
        attemptStartMs = elapsedMsProvider()

        connector.closeCurrent()
        cancelTimeoutInternal()
        timeoutHandle = scheduler.postDelayed(attemptTimeoutMs) {
            finishAttemptInternal(
                attemptToken = token,
                success = false,
                statusCode = GattStatsTracker.STATUS_APP_TIMEOUT,
                payloadBytes = 0
            )
        }

        listener.onAttemptStarted(currentAttemptIndex)
        connector.startAttempt(token)
    }

    private fun finishAttemptInternal(
        attemptToken: Int,
        success: Boolean,
        statusCode: Int,
        payloadBytes: Int
    ) {
        // Çift çağrı, bayat token veya durdurulmuş oturum koruması
        if (!running || !attemptActive || attemptToken != activeAttemptToken) {
            return
        }
        attemptActive = false
        cancelTimeoutInternal()
        connector.closeCurrent()

        val durationMs = (elapsedMsProvider() - attemptStartMs).coerceAtLeast(0L)
        val outcome = GattTrialOutcome(
            attemptIndex = currentAttemptIndex,
            success = success,
            gattStatus = statusCode,
            durationMs = durationMs,
            payloadBytes = payloadBytes
        )
        statsTracker.record(outcome)
        consecutiveFailures = if (success) 0 else consecutiveFailures + 1
        listener.onAttemptFinished(outcome, statsTracker.snapshot())

        if (remainingTrials <= 0) {
            running = false
            listener.onBenchmarkCompleted(statsTracker.snapshot())
        } else {
            val delayMs = GattStatsTracker.backoffDelayMs(consecutiveFailures)
            cancelNextTrialInternal()
            nextTrialHandle = scheduler.postDelayed(delayMs) {
                launchNextAttemptInternal()
            }
        }
    }

    private fun stopInternal(notifyStop: Boolean) {
        val wasRunning = running || attemptActive
        running = false
        attemptActive = false
        remainingTrials = 0
        activeAttemptToken = -1
        cancelTimeoutInternal()
        cancelNextTrialInternal()
        connector.closeCurrent()
        if (notifyStop && wasRunning) {
            listener.onBenchmarkStopped(statsTracker.snapshot())
        }
    }

    private fun cancelTimeoutInternal() {
        timeoutHandle?.cancel()
        timeoutHandle = null
    }

    private fun cancelNextTrialInternal() {
        nextTrialHandle?.cancel()
        nextTrialHandle = null
    }
}
