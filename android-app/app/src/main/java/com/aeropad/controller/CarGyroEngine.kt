package com.aeropad.controller

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign

object CarGyroEngine {
    private const val PREFS_NAME = "aeropad_car_gyro"
    private const val PREFS_VER = 4

    enum class Preset(
        val label: String,
        val maxLockDeg: Float,
        val deadzoneDeg: Float,
        val curveExp: Float,
        val leadMs: Float,
        val minFloor: Float,
        val maxHoldMs: Long
    ) {
        ASPHALT("ASPHALT", 22f, 1.0f, 1.0f, 12f, 0.0f, 0L),
        GTA("GTA / CITY", 20f, 1.0f, 1.0f, 12f, 0.0f, 0L),
        SIM("SIM RACER", 32f, 1.0f, 1.0f, 8f, 0.0f, 0L)
    }

    @Volatile var maxLockDeg: Float = 22f
    @Volatile var deadzoneDeg: Float = 1.0f
    @Volatile var curveExp: Float = 1.0f
    @Volatile var leadMs: Float = 12f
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

    // 3D Quaternion reference (w, x, y, z) for grip-invariant steering around screen normal (+Z)
    private val curQuat = FloatArray(4)
    private val refQuat = FloatArray(4)
    @Volatile private var hasCurQuat = false
    @Volatile private var hasRefQuat = false

    private var prevTimestampNs: Long = 0L
    private var xHat: Float = 0f
    private var dxHat: Float = 0f
    private var hasFilterInit: Boolean = false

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
            maxHoldMs = 0L
            zeroOffsetDeg = 0f
            activePreset = Preset.ASPHALT.label
            savePrefs(context)
            return
        }
        maxLockDeg = p.getFloat("max_lock", 22f)
        deadzoneDeg = p.getFloat("deadzone", 1.0f)
        curveExp = p.getFloat("curve", 1.0f)
        leadMs = p.getFloat("lead_ms", 12f)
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

    fun captureNextAsCenter() {
        hasRefQuat = false
        hasFilterInit = false
        sdAcc = 0f
    }

    fun calibrateCenter(context: Context) {
        if (hasCurQuat) {
            System.arraycopy(curQuat, 0, refQuat, 0, 4)
            hasRefQuat = true
            zeroOffsetDeg = 0f
        } else {
            hasRefQuat = false
            zeroOffsetDeg = rawAngleDeg
        }
        hasFilterInit = false
        sdAcc = 0f
        savePrefs(context)
    }

    fun resetCenter(context: Context) {
        hasRefQuat = false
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

    private fun smoothingAlpha(cutoffHz: Float, dtSec: Float): Float {
        val tau = (1.0 / (2.0 * PI * cutoffHz.toDouble())).toFloat()
        return 1f / (1f + tau / dtSec.coerceAtLeast(0.001f))
    }

    fun processSensorEvent(context: Context, event: SensorEvent): Float {
        val centered: Float = when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getQuaternionFromVector(curQuat, event.values)
                hasCurQuat = true
                if (!hasRefQuat) {
                    System.arraycopy(curQuat, 0, refQuat, 0, 4)
                    hasRefQuat = true
                }
                // Relative quaternion in device frame: q_rel = conj(q_ref) * q_cur
                val w0 = refQuat[0]; val x0 = refQuat[1]; val y0 = refQuat[2]; val z0 = refQuat[3]
                val w1 = curQuat[0]; val x1 = curQuat[1]; val y1 = curQuat[2]; val z1 = curQuat[3]
                var wr = w0 * w1 + x0 * x1 + y0 * y1 + z0 * z1
                var zr = w0 * z1 - x0 * y1 + y0 * x1 - z0 * w1
                if (wr < 0f) {
                    wr = -wr
                    zr = -zr
                }
                // Pure steering-wheel twist around screen normal (+Z): clockwise = positive (Right / D)
                val twistDeg = (-2.0 * atan2(zr.toDouble(), wr.toDouble()) * 180.0 / PI).toFloat()
                val signed = twistDeg * (if (invertAxis) -1f else 1f)
                rawAngleDeg = signed
                signed
            }
            else -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                val deg = (atan2(ay.toDouble(), hypot(ax.toDouble(), az.toDouble())) * 180.0 / PI).toFloat()
                val signed = deg * (if (invertAxis) -1f else 1f)
                rawAngleDeg = signed
                signed - zeroOffsetDeg
            }
        }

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
            val aD = smoothingAlpha(cutoffHz = 3.0f, dtSec = dt)
            dxHat = aD * rawDx + (1f - aD) * dxHat

            val dynamicCutoff = 3.5f + 0.12f * abs(dxHat)
            val aX = smoothingAlpha(cutoffHz = dynamicCutoff, dtSec = dt)
            xHat = aX * centered + (1f - aX) * xHat
        }

        val leadSec = (leadMs / 1000f).coerceIn(0f, 0.05f)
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
