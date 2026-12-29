package com.aeropad.controller

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class KeyFxType(val id: String, val displayName: String) {
    GLOW("glow", "Royal Glow"),
    SLASH("slash", "Blade Slash"),
    BOLT("bolt", "Lightning Arc"),
    SPARK("spark", "Muzzle Spark"),
    SHIELD("shield", "Energy Shield"),
    FLAME("flame", "Nitro Flame");

    companion object {
        fun fromId(id: String?): KeyFxType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GLOW
    }
}

enum class KeyCategory(val title: String) {
    ALL("ALL"),
    COMBAT("COMBAT"),
    SHOOTER("SHOOTER"),
    POWER("POWER & RPG"),
    RACING("RACING"),
    CONSOLE("PS5 / XBOX"),
    UTILITY("UTILITY")
}

data class RoyalKeyTemplate(
    val iconId: String,
    val label: String,
    val defaultKey: String,
    val category: KeyCategory,
    val fx: KeyFxType,
    val colorLong: Long,
    val preferCircle: Boolean = true,
    val tags: List<String> = emptyList()
)

object RoyalKeyVault {
    var actionFxEnabled by mutableStateOf(true)

    val allTemplates: List<RoyalKeyTemplate> = listOf(
        // --- COMBAT & MELEE ---
        RoyalKeyTemplate("sword", "ATTACK", "MouseLeft", KeyCategory.COMBAT, KeyFxType.SLASH, 0xFFFB7185, true, listOf("sword", "blade", "melee", "slash", "hit", "fight")),
        RoyalKeyTemplate("dual_swords", "COMBO", "KeyE", KeyCategory.COMBAT, KeyFxType.SLASH, 0xFFF59E0B, true, listOf("dual", "swords", "heavy", "combo", "attack")),
        RoyalKeyTemplate("shield", "BLOCK", "MouseRight", KeyCategory.COMBAT, KeyFxType.SHIELD, 0xFF38BDF8, true, listOf("shield", "parry", "defend", "guard", "armor")),
        RoyalKeyTemplate("dagger", "STEALTH", "KeyC", KeyCategory.COMBAT, KeyFxType.SLASH, 0xFFA78BFA, true, listOf("dagger", "knife", "assassin", "backstab")),
        RoyalKeyTemplate("axe", "SMASH", "KeyG", KeyCategory.COMBAT, KeyFxType.SLASH, 0xFFF97316, true, listOf("axe", "heavy", "breaker", "crush")),
        RoyalKeyTemplate("fist", "MELEE", "KeyV", KeyCategory.COMBAT, KeyFxType.SPARK, 0xFFEAB308, true, listOf("punch", "fist", "strike", "kick", "brawl")),
        RoyalKeyTemplate("skull", "FINISH", "KeyX", KeyCategory.COMBAT, KeyFxType.FLAME, 0xFFEF4444, true, listOf("skull", "execute", "finisher", "kill", "boss")),
        RoyalKeyTemplate("dodge", "DODGE", "Space", KeyCategory.COMBAT, KeyFxType.GLOW, 0xFF2DD4BF, true, listOf("roll", "evade", "dash", "dodge")),

        // --- FPS & SHOOTER ---
        RoyalKeyTemplate("bullet", "SHOOT", "MouseLeft", KeyCategory.SHOOTER, KeyFxType.SPARK, 0xFFF59E0B, true, listOf("gun", "bullet", "fire", "shoot", "trigger", "fps")),
        RoyalKeyTemplate("crosshair", "AIM", "MouseRight", KeyCategory.SHOOTER, KeyFxType.GLOW, 0xFF38BDF8, true, listOf("aim", "ads", "target", "crosshair", "gun")),
        RoyalKeyTemplate("sniper", "SCOPE", "ShiftLeft", KeyCategory.SHOOTER, KeyFxType.GLOW, 0xFF60A5FA, true, listOf("sniper", "zoom", "scope", "optic")),
        RoyalKeyTemplate("reload", "RELOAD", "KeyR", KeyCategory.SHOOTER, KeyFxType.GLOW, 0xFF4ADE80, true, listOf("reload", "ammo", "mag", "clip")),
        RoyalKeyTemplate("grenade", "GRENADE", "KeyG", KeyCategory.SHOOTER, KeyFxType.FLAME, 0xFFFB7185, true, listOf("bomb", "frag", "grenade", "throw", "explosive")),
        RoyalKeyTemplate("burst", "BURST", "KeyB", KeyCategory.SHOOTER, KeyFxType.SPARK, 0xFFF97316, false, listOf("rapid", "auto", "firemode", "gun", "bullets")),
        RoyalKeyTemplate("crouch", "CROUCH", "CtrlLeft", KeyCategory.SHOOTER, KeyFxType.GLOW, 0xFF818CF8, false, listOf("crouch", "slide", "duck", "stealth")),
        RoyalKeyTemplate("prone", "PRONE", "KeyZ", KeyCategory.SHOOTER, KeyFxType.GLOW, 0xFF94A3B8, false, listOf("prone", "lay", "crawl")),
        RoyalKeyTemplate("medkit", "HEAL", "KeyH", KeyCategory.SHOOTER, KeyFxType.SHIELD, 0xFF10B981, true, listOf("heal", "medkit", "health", "hp", "firstaid")),

        // --- POWER, MAGIC & RPG ---
        RoyalKeyTemplate("lightning", "POWER", "KeyQ", KeyCategory.POWER, KeyFxType.BOLT, 0xFFA855F7, true, listOf("lightning", "thunder", "power", "ult", "ultimate", "shock", "energy")),
        RoyalKeyTemplate("flame", "FIRE", "KeyT", KeyCategory.POWER, KeyFxType.FLAME, 0xFFF97316, true, listOf("fire", "flame", "burn", "blaze", "magic")),
        RoyalKeyTemplate("frost", "ICE", "Digit1", KeyCategory.POWER, KeyFxType.SHIELD, 0xFF22D3EE, true, listOf("ice", "frost", "freeze", "snow", "cold")),
        RoyalKeyTemplate("bolt_dash", "BLINK", "ShiftLeft", KeyCategory.POWER, KeyFxType.BOLT, 0xFF6366F1, true, listOf("flash", "blink", "teleport", "warp", "speed")),
        RoyalKeyTemplate("crown", "ROYAL", "KeyU", KeyCategory.POWER, KeyFxType.GLOW, 0xFFFACC15, true, listOf("crown", "king", "royal", "buff", "ultimate", "super")),
        RoyalKeyTemplate("star", "SKILL", "KeyE", KeyCategory.POWER, KeyFxType.GLOW, 0xFFFBBF24, true, listOf("star", "special", "ability", "magic", "power")),
        RoyalKeyTemplate("potion", "ELIXIR", "Digit2", KeyCategory.POWER, KeyFxType.SHIELD, 0xFFEC4899, true, listOf("potion", "mana", "elixir", "drink", "heal")),
        RoyalKeyTemplate("eye", "SCAN", "Tab", KeyCategory.POWER, KeyFxType.BOLT, 0xFF2DD4BF, true, listOf("eye", "vision", "sense", "scan", "radar")),

        // --- RACING & COCKPIT ---
        RoyalKeyTemplate("nitro", "NITRO", "ShiftLeft", KeyCategory.RACING, KeyFxType.BOLT, 0xFF38BDF8, false, listOf("nitro", "nos", "boost", "turbo", "speed", "racing")),
        RoyalKeyTemplate("gas", "GAS", "KeyW", KeyCategory.RACING, KeyFxType.FLAME, 0xFF22C55E, false, listOf("gas", "throttle", "accel", "accelerate", "pedal", "car")),
        RoyalKeyTemplate("brake", "BRAKE", "KeyS", KeyCategory.RACING, KeyFxType.GLOW, 0xFFEF4444, false, listOf("brake", "stop", "reverse", "pedal", "car")),
        RoyalKeyTemplate("drift", "DRIFT", "Space", KeyCategory.RACING, KeyFxType.FLAME, 0xFFF59E0B, false, listOf("drift", "handbrake", "ebrake", "slide", "car")),
        RoyalKeyTemplate("gear_up", "GEAR+", "KeyE", KeyCategory.RACING, KeyFxType.SPARK, 0xFF38BDF8, false, listOf("gear", "shift", "up", "paddle", "transmission")),
        RoyalKeyTemplate("gear_down", "GEAR-", "KeyQ", KeyCategory.RACING, KeyFxType.SPARK, 0xFFF97316, false, listOf("gear", "shift", "down", "paddle", "transmission")),
        RoyalKeyTemplate("horn", "HORN", "KeyH", KeyCategory.RACING, KeyFxType.GLOW, 0xFFFACC15, true, listOf("horn", "siren", "beep", "car")),
        RoyalKeyTemplate("camera", "CAM", "KeyC", KeyCategory.RACING, KeyFxType.GLOW, 0xFF818CF8, true, listOf("camera", "view", "cockpit", "look")),
        RoyalKeyTemplate("headlight", "LIGHTS", "KeyL", KeyCategory.RACING, KeyFxType.GLOW, 0xFFE2E8F0, true, listOf("lights", "headlight", "beam", "car")),

        // --- CONSOLE & PS5 / XBOX ---
        RoyalKeyTemplate("ps_triangle", "△", "KeyE", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF4ADE80, true, listOf("ps5", "ps4", "playstation", "triangle", "dualsense")),
        RoyalKeyTemplate("ps_circle", "○", "CtrlLeft", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFFFB7185, true, listOf("ps5", "ps4", "playstation", "circle", "dualsense")),
        RoyalKeyTemplate("ps_cross", "✕", "Space", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF60A5FA, true, listOf("ps5", "ps4", "playstation", "cross", "x", "dualsense")),
        RoyalKeyTemplate("ps_square", "□", "KeyR", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFFF472B6, true, listOf("ps5", "ps4", "playstation", "square", "dualsense")),
        RoyalKeyTemplate("xbox_a", "A", "Space", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF22C55E, true, listOf("xbox", "a", "gamepad")),
        RoyalKeyTemplate("xbox_b", "B", "CtrlLeft", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFFEF4444, true, listOf("xbox", "b", "gamepad")),
        RoyalKeyTemplate("xbox_x", "X", "KeyR", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF3B82F6, true, listOf("xbox", "x", "gamepad")),
        RoyalKeyTemplate("xbox_y", "Y", "KeyE", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFFEAB308, true, listOf("xbox", "y", "gamepad")),
        RoyalKeyTemplate("arrow_up", "UP", "ArrowUp", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF38BDF8, false, listOf("dpad", "up", "arrow", "forward")),
        RoyalKeyTemplate("arrow_down", "DOWN", "ArrowDown", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF38BDF8, false, listOf("dpad", "down", "arrow", "back")),
        RoyalKeyTemplate("arrow_left", "LEFT", "ArrowLeft", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF38BDF8, false, listOf("dpad", "left", "arrow")),
        RoyalKeyTemplate("arrow_right", "RIGHT", "ArrowRight", KeyCategory.CONSOLE, KeyFxType.GLOW, 0xFF38BDF8, false, listOf("dpad", "right", "arrow")),

        // --- MOVEMENT & UTILITY ---
        RoyalKeyTemplate("jump", "JUMP", "Space", KeyCategory.UTILITY, KeyFxType.GLOW, 0xFF38BDF8, true, listOf("jump", "wings", "fly", "vault", "climb")),
        RoyalKeyTemplate("sprint", "SPRINT", "ShiftLeft", KeyCategory.UTILITY, KeyFxType.BOLT, 0xFF84CC16, false, listOf("sprint", "run", "fast", "dash")),
        RoyalKeyTemplate("interact", "USE", "KeyE", KeyCategory.UTILITY, KeyFxType.GLOW, 0xFFFACC15, true, listOf("interact", "use", "loot", "open", "pickup", "hand")),
        RoyalKeyTemplate("map", "MAP", "KeyM", KeyCategory.UTILITY, KeyFxType.GLOW, 0xFF14B8A6, false, listOf("map", "radar", "gps", "world")),
        RoyalKeyTemplate("inventory", "BAG", "Tab", KeyCategory.UTILITY, KeyFxType.GLOW, 0xFFF59E0B, false, listOf("bag", "inventory", "items", "gear", "backpack")),
        RoyalKeyTemplate("pause", "MENU", "Escape", KeyCategory.UTILITY, KeyFxType.GLOW, 0xFFCBD5E1, false, listOf("pause", "menu", "esc", "escape", "start")),
        RoyalKeyTemplate("mic", "VOICE", "KeyV", KeyCategory.UTILITY, KeyFxType.GLOW, 0xFF10B981, true, listOf("mic", "voice", "talk", "ptt", "chat")),
        RoyalKeyTemplate("lock", "LOCK", "KeyT", KeyCategory.UTILITY, KeyFxType.SPARK, 0xFFFB7185, true, listOf("lock", "target", "focus", "enemy"))
    )

