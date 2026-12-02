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
import kotlin.math.asin
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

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
    private var centerRollRad = 0f
    @Volatile private var recenterRequested = false
    private var smoothedNorm = 0f

    @Volatile var sensitivity: Float = 1.0f
    private val baseMaxSteerDeg = 35f   // Asphalt-grade crisp left/right lock (~35 deg at 1.0x)
    private val tremorDeadzone = 0.06f  // Rock-solid straight driving with zero hand jitter
    private val curvePower = 1.25f      // Fine center precision, snappy cornering
    private val smoothingAlpha = 0.38f  // Low-latency EMA smoothing

    fun start() {
        centerRollRad = 0f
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
        val ux: Float
        val uy: Float
        if (event.sensor.type == Sensor.TYPE_GRAVITY) {
            val gx = event.values[0]
            val gy = event.values[1]
            val gz = event.values[2]
            val norm = sqrt(gx * gx + gy * gy + gz * gz)
            if (norm < 1f) return
            ux = gx / norm
            uy = gy / norm
        } else {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            // World-UP unit vector projected onto device X and Y axes
            ux = rotationMatrix[6]
            uy = rotationMatrix[7]
        }

        // Isolate STRICTLY the left-right screen axis (+ = steer right/CW, - = steer left/CCW).
        // Tilting the phone forward or backward (pitch) never alters this axis.
        val lateral = when (displayRotation()) {
            Surface.ROTATION_90 -> uy
            Surface.ROTATION_270 -> -uy
            Surface.ROTATION_180 -> ux
            else -> -ux
        }.coerceIn(-1f, 1f)

        val rawRollRad = asin(lateral.toDouble()).toFloat()

        if (recenterRequested) {
            centerRollRad = rawRollRad.coerceIn(-0.45f, 0.45f)
            recenterRequested = false
        }

        val deltaRad = rawRollRad - centerRollRad
        val effectiveMaxDeg = (baseMaxSteerDeg / sensitivity.coerceIn(0.5f, 2.5f)).coerceIn(14f, 70f)
        val maxRad = Math.toRadians(effectiveMaxDeg.toDouble()).toFloat()
        val linear = (deltaRad / maxRad).coerceIn(-1f, 1f)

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
