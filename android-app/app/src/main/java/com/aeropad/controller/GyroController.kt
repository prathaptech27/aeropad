package com.aeropad.controller

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sign

class GyroController(
    private val context: Context,
    private val onRoll: (Short) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val motionSensor: Sensor? = CarGyroEngine.getBestSensor(sensorManager)

    @Volatile var sensitivity: Float = 1.0f

    companion object {
        @Volatile var maxHoldMs: Long = 0L
    }

    @Volatile private var running = false
    private var activeDir = 0
    private var timedOutDir = 0
    private var tiltStartMs = 0L
    private var lastEmitMs = 0L
    private var lastSentRoll: Short = 0

    fun start() {
        if (running) return
        val sensor = motionSensor ?: return
        CarGyroEngine.loadPrefs(context)
        CarGyroEngine.stopPreview()
        CarGyroEngine.captureNextAsCenter()
        CarGyroEngine.isMainSensorActive = true
        maxHoldMs = CarGyroEngine.maxHoldMs
        running = true
        activeDir = 0
        timedOutDir = 0
        tiltStartMs = 0L
        lastEmitMs = 0L
        lastSentRoll = 0
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_FASTEST)
    }

    fun stop() {
        CarGyroEngine.isMainSensorActive = false
        if (!running) return
        running = false
        sensorManager.unregisterListener(this)
        activeDir = 0
        timedOutDir = 0
        lastSentRoll = 0
        onRoll(0.toShort())
    }

    fun recenter() {
        CarGyroEngine.calibrateCenter(context)
        activeDir = 0
        timedOutDir = 0
        tiltStartMs = 0L
        lastSentRoll = 0
        onRoll(0.toShort())
    }

    private fun emit(roll: Short, nowMs: Long, force: Boolean = false) {
        if (force || roll == 0.toShort() || (nowMs - lastEmitMs) >= 10L) {
            if (force || roll != lastSentRoll || (nowMs - lastEmitMs) >= 20L) {
                lastEmitMs = nowMs
                lastSentRoll = roll
                onRoll(roll)
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        val nowMs = System.currentTimeMillis()
        val steer = CarGyroEngine.processSensorEvent(context, event)
        CarGyroEngine.stepDigital(nowMs)

        val currentDir = if (abs(steer) <= 0.001f) 0 else sign(steer).toInt()
        if (currentDir == 0) {
            activeDir = 0
            timedOutDir = 0
            tiltStartMs = 0L
            emit(0.toShort(), nowMs, force = lastSentRoll != 0.toShort())
            return
        }

        // Only apply a hold timeout if explicitly configured in Car Gyro Studio (default = 0L unlimited)
        val holdLimit = CarGyroEngine.maxHoldMs
        if (holdLimit > 0L && currentDir == timedOutDir) {
            emit(0.toShort(), nowMs)
            return
        }

        if (currentDir != activeDir) {
            activeDir = currentDir
            timedOutDir = 0
            tiltStartMs = nowMs
        }

        if (holdLimit > 0L && (nowMs - tiltStartMs) >= holdLimit) {
            timedOutDir = activeDir
            emit(0.toShort(), nowMs, force = true)
            return
        }

        val normalized = (steer * sensitivity.coerceIn(0.5f, 2.5f)).coerceIn(-1f, 1f)
        val rollShort = (normalized * 32767f).toInt().toShort()
        val reversed = (lastSentRoll < 0 && rollShort > 0) || (lastSentRoll > 0 && rollShort < 0)
        emit(rollShort, nowMs, force = reversed)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
