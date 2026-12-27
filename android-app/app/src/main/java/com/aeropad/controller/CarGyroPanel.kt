package com.aeropad.controller

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CarGyroDialog(
    context: Context,
    onDismiss: () -> Unit
) {
    var liveAngle by remember { mutableStateOf(0f) }
    var liveOut by remember { mutableStateOf(0f) }
    var liveLeft by remember { mutableStateOf(false) }
    var liveRight by remember { mutableStateOf(false) }

    var maxLock by remember { mutableStateOf(CarGyroEngine.maxLockDeg.coerceIn(15f, 90f)) }
    var deadzone by remember { mutableStateOf(CarGyroEngine.deadzoneDeg.coerceIn(0.5f, 5.0f)) }
    var curve by remember { mutableStateOf(CarGyroEngine.curveExp.coerceIn(1.0f, 2.5f)) }
    var leadMs by remember { mutableStateOf(CarGyroEngine.leadMs.coerceIn(0f, 60f)) }
    var invert by remember { mutableStateOf(CarGyroEngine.invertAxis) }
    var unlimitedHold by remember { mutableStateOf(CarGyroEngine.maxHoldMs == 0L) }
    var presetName by remember { mutableStateOf(CarGyroEngine.activePreset) }

    DisposableEffect(Unit) {
        CampusGlassTheme.load(context)
        CarGyroEngine.loadPrefs(context)
        maxLock = CarGyroEngine.maxLockDeg.coerceIn(15f, 90f)
        deadzone = CarGyroEngine.deadzoneDeg.coerceIn(0.5f, 5.0f)
        curve = CarGyroEngine.curveExp.coerceIn(1.0f, 2.5f)
        leadMs = CarGyroEngine.leadMs.coerceIn(0f, 60f)
        invert = CarGyroEngine.invertAxis
        unlimitedHold = CarGyroEngine.maxHoldMs == 0L
        presetName = CarGyroEngine.activePreset
        CarGyroEngine.startPreview(context)
        onDispose { CarGyroEngine.stopPreview() }
    }

    LaunchedEffect(Unit) {
        while (true) {
            liveAngle = CarGyroEngine.filteredAngleDeg
            liveOut = CarGyroEngine.steerOutput
            liveLeft = CarGyroEngine.leftKeyActive
            liveRight = CarGyroEngine.rightKeyActive
            delay(33L)
        }
    }

    val pal = CampusGlassTheme.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 375.dp),
            radius = 22.dp,
            borderColor = pal.indigoLight.copy(alpha = 0.55f),
            contentPadding = PaddingValues(14.dp)
        ) {
            // Top Frosted Header Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(pal.indigo, pal.indigoLight))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⚡", fontSize = 15.sp, color = Color.White)
                    }
                    Column {
                        Text(
                            "AEROPAD · CAR GYRO STUDIO",
                            color = pal.textMain,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            "1:1 Quaternion Steering Sync • Frosted Glass UI",
                            color = pal.textSub,
                            fontSize = 10.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassPill(
                        text = if (CampusGlassTheme.isLightGlass) "☀ LIGHT GLASS" else "🌙 DARK GLASS",
                        bg = pal.elevated,
                        fg = pal.textMain,
                        border = pal.border,
                        onClick = { CampusGlassTheme.toggle(context) }
                    )
                    GlassPill(
                        text = "● $presetName",
                        bg = pal.emeraldBg,
                        fg = pal.emerald,
                        border = pal.emerald
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(pal.elevated)
                            .border(1.dp, pal.border, CircleShape)
                            .clickable { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✕", color = pal.textMain, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Two-Column CampusBites Modular Dashboard Grid
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // LEFT CARD: Semicircular Live Telemetry Gauge + Calibrate + Presets
                GlassCard(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    radius = 16.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "STEERING TELEMETRY",
                            color = pal.textSub,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        GlassPill(
                            text = if (abs(liveOut) > 0.01f) "● TURNING" else "● CENTERED",
                            bg = pal.emeraldBg,
                            fg = pal.emerald,
                            border = pal.emerald
                        )
                    }

                    // Semicircular Arc Telemetry Gauge
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeW = 12.dp.toPx()
                            val dia = minOf(size.width * 0.78f, size.height * 1.65f)
                            val topLeft = Offset((size.width - dia) / 2f, size.height - dia / 2f - 6.dp.toPx())
                            val arcSize = Size(dia, dia)

                            // Track arc
                            drawArc(
                                color = pal.elevated,
                                startAngle = 180f,
                                sweepAngle = 180f,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )

                            // Active sweep from center (-90°) left or right
                            val sweep = (liveOut * 90f).coerceIn(-90f, 90f)
                            if (abs(sweep) > 1f) {
                                drawArc(
                                    brush = Brush.horizontalGradient(
                                        listOf(Color(0xFF38BDF8), pal.indigo, pal.amber)
                                    ),
                                    startAngle = -90f,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                                )
                            }

                            // Center 0° notch
                            val cx = size.width / 2f
                            val cy = topLeft.y
                            drawLine(
                                color = pal.textMain,
                                start = Offset(cx, cy - 6.dp.toPx()),
                                end = Offset(cx, cy + 8.dp.toPx()),
                                strokeWidth = 2.5.dp.toPx()
                            )

                            // Tick markers at -60, -30, +30, +60
                            val rOuter = dia / 2f + 8.dp.toPx()
                            val rInner = dia / 2f + 2.dp.toPx()
                            val centerPt = Offset(size.width / 2f, topLeft.y + dia / 2f)
                            listOf(-60.0, -30.0, 30.0, 60.0).forEach { deg ->
                                val rad = Math.toRadians(deg - 90.0)
                                drawLine(
                                    color = pal.textSub.copy(alpha = 0.6f),
                                    start = Offset(
                                        centerPt.x + (cos(rad) * rInner).toFloat(),
                                        centerPt.y + (sin(rad) * rInner).toFloat()
                                    ),
                                    end = Offset(
                                        centerPt.x + (cos(rad) * rOuter).toFloat(),
                                        centerPt.y + (sin(rad) * rOuter).toFloat()
                                    ),
                                    strokeWidth = 1.5.dp.toPx()
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(bottom = 10.dp)
                        ) {
                            val dirLabel = when {
                                liveOut < -0.01f -> "LEFT ${(abs(liveOut) * 100).roundToInt()}%"
                                liveOut > 0.01f -> "RIGHT ${(abs(liveOut) * 100).roundToInt()}%"
                                else -> "CENTER"
                            }
                            Text(
                                "${"%+.1f".format(liveAngle)}°",
                                color = pal.textMain,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                dirLabel,
                                color = if (abs(liveOut) > 0.01f) pal.indigoLight else pal.textSub,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        GlassPill(
                            text = "◀ A",
                            bg = if (liveLeft) pal.indigo else pal.elevated,
                            fg = if (liveLeft) Color.White else pal.textSub,
                            border = if (liveLeft) pal.indigoLight else pal.border
                        )
                        GlassPill(
                            text = "D ▶",
                            bg = if (liveRight) pal.emerald else pal.elevated,
                            fg = if (liveRight) Color.White else pal.textSub,
                            border = if (liveRight) pal.emerald else pal.border
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Amber Calibrate CTA
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassPill(
                            text = "🎯 CALIBRATE 0° (NOW)",
                            bg = pal.amberBg,
                            fg = pal.amber,
                            border = pal.amber,
                            modifier = Modifier.weight(1f),
                            onClick = { CarGyroEngine.calibrateCenter(context) }
                        )
                        GlassPill(
                            text = "RESET",
                            bg = pal.elevated,
                            fg = pal.textSub,
                            border = pal.border,
                            onClick = { CarGyroEngine.resetCenter(context) }
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        "DRIVING PRESETS",
                        color = pal.textSub,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CarGyroEngine.Preset.values().forEach { p ->
                            val selected = presetName == p.label
                            GlassPill(
                                text = p.label,
                                bg = if (selected) pal.indigo else pal.elevated,
                                fg = if (selected) Color.White else pal.textSub,
                                border = if (selected) pal.indigoLight else pal.border,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    CarGyroEngine.applyPreset(context, p)
                                    maxLock = p.maxLockDeg.coerceIn(15f, 90f)
                                    deadzone = p.deadzoneDeg.coerceIn(0.5f, 5.0f)
                                    curve = p.curveExp.coerceIn(1.0f, 2.5f)
                                    leadMs = p.leadMs.coerceIn(0f, 60f)
                                    unlimitedHold = p.maxHoldMs == 0L
                                    presetName = p.label
                                }
                            )
                        }
                    }
                }

                // RIGHT CARD: Stepper Sliders + Emerald Toggles + Primary Indigo Save CTA
                GlassCard(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    radius = 16.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Text(
                        "MOTION & STEERING CONFIG",
                        color = pal.textSub,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    GlassStepperSlider(
                        label = "Full Lock Tilt Angle",
                        valueText = "${maxLock.roundToInt()}°",
                        value = maxLock,
                        range = 15f..90f,
                        step = 1f
                    ) {
                        maxLock = it
                        CarGyroEngine.maxLockDeg = it
                        presetName = "CUSTOM"
                        CarGyroEngine.activePreset = presetName
                        CarGyroEngine.savePrefs(context)
                    }

                    GlassStepperSlider(
                        label = "Center Deadzone",
                        valueText = "${"%.1f".format(deadzone)}°",
                        value = deadzone,
                        range = 0.5f..5.0f,
                        step = 0.1f
                    ) {
                        deadzone = it
                        CarGyroEngine.deadzoneDeg = it
                        presetName = "CUSTOM"
                        CarGyroEngine.activePreset = presetName
                        CarGyroEngine.savePrefs(context)
                    }

                    GlassStepperSlider(
                        label = "Steering Curve",
                        valueText = "${"%.2f".format(curve)}x",
                        value = curve,
                        range = 1.0f..2.5f,
                        step = 0.05f
                    ) {
                        curve = it
                        CarGyroEngine.curveExp = it
                        presetName = "CUSTOM"
                        CarGyroEngine.activePreset = presetName
                        CarGyroEngine.savePrefs(context)
                    }

                    GlassStepperSlider(
                        label = "Counter-Steer Lead",
                        valueText = "${leadMs.roundToInt()} ms",
                        value = leadMs,
                        range = 0f..60f,
                        step = 5f
                    ) {
                        leadMs = it
                        CarGyroEngine.leadMs = it
                        presetName = "CUSTOM"
                        CarGyroEngine.activePreset = presetName
                        CarGyroEngine.savePrefs(context)
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    GlassSwitchRow(
                        label = "Invert Steering Axis",
                        checked = invert,
                        onCheckedChange = {
                            invert = it
                            CarGyroEngine.invertAxis = it
                            CarGyroEngine.savePrefs(context)
                        }
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    GlassSwitchRow(
                        label = "Continuous Corner Hold (∞)",
                        checked = unlimitedHold,
                        onCheckedChange = {
                            unlimitedHold = it
                            CarGyroEngine.maxHoldMs = if (it) 0L else 1500L
                            CarGyroEngine.savePrefs(context)
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(pal.indigo, pal.indigoLight)))
                            .border(1.dp, pal.indigoLight, RoundedCornerShape(50))
                            .clickable { onDismiss() }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "✓ DONE & SAVE",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}
