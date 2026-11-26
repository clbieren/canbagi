package com.canbagi.app.spike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Düzeltme Turu 1 (Madde 3): GATT durum makinesi yarış (race condition) birim testleri.
 * Timeout ile Binder callback yarışı, çift callback, bağlantı kopması ve orta-deneme stop() sınanır.
 */
class GattBenchmarkCoordinatorTest {

    private class FakeManualScheduler : GattSerialScheduler {
        data class Scheduled(val delayMs: Long, val task: Runnable, var cancelled: Boolean = false)

        val immediate = ArrayDeque<Runnable>()
        val delayed = mutableListOf<Scheduled>()

        override fun post(task: Runnable) {
            immediate.addLast(task)
        }

        override fun postDelayed(delayMs: Long, task: Runnable): Cancellable {
            val item = Scheduled(delayMs, task)
            delayed.add(item)
            return Cancellable { item.cancelled = true }
        }

        fun drainImmediate() {
            while (immediate.isNotEmpty()) {
                immediate.removeFirst().run()
            }
        }

        fun fireAllDelayed() {
            val copy = delayed.toList()
            delayed.clear()
            for (item in copy) {
                if (!item.cancelled) item.task.run()
            }
            drainImmediate()
        }
    }

    @Test
    fun duplicateCallbacksAndLateDisconnect_areIgnoredForSameAttempt() {
        val scheduler = FakeManualScheduler()
        var nowMs = 1_000L
        var lastToken = -1
        var closeCount = 0
        val finished = mutableListOf<GattTrialOutcome>()
        var completed: GattStatsSnapshot? = null

        val coordinator = GattBenchmarkCoordinator(
            scheduler = scheduler,
            connector = object : GattAttemptConnector {
                override fun startAttempt(attemptToken: Int) { lastToken = attemptToken }
                override fun closeCurrent() { closeCount++ }
            },
            listener = object : GattBenchmarkListener {
                override fun onAttemptStarted(attemptIndex: Int) {}
                override fun onAttemptFinished(outcome: GattTrialOutcome, snapshot: GattStatsSnapshot) {
                    finished.add(outcome)
                }
                override fun onBenchmarkCompleted(snapshot: GattStatsSnapshot) { completed = snapshot }
                override fun onBenchmarkStopped(snapshot: GattStatsSnapshot) {}
            },
            elapsedMsProvider = { nowMs }
        )

        coordinator.start(trials = 1)
        scheduler.drainImmediate()
        nowMs = 1_350L

        // Aynı deneme için 2 kez başarı + 1 kez geç kopma (status=8) + 1 kez timeout simülasyonu
        coordinator.onAttemptSucceeded(lastToken, 145)
        coordinator.onAttemptSucceeded(lastToken, 145)
        coordinator.onAttemptFailed(lastToken, GattStatsTracker.STATUS_CONN_TIMEOUT_8)
        scheduler.drainImmediate()
        scheduler.fireAllDelayed()

        assertEquals(1, finished.size)
        assertTrue(finished[0].success)
        assertEquals(350L, finished[0].durationMs)
        assertEquals(145, finished[0].payloadBytes)
        assertEquals(1, completed?.totalAttempts)
        assertEquals(100, completed?.successPercent)
        assertTrue(closeCount >= 2) // başlangıç temizliği + bitiş kapanışı
    }

    @Test
    fun disconnectError133_recordsFailureAndAppliesBackoffBeforeNextAttempt() {
        val scheduler = FakeManualScheduler()
        var nowMs = 5_000L
        val tokens = mutableListOf<Int>()
        val finished = mutableListOf<GattTrialOutcome>()
        var completed: GattStatsSnapshot? = null

        val coordinator = GattBenchmarkCoordinator(
            scheduler = scheduler,
            connector = object : GattAttemptConnector {
                override fun startAttempt(attemptToken: Int) { tokens.add(attemptToken) }
                override fun closeCurrent() {}
            },
            listener = object : GattBenchmarkListener {
                override fun onAttemptStarted(attemptIndex: Int) {}
                override fun onAttemptFinished(outcome: GattTrialOutcome, snapshot: GattStatsSnapshot) {
                    finished.add(outcome)
                }
                override fun onBenchmarkCompleted(snapshot: GattStatsSnapshot) { completed = snapshot }
                override fun onBenchmarkStopped(snapshot: GattStatsSnapshot) {}
            },
            elapsedMsProvider = { nowMs }
        )

        coordinator.start(trials = 2)
        scheduler.drainImmediate()
        assertEquals(1, tokens.size)

        // 1. deneme: Hata 133
        nowMs = 5_600L
        coordinator.onAttemptFailed(tokens[0], GattStatsTracker.STATUS_GATT_ERROR_133)
        scheduler.drainImmediate()

        // Üstel geri çekilme (400 ms) planlanmış olmalı
        val activeDelayed = scheduler.delayed.filter { !it.cancelled }
        assertEquals(1, activeDelayed.size)
        assertEquals(400L, activeDelayed[0].delayMs)

        // 2. deneme başlasın ve başarılı olsun
        scheduler.fireAllDelayed()
        assertEquals(2, tokens.size)
        nowMs = 6_200L
        coordinator.onAttemptSucceeded(tokens[1], 140)
        scheduler.drainImmediate()

        assertEquals(2, finished.size)
        assertEquals(1, completed?.err133Count)
        assertEquals(1, completed?.successCount)
        assertEquals(50, completed?.successPercent)
    }

