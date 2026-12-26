package com.aeropad.controller

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CarGyroDialog(
    context: Context,
    onDismiss: () -> Unit
) {
    var liveAngle by remember { mutableStateOf(0f) }
    var liveOut by remember { mutableStateOf(0f) }
    var liveLeft by remember { mutableStateOf(false) }
    var liveRight by remember { mutableStateOf(false) }

    var maxLock by remember { mutableStateOf(CarGyroEngine.maxLockDeg) }
    var deadzone by remember { mutableStateOf(CarGyroEngine.deadzoneDeg) }
    var curve by remember { mutableStateOf(CarGyroEngine.curveExp) }
    var leadMs by remember { mutableStateOf(CarGyroEngine.leadMs) }
    var minFloor by remember { mutableStateOf(CarGyroEngine.minFloor) }
    var invert by remember { mutableStateOf(CarGyroEngine.invertAxis) }
    var maxHoldMs by remember { mutableStateOf(CarGyroEngine.maxHoldMs) }
    var zeroOffset by remember { mutableStateOf(CarGyroEngine.zeroOffsetDeg) }
    var presetName by remember { mutableStateOf(CarGyroEngine.activePreset) }

    DisposableEffect(Unit) {
        CarGyroEngine.loadPrefs(context)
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

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF070B14),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFE2E8F0),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "🚗 CAR GYRO STUDIO",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        color = Color(0xFF38BDF8)
                    )
                    Text(
                        "Asphalt 6-DoF Fusion • Zero-Jump Progressive Curve",
                        fontSize = 10.sp,
                        color = Color(0xFF94A3B8)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF064E3B))
                        .border(1.dp, Color(0xFF10B981), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(presetName, color = Color(0xFF34D399), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 330.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF111827))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (liveLeft) Color(0xFF0284C7) else Color(0xFF1E293B))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text("◀ A", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        val dirTxt = when {
                            liveOut < -0.01f -> "LEFT ${(abs(liveOut) * 100).roundToInt()}%"
                            liveOut > 0.01f -> "RIGHT ${(abs(liveOut) * 100).roundToInt()}%"
                            else -> "CENTER (0%)"
                        }
                        Text(
                            "${"%.1f".format(liveAngle)}°  •  $dirTxt",
                            color = if (abs(liveOut) > 0.01f) Color(0xFF38BDF8) else Color(0xFF94A3B8),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (liveRight) Color(0xFF16A34A) else Color(0xFF1E293B))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text("D ▶", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0xFF070B14))
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(7.dp)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            val leftFrac = if (liveOut < 0f) abs(liveOut).coerceIn(0f, 1f) else 0f
                            if (leftFrac > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(leftFrac)
                                        .fillMaxHeight()
                                        .background(Color(0xFF38BDF8))
                                )
                            }
                        }
                        Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(Color.White))
                        Box(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            val rightFrac = if (liveOut > 0f) abs(liveOut).coerceIn(0f, 1f) else 0f
                            if (rightFrac > 0.01f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(rightFrac)
                                        .fillMaxHeight()
                                        .background(Color(0xFF22C55E))
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            modifier = Modifier.weight(1f).height(34.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            onClick = {
                                CarGyroEngine.calibrateCenter(context)
                                zeroOffset = CarGyroEngine.zeroOffsetDeg
                            }
                        ) {
                            Text("🎯 CALIBRATE 0° (NOW)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            modifier = Modifier.height(34.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            onClick = {
                                CarGyroEngine.resetCenter(context)
                                zeroOffset = 0f
                            }
                        ) {
                            Text("Reset (${"%.1f".format(zeroOffset)}°)", fontSize = 10.sp, color = Color(0xFF94A3B8))
                        }
                    }
                }

                Text("QUICK RACING PRESETS", color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CarGyroEngine.Preset.values().forEach { p ->
                        val selected = presetName == p.label
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) Color(0xFF0C4A6E) else Color(0xFF111827))
                                .border(1.dp, if (selected) Color(0xFF38BDF8) else Color(0xFF1E293B), RoundedCornerShape(8.dp))
                                .clickable {
                                    CarGyroEngine.applyPreset(context, p)
                                    maxLock = p.maxLockDeg
                                    deadzone = p.deadzoneDeg
                                    curve = p.curveExp
                                    leadMs = p.leadMs
                                    minFloor = p.minFloor
                                    maxHoldMs = p.maxHoldMs
                                    presetName = p.label
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                p.label,
                                color = if (selected) Color(0xFF38BDF8) else Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                GyroSliderRow(
                    label = "Full Lock Tilt Angle",
                    valueText = "${maxLock.roundToInt()}°",
                    value = maxLock,
                    range = 15f..45f
                ) {
                    maxLock = it
                    CarGyroEngine.maxLockDeg = it
                    presetName = "CUSTOM"
                    CarGyroEngine.activePreset = presetName
                    CarGyroEngine.savePrefs(context)
                }

                GyroSliderRow(
                    label = "Center Deadzone",
                    valueText = "${"%.1f".format(deadzone)}°",
                    value = deadzone,
                    range = 0.5f..5.0f
                ) {
                    deadzone = it
                    CarGyroEngine.deadzoneDeg = it
                    presetName = "CUSTOM"
                    CarGyroEngine.activePreset = presetName
                    CarGyroEngine.savePrefs(context)
                }

                GyroSliderRow(
                    label = "Asphalt Smooth Curve",
                    valueText = "${"%.2f".format(curve)}x",
                    value = curve,
                    range = 1.0f..2.5f
                ) {
                    curve = it
                    CarGyroEngine.curveExp = it
                    presetName = "CUSTOM"
                    CarGyroEngine.activePreset = presetName
                    CarGyroEngine.savePrefs(context)
                }

                GyroSliderRow(
                    label = "Counter-Steer Gyro Lead",
                    valueText = "${leadMs.roundToInt()} ms",
                    value = leadMs,
                    range = 0f..65f
                ) {
                    leadMs = it
                    CarGyroEngine.leadMs = it
                    presetName = "CUSTOM"
                    CarGyroEngine.activePreset = presetName
                    CarGyroEngine.savePrefs(context)
                }

                GyroSliderRow(
                    label = "Low-Angle Response Floor",
                    valueText = "${(minFloor * 100).roundToInt()}%",
                    value = minFloor,
                    range = 0.0f..0.35f
                ) {
                    minFloor = it
                    CarGyroEngine.minFloor = it
                    presetName = "CUSTOM"
                    CarGyroEngine.activePreset = presetName
                    CarGyroEngine.savePrefs(context)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val holdOptions = listOf(0L, 500L, 1000L, 2000L, 3000L)
                    val holdTxt = if (maxHoldMs == 0L) "HOLD: ASPHALT (∞)" else "HOLD: ${maxHoldMs / 1000f}s"
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (maxHoldMs == 0L) Color(0xFF064E3B) else Color(0xFF1E293B))
                            .border(1.dp, if (maxHoldMs == 0L) Color(0xFF10B981) else Color(0xFF475569), RoundedCornerShape(8.dp))
                            .clickable {
                                val next = holdOptions[(holdOptions.indexOf(maxHoldMs) + 1) % holdOptions.size]
                                maxHoldMs = next
                                CarGyroEngine.maxHoldMs = next
                                CarGyroEngine.savePrefs(context)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(holdTxt, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (invert) Color(0xFF7C2D12) else Color(0xFF1E293B))
                            .border(1.dp, if (invert) Color(0xFFF97316) else Color(0xFF475569), RoundedCornerShape(8.dp))
                            .clickable {
                                invert = !invert
                                CarGyroEngine.invertAxis = invert
                                CarGyroEngine.savePrefs(context)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (invert) "INVERT: ON" else "INVERT: OFF",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                onClick = onDismiss
            ) {
                Text("Done & Save", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun GyroSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = Color(0xFFCBD5E1), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = Color(0xFF38BDF8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color(0xFF38BDF8),
                activeTrackColor = Color(0xFF0284C7),
                inactiveTrackColor = Color(0xFF1E293B)
            ),
            modifier = Modifier.height(26.dp)
        )
    }
}