    fun search(query: String, category: KeyCategory = KeyCategory.ALL): List<RoyalKeyTemplate> {
        val q = query.trim().lowercase()
        return allTemplates.filter { item ->
            val catOk = category == KeyCategory.ALL || item.category == category
            if (!catOk) return@filter false
            if (q.isEmpty()) return@filter true
            item.label.lowercase().contains(q) ||
                item.iconId.lowercase().contains(q) ||
                item.defaultKey.lowercase().contains(q) ||
                item.fx.displayName.lowercase().contains(q) ||
                item.tags.any { it.contains(q) }
        }
    }

    fun inferIconId(label: String, key: String): String? {
        val l = label.trim().lowercase()
        return when {
            l == "△" || l == "tri" -> "ps_triangle"
            l == "○" || l == "cir" -> "ps_circle"
            l == "✕" || l == "x" && key == "Space" -> "ps_cross"
            l == "□" || l == "sqr" -> "ps_square"
            l.contains("attack") || l.contains("sword") || l.contains("slash") -> "sword"
            l.contains("shoot") || l.contains("fire") || l.contains("gun") -> "bullet"
            l.contains("aim") || l.contains("scope") -> "crosshair"
            l.contains("reload") -> "reload"
            l.contains("power") || l.contains("ult") || l.contains("light") -> "lightning"
            l.contains("nitro") || l.contains("nos") || l.contains("boost") -> "nitro"
            l.contains("shield") || l.contains("block") -> "shield"
            l.contains("gas") -> "gas"
            l.contains("brk") || l.contains("brake") -> "brake"
            l.contains("drift") -> "drift"
            l.contains("jump") -> "jump"
            l.contains("heal") || l.contains("med") -> "medkit"
            l.contains("grenade") || l.contains("bomb") -> "grenade"
            l == "▲" -> "arrow_up"
            l == "▼" -> "arrow_down"
            l == "◀" -> "arrow_left"
            l == "▶" -> "arrow_right"
            else -> null
        }
    }
}