    @Test
    fun stopMidAttempt_cancelsTimeoutAndIgnoresLateCallbacks() {
        val scheduler = FakeManualScheduler()
        var lastToken = -1
        val finished = mutableListOf<GattTrialOutcome>()
        var stoppedCount = 0

        val coordinator = GattBenchmarkCoordinator(
            scheduler = scheduler,
            connector = object : GattAttemptConnector {
                override fun startAttempt(attemptToken: Int) { lastToken = attemptToken }
                override fun closeCurrent() {}
            },
            listener = object : GattBenchmarkListener {
                override fun onAttemptStarted(attemptIndex: Int) {}
                override fun onAttemptFinished(outcome: GattTrialOutcome, snapshot: GattStatsSnapshot) {
                    finished.add(outcome)
                }
                override fun onBenchmarkCompleted(snapshot: GattStatsSnapshot) {}
                override fun onBenchmarkStopped(snapshot: GattStatsSnapshot) { stoppedCount++ }
            },
            elapsedMsProvider = { 100L }
        )

        coordinator.start(trials = 3)
        scheduler.drainImmediate()
        coordinator.stop()
        scheduler.drainImmediate()

        // Geç gelen callback ve timeout hiçbir kayıt üretmemeli
        coordinator.onAttemptSucceeded(lastToken, 140)
        scheduler.drainImmediate()
        scheduler.fireAllDelayed()

        assertEquals(1, stoppedCount)
        assertEquals(0, finished.size)
    }

    @Test
    fun multithreadedRace_timeoutAndCallbackSimultaneously_recordedExactlyOnceAcross50Runs() {
        val serialExec = Executors.newSingleThreadScheduledExecutor()
        val racerPool = Executors.newFixedThreadPool(2)
        try {
            val scheduler = object : GattSerialScheduler {
                override fun post(task: Runnable) {
                    serialExec.execute(task)
                }

                override fun postDelayed(delayMs: Long, task: Runnable): Cancellable {
                    val f = serialExec.schedule(task, delayMs, TimeUnit.MILLISECONDS)
                    return Cancellable { f.cancel(false) }
                }
            }

            repeat(50) {
                val finishCount = AtomicInteger(0)
                val doneLatch = CountDownLatch(1)
                val tokenLatch = CountDownLatch(1)
                var capturedToken = -1

                val coordinator = GattBenchmarkCoordinator(
                    scheduler = scheduler,
                    connector = object : GattAttemptConnector {
                        override fun startAttempt(attemptToken: Int) {
                            capturedToken = attemptToken
                            tokenLatch.countDown()
                        }
                        override fun closeCurrent() {}
                    },
                    listener = object : GattBenchmarkListener {
                        override fun onAttemptStarted(attemptIndex: Int) {}
                        override fun onAttemptFinished(outcome: GattTrialOutcome, snapshot: GattStatsSnapshot) {
                            finishCount.incrementAndGet()
                        }
                        override fun onBenchmarkCompleted(snapshot: GattStatsSnapshot) {
                            doneLatch.countDown()
                        }
                        override fun onBenchmarkStopped(snapshot: GattStatsSnapshot) {}
                    },
                    elapsedMsProvider = { System.nanoTime() / 1_000_000L },
                    attemptTimeoutMs = 2L // çok kısa timeout: callback ile yarışsın
                )

                coordinator.start(trials = 1)
                assertTrue(tokenLatch.await(2, TimeUnit.SECONDS))

                // İki ayrı thread'den aynı anda başarı + hata callback'i gönder
                val startGate = CountDownLatch(1)
                racerPool.execute {
                    startGate.await()
                    coordinator.onAttemptSucceeded(capturedToken, 140)
                }
                racerPool.execute {
                    startGate.await()
                    coordinator.onAttemptFailed(capturedToken, GattStatsTracker.STATUS_GATT_ERROR_133)
                }
                startGate.countDown()

                assertTrue(doneLatch.await(2, TimeUnit.SECONDS))
                // Tüm kuyruk boşalsın
                val drainLatch = CountDownLatch(1)
                serialExec.execute { drainLatch.countDown() }
                assertTrue(drainLatch.await(2, TimeUnit.SECONDS))

                assertEquals("Her yarış koşusunda tam 1 kayıt olmalı", 1, finishCount.get())
            }
        } finally {
            racerPool.shutdownNow()
            serialExec.shutdownNow()
        }
    }
}
