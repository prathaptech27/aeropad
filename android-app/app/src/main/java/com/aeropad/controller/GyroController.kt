package com.aeropad.controller

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

class GyroController(
    private val context: Context,
    private val onRoll: (Short) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gravitySensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    @Volatile var sensitivity: Float = 1.0f
    companion object {
        @Volatile var maxHoldMs: Long = 1000L // Live tilt hold duration (0 = continuous)
    }
    @Volatile private var running = false
    @Volatile private var needsCenter = true

    private var centerDeg = 0f
    private var filteredDeg = 0f
    private var lastRawDeg = 0f

    // Timed-hold state
    private var activeDir = 0
    private var timedOutDir = 0
    private var tiltStartMs = 0L

    // Tight 1.0° deadzone around your natural 0° grip; 22° = full lock
    private val deadzoneDeg = 1.0f
    private val maxSteerDeg = 22.0f

    fun start() {
        if (running) return
        val sensor = gravitySensor ?: return
        running = true
        needsCenter = true
        filteredDeg = 0f
        activeDir = 0
        timedOutDir = 0
        tiltStartMs = 0L
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!running) return
        running = false
        sensorManager.unregisterListener(this)
        onRoll(0.toShort())
    }

    fun recenter() {
        centerDeg = lastRawDeg
        filteredDeg = 0f
        activeDir = 0
        timedOutDir = 0
        tiltStartMs = 0L
        onRoll(0.toShort())
    }

    @Suppress("DEPRECATION")
    private fun isReverseLandscape(): Boolean {
        return try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            wm?.defaultDisplay?.rotation == Surface.ROTATION_270
        } catch (_: Exception) {
            false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]

        val perp = sqrt((ax * ax + az * az).toDouble()).coerceAtLeast(0.001)
        var rawDeg = Math.toDegrees(atan2(ay.toDouble(), perp)).toFloat()
        if (isReverseLandscape()) rawDeg = -rawDeg

        lastRawDeg = rawDeg
        if (needsCenter) {
            centerDeg = rawDeg
            filteredDeg = 0f
            needsCenter = false
            onRoll(0.toShort())
            return
        }

        val deltaDeg = rawDeg - centerDeg
        filteredDeg += (deltaDeg - filteredDeg) * 0.65f

        val absDeg = abs(filteredDeg)
        val currentDir = if (absDeg <= deadzoneDeg) 0 else sign(filteredDeg).toInt()

        if (currentDir == 0) {
            activeDir = 0
            timedOutDir = 0
            tiltStartMs = 0L
            onRoll(0.toShort())
            return
        }

        // If this side already timed out, keep steering at 0 until returned to center or tilted opposite
        if (currentDir == timedOutDir) {
            onRoll(0.toShort())
            return
        }

        val now = System.currentTimeMillis()
        if (currentDir != activeDir) {
            activeDir = currentDir
            timedOutDir = 0
            tiltStartMs = now
        }

        if (maxHoldMs > 0L && (now - tiltStartMs) >= maxHoldMs) {
            timedOutDir = activeDir
            onRoll(0.toShort())
            return
        }

        val linear = ((absDeg - deadzoneDeg) / (maxSteerDeg - deadzoneDeg)).coerceIn(0f, 1f)
        val boosted = (0.22f + 0.78f * linear.toDouble().pow(0.70).toFloat()).coerceIn(0f, 1f)
        val normalized = (boosted * currentDir * sensitivity).coerceIn(-1f, 1f)

        onRoll((normalized * 32767f).toInt().toShort())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