@Composable
fun RoyalVectorIcon(
    iconId: String,
    tint: Color,
    modifier: Modifier = Modifier,
    glow: Boolean = false
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val strokeW = (s * 0.085f).coerceIn(1.8f, 5.5f)
        val stroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

        if (glow) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tint.copy(alpha = 0.42f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = s * 0.62f
                ),
                radius = s * 0.62f,
                center = Offset(cx, cy)
            )
        }

        when (iconId.lowercase()) {
            "sword" -> {
                val blade = Path().apply {
                    moveTo(cx + s * 0.34f, cy - s * 0.34f)
                    lineTo(cx + s * 0.14f, cy - s * 0.28f)
                    lineTo(cx - s * 0.20f, cy + s * 0.06f)
                    lineTo(cx - s * 0.06f, cy + s * 0.20f)
                    lineTo(cx + s * 0.28f, cy - s * 0.14f)
                    close()
                }
                drawPath(blade, tint.copy(alpha = 0.25f))
                drawPath(blade, tint, style = stroke)
                // Crossguard & hilt
                drawLine(tint, Offset(cx - s * 0.28f, cy + s * 0.02f), Offset(cx - s * 0.02f, cy + s * 0.28f), strokeW * 1.15f, StrokeCap.Round)
                drawLine(tint, Offset(cx - s * 0.16f, cy + s * 0.16f), Offset(cx - s * 0.32f, cy + s * 0.32f), strokeW * 1.2f, StrokeCap.Round)
            }
            "dual_swords" -> {
                drawLine(tint, Offset(cx - s * 0.32f, cy - s * 0.32f), Offset(cx + s * 0.32f, cy + s * 0.32f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx + s * 0.32f, cy - s * 0.32f), Offset(cx - s * 0.32f, cy + s * 0.32f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx - s * 0.26f, cy + s * 0.08f), Offset(cx - s * 0.08f, cy + s * 0.26f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx + s * 0.26f, cy + s * 0.08f), Offset(cx + s * 0.08f, cy + s * 0.26f), strokeW, StrokeCap.Round)
            }
            "dagger" -> {
                val p = Path().apply {
                    moveTo(cx + s * 0.28f, cy - s * 0.28f)
                    lineTo(cx - s * 0.12f, cy + s * 0.02f)
                    lineTo(cx - s * 0.02f, cy + s * 0.12f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.28f))
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(cx - s * 0.08f, cy + s * 0.08f), Offset(cx - s * 0.26f, cy + s * 0.26f), strokeW, StrokeCap.Round)
            }
            "axe" -> {
                drawLine(tint, Offset(cx - s * 0.26f, cy + s * 0.32f), Offset(cx + s * 0.22f, cy - s * 0.26f), strokeW * 1.1f, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(cx + s * 0.04f, cy - s * 0.12f)
                    quadraticBezierTo(cx + s * 0.34f, cy - s * 0.24f, cx + s * 0.32f, cy + s * 0.08f)
                    quadraticBezierTo(cx + s * 0.14f, cy + s * 0.02f, cx + s * 0.04f, cy - s * 0.12f)
                    close()
                }
                drawPath(head, tint.copy(alpha = 0.28f))
                drawPath(head, tint, style = stroke)
            }
            "shield" -> {
                val p = Path().apply {
                    moveTo(cx, cy - s * 0.35f)
                    lineTo(cx + s * 0.30f, cy - s * 0.20f)
                    lineTo(cx + s * 0.26f, cy + s * 0.08f)
                    quadraticBezierTo(cx + s * 0.16f, cy + s * 0.28f, cx, cy + s * 0.36f)
                    quadraticBezierTo(cx - s * 0.16f, cy + s * 0.28f, cx - s * 0.26f, cy + s * 0.08f)
                    lineTo(cx - s * 0.30f, cy - s * 0.20f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.22f))
                drawPath(p, tint, style = stroke)
                drawLine(tint.copy(alpha = 0.7f), Offset(cx, cy - s * 0.22f), Offset(cx, cy + s * 0.22f), strokeW * 0.7f, StrokeCap.Round)
            }
            "lightning", "bolt_dash", "nitro" -> {
                val p = Path().apply {
                    moveTo(cx + s * 0.08f, cy - s * 0.36f)
                    lineTo(cx - s * 0.22f, cy + s * 0.04f)
                    lineTo(cx + s * 0.02f, cy + s * 0.04f)
                    lineTo(cx - s * 0.10f, cy + s * 0.36f)
                    lineTo(cx + s * 0.24f, cy - s * 0.06f)
                    lineTo(cx + s * 0.00f, cy - s * 0.06f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.30f))
                drawPath(p, tint, style = stroke)
            }
            "bullet" -> {
                // Angled high-caliber bullet with speed trails
                val body = Path().apply {
                    moveTo(cx + s * 0.32f, cy - s * 0.32f)
                    quadraticBezierTo(cx + s * 0.24f, cy - s * 0.04f, cx + s * 0.06f, cy + s * 0.14f)
                    lineTo(cx - s * 0.14f, cy - s * 0.06f)
                    quadraticBezierTo(cx + s * 0.04f, cy - s * 0.24f, cx + s * 0.32f, cy - s * 0.32f)
                    close()
                }
                drawPath(body, tint.copy(alpha = 0.30f))
                drawPath(body, tint, style = stroke)
                drawLine(tint.copy(alpha = 0.75f), Offset(cx - s * 0.14f, cy + s * 0.14f), Offset(cx - s * 0.32f, cy + s * 0.32f), strokeW * 0.9f, StrokeCap.Round)
                drawLine(tint.copy(alpha = 0.50f), Offset(cx - s * 0.22f, cy + s * 0.02f), Offset(cx - s * 0.34f, cy + s * 0.14f), strokeW * 0.7f, StrokeCap.Round)
            }
            "burst" -> {
                for (row in -1..1) {
                    val y = cy + row * s * 0.19f
                    drawLine(tint, Offset(cx - s * 0.28f, y), Offset(cx + s * 0.12f, y), strokeW, StrokeCap.Round)
                    drawCircle(tint, s * 0.065f, Offset(cx + s * 0.24f, y))
                }
            }
            "crosshair", "sniper", "lock" -> {
                val r = s * 0.27f
                drawCircle(tint, r, Offset(cx, cy), style = stroke)
                drawCircle(tint, s * 0.055f, Offset(cx, cy))
                drawLine(tint, Offset(cx, cy - s * 0.38f), Offset(cx, cy - s * 0.16f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy + s * 0.16f), Offset(cx, cy + s * 0.38f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx - s * 0.38f, cy), Offset(cx - s * 0.16f, cy), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx + s * 0.16f, cy), Offset(cx + s * 0.38f, cy), strokeW, StrokeCap.Round)
            }
            "reload" -> {
                val r = s * 0.26f
                drawArc(tint, -45f, 285f, false, Offset(cx - r, cy - r), Size(r * 2, r * 2), style = stroke)
                drawLine(tint, Offset(cx + r * 0.72f, cy - r * 0.72f), Offset(cx + r * 0.28f, cy - r * 0.84f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx + r * 0.72f, cy - r * 0.72f), Offset(cx + r * 0.86f, cy - r * 0.28f), strokeW, StrokeCap.Round)
            }
            "grenade" -> {
                drawCircle(tint.copy(alpha = 0.22f), s * 0.22f, Offset(cx, cy + s * 0.08f))
                drawCircle(tint, s * 0.22f, Offset(cx, cy + s * 0.08f), style = stroke)
                drawLine(tint, Offset(cx, cy - s * 0.14f), Offset(cx, cy - s * 0.28f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx - s * 0.10f, cy - s * 0.28f), Offset(cx + s * 0.16f, cy - s * 0.28f), strokeW, StrokeCap.Round)
                drawCircle(tint, s * 0.07f, Offset(cx + s * 0.22f, cy - s * 0.20f), style = Stroke(strokeW * 0.75f))
            }
            "flame", "drift" -> {
                val p = Path().apply {
                    moveTo(cx, cy - s * 0.36f)
                    quadraticBezierTo(cx + s * 0.34f, cy - s * 0.02f, cx + s * 0.20f, cy + s * 0.24f)
                    quadraticBezierTo(cx, cy + s * 0.38f, cx - s * 0.20f, cy + s * 0.24f)
                    quadraticBezierTo(cx - s * 0.34f, cy - s * 0.02f, cx, cy - s * 0.36f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.28f))
                drawPath(p, tint, style = stroke)
            }
            "frost" -> {
                for (deg in listOf(0, 60, 120)) {
                    val rad = deg * PI / 180.0
                    val dx = (cos(rad) * s * 0.34f).toFloat()
                    val dy = (sin(rad) * s * 0.34f).toFloat()
                    drawLine(tint, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeW, StrokeCap.Round)
                }
            }
            "crown" -> {
                val p = Path().apply {
                    moveTo(cx - s * 0.32f, cy + s * 0.22f)
                    lineTo(cx - s * 0.34f, cy - s * 0.16f)
                    lineTo(cx - s * 0.14f, cy + s * 0.02f)
                    lineTo(cx, cy - s * 0.26f)
                    lineTo(cx + s * 0.14f, cy + s * 0.02f)
                    lineTo(cx + s * 0.34f, cy - s * 0.16f)
                    lineTo(cx + s * 0.32f, cy + s * 0.22f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.28f))
                drawPath(p, tint, style = stroke)
            }
            "star" -> {
                val p = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) s * 0.35f else s * 0.15f
                    val a = (-90.0 + i * 36.0) * PI / 180.0
                    val px = cx + (cos(a) * r).toFloat()
                    val py = cy + (sin(a) * r).toFloat()
                    if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                p.close()
                drawPath(p, tint.copy(alpha = 0.26f))
                drawPath(p, tint, style = stroke)
            }
            "medkit" -> {
                drawRoundRect(tint.copy(alpha = 0.2f), Offset(cx - s * 0.30f, cy - s * 0.26f), Size(s * 0.60f, s * 0.52f), CornerRadius(s * 0.10f))
                drawRoundRect(tint, Offset(cx - s * 0.30f, cy - s * 0.26f), Size(s * 0.60f, s * 0.52f), CornerRadius(s * 0.10f), style = stroke)
                drawLine(tint, Offset(cx, cy - s * 0.14f), Offset(cx, cy + s * 0.14f), strokeW * 1.1f, StrokeCap.Round)
                drawLine(tint, Offset(cx - s * 0.14f, cy), Offset(cx + s * 0.14f, cy), strokeW * 1.1f, StrokeCap.Round)
            }
            "skull" -> {
                drawCircle(tint.copy(alpha = 0.2f), s * 0.24f, Offset(cx, cy - s * 0.06f))
                drawCircle(tint, s * 0.24f, Offset(cx, cy - s * 0.06f), style = stroke)
                drawCircle(tint, s * 0.055f, Offset(cx - s * 0.09f, cy - s * 0.06f))
                drawCircle(tint, s * 0.055f, Offset(cx + s * 0.09f, cy - s * 0.06f))
                drawLine(tint, Offset(cx - s * 0.12f, cy + s * 0.24f), Offset(cx + s * 0.12f, cy + s * 0.24f), strokeW, StrokeCap.Round)
            }
            "gas" -> {
                drawRoundRect(tint.copy(alpha = 0.24f), Offset(cx - s * 0.16f, cy - s * 0.34f), Size(s * 0.32f, s * 0.68f), CornerRadius(s * 0.08f))
                drawRoundRect(tint, Offset(cx - s * 0.16f, cy - s * 0.34f), Size(s * 0.32f, s * 0.68f), CornerRadius(s * 0.08f), style = stroke)
                for (i in -1..1) {
                    val y = cy + i * s * 0.16f
                    drawLine(tint, Offset(cx - s * 0.08f, y), Offset(cx + s * 0.08f, y), strokeW * 0.75f, StrokeCap.Round)
                }
            }
            "brake" -> {
                drawRoundRect(tint.copy(alpha = 0.24f), Offset(cx - s * 0.28f, cy - s * 0.20f), Size(s * 0.56f, s * 0.40f), CornerRadius(s * 0.08f))
                drawRoundRect(tint, Offset(cx - s * 0.28f, cy - s * 0.20f), Size(s * 0.56f, s * 0.40f), CornerRadius(s * 0.08f), style = stroke)
                drawLine(tint, Offset(cx - s * 0.14f, cy), Offset(cx + s * 0.14f, cy), strokeW, StrokeCap.Round)
            }
            "ps_triangle" -> {
                val p = Path().apply {
                    moveTo(cx, cy - s * 0.30f)
                    lineTo(cx + s * 0.30f, cy + s * 0.24f)
                    lineTo(cx - s * 0.30f, cy + s * 0.24f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            "ps_circle" -> drawCircle(tint, s * 0.28f, Offset(cx, cy), style = stroke)
            "ps_cross" -> {
                val d = s * 0.24f
                drawLine(tint, Offset(cx - d, cy - d), Offset(cx + d, cy + d), strokeW * 1.1f, StrokeCap.Round)
                drawLine(tint, Offset(cx + d, cy - d), Offset(cx - d, cy + d), strokeW * 1.1f, StrokeCap.Round)
            }
            "ps_square" -> {
                val d = s * 0.25f
                drawRoundRect(tint, Offset(cx - d, cy - d), Size(d * 2, d * 2), CornerRadius(s * 0.05f), style = stroke)
            }
            "arrow_up", "jump", "gear_up" -> {
                val p = Path().apply {
                    moveTo(cx, cy - s * 0.28f)
                    lineTo(cx + s * 0.28f, cy + s * 0.16f)
                    lineTo(cx - s * 0.28f, cy + s * 0.16f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.25f))
                drawPath(p, tint, style = stroke)
            }
            "arrow_down", "gear_down", "crouch" -> {
                val p = Path().apply {
                    moveTo(cx, cy + s * 0.28f)
                    lineTo(cx + s * 0.28f, cy - s * 0.16f)
                    lineTo(cx - s * 0.28f, cy - s * 0.16f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.25f))
                drawPath(p, tint, style = stroke)
            }
            "arrow_left" -> {
                val p = Path().apply {
                    moveTo(cx - s * 0.28f, cy)
                    lineTo(cx + s * 0.16f, cy - s * 0.28f)
                    lineTo(cx + s * 0.16f, cy + s * 0.28f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.25f))
                drawPath(p, tint, style = stroke)
            }
            "arrow_right", "sprint", "dodge" -> {
                val p = Path().apply {
                    moveTo(cx + s * 0.28f, cy)
                    lineTo(cx - s * 0.16f, cy - s * 0.28f)
                    lineTo(cx - s * 0.16f, cy + s * 0.28f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.25f))
                drawPath(p, tint, style = stroke)
            }
            "pause" -> {
                drawLine(tint, Offset(cx - s * 0.12f, cy - s * 0.24f), Offset(cx - s * 0.12f, cy + s * 0.24f), strokeW * 1.2f, StrokeCap.Round)
                drawLine(tint, Offset(cx + s * 0.12f, cy - s * 0.24f), Offset(cx + s * 0.12f, cy + s * 0.24f), strokeW * 1.2f, StrokeCap.Round)
            }
            "fist" -> {
                drawRoundRect(tint.copy(alpha = 0.26f), Offset(cx - s * 0.26f, cy - s * 0.20f), Size(s * 0.52f, s * 0.36f), CornerRadius(s * 0.10f))
                drawRoundRect(tint, Offset(cx - s * 0.26f, cy - s * 0.20f), Size(s * 0.52f, s * 0.36f), CornerRadius(s * 0.10f), style = stroke)
                for (dx in listOf(-0.10f, 0.04f, 0.16f)) {
                    drawLine(tint, Offset(cx + s * dx, cy - s * 0.18f), Offset(cx + s * dx, cy + s * 0.02f), strokeW * 0.7f, StrokeCap.Round)
                }
                drawLine(tint, Offset(cx - s * 0.18f, cy + s * 0.28f), Offset(cx + s * 0.18f, cy + s * 0.28f), strokeW * 1.1f, StrokeCap.Round)
            }
            "eye" -> {
                val p = Path().apply {
                    moveTo(cx - s * 0.36f, cy)
                    quadraticBezierTo(cx, cy - s * 0.32f, cx + s * 0.36f, cy)
                    quadraticBezierTo(cx, cy + s * 0.32f, cx - s * 0.36f, cy)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.22f))
                drawPath(p, tint, style = stroke)
                drawCircle(tint, s * 0.12f, Offset(cx, cy), style = stroke)
                drawCircle(tint, s * 0.05f, Offset(cx, cy))
            }
            "prone" -> {
                drawCircle(tint, s * 0.09f, Offset(cx - s * 0.26f, cy + s * 0.04f), style = stroke)
                drawLine(tint, Offset(cx - s * 0.14f, cy + s * 0.14f), Offset(cx + s * 0.22f, cy + s * 0.14f), strokeW * 1.2f, StrokeCap.Round)
                drawLine(tint, Offset(cx + s * 0.22f, cy + s * 0.14f), Offset(cx + s * 0.32f, cy + s * 0.24f), strokeW, StrokeCap.Round)
                drawLine(tint.copy(alpha = 0.55f), Offset(cx - s * 0.34f, cy + s * 0.26f), Offset(cx + s * 0.34f, cy + s * 0.26f), strokeW * 0.7f, StrokeCap.Round)
            }
            "potion" -> {
                drawLine(tint, Offset(cx - s * 0.08f, cy - s * 0.32f), Offset(cx + s * 0.08f, cy - s * 0.32f), strokeW * 1.1f, StrokeCap.Round)
                val flask = Path().apply {
                    moveTo(cx - s * 0.08f, cy - s * 0.30f)
                    lineTo(cx - s * 0.08f, cy - s * 0.10f)
                    lineTo(cx - s * 0.28f, cy + s * 0.22f)
                    quadraticBezierTo(cx, cy + s * 0.36f, cx + s * 0.28f, cy + s * 0.22f)
                    lineTo(cx + s * 0.08f, cy - s * 0.10f)
                    lineTo(cx + s * 0.08f, cy - s * 0.30f)
                    close()
                }
                drawPath(flask, tint.copy(alpha = 0.26f))
                drawPath(flask, tint, style = stroke)
                drawLine(tint, Offset(cx - s * 0.18f, cy + s * 0.10f), Offset(cx + s * 0.18f, cy + s * 0.10f), strokeW * 0.8f, StrokeCap.Round)
            }
            "horn" -> {
                val bell = Path().apply {
                    moveTo(cx - s * 0.28f, cy - s * 0.08f)
                    lineTo(cx - s * 0.10f, cy - s * 0.08f)
                    lineTo(cx + s * 0.10f, cy - s * 0.28f)
                    lineTo(cx + s * 0.10f, cy + s * 0.28f)
                    lineTo(cx - s * 0.10f, cy + s * 0.08f)
                    lineTo(cx - s * 0.28f, cy + s * 0.08f)
                    close()
                }
                drawPath(bell, tint.copy(alpha = 0.25f))
                drawPath(bell, tint, style = stroke)
                drawArc(tint, -45f, 90f, false, Offset(cx + s * 0.06f, cy - s * 0.16f), Size(s * 0.24f, s * 0.32f), style = stroke)
            }
            "camera" -> {
                drawRoundRect(tint.copy(alpha = 0.22f), Offset(cx - s * 0.32f, cy - s * 0.16f), Size(s * 0.64f, s * 0.42f), CornerRadius(s * 0.08f))
                drawRoundRect(tint, Offset(cx - s * 0.32f, cy - s * 0.16f), Size(s * 0.64f, s * 0.42f), CornerRadius(s * 0.08f), style = stroke)
                drawLine(tint, Offset(cx - s * 0.12f, cy - s * 0.26f), Offset(cx + s * 0.12f, cy - s * 0.26f), strokeW * 1.1f, StrokeCap.Round)
                drawCircle(tint, s * 0.12f, Offset(cx, cy + s * 0.05f), style = stroke)
            }
            "headlight" -> {
                drawArc(tint, 90f, 180f, true, Offset(cx - s * 0.30f, cy - s * 0.24f), Size(s * 0.34f, s * 0.48f), style = stroke)
                for (dy in listOf(-0.16f, 0f, 0.16f)) {
                    drawLine(tint, Offset(cx + s * 0.08f, cy + s * dy), Offset(cx + s * 0.34f, cy + s * dy), strokeW, StrokeCap.Round)
                }
            }
            "interact" -> {
                drawCircle(tint.copy(alpha = 0.20f), s * 0.24f, Offset(cx, cy))
                drawCircle(tint, s * 0.24f, Offset(cx, cy), style = stroke)
                drawCircle(tint, s * 0.09f, Offset(cx, cy))
            }
            "map" -> {
                val p = Path().apply {
                    moveTo(cx - s * 0.32f, cy - s * 0.18f)
                    lineTo(cx - s * 0.10f, cy - s * 0.28f)
                    lineTo(cx + s * 0.12f, cy - s * 0.16f)
                    lineTo(cx + s * 0.32f, cy - s * 0.26f)
                    lineTo(cx + s * 0.32f, cy + s * 0.20f)
                    lineTo(cx + s * 0.12f, cy + s * 0.30f)
                    lineTo(cx - s * 0.10f, cy + s * 0.18f)
                    lineTo(cx - s * 0.32f, cy + s * 0.28f)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.22f))
                drawPath(p, tint, style = stroke)
                drawLine(tint, Offset(cx - s * 0.10f, cy - s * 0.26f), Offset(cx - s * 0.10f, cy + s * 0.18f), strokeW * 0.7f)
                drawLine(tint, Offset(cx + s * 0.12f, cy - s * 0.16f), Offset(cx + s * 0.12f, cy + s * 0.28f), strokeW * 0.7f)
            }
            "inventory" -> {
                drawRoundRect(tint.copy(alpha = 0.22f), Offset(cx - s * 0.26f, cy - s * 0.14f), Size(s * 0.52f, s * 0.44f), CornerRadius(s * 0.10f))
                drawRoundRect(tint, Offset(cx - s * 0.26f, cy - s * 0.14f), Size(s * 0.52f, s * 0.44f), CornerRadius(s * 0.10f), style = stroke)
                drawArc(tint, 180f, 180f, false, Offset(cx - s * 0.14f, cy - s * 0.30f), Size(s * 0.28f, s * 0.28f), style = stroke)
                drawLine(tint, Offset(cx - s * 0.24f, cy + s * 0.04f), Offset(cx + s * 0.24f, cy + s * 0.04f), strokeW * 0.8f)
            }
            "mic" -> {
                drawRoundRect(tint.copy(alpha = 0.25f), Offset(cx - s * 0.12f, cy - s * 0.34f), Size(s * 0.24f, s * 0.40f), CornerRadius(s * 0.12f))
                drawRoundRect(tint, Offset(cx - s * 0.12f, cy - s * 0.34f), Size(s * 0.24f, s * 0.40f), CornerRadius(s * 0.12f), style = stroke)
                drawArc(tint, 0f, 180f, false, Offset(cx - s * 0.24f, cy - s * 0.12f), Size(s * 0.48f, s * 0.34f), style = stroke)
                drawLine(tint, Offset(cx, cy + s * 0.22f), Offset(cx, cy + s * 0.34f), strokeW, StrokeCap.Round)
            }
            "xbox_a" -> {
                drawCircle(tint.copy(alpha = 0.18f), s * 0.32f, Offset(cx, cy))
                drawCircle(tint, s * 0.32f, Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx, cy - s * 0.18f), Offset(cx - s * 0.14f, cy + s * 0.16f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy - s * 0.18f), Offset(cx + s * 0.14f, cy + s * 0.16f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx - s * 0.08f, cy + s * 0.04f), Offset(cx + s * 0.08f, cy + s * 0.04f), strokeW * 0.9f, StrokeCap.Round)
            }
            "xbox_b" -> {
                drawCircle(tint.copy(alpha = 0.18f), s * 0.32f, Offset(cx, cy))
                drawCircle(tint, s * 0.32f, Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx - s * 0.10f, cy - s * 0.16f), Offset(cx - s * 0.10f, cy + s * 0.16f), strokeW, StrokeCap.Round)
                drawArc(tint, -90f, 180f, false, Offset(cx - s * 0.12f, cy - s * 0.16f), Size(s * 0.22f, s * 0.16f), style = stroke)
                drawArc(tint, -90f, 180f, false, Offset(cx - s * 0.12f, cy), Size(s * 0.24f, s * 0.16f), style = stroke)
            }
            "xbox_x" -> {
                drawCircle(tint.copy(alpha = 0.18f), s * 0.32f, Offset(cx, cy))
                drawCircle(tint, s * 0.32f, Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx - s * 0.14f, cy - s * 0.15f), Offset(cx + s * 0.14f, cy + s * 0.15f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx + s * 0.14f, cy - s * 0.15f), Offset(cx - s * 0.14f, cy + s * 0.15f), strokeW, StrokeCap.Round)
            }
            "xbox_y" -> {
                drawCircle(tint.copy(alpha = 0.18f), s * 0.32f, Offset(cx, cy))
                drawCircle(tint, s * 0.32f, Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx - s * 0.14f, cy - s * 0.15f), Offset(cx, cy + s * 0.02f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx + s * 0.14f, cy - s * 0.15f), Offset(cx, cy + s * 0.02f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy + s * 0.02f), Offset(cx, cy + s * 0.17f), strokeW, StrokeCap.Round)
            }
            else -> {
                // Sleek default royal diamond emblem for utility/Xbox icons
                val p = Path().apply {
                    moveTo(cx, cy - s * 0.30f)
                    lineTo(cx + s * 0.30f, cy)
                    lineTo(cx, cy + s * 0.30f)
                    lineTo(cx - s * 0.30f, cy)
                    close()
                }
                drawPath(p, tint.copy(alpha = 0.24f))
                drawPath(p, tint, style = stroke)
            }
        }
    }
}

