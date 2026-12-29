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
    private const val PREFS_VER = 8

    enum class Preset(
        val label: String,
        val maxLockDeg: Float,
        val deadzoneDeg: Float,
        val curveExp: Float,
        val leadMs: Float,
        val minFloor: Float,
        val maxHoldMs: Long
    ) {
        ASPHALT("ASPHALT", 45f, 3.0f, 1.15f, 0f, 0.0f, 0L),
        GTA("GTA / CITY", 40f, 3.0f, 1.15f, 0f, 0.0f, 0L),
        SIM("SIM RACER", 60f, 2.0f, 1.00f, 0f, 0.0f, 0L)
    }

    @Volatile var maxLockDeg: Float = 45f
    @Volatile var deadzoneDeg: Float = 3.0f
    @Volatile var curveExp: Float = 1.15f
    @Volatile var leadMs: Float = 0f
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

    // Gravity-projected screen-plane UP reference (immune to chair yaw & recline angle)
    private val rotMatrix = FloatArray(9)
    @Volatile private var refUx: Float = 1f
    @Volatile private var refUy: Float = 0f
    @Volatile private var hasRefUp: Boolean = false
    @Volatile private var useTrueHorizon: Boolean = true
    @Volatile private var lastUx: Float = 1f
    @Volatile private var lastUy: Float = 0f
    @Volatile private var lastPlaneMag: Float = 0f
    @Volatile private var lastValidHorizonDeg: Float = 0f

    // Bounded subconscious posture-drift tracker (absorbs ±12° straight-line wrist drift, frozen in turns)
    @Volatile var adaptiveTrimDeg: Float = 0f
        private set
    private var steadyHoldSec: Float = 0f

    private var prevTimestampNs: Long = 0L
    private var xHat: Float = 0f
    private var dxHat: Float = 0f
    private var hasFilterInit: Boolean = false
    private var activeSteerDir: Int = 0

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
        maxLockDeg = p.getFloat("max_lock", 45f)
        deadzoneDeg = p.getFloat("deadzone", 3.0f)
        curveExp = p.getFloat("curve", 1.15f)
        leadMs = p.getFloat("lead_ms", 0f)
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

    // Locks 0° to true physical gravity horizon (used on startup & profile switch)
    fun captureNextAsCenter() {
        hasRefUp = false
        useTrueHorizon = true
        adaptiveTrimDeg = 0f
        steadyHoldSec = 0f
        hasFilterInit = false
        activeSteerDir = 0
        sdAcc = 0f
    }

    // Explicit user tap on CENTER / CALIBRATE 0° locks exact current grip immediately
    fun calibrateCenter(context: Context) {
        if (lastPlaneMag >= 0.25f) {
            refUx = lastUx / lastPlaneMag
            refUy = lastUy / lastPlaneMag
            hasRefUp = true
            useTrueHorizon = false
            zeroOffsetDeg = 0f
        } else {
            hasRefUp = false
            useTrueHorizon = true
            zeroOffsetDeg = 0f
        }
        adaptiveTrimDeg = 0f
        steadyHoldSec = 0f
        hasFilterInit = false
        activeSteerDir = 0
        sdAcc = 0f
        savePrefs(context)
    }

    fun resetCenter(context: Context) {
        hasRefUp = false
        useTrueHorizon = true
        adaptiveTrimDeg = 0f
        steadyHoldSec = 0f
        zeroOffsetDeg = 0f
        hasFilterInit = false
        activeSteerDir = 0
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
        val ux: Float
        val uy: Float
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                ux = rotMatrix[6]
                uy = rotMatrix[7]
            }
            else -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                val norm = hypot(hypot(gx.toDouble(), gy.toDouble()), gz.toDouble()).toFloat().coerceAtLeast(0.001f)
                ux = gx / norm
                uy = gy / norm
            }
        }

        val planeMag = hypot(ux.toDouble(), uy.toDouble()).toFloat()
        lastUx = ux
        lastUy = uy
        lastPlaneMag = planeMag

        val horizonDeg: Float = if (planeMag >= 0.22f) {
            if (!hasRefUp) {
                if (useTrueHorizon) {
                    refUx = if (ux >= 0f) 1f else -1f
                    refUy = 0f
                } else {
                    refUx = ux / planeMag
                    refUy = uy / planeMag
                }
                hasRefUp = true
            }
            val dot = refUx * ux + refUy * uy
            val cross = refUx * uy - refUy * ux
            val deg = (atan2(cross.toDouble(), dot.toDouble()) * 180.0 / PI).toFloat()
            val signed = deg * (if (invertAxis) -1f else 1f)
            lastValidHorizonDeg = signed
            rawAngleDeg = signed
            signed
        } else {
            rawAngleDeg = lastValidHorizonDeg
            lastValidHorizonDeg
        }

        val nowNs = event.timestamp
        if (!hasFilterInit || prevTimestampNs == 0L) {
            val initCentered = horizonDeg - adaptiveTrimDeg
            xHat = initCentered
            dxHat = 0f
            prevTimestampNs = nowNs
            hasFilterInit = true
        } else {
            val dt = ((nowNs - prevTimestampNs) / 1_000_000_000.0).toFloat().coerceIn(0.002f, 0.1f)
            prevTimestampNs = nowNs

            // Drift compensation is allowed ONLY inside the neutral dead-zone.
            // The previous ±12° tracker could slowly learn an intentional cornering
            // angle as the new centre, causing the car to straighten while the player
            // was still holding the phone tilted.
            val offsetFromTrim = horizonDeg - adaptiveTrimDeg
            val trimSafeZone = (deadzoneDeg.coerceIn(0.5f, 8.0f) * 0.65f)
                .coerceIn(0.5f, 3.0f)
            if (abs(offsetFromTrim) <= trimSafeZone && abs(dxHat) < 1.5f) {
                steadyHoldSec = (steadyHoldSec + dt).coerceAtMost(5.0f)
                if (steadyHoldSec >= 1.5f) {
                    val targetTrim = horizonDeg.coerceIn(
                        adaptiveTrimDeg - trimSafeZone,
                        adaptiveTrimDeg + trimSafeZone
                    )
                    val step = (targetTrim - adaptiveTrimDeg).coerceIn(-0.8f * dt, 0.8f * dt)
                    adaptiveTrimDeg += step
                }
            } else {
                // Freeze trim immediately as soon as intentional steering begins.
                steadyHoldSec = 0f
            }

            val centered = horizonDeg - adaptiveTrimDeg
            val rawDx = (centered - xHat) / dt
            val aD = smoothingAlpha(cutoffHz = 3.5f, dtSec = dt)
            dxHat = aD * rawDx + (1f - aD) * dxHat

            val dynamicCutoff = 3.8f + 0.15f * abs(dxHat)
            val aX = smoothingAlpha(cutoffHz = dynamicCutoff, dtSec = dt)
            xHat = aX * centered + (1f - aX) * xHat
        }

        val leadSec = (leadMs / 1000f).coerceIn(0f, 0.05f)
        val predicted = xHat + (dxHat * leadSec)
        filteredAngleDeg = predicted

        val enterDz = deadzoneDeg.coerceIn(0.5f, 8f)
        val exitDz = (enterDz - 0.8f).coerceAtLeast(0.3f)
        val lock = maxLockDeg.coerceAtLeast(enterDz + 8f)
        val absAng = abs(predicted)

        // Schmitt-trigger hysteresis deadband stops micro-chatter around center
        val inCenterDeadband = if (activeSteerDir == 0) absAng <= enterDz else absAng <= exitDz
        if (inCenterDeadband) {
            activeSteerDir = 0
            steerOutput = 0f
            return 0f
        }

        // Stream true, continuous 1:1 wheel angle (-1..+1); PC receiver handles analog ABS_X or keyboard unwind
        activeSteerDir = sign(predicted).toInt()
        val linear = ((absAng - exitDz) / (lock - exitDz)).coerceIn(0f, 1f)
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
