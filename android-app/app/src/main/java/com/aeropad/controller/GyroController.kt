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
    @Volatile private var running = false
    @Volatile private var needsCenter = true
    private var centerDeg = 0f
    private var filteredDeg = 0f
    private var lastRawDeg = 0f

    // Tight 1.0° deadzone around your natural 0° grip; 22° = full lock
    private val deadzoneDeg = 1.0f
    private val maxSteerDeg = 22.0f

    fun start() {
        if (running) return
        val sensor = gravitySensor ?: return
        running = true
        needsCenter = true
        filteredDeg = 0f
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

        // Pitch-immune steering angle in degrees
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

        // Fast low-pass filter (0.65) for zero-lag response
        val deltaDeg = rawDeg - centerDeg
        filteredDeg += (deltaDeg - filteredDeg) * 0.65f

        val absDeg = abs(filteredDeg)
        val normalized = if (absDeg <= deadzoneDeg) {
            0f
        } else {
            val linear = ((absDeg - deadzoneDeg) / (maxSteerDeg - deadzoneDeg)).coerceIn(0f, 1f)
            // Concave curve + 0.22 minimum floor so 1.5° immediately triggers steering on PC
            val boosted = (0.22f + 0.78f * linear.toDouble().pow(0.70).toFloat()).coerceIn(0f, 1f)
            (boosted * sign(filteredDeg) * sensitivity).coerceIn(-1f, 1f)
        }

        onRoll((normalized * 32767f).toInt().toShort())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
