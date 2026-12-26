package com.aeropad.controller

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign

object CarGyroEngine {
    private const val PREFS_NAME = "aeropad_car_gyro"
    private const val PREFS_VER = 2

    enum class Preset(
        val label: String,
        val maxLockDeg: Float,
        val deadzoneDeg: Float,
        val curveExp: Float,
        val leadMs: Float,
        val minFloor: Float,
        val maxHoldMs: Long
    ) {
        ASPHALT("ASPHALT", 30f, 1.0f, 1.0f, 15f, 0.0f, 0L),
        GTA("GTA / CITY", 25f, 1.0f, 1.0f, 15f, 0.0f, 0L),
        SIM("SIM RACER", 40f, 1.0f, 1.0f, 10f, 0.0f, 0L)
    }

    @Volatile var maxLockDeg: Float = 30f
    @Volatile var deadzoneDeg: Float = 1.0f
    @Volatile var curveExp: Float = 1.0f
    @Volatile var leadMs: Float = 15f
    @Volatile var minFloor: Float = 0.0f
    @Volatile var invertAxis: Boolean = false
    @Volatile var maxHoldMs: Long = 0L
    @Volatile var zeroOffsetDeg: Float = 0f
    @Volatile var activePreset: String = Preset.ASPHALT.label

    @Volatile var rawAngleDeg: Float = 0f
    @Volatile var filteredAngleDeg: Float = 0f
    @Volatile var steerOutput: Float = 0f
    @Volatile var leftKeyActive: Boolean = false
    @Volatile var rightKeyActive: Boolean = false

    private var prevTimestampNs: Long = 0L
    private var xHat: Float = 0f
    private var dxHat: Float = 0f
    private var hasFilterInit: Boolean = false
    private val rotMatrix = FloatArray(9)

    private var sdAcc: Float = 0f
    private var lastDir: Int = 0
    private var holdStartMs: Long = 0L
    private var lastTickMs: Long = 0L

    private var previewSensorMgr: SensorManager? = null
    private var previewListener: SensorEventListener? = null
    @Volatile var isMainSensorActive: Boolean = false

    fun loadPrefs(context: Context) {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (p.getInt("prefs_ver", 1) < PREFS_VER) {
            invertAxis = p.getBoolean("invert", false)
            maxLockDeg = Preset.ASPHALT.maxLockDeg
            deadzoneDeg = Preset.ASPHALT.deadzoneDeg
            curveExp = Preset.ASPHALT.curveExp
            leadMs = Preset.ASPHALT.leadMs
            minFloor = Preset.ASPHALT.minFloor
            maxHoldMs = Preset.ASPHALT.maxHoldMs
            zeroOffsetDeg = 0f
            activePreset = Preset.ASPHALT.label
            savePrefs(context)
            return
        }
        maxLockDeg = p.getFloat("max_lock", 30f)
        deadzoneDeg = p.getFloat("deadzone", 1.0f)
        curveExp = p.getFloat("curve", 1.0f)
        leadMs = p.getFloat("lead_ms", 15f)
        minFloor = p.getFloat("min_floor", 0.0f)
        invertAxis = p.getBoolean("invert", false)
        maxHoldMs = p.getLong("max_hold_ms", 0L)
        zeroOffsetDeg = p.getFloat("zero_offset", 0f)
        activePreset = p.getString("preset", Preset.ASPHALT.label) ?: Preset.ASPHALT.label
        syncLegacyGyroHold()
    }

    fun savePrefs(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt("prefs_ver", PREFS_VER)
            .putFloat("max_lock", maxLockDeg)
            .putFloat("deadzone", deadzoneDeg)
            .putFloat("curve", curveExp)
            .putFloat("lead_ms", leadMs)
            .putFloat("min_floor", minFloor)
            .putBoolean("invert", invertAxis)
            .putLong("max_hold_ms", maxHoldMs)
            .putFloat("zero_offset", zeroOffsetDeg)
            .putString("preset", activePreset)
            .apply()
        syncLegacyGyroHold()
    }

    fun applyPreset(context: Context, preset: Preset) {
        maxLockDeg = preset.maxLockDeg
        deadzoneDeg = preset.deadzoneDeg
        curveExp = preset.curveExp
        leadMs = preset.leadMs
        minFloor = preset.minFloor
        maxHoldMs = preset.maxHoldMs
        activePreset = preset.label
        savePrefs(context)
    }

    fun calibrateCenter(context: Context) {
        zeroOffsetDeg = rawAngleDeg
        hasFilterInit = false
        sdAcc = 0f
        savePrefs(context)
    }

    fun resetCenter(context: Context) {
        zeroOffsetDeg = 0f
        hasFilterInit = false
        savePrefs(context)
    }

    private fun syncLegacyGyroHold() {
        try {
            GyroController.maxHoldMs = maxHoldMs
        } catch (_: Throwable) {
        }
    }

    fun getBestSensor(sm: SensorManager): Sensor? {
        return sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }

