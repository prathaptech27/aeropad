package com.aeropad.controller

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ControlIcon(
    id: String,
    label: String,
    tint: Color = Color.White,
    modifier: Modifier = Modifier
) {
    val key = label.trim().uppercase()
    val cid = id.trim().lowercase()

    val iconType = when {
        key in setOf("TRI", "△") || cid in setOf("tri", "triangle", "btn_y") -> "tri"
        key in setOf("SQR", "□") || cid in setOf("sqr", "square", "btn_x") -> "sqr"
        key in setOf("CIR", "○") || cid in setOf("cir", "circle", "btn_b") -> "cir"
        key in setOf("X", "✕") || cid in setOf("crs", "cross", "btn_a") -> "crs"
        key in setOf("UP", "▲") || cid in setOf("up", "dpad_up") -> "up"
        key in setOf("DN", "DOWN", "▽", "▼") || cid in setOf("down", "dpad_down") -> "down"
        key in setOf("LT", "LEFT", "◁", "◀") || cid in setOf("left", "dpad_left") -> "left"
        key in setOf("RT", "RIGHT", "▷", "▶", "PLAY") || cid in setOf("right", "dpad_right", "play") -> "right"
        key == "PAUSE" || cid == "pause" -> "pause"
        key in setOf("SCOPE", "AIM") || cid in setOf("scope", "ads") -> "scope"
        key == "FIRE" || cid in setOf("l_fire", "r_fire", "fire") -> "fire"
        key == "MED" || cid == "medkit" -> "med"
        key == "RELOAD" || cid == "reload" -> "reload"
        key == "BAG" || cid == "bag" -> "bag"
        key == "JUMP" || cid == "jump" -> "jump"
        key == "CROUCH" || cid == "crouch" -> "crouch"
        key == "PRONE" || cid == "prone" -> "prone"
        key in setOf("RUN", "SPRINT") || cid == "sprint" -> "sprint"
        key == "GLOO" || cid == "gloo" -> "gloo"
        key == "NADE" || cid == "nade" -> "nade"
        key == "MELEE" || cid == "melee" -> "melee"
        key == "GAS" || cid == "gas" -> "gas"
        key in setOf("BRAKE", "BRK") || cid == "brake" -> "brake"
        key == "NITRO" || cid == "nitro" -> "nitro"
        key == "DRIFT" || cid == "hbrake" -> "drift"
        key == "HORN" || cid == "horn" -> "horn"
        key == "CAM" || cid == "cam" -> "cam"
        else -> null
    }

    if (iconType == null) {
        Text(
            text = label,
            color = tint,
            fontSize = if (label.length > 4) 10.sp else 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
        return
    }

    Canvas(modifier = modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val stroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (iconType) {
            "tri" -> {
                val p = Path().apply { moveTo(cx, h * 0.14f); lineTo(w * 0.88f, h * 0.84f); lineTo(w * 0.12f, h * 0.84f); close() }
                drawPath(p, color = Color(0xFF4ADE80), style = stroke)
            }
            "sqr" -> drawRoundRect(Color(0xFFF472B6), Offset(w * 0.16f, h * 0.16f), Size(w * 0.68f, h * 0.68f), CornerRadius(3f, 3f), style = stroke)
            "cir" -> drawCircle(Color(0xFFFB7185), radius = w * 0.36f, style = stroke)
            "crs" -> {
                val c = Color(0xFF60A5FA)
                drawLine(c, Offset(w * 0.2f, h * 0.2f), Offset(w * 0.8f, h * 0.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(c, Offset(w * 0.8f, h * 0.2f), Offset(w * 0.2f, h * 0.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            "up" -> {
                val p = Path().apply { moveTo(cx, h * 0.16f); lineTo(w * 0.84f, h * 0.78f); lineTo(w * 0.16f, h * 0.78f); close() }
                drawPath(p, color = tint)
            }
            "down" -> {
                val p = Path().apply { moveTo(cx, h * 0.84f); lineTo(w * 0.84f, h * 0.22f); lineTo(w * 0.16f, h * 0.22f); close() }
                drawPath(p, color = tint)
            }
            "left" -> {
                val p = Path().apply { moveTo(w * 0.16f, cy); lineTo(w * 0.78f, h * 0.16f); lineTo(w * 0.78f, h * 0.84f); close() }
                drawPath(p, color = tint)
            }
            "right" -> {
                val p = Path().apply { moveTo(w * 0.84f, cy); lineTo(w * 0.22f, h * 0.16f); lineTo(w * 0.22f, h * 0.84f); close() }
                drawPath(p, color = tint)
            }
            "pause" -> {
                drawLine(tint, Offset(w * 0.34f, h * 0.2f), Offset(w * 0.34f, h * 0.8f), strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.66f, h * 0.2f), Offset(w * 0.66f, h * 0.8f), strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round)
            }
            "scope" -> {
                drawCircle(tint, radius = w * 0.32f, style = stroke)
                drawLine(tint, Offset(cx, h * 0.05f), Offset(cx, h * 0.95f), strokeWidth = 1.8.dp.toPx())
                drawLine(tint, Offset(w * 0.05f, cy), Offset(w * 0.95f, cy), strokeWidth = 1.8.dp.toPx())
            }
            "fire" -> {
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.78f); lineTo(w * 0.62f, h * 0.22f)
                    lineTo(w * 0.82f, h * 0.18f); lineTo(w * 0.78f, h * 0.38f)
                    lineTo(w * 0.38f, h * 0.82f); close()
                }
                drawPath(p, color = tint)
            }
            "med" -> {
                drawRoundRect(tint, Offset(w * 0.12f, h * 0.2f), Size(w * 0.76f, h * 0.62f), CornerRadius(4f, 4f), style = stroke)
                drawLine(tint, Offset(cx, h * 0.34f), Offset(cx, h * 0.68f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.34f, cy + h * 0.01f), Offset(w * 0.66f, cy + h * 0.01f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
            }
            "reload" -> {
                drawArc(tint, -60f, 290f, false, Offset(w * 0.16f, h * 0.16f), Size(w * 0.68f, h * 0.68f), style = stroke)
                val arrow = Path().apply { moveTo(w * 0.76f, h * 0.14f); lineTo(w * 0.86f, h * 0.34f); lineTo(w * 0.64f, h * 0.30f); close() }
                drawPath(arrow, color = tint)
            }
            "bag" -> {
                drawRoundRect(tint, Offset(w * 0.22f, h * 0.28f), Size(w * 0.56f, h * 0.58f), CornerRadius(6f, 6f), style = stroke)
                drawArc(tint, 180f, 180f, false, Offset(w * 0.34f, h * 0.14f), Size(w * 0.32f, h * 0.26f), style = stroke)
            }
            "jump" -> {
                val p = Path().apply { moveTo(cx, h * 0.15f); lineTo(w * 0.82f, h * 0.55f); moveTo(cx, h * 0.15f); lineTo(w * 0.18f, h * 0.55f); moveTo(cx, h * 0.15f); lineTo(cx, h * 0.86f) }
                drawPath(p, color = tint, style = stroke)
            }
            "crouch" -> {
                val p = Path().apply { moveTo(w * 0.22f, h * 0.32f); lineTo(cx, h * 0.62f); lineTo(w * 0.78f, h * 0.32f); moveTo(w * 0.22f, h * 0.78f); lineTo(w * 0.78f, h * 0.78f) }
                drawPath(p, color = tint, style = stroke)
            }
            "prone" -> {
                drawLine(tint, Offset(w * 0.14f, h * 0.72f), Offset(w * 0.86f, h * 0.72f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.76f, h * 0.52f))
                drawLine(tint, Offset(w * 0.18f, h * 0.54f), Offset(w * 0.60f, h * 0.54f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
            }
            "sprint" -> {
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.24f); lineTo(w * 0.50f, cy); lineTo(w * 0.22f, h * 0.76f)
                    moveTo(w * 0.52f, h * 0.24f); lineTo(w * 0.80f, cy); lineTo(w * 0.52f, h * 0.76f)
                }
                drawPath(p, color = tint, style = stroke)
            }
            "gloo" -> {
                val p = Path().apply {
                    moveTo(cx, h * 0.14f); lineTo(w * 0.84f, h * 0.30f); lineTo(w * 0.80f, h * 0.66f)
                    lineTo(cx, h * 0.88f); lineTo(w * 0.20f, h * 0.66f); lineTo(w * 0.16f, h * 0.30f); close()
                }
                drawPath(p, color = tint, style = stroke)
            }
            "nade" -> {
                drawCircle(tint, radius = w * 0.28f, center = Offset(cx, h * 0.58f), style = stroke)
                drawLine(tint, Offset(cx, h * 0.30f), Offset(cx, h * 0.16f), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(cx, h * 0.16f), Offset(w * 0.70f, h * 0.22f), strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
            }
            "melee" -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.80f), Offset(w * 0.80f, h * 0.20f), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.28f, h * 0.54f), Offset(w * 0.46f, h * 0.72f), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
            }
            "gas" -> {
                val p = Path().apply { moveTo(w * 0.24f, h * 0.78f); lineTo(cx, h * 0.46f); lineTo(w * 0.76f, h * 0.78f); moveTo(w * 0.24f, h * 0.46f); lineTo(cx, h * 0.16f); lineTo(w * 0.76f, h * 0.46f) }
                drawPath(p, color = tint, style = stroke)
            }
            "brake" -> {
                drawRoundRect(tint, Offset(w * 0.20f, h * 0.20f), Size(w * 0.60f, h * 0.60f), CornerRadius(6f, 6f), style = stroke)
                drawLine(tint, Offset(w * 0.34f, cy), Offset(w * 0.66f, cy), strokeWidth = 3.0.dp.toPx(), cap = StrokeCap.Round)
            }
            "nitro" -> {
                val p = Path().apply { moveTo(w * 0.56f, h * 0.12f); lineTo(w * 0.24f, h * 0.54f); lineTo(w * 0.52f, h * 0.54f); lineTo(w * 0.44f, h * 0.88f); lineTo(w * 0.76f, h * 0.44f); lineTo(w * 0.48f, h * 0.44f); close() }
                drawPath(p, color = tint)
            }
            "drift" -> {
                drawArc(tint, 180f, 180f, false, Offset(w * 0.18f, h * 0.22f), Size(w * 0.64f, h * 0.56f), style = stroke)
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.18f, h * 0.82f), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.82f, h * 0.50f), Offset(w * 0.82f, h * 0.82f), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
            }
            "horn" -> {
                val p = Path().apply { moveTo(w * 0.18f, h * 0.42f); lineTo(w * 0.44f, h * 0.42f); lineTo(w * 0.76f, h * 0.22f); lineTo(w * 0.76f, h * 0.78f); lineTo(w * 0.44f, h * 0.58f); lineTo(w * 0.18f, h * 0.58f); close() }
                drawPath(p, color = tint, style = stroke)
            }
            "cam" -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.28f), Size(w * 0.72f, h * 0.50f), CornerRadius(5f, 5f), style = stroke)
                drawCircle(tint, radius = w * 0.14f, center = Offset(cx, h * 0.53f), style = stroke)
            }
        }
    }
}
