package com.canbagi.app.platform

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.canbagi.app.domain.RescueAudioSink
import com.canbagi.app.domain.RescueFlashSink
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.sin

/**
 * Harici ses dosyası gerektirmeden 3150 Hz yüksek frekanslı Mors SOS (··· --- ···) düdüğü üretir.
 * Çağrı tamamen `runCatching` ile korunur; ses donanımı yoksa güvenli şekilde false döner.
 */
class AndroidSosWhistlePlayer : RescueAudioSink {
    private val running = AtomicBoolean(false)
    private val cyclePauseMsRef = AtomicLong(2_500L)
    private var workerThread: Thread? = null
    @Volatile
    private var activeTrack: AudioTrack? = null

    @Synchronized
    override fun startSosWhistle(cyclePauseMs: Long): Boolean {
        cyclePauseMsRef.set(cyclePauseMs.coerceAtLeast(500L))
        if (running.get() && workerThread?.isAlive == true) {
            return true
        }
        running.set(true)
        val started = runCatching {
            val thread = Thread({ runWhistleLoop() }, "CanBagi-SosWhistle").apply {
                isDaemon = true
                start()
            }
            workerThread = thread
            true
        }.getOrDefault(false)
        if (!started) {
            running.set(false)
        }
        return started
    }

    @Synchronized
    override fun stopWhistle() {
        running.set(false)
        runCatching { workerThread?.interrupt() }
        runCatching { activeTrack?.pause() }
        runCatching { activeTrack?.flush() }
        runCatching { activeTrack?.stop() }
        runCatching { activeTrack?.release() }
        activeTrack = null
        workerThread = null
    }

    private fun runWhistleLoop() {
        val sampleRate = 44_100
        val dotSamples = synthesizeSinePcm(sampleRate, freqHz = 3_150.0, durationMs = 180)
        val dashSamples = synthesizeSinePcm(sampleRate, freqHz = 3_150.0, durationMs = 540)
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(dashSamples.size * 2)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf)
                .build()
        }.getOrNull()

        if (track == null) {
            running.set(false)
            return
        }
        activeTrack = track
        runCatching { track.play() }

        try {
            val pattern = listOf(
                dotSamples, dotSamples, dotSamples,
                dashSamples, dashSamples, dashSamples,
                dotSamples, dotSamples, dotSamples
            )
            while (running.get() && !Thread.currentThread().isInterrupted) {
                for (i in pattern.indices) {
                    if (!running.get() || Thread.currentThread().isInterrupted) break
                    val tone = pattern[i]
                    runCatching { track.write(tone, 0, tone.size) }
                    val intraGapMs = if (i == 2 || i == 5) 360L else 140L
                    Thread.sleep(intraGapMs)
                }
                if (!running.get() || Thread.currentThread().isInterrupted) break
                Thread.sleep(cyclePauseMsRef.get())
            }
        } catch (_: InterruptedException) {
            // Temiz durdurma
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
            if (activeTrack === track) activeTrack = null
            running.set(false)
        }
    }

    private fun synthesizeSinePcm(sampleRate: Int, freqHz: Double, durationMs: Int): ShortArray {
        val count = (sampleRate * durationMs) / 1000
        val out = ShortArray(count)
        val fadeSamples = (sampleRate * 8) / 1000
        for (i in 0 until count) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples.coerceAtLeast(1)
                i > count - fadeSamples -> (count - i).toDouble() / fadeSamples.coerceAtLeast(1)
                else -> 1.0
            }.coerceIn(0.0, 1.0)
            val sample = sin(2.0 * PI * freqHz * i / sampleRate) * 0.85 * env
            out[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }
}

/**
 * Android CameraManager üzerinden arka kamera fenerini (torch) yönetir.
 * API 26+'da yalnızca `setTorchMode` kullanıldığı için ek `CAMERA` izni gerektirmez.
 */
class AndroidTorchController(context: Context) : RescueFlashSink {
    private val appContext = context.applicationContext
    private val cameraManager: CameraManager? by lazy {
        runCatching { appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager }.getOrNull()
    }

    private fun findFlashCameraId(): String? {
        val cm = cameraManager ?: return null
        return runCatching {
            val ids = cm.cameraIdList
            val backWithFlash = ids.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            }
            backWithFlash ?: ids.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }

    override fun isFlashAvailable(): Boolean = findFlashCameraId() != null

    override fun setTorch(on: Boolean): Boolean {
        val cm = cameraManager ?: return false
        val id = findFlashCameraId() ?: return false
        return runCatching {
            cm.setTorchMode(id, on)
            true
        }.getOrDefault(false)
    }
}