/**
 * Renders PS5-grade press burst FX (Slash, Bolt, Spark, Shield, Flame, or default Glow)
 * plus a continuous royal breathing aura whenever the button is held down.
 */
@Composable
fun RoyalKeyFxOverlay(
    pressed: Boolean,
    accent: Color,
    fxType: KeyFxType,
    fxEnabled: Boolean,
    isCircle: Boolean,
    modifier: Modifier = Modifier
) {
    var burstEpoch by remember { mutableStateOf(0) }
    LaunchedEffect(pressed) {
        if (pressed) burstEpoch++
    }
    val burst = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(burstEpoch) {
        if (burstEpoch > 0) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(durationMillis = 270, easing = FastOutSlowInEasing))
        }
    }

    val holdAlpha by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (pressed) 70 else 180),
        label = "holdAlpha"
    )
    val inf = rememberInfiniteTransition(label = "holdPulse")
    val pulse by inf.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(650, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse"
    )

    if (holdAlpha <= 0.01f && burst.value >= 0.99f) return

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val rMax = maxOf(w, h) * 0.62f

        // 1. Default Royal Glow & Sustained Hold Aura (always active on press & hold)
        if (holdAlpha > 0.01f) {
            val auraAlpha = 0.42f * holdAlpha * pulse
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = auraAlpha), accent.copy(alpha = auraAlpha * 0.25f), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = rMax
                ),
                radius = rMax,
                center = Offset(cx, cy)
            )
            // Bright inner energy rim while held
            val rimStroke = Stroke(width = 3.5f * pulse)
            if (isCircle) {
                drawCircle(accent.copy(alpha = 0.85f * holdAlpha), minOf(w, h) / 2f - 2f, Offset(cx, cy), style = rimStroke)
            } else {
                drawRoundRect(
                    color = accent.copy(alpha = 0.85f * holdAlpha),
                    topLeft = Offset(2f, 2f),
                    size = Size(w - 4f, h - 4f),
                    cornerRadius = CornerRadius(18.dp.toPx()),
                    style = rimStroke
                )
            }
        }

        // 2. One-Shot Action FX Burst (falls back to clean Glow wave when fxEnabled == false)
        val t = burst.value
        if (burstEpoch > 0 && t < 0.99f) {
            val fade = (1f - t).coerceIn(0f, 1f)
            val activeFx = if (fxEnabled) fxType else KeyFxType.GLOW
            when (activeFx) {
                KeyFxType.SLASH -> {
                    // Glowing steel blade cut sweeping diagonally across keycap
                    val start = Offset(w * 0.14f, h * 0.86f)
                    val end = Offset(w * (0.14f + 0.74f * t), h * (0.86f - 0.74f * t))
                    drawLine(accent.copy(alpha = 0.55f * fade), start, end, strokeWidth = 14f * fade, cap = StrokeCap.Round)
                    drawLine(Color.White.copy(alpha = 0.95f * fade), start, end, strokeWidth = 4.5f * fade, cap = StrokeCap.Round)
                }
                KeyFxType.BOLT -> {
                    // Electric lightning arc crackling across keycap
                    val p = Path().apply {
                        moveTo(w * 0.22f, h * 0.15f)
                        lineTo(w * 0.58f, h * 0.42f)
                        lineTo(w * 0.38f, h * 0.55f)
                        lineTo(w * 0.78f, h * 0.85f)
                    }
                    drawPath(p, accent.copy(alpha = 0.65f * fade), style = Stroke(10f * fade, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(p, Color.White.copy(alpha = 0.95f * fade), style = Stroke(3.2f * fade, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                KeyFxType.SPARK -> {
                    // Radial gun muzzle flash + shock ring
                    val rad = minOf(w, h) * (0.20f + 0.36f * t)
                    drawCircle(accent.copy(alpha = 0.65f * fade), rad, Offset(cx, cy), style = Stroke(3.5f * fade))
                    for (i in 0 until 8) {
                        val a = (i * 45.0) * PI / 180.0
                        val r0 = minOf(w, h) * 0.12f
                        val r1 = minOf(w, h) * (0.24f + 0.28f * t)
                        drawLine(
                            color = Color.White.copy(alpha = 0.9f * fade),
                            start = Offset(cx + (cos(a) * r0).toFloat(), cy + (sin(a) * r0).toFloat()),
                            end = Offset(cx + (cos(a) * r1).toFloat(), cy + (sin(a) * r1).toFloat()),
                            strokeWidth = 3f * fade,
                            cap = StrokeCap.Round
                        )
                    }
                }
                KeyFxType.SHIELD -> {
                    // Expanding hexagonal energy barrier wave
                    val r = minOf(w, h) * (0.22f + 0.32f * t)
                    val hex = Path()
                    for (i in 0 until 6) {
                        val a = (i * 60.0 - 30.0) * PI / 180.0
                        val px = cx + (cos(a) * r).toFloat()
                        val py = cy + (sin(a) * r).toFloat()
                        if (i == 0) hex.moveTo(px, py) else hex.lineTo(px, py)
                    }
                    hex.close()
                    drawPath(hex, accent.copy(alpha = 0.85f * fade), style = Stroke(4f * fade, join = StrokeJoin.Round))
                }
                KeyFxType.FLAME -> {
                    // Rising heat & nitro ember streaks
                    val rise = h * 0.45f * t
                    for (xFrac in listOf(0.28f, 0.50f, 0.72f)) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color(0xFFFDE047).copy(alpha = 0.85f * fade), accent.copy(alpha = 0.45f * fade), Color.Transparent),
                                center = Offset(w * xFrac, h * 0.78f - rise),
                                radius = minOf(w, h) * 0.20f
                            ),
                            radius = minOf(w, h) * 0.20f,
                            center = Offset(w * xFrac, h * 0.78f - rise)
                        )
                    }
                }
                KeyFxType.GLOW -> {
                    val r = minOf(w, h) * (0.24f + 0.34f * t)
                    drawCircle(accent.copy(alpha = 0.75f * fade), r, Offset(cx, cy), style = Stroke(4.5f * fade))
                }
            }
        }
    }
}