    @Suppress("DEPRECATION")
    private fun getLandscapeSign(context: Context): Float {
        return try {
            val rot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.rotation ?: Surface.ROTATION_90
            } else {
                (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                    ?.defaultDisplay?.rotation ?: Surface.ROTATION_90
            }
            if (rot == Surface.ROTATION_270) -1f else 1f
        } catch (_: Exception) {
            1f
        }
    }

    private fun smoothingAlpha(cutoffHz: Float, dtSec: Float): Float {
        val tau = (1.0 / (2.0 * PI * cutoffHz.toDouble())).toFloat()
        return 1f / (1f + tau / dtSec.coerceAtLeast(0.001f))
    }

    fun processSensorEvent(context: Context, event: SensorEvent): Float {
        val angleDeg = when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                val ux = rotMatrix[6]
                val uy = rotMatrix[7]
                val uz = rotMatrix[8]
                (atan2(uy.toDouble(), hypot(ux.toDouble(), uz.toDouble())) * 180.0 / PI).toFloat()
            }
            else -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                (atan2(ay.toDouble(), hypot(ax.toDouble(), az.toDouble())) * 180.0 / PI).toFloat()
            }
        }

        val oriented = angleDeg * getLandscapeSign(context) * (if (invertAxis) -1f else 1f)
        rawAngleDeg = oriented

        val centered = oriented - zeroOffsetDeg
        val nowNs = event.timestamp

        if (!hasFilterInit || prevTimestampNs == 0L) {
            xHat = centered
            dxHat = 0f
            prevTimestampNs = nowNs
            hasFilterInit = true
        } else {
            val dt = ((nowNs - prevTimestampNs) / 1_000_000_000.0).toFloat().coerceIn(0.002f, 0.1f)
            prevTimestampNs = nowNs

            val rawDx = (centered - xHat) / dt
            val aD = smoothingAlpha(cutoffHz = 2.5f, dtSec = dt)
            dxHat = aD * rawDx + (1f - aD) * dxHat

            val dynamicCutoff = 2.8f + 0.10f * abs(dxHat)
            val aX = smoothingAlpha(cutoffHz = dynamicCutoff, dtSec = dt)
            xHat = aX * centered + (1f - aX) * xHat
        }

        val leadSec = (leadMs / 1000f).coerceIn(0f, 0.06f)
        val predicted = xHat + (dxHat * leadSec)
        filteredAngleDeg = predicted

        val dz = deadzoneDeg.coerceIn(0.2f, 8f)
        val lock = maxLockDeg.coerceAtLeast(dz + 5f)

        val absAng = abs(predicted)
        if (absAng <= dz) {
            steerOutput = 0f
            return 0f
        }

        val linear = ((absAng - dz) / (lock - dz)).coerceIn(0f, 1f)
        val curved = linear.pow(curveExp.coerceIn(1.0f, 2.5f))
        val duty = if (linear >= 0.96f) 1.0f else (minFloor + (1f - minFloor) * curved).coerceIn(0.002f, 1f)

        steerOutput = sign(predicted) * duty
        return steerOutput
    }

    fun stepDigital(nowMs: Long = System.currentTimeMillis()): Pair<Boolean, Boolean> {
        val out = steerOutput
        val dir = when {
            out < -0.001f -> -1
            out > 0.001f -> 1
            else -> 0
        }

        if (dir == 0) {
            sdAcc = 0f
            lastDir = 0
            holdStartMs = 0L
            leftKeyActive = false
            rightKeyActive = false
            return false to false
        }

        if (dir != lastDir) {
            lastDir = dir
            holdStartMs = nowMs
            sdAcc = 0.5f
            lastTickMs = nowMs
        }

        if (maxHoldMs > 0L && (nowMs - holdStartMs) >= maxHoldMs) {
            leftKeyActive = false
            rightKeyActive = false
            return false to false
        }

        val mag = abs(out)
        val active: Boolean = if (mag >= 0.96f) {
            sdAcc = 0f
            true
        } else if (nowMs - lastTickMs >= 20L) {
            lastTickMs = nowMs
            sdAcc += (0.12f + 0.88f * mag)
            if (sdAcc >= 1.0f) {
                sdAcc -= 1.0f
                true
            } else {
                false
            }
        } else {
            if (dir < 0) leftKeyActive else rightKeyActive
        }

        leftKeyActive = (dir < 0 && active)
        rightKeyActive = (dir > 0 && active)
        return leftKeyActive to rightKeyActive
    }

    fun startPreview(context: Context) {
        if (isMainSensorActive || previewListener != null) return
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val sensor = getBestSensor(sm) ?: return
        val appCtx = context.applicationContext
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!isMainSensorActive) {
                    processSensorEvent(appCtx, event)
                    stepDigital()
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        previewSensorMgr = sm
        previewListener = listener
    }

    fun stopPreview() {
        previewListener?.let { previewSensorMgr?.unregisterListener(it) }
        previewListener = null
        previewSensorMgr = null
    }
}
