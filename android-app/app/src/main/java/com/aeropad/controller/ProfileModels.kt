package com.aeropad.controller

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ControlButton(
    val id: String,
    val bitIndex: Int,
    val label: String,
    val key: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val colorHex: Long,
    val shape: String = "rect",
    val icon: String = "",
    val fx: String = "glow"
)

data class MotionSettings(
    val enabled: Boolean = false,
    val invert: Boolean = false,
    val deadzone: Float = 0.08f,
    val sensitivity: Float = 1.0f,
    val negativeKey: String = "KeyA",
    val positiveKey: String = "KeyD",
    val wheelX: Float = 0.39f,
    val wheelY: Float = 0.28f,
    val wheelSize: Float = 0.22f
)

data class StickSettings(
    val enabled: Boolean = true,
    val mode: String = "wasd",
    val x: Float = 0.06f,
    val y: Float = 0.65f,
    val size: Float = 0.19f,
    val deadzone: Float = 0.15f,
    val sensitivity: Float = 16f
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("mode", mode)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("size", size.toDouble())
        put("deadzone", deadzone.toDouble())
        put("sensitivity", sensitivity.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?, fallback: StickSettings): StickSettings {
            if (obj == null) return fallback
            return StickSettings(
                enabled = obj.optBoolean("enabled", fallback.enabled),
                mode = obj.optString("mode", fallback.mode),
                x = obj.optDouble("x", fallback.x.toDouble()).toFloat(),
                y = obj.optDouble("y", fallback.y.toDouble()).toFloat(),
                size = obj.optDouble("size", fallback.size.toDouble()).toFloat(),
                deadzone = obj.optDouble("deadzone", fallback.deadzone.toDouble()).toFloat(),
                sensitivity = obj.optDouble("sensitivity", fallback.sensitivity.toDouble()).toFloat()
            )
        }
    }
}

data class GameProfile(
    val id: String,
    val name: String,
    val motion: MotionSettings,
    val leftStick: StickSettings,
    val rightStick: StickSettings,
    val controls: List<ControlButton>,
    val updatedAt: Long = 0L
) {
    fun toReceiverJson(): String {
        val root = JSONObject()
        root.put("id", id)
        root.put("name", name)
        root.put("updated_at", updatedAt)
        val m = JSONObject()
        m.put("enabled", motion.enabled)
        m.put("invert", motion.invert)
        m.put("deadzone", motion.deadzone.toDouble())
        m.put("sensitivity", motion.sensitivity.toDouble())
        m.put("negative_key", motion.negativeKey)
        m.put("positive_key", motion.positiveKey)
        m.put("wheel_x", motion.wheelX.toDouble())
        m.put("wheel_y", motion.wheelY.toDouble())
        m.put("wheel_size", motion.wheelSize.toDouble())
        root.put("motion", m)
        root.put("left_stick", leftStick.toJson())
        root.put("right_stick", rightStick.toJson())

        val arr = JSONArray()
        controls.forEach { c ->
            val obj = JSONObject()
            obj.put("id", c.id)
            obj.put("bit_index", c.bitIndex)
            obj.put("label", c.label)
            obj.put("key", c.key)
            obj.put("x", c.x.toDouble())
            obj.put("y", c.y.toDouble())
            obj.put("width", c.width.toDouble())
            obj.put("height", c.height.toDouble())
            obj.put("color", c.colorHex)
            obj.put("shape", c.shape)
            obj.put("icon", c.icon)
            obj.put("fx", c.fx)
            arr.put(obj)
        }
        root.put("controls", arr)
        return root.toString()
    }

    companion object {
        fun fromJsonObject(p: JSONObject, fallbackId: String = "custom"): GameProfile {
            val m = p.optJSONObject("motion") ?: JSONObject()
            val cArr = p.optJSONArray("controls") ?: JSONArray()
            val controls = mutableListOf<ControlButton>()
            for (j in 0 until cArr.length()) {
                val c = cArr.getJSONObject(j)
                val id = c.optString("id", "b$j")
                val defaultShape = if (id in listOf("tri", "sqr", "cir", "crs")) "circle" else "rect"
                controls.add(
                    ControlButton(
                        id = id,
                        bitIndex = c.optInt("bit_index", j),
                        label = c.optString("label", "BTN"),
                        key = c.optString("key", "KeyE"),
                        x = c.optDouble("x", 0.45).toFloat(),
                        y = c.optDouble("y", 0.45).toFloat(),
                        width = c.optDouble("width", 0.09).toFloat(),
                        height = c.optDouble("height", 0.14).toFloat(),
                        colorHex = c.optLong("color", 0xFF9CA3AF),
                        shape = c.optString("shape", defaultShape),
                        icon = c.optString("icon", ""),
                        fx = c.optString("fx", "glow")
                    )
                )
            }
            return GameProfile(
                id = p.optString("id", fallbackId),
                name = p.optString("name", "Synced Profile"),
                motion = MotionSettings(
                    enabled = m.optBoolean("enabled", false),
                    invert = m.optBoolean("invert", false),
                    deadzone = m.optDouble("deadzone", 0.08).toFloat(),
                    sensitivity = m.optDouble("sensitivity", 1.0).toFloat().coerceIn(0.4f, 2.5f),
                    negativeKey = m.optString("negative_key", "KeyA"),
                    positiveKey = m.optString("positive_key", "KeyD"),
                    wheelX = m.optDouble("wheel_x", 0.39).toFloat().coerceIn(0f, 0.85f),
                    wheelY = m.optDouble("wheel_y", 0.28).toFloat().coerceIn(0f, 0.80f),
                    wheelSize = m.optDouble("wheel_size", 0.22).toFloat().coerceIn(0.14f, 0.36f)
                ),
                leftStick = StickSettings.fromJson(p.optJSONObject("left_stick"), StickSettings(enabled = false, mode = "off")),
                rightStick = StickSettings.fromJson(p.optJSONObject("right_stick"), StickSettings(enabled = false, mode = "off")),
                controls = controls,
                updatedAt = p.optLong("updated_at", 0L)
            )
        }
    }
}

