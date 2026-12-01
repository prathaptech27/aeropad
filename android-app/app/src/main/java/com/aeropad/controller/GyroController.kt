package com.aeropad.controller

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign

class GyroController(
    private val context: Context,
    private val onRollChanged: (Short) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    @Suppress("DEPRECATION")
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val rotationSensor =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)

    private val rotationMatrix = FloatArray(9)
    private var centerOffsetRad = 0f
    @Volatile private var recenterRequested = false
    private var smoothedNorm = 0f

    @Volatile var sensitivity: Float = 1.0f
    private val baseMaxSteerDeg = 38f   // Asphalt-style crisp wrist range (~38 deg full lock at 1.0x)
    private val tremorDeadzone = 0.045f // Filters hand micro-shake cleanly
    private val curvePower = 1.20f      // Smooth precision around center, fast apex turn-in
    private val smoothingAlpha = 0.42f  // Responsive low-latency EMA

    fun start() {
        centerOffsetRad = 0f // True level horizon by default
        recenterRequested = false
        smoothedNorm = 0f
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        smoothedNorm = 0f
        onRollChanged(0)
    }

    fun recenter() {
        recenterRequested = true
        smoothedNorm = 0f
        onRollChanged(0)
    }

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.display?.rotation ?: windowManager.defaultDisplay.rotation
            } catch (_: Exception) {
                windowManager.defaultDisplay.rotation
            }
        } else {
            windowManager.defaultDisplay.rotation
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val gx: Float
        val gy: Float
        if (event.sensor.type == Sensor.TYPE_GRAVITY) {
            gx = event.values[0]
            gy = event.values[1]
        } else {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            gx = rotationMatrix[6]
            gy = rotationMatrix[7]
        }

        if (hypot(gx.toDouble(), gy.toDouble()) < 0.16) return

        // True horizon-locked steering angle (+ = CW / Steer Right, - = CCW / Steer Left)
        val rawAngle = when (displayRotation()) {
            Surface.ROTATION_90 -> atan2(gy.toDouble(), gx.toDouble()).toFloat()
            Surface.ROTATION_270 -> atan2(-gy.toDouble(), -gx.toDouble()).toFloat()
            Surface.ROTATION_180 -> atan2(gx.toDouble(), -gy.toDouble()).toFloat()
            else -> atan2(-gx.toDouble(), gy.toDouble()).toFloat()
        }

        if (recenterRequested) {
            centerOffsetRad = rawAngle
            recenterRequested = false
        }

        var delta = rawAngle - centerOffsetRad
        while (delta > Math.PI) delta -= (2.0 * Math.PI).toFloat()
        while (delta < -Math.PI) delta += (2.0 * Math.PI).toFloat()

        val effectiveMaxDeg = (baseMaxSteerDeg / sensitivity.coerceIn(0.5f, 2.5f)).coerceIn(15f, 76f)
        val maxRad = Math.toRadians(effectiveMaxDeg.toDouble()).toFloat()
        val linear = (delta / maxRad).coerceIn(-1f, 1f)

        val mag = abs(linear)
        val shaped = if (mag <= tremorDeadzone) {
            0f
        } else {
            val rescaled = ((mag - tremorDeadzone) / (1f - tremorDeadzone)).coerceIn(0f, 1f)
            sign(linear) * rescaled.pow(curvePower)
        }

        smoothedNorm += smoothingAlpha * (shaped - smoothedNorm)
        if (shaped == 0f && abs(smoothedNorm) < 0.015f) smoothedNorm = 0f
        val out = (smoothedNorm * 32767f).toInt().coerceIn(-32767, 32767).toShort()
        onRollChanged(out)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