/**
 * Searchable Royal Key Vault overlay so users can search by keyword ("sword", "gun", "power", "nitro")
 * and add/replace keys with pre-styled PS5-grade vector icons & FX.
 */
@Composable
fun RoyalKeyVaultDialog(
    onDismiss: () -> Unit,
    onSelectTemplate: (RoyalKeyTemplate) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf(KeyCategory.ALL) }
    val results = remember(query, selectedCat) { RoyalKeyVault.search(query, selectedCat) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC050814))
            .clickable { onDismiss() }
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxSize(0.90f)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xF5151E35), Color(0xF50B1120))
                    )
                )
                .border(1.5.dp, Color(0x66F59E0B), RoundedCornerShape(22.dp))
                .clickable(enabled = false) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "ROYAL KEY VAULT",
                        color = Color(0xFFFACC15),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.6.sp
                    )
                    Text(
                        "${results.size} premium vector keys · tap any key to add",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x33EF4444))
                        .border(1.dp, Color(0x88EF4444), RoundedCornerShape(50))
                        .clickable { onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("CLOSE", color = Color(0xFFFCA5A5), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Search bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0F172A))
                    .border(1.dp, Color(0x66818CF8), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (query.isEmpty()) {
                    Text(
                        "Search keys: sword, gun, lightning, nitro, shield, ps5, heal...",
                        color = Color(0xFF64748B),
                        fontSize = 12.sp
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(Color(0xFFFACC15)),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Category pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KeyCategory.entries.forEach { cat ->
                    val active = cat == selectedCat
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (active) Color(0xFF4F46E5) else Color(0xFF162038))
                            .border(
                                1.dp,
                                if (active) Color(0xFFFACC15) else Color(0x44818CF8),
                                RoundedCornerShape(50)
                            )
                            .clickable { selectedCat = cat }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            cat.title,
                            color = if (active) Color.White else Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Searchable grid of Royal Keys
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(results, key = { it.iconId }) { tpl ->
                    val accent = Color(tpl.colorLong)
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(accent.copy(alpha = 0.22f), Color(0xFF0F172A))
                                )
                            )
                            .border(1.2.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .clickable { onSelectTemplate(tpl) }
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        RoyalVectorIcon(
                            iconId = tpl.iconId,
                            tint = accent,
                            glow = true,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            tpl.label,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${tpl.defaultKey} · ${tpl.fx.displayName}",
                            color = Color(0xFF94A3B8),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