object ProfileStore {
    private const val FILE_NAME = "aeropad_profiles_v6.json"
    private const val LEGACY_FILE = "aeropad_profiles_v5.json"

    fun defaultProfiles(): List<GameProfile> = listOf(
        GameProfile(
            id = "ps5-oled",
            name = "PS5 — OLED",
            motion = MotionSettings(enabled = false, invert = false, deadzone = 0.08f, sensitivity = 1.0f),
            leftStick = StickSettings(enabled = true, mode = "wasd", x = 0.06f, y = 0.65f, size = 0.19f),
            rightStick = StickSettings(enabled = true, mode = "mouse", x = 0.56f, y = 0.25f, size = 0.18f, sensitivity = 18f),
            controls = listOf(
                ControlButton("l1", 0, "L", "MouseRight", 0.02f, 0.03f, 0.14f, 0.10f, 0xFF9CA3AF, "rect"),
                ControlButton("r1", 1, "R", "MouseLeft",  0.84f, 0.03f, 0.14f, 0.10f, 0xFF9CA3AF, "rect"),
                ControlButton("up",    2, "△", "ArrowUp",    0.115f, 0.26f, 0.065f, 0.12f, 0xFF9CA3AF, "rect"),
                ControlButton("left",  3, "◁", "ArrowLeft",  0.045f, 0.39f, 0.065f, 0.12f, 0xFF9CA3AF, "rect"),
                ControlButton("right", 4, "▷", "ArrowRight", 0.185f, 0.39f, 0.065f, 0.12f, 0xFF9CA3AF, "rect"),
                ControlButton("down",  5, "▽", "ArrowDown",  0.115f, 0.51f, 0.065f, 0.12f, 0xFF9CA3AF, "rect"),
                ControlButton("play",   6, "▷",      "Tab",    0.31f, 0.84f, 0.10f, 0.09f, 0xFF9CA3AF, "rect"),
                ControlButton("select", 7, "SELECT", "KeyM",   0.45f, 0.84f, 0.10f, 0.09f, 0xFF9CA3AF, "rect"),
                ControlButton("start",  8, "START",  "Escape", 0.59f, 0.84f, 0.10f, 0.09f, 0xFF9CA3AF, "rect"),
                ControlButton("tri", 9,  "△", "KeyE",     0.835f, 0.57f, 0.075f, 0.15f, 0xFFD1D5DB, "circle"),
                ControlButton("sqr", 10, "□", "KeyR",     0.755f, 0.71f, 0.075f, 0.15f, 0xFFD1D5DB, "circle"),
                ControlButton("cir", 11, "○", "CtrlLeft", 0.915f, 0.71f, 0.075f, 0.15f, 0xFFD1D5DB, "circle"),
                ControlButton("crs", 12, "✕", "Space",    0.835f, 0.84f, 0.075f, 0.15f, 0xFFD1D5DB, "circle")
            )
        ),
        GameProfile(
            id = "racing-tilt",
            name = "Racing — Tilt",
            motion = MotionSettings(enabled = true, invert = false, deadzone = 0.08f, sensitivity = 1.1f, wheelX = 0.39f, wheelY = 0.28f, wheelSize = 0.22f),
            leftStick = StickSettings(enabled = false, mode = "off", x = 0.06f, y = 0.65f, size = 0.19f),
            rightStick = StickSettings(enabled = false, mode = "off", x = 0.56f, y = 0.25f, size = 0.18f),
            controls = listOf(
                ControlButton("b0", 0, "GAS", "KeyW", 0.80f, 0.48f, 0.16f, 0.42f, 0xFF22C55E, "pill"),
                ControlButton("b1", 1, "BRK", "KeyS", 0.62f, 0.58f, 0.15f, 0.32f, 0xFFEF4444, "pill"),
                ControlButton("b2", 2, "DRIFT", "Space", 0.04f, 0.60f, 0.18f, 0.30f, 0xFFF59E0B, "pill")
            )
        )
    )

    fun load(context: Context): List<GameProfile> {
        val file = File(context.filesDir, FILE_NAME)
        val source = if (file.exists()) file else File(context.filesDir, LEGACY_FILE)
        if (!source.exists()) return defaultProfiles()
        return try {
            val arr = JSONArray(source.readText())
            val list = mutableListOf<GameProfile>()
            for (i in 0 until arr.length()) {
                list.add(GameProfile.fromJsonObject(arr.getJSONObject(i), "p$i"))
            }
            if (list.isEmpty()) defaultProfiles() else list
        } catch (_: Exception) {
            defaultProfiles()
        }
    }

    fun save(context: Context, profiles: List<GameProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject(p.toReceiverJson()))
        }
        File(context.filesDir, FILE_NAME).writeText(arr.toString())
    }
}
