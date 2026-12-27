package com.aeropad.controller

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class CampusPalette(
    val backdrop: Color,
    val cardTop: Color,
    val cardBottom: Color,
    val elevated: Color,
    val border: Color,
    val indigo: Color,
    val indigoLight: Color,
    val emerald: Color,
    val emeraldBg: Color,
    val amber: Color,
    val amberBg: Color,
    val rose: Color,
    val textMain: Color,
    val textSub: Color
)

object CampusGlassTheme {
    private const val PREF_NAME = "aeropad_campus_ui"
    var isLightGlass by mutableStateOf(false)
        private set

    val dark = CampusPalette(
        backdrop = Color(0xE60B1120),
        cardTop = Color(0xE018233C),
        cardBottom = Color(0xD8111A2E),
        elevated = Color(0xFF1D2942),
        border = Color(0xFF33476E),
        indigo = Color(0xFF4F46E5),
        indigoLight = Color(0xFF818CF8),
        emerald = Color(0xFF10B981),
        emeraldBg = Color(0xFF063B2D),
        amber = Color(0xFFF59E0B),
        amberBg = Color(0xFF3A2509),
        rose = Color(0xFFEF4444),
        textMain = Color(0xFFF8FAFC),
        textSub = Color(0xFF94A3B8)
    )

    val light = CampusPalette(
        backdrop = Color(0xE8EEF2FF),
        cardTop = Color(0xF5FFFFFF),
        cardBottom = Color(0xECF1F5F9),
        elevated = Color(0xFFE2E8F0),
        border = Color(0xFFCBD5E1),
        indigo = Color(0xFF4F46E5),
        indigoLight = Color(0xFF4338CA),
        emerald = Color(0xFF059669),
        emeraldBg = Color(0xFFD1FAE5),
        amber = Color(0xFFD97706),
        amberBg = Color(0xFFFEF3C7),
        rose = Color(0xFFDC2626),
        textMain = Color(0xFF0F172A),
        textSub = Color(0xFF475569)
    )

    val current: CampusPalette
        get() = if (isLightGlass) light else dark

    fun load(context: Context) {
        isLightGlass = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean("light_glass", false)
    }

    fun toggle(context: Context) {
        isLightGlass = !isLightGlass
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("light_glass", isLightGlass)
            .apply()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 18.dp,
    borderColor: Color = CampusGlassTheme.current.border,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val pal = CampusGlassTheme.current
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(pal.cardTop, pal.cardBottom)))
            .border(1.dp, borderColor, shape)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun GlassPill(
    text: String,
    bg: Color,
    fg: Color,
    border: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(50)
    val baseMod = modifier
        .clip(shape)
        .background(bg)
        .border(1.dp, border, shape)
        .let { if (onClick != null) it.clickable { onClick() } else it }
        .padding(horizontal = 12.dp, vertical = 6.dp)
    Box(modifier = baseMod, contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun GlassStepperSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onChange: (Float) -> Unit
) {
    val pal = CampusGlassTheme.current
    val safeVal = value.coerceIn(range.start, range.endInclusive)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = pal.textMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(pal.elevated)
                        .border(1.dp, pal.border, CircleShape)
                        .clickable { onChange((safeVal - step).coerceIn(range.start, range.endInclusive)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("−", color = pal.indigoLight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(valueText, color = pal.indigoLight, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(pal.elevated)
                        .border(1.dp, pal.border, CircleShape)
                        .clickable { onChange((safeVal + step).coerceIn(range.start, range.endInclusive)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("+", color = pal.indigoLight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Slider(
            value = safeVal,
            onValueChange = { onChange(it.coerceIn(range.start, range.endInclusive)) },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = pal.indigoLight,
                activeTrackColor = pal.indigo,
                inactiveTrackColor = pal.elevated
            ),
            modifier = Modifier.height(26.dp)
        )
    }
}

@Composable
fun GlassSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val pal = CampusGlassTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(pal.elevated)
            .border(1.dp, pal.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = pal.textMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = pal.emerald,
                uncheckedThumbColor = pal.textSub,
                uncheckedTrackColor = pal.cardBottom
            ),
            modifier = Modifier.height(26.dp)
        )
    }
}
