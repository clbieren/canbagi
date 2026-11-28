package com.canbagi.app.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.canbagi.core.trigger.AccelSample
import com.canbagi.core.trigger.AutoSosEvent
import com.canbagi.core.trigger.AutoTriggerMachine
import com.canbagi.core.trigger.AutoTriggerState

/**
 * Rapor 5.5 — Android Donanim FIFO Batching Sensor Adaptoru.
 *
 * DURUM: KODLANDI — CİHAZ TESTİ BEKLİYOR (fiziksel ivmeölçer/FIFO yok).
 * GUVENLIK KURALI: Bu adaptor SOS yayinina OTOMATIK BAGLANMAZ; yalnizca geri sayim
 * basladiginda sesli/titresimli uyari geri cagrisini (`onCountdownStarted`) tetikler.
 */
class SensorBatchingAdapter(
    context: Context,
    private val machine: AutoTriggerMachine,
    private val onCountdownStarted: (countdownSeconds: Int) -> Unit,
    private val onAutoSosReady: (AutoSosEvent) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var previousState: AutoTriggerState = machine.state

    fun start(
        samplingPeriodUs: Int = 200_000,      // 5 Hz (hipotez, cihazda olculecek)
        maxReportLatencyUs: Int = 2_000_000   // 2 sn donanim FIFO batching
    ): Boolean {
        val sm = sensorManager ?: return false
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        val step = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val ok = sm.registerListener(this, accel, samplingPeriodUs, maxReportLatencyUs)
        if (step != null) {
            sm.registerListener(this, step, SensorManager.SENSOR_DELAY_NORMAL, maxReportLatencyUs)
        }
        return ok
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val nowMs = event.timestamp / 1_000_000L
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> machine.onStepDetected(nowMs)
            Sensor.TYPE_ACCELEROMETER -> {
                val next = machine.onAccelSample(
                    AccelSample(
                        timestampMs = nowMs,
                        ax = event.values[0].toDouble(),
                        ay = event.values[1].toDouble(),
                        az = event.values[2].toDouble()
                    )
                )
                if (previousState != AutoTriggerState.COUNTDOWN && next == AutoTriggerState.COUNTDOWN) {
                    onCountdownStarted(machine.config.countdownSeconds)
                }
                if (previousState != AutoTriggerState.AUTO_SOS && next == AutoTriggerState.AUTO_SOS) {
                    machine.lastAutoSosEvent?.let(onAutoSosReady)
                }
                previousState = next
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
