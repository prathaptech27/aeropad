package com.aeropad.controller

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private val udpSender = UdpSender()
    private lateinit var gyroController: GyroController
    private val gyroRollState = mutableStateOf(0f)
    @Volatile private var touchSteeringActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        gyroController = GyroController(this) { rawRoll ->
            if (!touchSteeringActive) {
                udpSender.gyroRoll = rawRoll
                gyroRollState.value = rawRoll / 32767f
            }
        }

        setContent {
            var autoRotate by remember { mutableStateOf(true) }
            MaterialTheme(colorScheme = darkColorScheme()) {
                AeroPadApp(
                    autoRotate = autoRotate,
                    onToggleRotate = {
                        autoRotate = !autoRotate
                        requestedOrientation = if (autoRotate) {
                            ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_LOCKED
                        }
                    },
                    defaultIp = "10.169.44.142",
                    gyroRoll = gyroRollState.value,
                    onSteerSensitivityChanged = { sens -> gyroController.sensitivity = sens },
                    onStartStreaming = { ip ->
                        gyroController.start()
                        udpSender.start(ip)
                    },
                    onDisconnect = {
                        udpSender.stop()
                        gyroController.stop()
                    },
                    onSyncProfile = { ip, profile ->
                        ProfileSync.sendAsync(ip, profile)
                        ProfileSync.pushToLibraryAsync(ip, profile)
                    },
                    onRecenter = { gyroController.recenter() },
                    onTouchSteer = { touching, value ->
                        touchSteeringActive = touching
                        val roll = if (touching) {
                            (value * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
                        } else {
                            0
                        }
                        udpSender.gyroRoll = roll
                        gyroRollState.value = roll / 32767f
                    },
                    onButtonChange = { bit, pressed -> udpSender.setButton(bit, pressed) },
                    onLeftStick = { x, y ->
                        udpSender.lx = (x * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
                        udpSender.ly = (y * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
                    },
                    onRightStick = { x, y ->
                        udpSender.rx = (x * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
                        udpSender.ry = (y * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ProfileSync.stopPollingPc()
        udpSender.stop()
        gyroController.stop()
    }
}

fun formatKeyShort(code: String): String = when (code) {
    "ShiftLeft" -> "SHIFT"
    "CtrlLeft" -> "CTRL"
    "AltLeft" -> "ALT"
    "Escape" -> "ESC"
    "Backspace" -> "BKSP"
    "Enter" -> "ENT"
    "Space" -> "SPC"
    "ArrowUp" -> "↑"
    "ArrowDown" -> "↓"
    "ArrowLeft" -> "←"
    "ArrowRight" -> "→"
    "MouseLeft" -> "L-CLK"
    "MouseRight" -> "R-CLK"
    "MouseMiddle" -> "M-CLK"
    else -> code.removePrefix("Key").removePrefix("Digit").uppercase()
}

fun formatComboLabel(combo: String): String =
    combo.split("+").filter { it.isNotBlank() }.joinToString("+") { formatKeyShort(it) }

fun nextStickMode(current: String): Pair<Boolean, String> = when (current) {
    "wasd" -> true to "mouse"
    "mouse" -> true to "arrows"
    "arrows" -> false to "off"
    else -> true to "wasd"
}

fun nextButtonShape(current: String): String = when (current) {
    "circle" -> "pill"
    "pill" -> "rect"
    else -> "circle"
}

@Composable
fun AeroPadApp(
    autoRotate: Boolean,
    onToggleRotate: () -> Unit,
    defaultIp: String,
    gyroRoll: Float,
    onSteerSensitivityChanged: (Float) -> Unit,
    onStartStreaming: (String) -> Unit,
    onDisconnect: () -> Unit,
    onSyncProfile: (String, GameProfile) -> Unit,
    onRecenter: () -> Unit,
    onTouchSteer: (Boolean, Float) -> Unit,
    onButtonChange: (Int, Boolean) -> Unit,
    onLeftStick: (Float, Float) -> Unit,
    onRightStick: (Float, Float) -> Unit
) {
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(ProfileStore.load(context)) }
    var activeIndex by remember { mutableIntStateOf(0) }
    val activeProfile = profiles.getOrElse(activeIndex) { profiles.first() }
    val latestProfile by rememberUpdatedState(activeProfile)
    val latestProfiles by rememberUpdatedState(profiles)

    var ipText by remember { mutableStateOf(defaultIp) }
    var connected by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var connError by remember { mutableStateOf<String?>(null) }
    var showMenu by remember { mutableStateOf(true) }
    var editMode by remember { mutableStateOf(false) }
    var editBarBottom by remember { mutableStateOf(false) }
    var selectedItemId by remember { mutableStateOf<String?>(null) }
    var editingBtn by remember { mutableStateOf<ControlButton?>(null) }
    var showSensPanel by remember { mutableStateOf(false) }
    var showNewProfileDialog by remember { mutableStateOf(false) }
    var newProfileName by remember { mutableStateOf("") }

    var pendingUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
    var updateStatus by remember { mutableStateOf("LATEST v${AppUpdater.currentVersion(context)}") }
    var checkingUpdate by remember { mutableStateOf(false) }
    var dismissedUpdate by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf<Int?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    val updateScope = rememberCoroutineScope()

    LaunchedEffect(activeProfile.motion.sensitivity) {
        onSteerSensitivityChanged(activeProfile.motion.sensitivity)
    }

    fun checkUpdatesNow(reopenDialog: Boolean = false) {
        if (checkingUpdate) return
        checkingUpdate = true
        updateStatus = "CHECKING..."
        updateScope.launch {
            when (val res = AppUpdater.checkForUpdateDetailed(context)) {
                is UpdateCheckResult.Available -> {
                    pendingUpdate = res.release
                    updateStatus = "UPD v${res.release.version}"
                    if (reopenDialog) dismissedUpdate = false
                }
                is UpdateCheckResult.UpToDate -> {
                    pendingUpdate = null
                    updateStatus = "LATEST v${res.currentVersion}"
                }
                is UpdateCheckResult.Error -> {
                    updateStatus = "RETRY UPD"
                }
            }
            checkingUpdate = false
        }
    }

    LaunchedEffect(Unit) { checkUpdatesNow(reopenDialog = true) }

    fun updateActiveProfile(pushToPc: Boolean = true, transform: (GameProfile) -> GameProfile) {
        val current = latestProfiles.toMutableList()
        val idx = activeIndex.coerceIn(0, current.lastIndex)
        val updated = transform(current[idx]).copy(updatedAt = System.currentTimeMillis())
        current[idx] = updated
        profiles = current
        ProfileStore.save(context, current)
        if (connected && pushToPc) {
            onSyncProfile(ipText.trim(), updated)
        }
    }

    fun attemptConnect(targetIp: String = ipText) {
        val cleanIp = targetIp.trim()
        if (cleanIp.isEmpty() || connecting) return
        connecting = true
        connError = null
        ProfileSync.sendAsync(cleanIp, latestProfile) { ok ->
            connecting = false
            if (ok) {
                onStartStreaming(cleanIp)
                connected = true
                showMenu = false
            } else {
                connected = false
                connError = "PC OFFLINE OR RECEIVER STOPPED"
            }
        }
    }

    fun runScan() {
        if (scanning || connected || connecting) return
        scanning = true
        DiscoveryClient.scanAsync { discoveredIp ->
            if (!discoveredIp.isNullOrBlank()) {
                ipText = discoveredIp
                connError = null
            }
            scanning = false
        }
    }

    fun scanQrAndConnect() {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        val scanner = GmsBarcodeScanning.getClient(context, options)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue?.removePrefix("aeropad://")?.trim()
                if (!raw.isNullOrBlank()) {
                    ipText = raw
                    attemptConnect(raw)
                }
            }
    }

    // Two-way full profile library merge on port 55128 (never interrupts gameplay or overwrites newer mobile edits)
    LaunchedEffect(connected, ipText) {
        if (connected) {
            while (connected) {
                if (!editMode) {
                    withContext(Dispatchers.IO) {
                        try {
                            Socket().use { sock ->
                                sock.connect(InetSocketAddress(ipText.trim(), 55128), 1200)
                                val raw = sock.getInputStream().bufferedReader().readText()
                                if (raw.startsWith("[")) {
                                    val arr = JSONArray(raw)
                                    val pcList = mutableListOf<GameProfile>()
                                    for (i in 0 until arr.length()) {
                                        pcList.add(GameProfile.fromJsonObject(arr.getJSONObject(i)))
                                    }
                                    if (pcList.isNotEmpty()) {
                                        withContext(Dispatchers.Main) {
                                            val localMap = latestProfiles.associateBy { it.id }.toMutableMap()
                                            val merged = mutableListOf<GameProfile>()
                                            for (pcProf in pcList) {
                                                val local = localMap.remove(pcProf.id)
                                                if (local == null) {
                                                    merged.add(pcProf)
                                                } else if (local.updatedAt > pcProf.updatedAt) {
                                                    merged.add(local)
                                                    ProfileSync.pushToLibraryAsync(ipText.trim(), local)
                                                } else {
                                                    merged.add(pcProf)
                                                }
                                            }
                                            // Keep & push any profiles created offline on mobile
                                            for (extra in localMap.values) {
                                                merged.add(extra)
                                                if (extra.updatedAt > 0L) {
                                                    ProfileSync.pushToLibraryAsync(ipText.trim(), extra)
                                                }
                                            }
                                            val curId = latestProfile.id
                                            val nextIdx = merged.indexOfFirst { it.id == curId }.takeIf { it >= 0 } ?: 0
                                            profiles = merged
                                            activeIndex = nextIdx
                                            ProfileStore.save(context, merged)
                                        }
                                    }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }
                delay(4000)
            }
        }
    }

    // Live PC profile push sync (locked session — manual disconnect only)
    DisposableEffect(connected, ipText) {
        if (connected) {
            ProfileSync.startPollingPc(
                host = ipText.trim(),
                onProfileReceived = { incoming ->
                    val next = latestProfiles.toMutableList()
                    val idx = next.indexOfFirst {
                        it.id == incoming.id || it.name.equals(incoming.name, ignoreCase = true)
                    }
                    if (idx >= 0) {
                        next[idx] = incoming
                        activeIndex = idx
                    } else {
                        next.add(incoming)
                        activeIndex = next.lastIndex
                    }
                    profiles = next
                    ProfileStore.save(context, next)
                },
                onDisconnected = {}
            )
        } else {
            ProfileSync.stopPollingPc()
        }
        onDispose { ProfileSync.stopPollingPc() }
    }

    LaunchedEffect(Unit) { runScan() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0E1729), Color(0xFF060911), Color(0xFF020408))
                )
            )
    ) {
        // Subtle precision telemetry background grid
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 48.dp.toPx()
            val lineColor = Color.White.copy(alpha = 0.028f)
            var x = step
            while (x < size.width) {
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
            }
            var y = step
            while (y < size.height) {
                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
            }
        }

        // Subtle center brand & telemetry watermark
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "AEROPAD",
                color = Color.White.copy(alpha = 0.12f),
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 6.sp
            )
            Text(
                text = when {
                    connected -> "● LIVE · ${activeProfile.name.uppercase()}"
                    connecting -> "◌ HANDSHAKE IN PROGRESS..."
                    connError != null -> "✕ $connError"
                    else -> "○ READY · TAP MENU TO CONNECT"
                },
                color = when {
                    connected -> Color(0xFF22C55E).copy(alpha = 0.75f)
                    connecting -> Color(0xFFF59E0B)
                    connError != null -> Color(0xFFEF4444)
                    else -> Color(0xFF64748B)
                },
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp
            )
        }

        // Main interactive gamepad canvas
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val areaW = constraints.maxWidth.toFloat()
            val areaH = constraints.maxHeight.toFloat()

            if (activeProfile.motion.enabled) {
                OledSteeringWheel(
                    motion = activeProfile.motion,
                    areaW = areaW,
                    areaH = areaH,
                    maxWidthDp = maxWidth,
                    editMode = editMode,
                    selected = editMode && selectedItemId == "wheel",
                    gyroRoll = gyroRoll,
                    onRecenter = onRecenter,
                    onTouchSteer = onTouchSteer,
                    onDragPosition = { nx, ny ->
                        updateActiveProfile(pushToPc = false) { prof ->
                            prof.copy(motion = prof.motion.copy(wheelX = nx, wheelY = ny))
                        }
                    },
                    onSelectInEdit = { selectedItemId = "wheel" }
                )
            }

            if (activeProfile.leftStick.enabled) {
                OledThumbstick(
                    label = if (editMode) "L:${activeProfile.leftStick.mode.uppercase()}" else activeProfile.leftStick.mode.uppercase(),
                    stick = activeProfile.leftStick,
                    areaW = areaW,
                    areaH = areaH,
                    maxWidthDp = maxWidth,
                    editMode = editMode,
                    accentColor = Color(0xFF38BDF8),
                    onMoveAxis = onLeftStick,
                    onDragPosition = { nx, ny ->
                        val prof = latestProfile
                        updateActiveProfile(pushToPc = false) { it.copy(leftStick = prof.leftStick.copy(x = nx, y = ny)) }
                    }
                )
            }

            if (activeProfile.rightStick.enabled) {
                OledThumbstick(
                    label = if (editMode) "R:${activeProfile.rightStick.mode.uppercase()}" else activeProfile.rightStick.mode.uppercase(),
                    stick = activeProfile.rightStick,
                    areaW = areaW,
                    areaH = areaH,
                    maxWidthDp = maxWidth,
                    editMode = editMode,
                    accentColor = Color(0xFFA855F7),
                    onMoveAxis = onRightStick,
                    onDragPosition = { nx, ny ->
                        val prof = latestProfile
                        updateActiveProfile(pushToPc = false) { it.copy(rightStick = prof.rightStick.copy(x = nx, y = ny)) }
                    }
                )
            }

            activeProfile.controls.forEach { btn ->
                PremiumControlKeycap(
                    btn = btn,
                    areaW = areaW,
                    areaH = areaH,
                    maxWidthDp = maxWidth,
                    maxHeightDp = maxHeight,
                    editMode = editMode,
                    selected = editMode && selectedItemId == btn.id,
                    onPressChange = { pressed -> onButtonChange(btn.bitIndex, pressed) },
                    onDrag = { nx, ny ->
                        updateActiveProfile(pushToPc = false) { prof ->
                            prof.copy(controls = prof.controls.map {
                                if (it.id == btn.id) it.copy(x = nx, y = ny) else it
                            })
                        }
                    },
                    onEditTap = {
                        selectedItemId = btn.id
                        editingBtn = btn
                    }
                )
            }
        }

        // Compact floating pill HUD when menu is hidden
        if (!showMenu && !editMode) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xCC0B1120))
                    .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(20.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.clickable { showMenu = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (connected) Color(0xFF22C55E) else Color(0xFF64748B))
                    )
                    Text(
                        text = "MENU",
                        color = Color(0xFFE2E8F0),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )
                }

                if (activeProfile.motion.enabled) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x33F59E0B))
                            .border(1.dp, Color(0x88F59E0B), RoundedCornerShape(12.dp))
                            .clickable { onRecenter() }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "⌖ CENTER",
                            color = Color(0xFFFBBF24),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x3338BDF8))
                            .border(1.dp, Color(0x8838BDF8), RoundedCornerShape(12.dp))
                            .clickable { showSensPanel = !showSensPanel }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${"%.1f".format(activeProfile.motion.sensitivity)}x",
                            color = Color(0xFF38BDF8),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Quick floating sensitivity slider overlay during gameplay
        if (showSensPanel && !showMenu && !editMode && activeProfile.motion.enabled) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp)
                    .width(260.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEB0B1120))
                    .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("SENS", color = Color(0xFF38BDF8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Slider(
                    value = activeProfile.motion.sensitivity,
                    onValueChange = { v ->
                        val snapped = (v * 10f).roundToInt() / 10f
                        updateActiveProfile(pushToPc = true) { it.copy(motion = it.motion.copy(sensitivity = snapped)) }
                    },
                    valueRange = 0.5f..2.5f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF38BDF8),
                        activeTrackColor = Color(0xFF38BDF8)
                    )
                )
                Text("${"%.1f".format(activeProfile.motion.sensitivity)}x", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Command Center & Dockable Edit Toolbar
        if (showMenu || editMode) {
            Column(
                modifier = Modifier
                    .align(if (editMode && editBarBottom) Alignment.BottomCenter else Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color(0xEB070B14))
                    .border(1.dp, Color(0xFF1E293B))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // Row 1: Connection, IP, Scan, QR, Update Status, Hide
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .width(150.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0F172A))
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = ipText,
                            onValueChange = { ipText = it },
                            singleLine = true,
                            enabled = !connected,
                            textStyle = TextStyle(
                                color = if (connected) Color(0xFF94A3B8) else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            cursorBrush = SolidColor(Color(0xFF38BDF8)),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HudChipButton(
                        text = if (scanning) "SCAN..." else "SCAN",
                        bg = Color(0xFF1E293B),
                        border = Color(0xFF334155),
                        enabled = !connected && !scanning,
                        onClick = { runScan() }
                    )

                    HudChipButton(
                        text = "QR",
                        bg = Color(0xFF1E1B4B),
                        border = Color(0xFF4F46E5),
                        enabled = !connected,
                        onClick = { scanQrAndConnect() }
                    )

                    HudChipButton(
                        text = when {
                            connected -> "DISCONNECT"
                            connecting -> "CONNECTING..."
                            else -> "CONNECT"
                        },
                        bg = if (connected) Color(0xFFDC2626) else Color(0xFF16A34A),
                        border = if (connected) Color(0xFFF87171) else Color(0xFF4ADE80),
                        enabled = !connecting,
                        onClick = {
                            if (connected) {
                                ProfileSync.stopPollingPc()
                                onDisconnect()
                                connected = false
                            } else {
                                attemptConnect()
                            }
                        }
                    )

                    val rel = pendingUpdate
                    if (rel != null) {
                        HudChipButton(
                            text = updateProgress?.let { "$it%" } ?: "UPD v${rel.version}",
                            bg = Color(0xFF15803D),
                            border = Color(0xFF4ADE80),
                            enabled = updateProgress == null,
                            onClick = {
                                if (updateProgress == null) {
                                    updateProgress = 0
                                    updateScope.launch {
                                        updateError = null
                                        AppUpdater.downloadAndInstall(
                                            context = context,
                                            apkUrl = rel.apkUrl,
                                            onProgress = { pct -> updateProgress = pct },
                                            onError = { err -> updateProgress = null; updateError = err }
                                        )
                                    }
                                }
                            }
                        )
                    } else {
                        HudChipButton(
                            text = updateStatus,
                            bg = Color(0xFF0F172A),
                            border = Color(0xFF334155),
                            textColor = if (checkingUpdate) Color(0xFF38BDF8) else Color(0xFF94A3B8),
                            enabled = !checkingUpdate,
                            onClick = { checkUpdatesNow(reopenDialog = true) }
                        )
                    }

                    if (!editMode) {
                        HudChipButton(
                            text = "HIDE",
                            bg = Color(0xFF1E293B),
                            border = Color(0xFF475569),
                            onClick = { showMenu = false }
                        )
                    }
                }

                // Row 2: Profile Cards + New/Edit + Wheel/Tilt Sensitivity + Sticks
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    profiles.forEachIndexed { idx, prof ->
                        val isActive = idx == activeIndex
                        HudChipButton(
                            text = prof.name,
                            bg = if (isActive) Color(0xFF0284C7) else Color(0xFF111827),
                            border = if (isActive) Color(0xFF38BDF8) else Color(0xFF1F2937),
                            textColor = if (isActive) Color.White else Color(0xFF94A3B8),
                            onClick = {
                                activeIndex = idx
                                selectedItemId = null
                                if (connected) onSyncProfile(ipText.trim(), prof)
                            }
                        )
                    }

                    HudChipButton(
                        text = "+ PROF",
                        bg = Color(0xFF1E3A8A),
                        border = Color(0xFF60A5FA),
                        onClick = {
                            newProfileName = ""
                            showNewProfileDialog = true
                        }
                    )

                    Box(modifier = Modifier.width(1.dp).height(20.dp).background(Color(0xFF334155)))

                    HudChipButton(
                        text = if (editMode) "DONE" else "EDIT",
                        bg = if (editMode) Color(0xFFD97706) else Color(0xFF1E293B),
                        border = if (editMode) Color(0xFFFBBF24) else Color(0xFF334155),
                        onClick = {
                            editMode = !editMode
                            if (!editMode) {
                                editBarBottom = false
                                selectedItemId = null
                                if (connected) onSyncProfile(ipText.trim(), latestProfile)
                            }
                        }
                    )

                    if (editMode) {
                        HudChipButton(
                            text = "↕ BAR",
                            bg = Color(0xFF334155),
                            border = Color(0xFF64748B),
                            onClick = { editBarBottom = !editBarBottom }
                        )
                        HudChipButton(
                            text = "+ KEY",
                            bg = Color(0xFF0F766E),
                            border = Color(0xFF2DD4BF),
                            onClick = {
                                val used = activeProfile.controls.map { it.bitIndex }.toSet()
                                val nextBit = (0..31).firstOrNull { it !in used } ?: activeProfile.controls.size
                                val newBtn = ControlButton(
                                    id = "btn_${System.currentTimeMillis() % 10000}",
                                    bitIndex = nextBit,
                                    label = "F",
                                    key = "KeyF",
                                    x = 0.45f,
                                    y = 0.45f,
                                    width = 0.085f,
                                    height = 0.14f,
                                    colorHex = 0xFF38BDF8,
                                    shape = "circle"
                                )
                                updateActiveProfile { it.copy(controls = it.controls + newBtn) }
                                selectedItemId = newBtn.id
                            }
                        )
                        if (selectedItemId == "wheel") {
                            HudChipButton(
                                text = "WHEEL+",
                                bg = Color(0xFF1E293B),
                                border = Color(0xFF38BDF8),
                                onClick = {
                                    updateActiveProfile { prof ->
                                        val ns = (prof.motion.wheelSize + 0.02f).coerceIn(0.14f, 0.36f)
                                        prof.copy(motion = prof.motion.copy(wheelSize = ns))
                                    }
                                }
                            )
                            HudChipButton(
                                text = "WHEEL-",
                                bg = Color(0xFF1E293B),
                                border = Color(0xFF38BDF8),
                                onClick = {
                                    updateActiveProfile { prof ->
                                        val ns = (prof.motion.wheelSize - 0.02f).coerceIn(0.14f, 0.36f)
                                        prof.copy(motion = prof.motion.copy(wheelSize = ns))
                                    }
                                }
                            )
                        } else {
                            selectedItemId?.let { selId ->
                                val selBtn = activeProfile.controls.firstOrNull { it.id == selId }
                                if (selBtn != null) {
                                    HudChipButton(
                                        text = "SHAPE:${selBtn.shape.uppercase()}",
                                        bg = Color(0xFF1E293B),
                                        border = Color(0xFF38BDF8),
                                        onClick = {
                                            val nextShape = nextButtonShape(selBtn.shape)
                                            updateActiveProfile { prof ->
                                                prof.copy(controls = prof.controls.map {
                                                    if (it.id == selId) it.copy(shape = nextShape) else it
                                                })
                                            }
                                        }
                                    )
                                    HudChipButton(
                                        text = "SIZE+",
                                        bg = Color(0xFF1E293B),
                                        border = Color(0xFF64748B),
                                        onClick = {
                                            updateActiveProfile { prof ->
                                                prof.copy(controls = prof.controls.map {
                                                    if (it.id == selId) it.copy(
                                                        width = (it.width + 0.015f).coerceIn(0.05f, 0.32f),
                                                        height = (it.height + 0.02f).coerceIn(0.07f, 0.45f)
                                                    ) else it
                                                })
                                            }
                                        }
                                    )
                                    HudChipButton(
                                        text = "SIZE-",
                                        bg = Color(0xFF1E293B),
                                        border = Color(0xFF64748B),
                                        onClick = {
                                            updateActiveProfile { prof ->
                                                prof.copy(controls = prof.controls.map {
                                                    if (it.id == selId) it.copy(
                                                        width = (it.width - 0.015f).coerceIn(0.05f, 0.32f),
                                                        height = (it.height - 0.02f).coerceIn(0.07f, 0.45f)
                                                    ) else it
                                                })
                                            }
                                        }
                                    )
                                    HudChipButton(
                                        text = "DEL",
                                        bg = Color(0xFF991B1B),
                                        border = Color(0xFFF87171),
                                        onClick = {
                                            updateActiveProfile { prof ->
                                                prof.copy(controls = prof.controls.filterNot { it.id == selId })
                                            }
                                            selectedItemId = null
                                        }
                                    )
                                }
                            }
                        }
                    }

                    HudChipButton(
                        text = if (activeProfile.motion.enabled) "TILT:ON" else "TILT:OFF",
                        bg = if (activeProfile.motion.enabled) Color(0xFF0369A1) else Color(0xFF1E293B),
                        border = if (activeProfile.motion.enabled) Color(0xFF38BDF8) else Color(0xFF334155),
                        onClick = {
                            val m = activeProfile.motion
                            updateActiveProfile { it.copy(motion = m.copy(enabled = !m.enabled)) }
                        }
                    )

                    if (activeProfile.motion.enabled) {
                        HudChipButton(
                            text = "SENS-",
                            bg = Color(0xFF1E293B),
                            border = Color(0xFF475569),
                            onClick = {
                                val nextS = (((activeProfile.motion.sensitivity - 0.1f) * 10f).roundToInt() / 10f).coerceIn(0.5f, 2.5f)
                                updateActiveProfile { it.copy(motion = it.motion.copy(sensitivity = nextS)) }
                            }
                        )
                        HudChipButton(
                            text = "${"%.1f".format(activeProfile.motion.sensitivity)}x",
                            bg = Color(0xFF0F172A),
                            border = Color(0xFF38BDF8),
                            textColor = Color(0xFF38BDF8),
                            onClick = {
                                updateActiveProfile { it.copy(motion = it.motion.copy(sensitivity = 1.0f)) }
                            }
                        )
                        HudChipButton(
                            text = "SENS+",
                            bg = Color(0xFF1E293B),
                            border = Color(0xFF475569),
                            onClick = {
                                val nextS = (((activeProfile.motion.sensitivity + 0.1f) * 10f).roundToInt() / 10f).coerceIn(0.5f, 2.5f)
                                updateActiveProfile { it.copy(motion = it.motion.copy(sensitivity = nextS)) }
                            }
                        )
                        HudChipButton(
                            text = if (activeProfile.motion.invert) "INV:ON" else "INV:OFF",
                            bg = if (activeProfile.motion.invert) Color(0xFF7C2D12) else Color(0xFF1E293B),
                            border = Color(0xFF475569),
                            onClick = {
                                val m = activeProfile.motion
                                updateActiveProfile { it.copy(motion = m.copy(invert = !m.invert)) }
                            }
                        )
                    }

                    HudChipButton(
                        text = "L:${activeProfile.leftStick.mode.uppercase()}",
                        bg = if (activeProfile.leftStick.enabled) Color(0xFF1E293B) else Color(0xFF0F172A),
                        border = Color(0xFF334155),
                        onClick = {
                            val (en, mode) = nextStickMode(activeProfile.leftStick.mode)
                            updateActiveProfile { it.copy(leftStick = it.leftStick.copy(enabled = en, mode = mode)) }
                        }
                    )

                    HudChipButton(
                        text = "R:${activeProfile.rightStick.mode.uppercase()}",
                        bg = if (activeProfile.rightStick.enabled) Color(0xFF1E293B) else Color(0xFF0F172A),
                        border = Color(0xFF334155),
                        onClick = {
                            val (en, mode) = nextStickMode(activeProfile.rightStick.mode)
                            updateActiveProfile { it.copy(rightStick = it.rightStick.copy(enabled = en, mode = mode)) }
                        }
                    )

                    HudChipButton(
                        text = if (autoRotate) "ROTATE:AUTO" else "ROTATE:LOCK",
                        bg = Color(0xFF1E293B),
                        border = Color(0xFF334155),
                        onClick = onToggleRotate
                    )
                }
            }
        }

        // Create New Profile Dialog (syncs directly to PC library)
        if (showNewProfileDialog) {
            AlertDialog(
                onDismissRequest = { showNewProfileDialog = false },
                containerColor = Color(0xFF0F172A),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = { Text("Create Game Profile", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                text = {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        singleLine = true,
                        label = { Text("Profile Name (e.g. Forza Horizon)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF38BDF8),
                            unfocusedBorderColor = Color(0xFF334155),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        onClick = {
                            val clean = newProfileName.trim()
                            if (clean.isNotEmpty()) {
                                val slug = clean.lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-').ifEmpty { "custom-${System.currentTimeMillis()}" }
                                val cloned = activeProfile.copy(
                                    id = slug,
                                    name = clean,
                                    updatedAt = System.currentTimeMillis()
                                )
                                val next = latestProfiles.toMutableList().apply { add(cloned) }
                                profiles = next
                                activeIndex = next.lastIndex
                                ProfileStore.save(context, next)
                                if (connected) onSyncProfile(ipText.trim(), cloned)
                                showNewProfileDialog = false
                            }
                        }
                    ) { Text("Create & Sync") }
                },
                dismissButton = {
                    TextButton(onClick = { showNewProfileDialog = false }) {
                        Text("Cancel", color = Color(0xFF94A3B8))
                    }
                }
            )
        }

        // Automatic In-App Update Notification Dialog
        val autoRel = pendingUpdate
        if (autoRel != null && !dismissedUpdate) {
            AlertDialog(
                onDismissRequest = { if (updateProgress == null) dismissedUpdate = true },
                containerColor = Color(0xFF0F172A),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = {
                    Text(
                        text = "AeroPad Update Ready (v${autoRel.version})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Tap Update Now to download and install the latest version directly inside AeroPad.")
                        updateError?.let { err -> Text(err, fontSize = 11.sp, color = Color(0xFFF87171)) }
                        updateProgress?.let { pct ->
                            LinearProgressIndicator(
                                progress = { pct / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xFF22C55E),
                                trackColor = Color(0xFF1E293B)
                            )
                            Text("Downloading update... $pct%", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = updateProgress == null,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                        onClick = {
                            updateProgress = 0
                            updateScope.launch {
                                updateError = null
                                AppUpdater.downloadAndInstall(
                                    context = context,
                                    apkUrl = autoRel.apkUrl,
                                    onProgress = { pct -> updateProgress = pct },
                                    onError = { err -> updateProgress = null; updateError = err }
                                )
                            }
                        }
                    ) {
                        Text(if (updateProgress != null) "Downloading..." else "Update Now")
                    }
                },
                dismissButton = {
                    if (updateProgress == null) {
                        TextButton(onClick = { dismissedUpdate = true }) {
                            Text("Later", color = Color(0xFF94A3B8))
                        }
                    }
                }
            )
        }

        // Key-combo picker overlay when tapping a button in Edit Mode
        editingBtn?.let { target ->
            KeyboardPickerOverlay(
                initialCombo = target.key,
                onDismiss = { editingBtn = null },
                onApply = { newCombo ->
                    val keepSymbols = setOf("△", "□", "○", "✕", "◁", "▷", "▽", "▲", "▼", "◀", "▶")
                    val newLabel = if (target.label in keepSymbols) target.label else formatComboLabel(newCombo).take(8)
                    updateActiveProfile { prof ->
                        prof.copy(controls = prof.controls.map {
                            if (it.id == target.id) it.copy(key = newCombo, label = newLabel) else it
                        })
                    }
                    editingBtn = null
                }
            )
        }
    }
}

@Composable
fun HudChipButton(
    text: String,
    bg: Color,
    border: Color,
    textColor: Color = Color.White,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) bg else bg.copy(alpha = 0.6f))
            .border(1.dp, if (enabled) border else border.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) textColor else textColor.copy(alpha = 0.7f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PremiumControlKeycap(
    btn: ControlButton,
    areaW: Float,
    areaH: Float,
    maxWidthDp: Dp,
    maxHeightDp: Dp,
    editMode: Boolean,
    selected: Boolean,
    onPressChange: (Boolean) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onEditTap: () -> Unit
) {
    var pressed by remember(editMode) { mutableStateOf(false) }
    val latestBtn by rememberUpdatedState(btn)
    val latestDrag by rememberUpdatedState(onDrag)
    val latestEditTap by rememberUpdatedState(onEditTap)

    val pxX = (btn.x * areaW).roundToInt()
    val pxY = (btn.y * areaH).roundToInt()
    val widthDp = maxWidthDp * btn.width
    val heightDp = maxHeightDp * btn.height
    val accent = Color(btn.colorHex)

    val shape = when (btn.shape) {
        "circle" -> CircleShape
        "pill" -> RoundedCornerShape(50)
        else -> RoundedCornerShape(12.dp)
    }

    val borderColor = when {
        selected -> Color(0xFF38BDF8)
        editMode -> Color(0xFFF59E0B)
        pressed -> accent
        else -> accent.copy(alpha = 0.45f)
    }

    val bgBrush = when {
        pressed -> Brush.verticalGradient(
            listOf(accent.copy(alpha = 0.45f), accent.copy(alpha = 0.22f))
        )
        else -> Brush.verticalGradient(
            listOf(Color(0xD91A2234), Color(0xE60B101B))
        )
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(pxX, pxY) }
            .size(widthDp, heightDp)
            .clip(shape)
            .background(bgBrush)
            .border(
                width = if (pressed || selected || editMode) 2.dp else 1.2.dp,
                color = borderColor,
                shape = shape
            )
            .pointerInput(editMode, areaW, areaH) {
                if (editMode) {
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val cur = latestBtn
                            val nx = (cur.x + dragAmount.x / areaW).coerceIn(0f, 1f - cur.width)
                            val ny = (cur.y + dragAmount.y / areaH).coerceIn(0f, 1f - cur.height)
                            latestDrag(nx, ny)
                        }
                    )
                } else {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        onPressChange(true)
                        waitForUpOrCancellation()
                        pressed = false
                        onPressChange(false)
                    }
                }
            }
            .then(
                if (editMode) Modifier.clickable { latestEditTap() } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            ControlIcon(
                id = btn.id,
                label = btn.label,
                tint = if (pressed) Color.White else accent.copy(alpha = 0.95f)
            )
            if (editMode) {
                Text(
                    text = formatComboLabel(btn.key).take(7),
                    color = Color(0xFFFBBF24),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun OledThumbstick(
    label: String,
    stick: StickSettings,
    areaW: Float,
    areaH: Float,
    maxWidthDp: Dp,
    editMode: Boolean,
    accentColor: Color,
    onMoveAxis: (Float, Float) -> Unit,
    onDragPosition: (Float, Float) -> Unit
) {
    var knobOffset by remember(editMode) { mutableStateOf(Offset.Zero) }
    var active by remember(editMode) { mutableStateOf(false) }
    val latestStick by rememberUpdatedState(stick)
    val latestDrag by rememberUpdatedState(onDragPosition)

    val diameterDp = maxWidthDp * stick.size
    val pxX = (stick.x * areaW).roundToInt()
    val pxY = (stick.y * areaH).roundToInt()

    Box(
        modifier = Modifier
            .offset { IntOffset(pxX, pxY) }
            .size(diameterDp)
            .clip(CircleShape)
            .pointerInput(editMode, areaW, areaH) {
                if (editMode) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val cur = latestStick
                        val nx = (cur.x + dragAmount.x / areaW).coerceIn(0f, 1f - cur.size)
                        val ny = (cur.y + dragAmount.y / areaH).coerceIn(0f, 0.78f)
                        latestDrag(nx, ny)
                    }
                } else {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        active = true
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxRadius = size.width * 0.34f

                        fun updateFromPos(pos: Offset) {
                            val dx = pos.x - center.x
                            val dy = pos.y - center.y
                            val dist = hypot(dx, dy)
                            val clamped = if (dist > maxRadius && dist > 0f) {
                                Offset(dx / dist * maxRadius, dy / dist * maxRadius)
                            } else {
                                Offset(dx, dy)
                            }
                            knobOffset = clamped
                            onMoveAxis(clamped.x / maxRadius, clamped.y / maxRadius)
                        }

                        updateFromPos(down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                            updateFromPos(change.position)
                        }
                        active = false
                        knobOffset = Offset.Zero
                        onMoveAxis(0f, 0f)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension / 2f - 4f
            val knobCenter = center + knobOffset
            val knobR = size.minDimension * 0.30f

            drawCircle(color = Color(0xCC090E18), radius = outerR, center = center)
            drawCircle(
                color = when {
                    editMode -> Color(0xFFF59E0B)
                    active -> accentColor
                    else -> Color(0xFF334155)
                },
                radius = outerR,
                center = center,
                style = Stroke(width = if (active) 3.5f else 2.5f)
            )

            val tickColor = Color.White.copy(alpha = 0.14f)
            drawLine(tickColor, Offset(center.x, center.y - outerR + 6f), Offset(center.x, center.y - outerR + 14f), 2f)
            drawLine(tickColor, Offset(center.x, center.y + outerR - 6f), Offset(center.x, center.y + outerR - 14f), 2f)
            drawLine(tickColor, Offset(center.x - outerR + 6f, center.y), Offset(center.x - outerR + 14f, center.y), 2f)
            drawLine(tickColor, Offset(center.x + outerR - 6f, center.y), Offset(center.x + outerR - 14f, center.y), 2f)

            drawCircle(color = Color(0xFF111827), radius = knobR, center = knobCenter)
            drawCircle(
                color = if (active) accentColor else Color(0xFF94A3B8),
                radius = knobR,
                center = knobCenter,
                style = Stroke(width = 2.6f)
            )

            for (ring in 1..3) {
                val r = knobR * (ring / 4.2f)
                val dots = ring * 6
                for (i in 0 until dots) {
                    val angle = (2.0 * Math.PI * i / dots)
                    val dx = (cos(angle) * r).toFloat()
                    val dy = (sin(angle) * r).toFloat()
                    drawCircle(color = Color(0xFF64748B), radius = 1.5f, center = knobCenter + Offset(dx, dy))
                }
            }
        }
        if (label.isNotEmpty()) {
            Text(
                text = label,
                color = if (active) accentColor else Color(0xFF64748B),
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
            )
        }
    }
}

@Composable
fun KeyboardPickerOverlay(
    initialCombo: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    var selectedKeys by remember {
        mutableStateOf(initialCombo.split("+").filter { it.isNotBlank() }.toMutableList())
    }

    fun toggleKey(code: String) {
        val next = selectedKeys.toMutableList()
        if (next.contains(code)) next.remove(code) else next.add(code)
        selectedKeys = next
    }

    val rows = listOf(
        listOf(
            "ESC" to "Escape", "1" to "Digit1", "2" to "Digit2", "3" to "Digit3", "4" to "Digit4",
            "5" to "Digit5", "6" to "Digit6", "7" to "Digit7", "8" to "Digit8", "9" to "Digit9",
            "0" to "Digit0", "BKSP" to "Backspace"
        ),
        listOf(
            "TAB" to "Tab", "Q" to "KeyQ", "W" to "KeyW", "E" to "KeyE", "R" to "KeyR",
            "T" to "KeyT", "Y" to "KeyY", "U" to "KeyU", "I" to "KeyI", "O" to "KeyO", "P" to "KeyP"
        ),
        listOf(
            "A" to "KeyA", "S" to "KeyS", "D" to "KeyD", "F" to "KeyF", "G" to "KeyG",
            "H" to "KeyH", "J" to "KeyJ", "K" to "KeyK", "L" to "KeyL", "ENTER" to "Enter"
        ),
        listOf(
            "SHIFT" to "ShiftLeft", "Z" to "KeyZ", "X" to "KeyX", "C" to "KeyC", "V" to "KeyV",
            "B" to "KeyB", "N" to "KeyN", "M" to "KeyM", "↑" to "ArrowUp"
        ),
        listOf(
            "CTRL" to "CtrlLeft", "ALT" to "AltLeft", "SPACE" to "Space",
            "L-CLK" to "MouseLeft", "M-CLK" to "MouseMiddle", "R-CLK" to "MouseRight",
            "←" to "ArrowLeft", "↓" to "ArrowDown", "→" to "ArrowRight"
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF5050811))
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Combo: ${if (selectedKeys.isEmpty()) "Tap keys to bind" else selectedKeys.joinToString(" + ") { formatKeyShort(it) }}",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudChipButton("CLEAR", Color(0xFF334155), Color(0xFF64748B)) { selectedKeys = mutableListOf() }
                HudChipButton("CANCEL", Color(0xFF991B1B), Color(0xFFF87171)) { onDismiss() }
                HudChipButton("APPLY", Color(0xFF16A34A), Color(0xFF4ADE80)) {
                    if (selectedKeys.isNotEmpty()) onApply(selectedKeys.joinToString("+"))
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    row.forEach { (label, code) ->
                        val active = selectedKeys.contains(code)
                        val isMouseBtn = code.startsWith("Mouse")
                        val keyWeight = when (code) {
                            "Space" -> 2.4f
                            "ShiftLeft", "Enter", "Backspace" -> 1.6f
                            "Tab", "CtrlLeft", "AltLeft", "MouseLeft", "MouseMiddle", "MouseRight" -> 1.25f
                            else -> 1f
                        }
                        Box(
                            modifier = Modifier
                                .weight(keyWeight)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    when {
                                        active -> Color(0xFF16A34A)
                                        isMouseBtn -> Color(0xFF1E1B4B)
                                        else -> Color(0xFF0F172A)
                                    }
                                )
                                .border(1.dp, if (active) Color(0xFF4ADE80) else Color(0xFF334155), RoundedCornerShape(7.dp))
                                .clickable { toggleKey(code) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OledSteeringWheel(
    motion: MotionSettings,
    areaW: Float,
    areaH: Float,
    maxWidthDp: Dp,
    editMode: Boolean,
    selected: Boolean,
    gyroRoll: Float,
    onRecenter: () -> Unit,
    onTouchSteer: (Boolean, Float) -> Unit,
    onDragPosition: (Float, Float) -> Unit,
    onSelectInEdit: () -> Unit
) {
    var touching by remember(editMode) { mutableStateOf(false) }
    var dragDeg by remember(editMode) { mutableFloatStateOf(0f) }
    var returning by remember(editMode) { mutableStateOf(false) }
    val returnAnim = remember { Animatable(0f) }
    val animScope = rememberCoroutineScope()
    var returnJob by remember { mutableStateOf<Job?>(null) }

    val latestMotion by rememberUpdatedState(motion)
    val latestDrag by rememberUpdatedState(onDragPosition)
    val latestSelect by rememberUpdatedState(onSelectInEdit)

    val diameterDp = maxWidthDp * motion.wheelSize
    val pxX = (motion.wheelX * areaW).roundToInt()
    val pxY = (motion.wheelY * areaH).roundToInt()

    val displayDeg = when {
        editMode -> 0f
        touching -> dragDeg
        returning -> returnAnim.value
        else -> (gyroRoll * 180f).coerceIn(-180f, 180f)
    }
    val degInt = displayDeg.roundToInt()

    Box(
        modifier = Modifier
            .offset { IntOffset(pxX, pxY) }
            .size(diameterDp)
            .clip(CircleShape)
            .pointerInput(editMode, areaW, areaH) {
                if (editMode) {
                    detectDragGestures(
                        onDragStart = { latestSelect() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val cur = latestMotion
                            val nx = (cur.wheelX + dragAmount.x / areaW).coerceIn(0f, 1f - cur.wheelSize)
                            val ny = (cur.wheelY + dragAmount.y / areaH).coerceIn(0f, 0.78f)
                            latestDrag(nx, ny)
                        }
                    )
                } else {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val dist = hypot(down.position.x - center.x, down.position.y - center.y)
                        if (dist < size.width * 0.20f) {
                            returnJob?.cancel()
                            returning = false
                            dragDeg = 0f
                            onTouchSteer(false, 0f)
                            onRecenter()
                            waitForUpOrCancellation()
                            return@awaitEachGesture
                        }

                        // Catch wheel seamlessly from its current angle (even mid-return)
                        returnJob?.cancel()
                        val startDeg = if (returning) returnAnim.value else 0f
                        returning = false
                        touching = true
                        var accumDeg = startDeg
                        dragDeg = accumDeg
                        var prevAng = atan2(
                            (down.position.y - center.y).toDouble(),
                            (down.position.x - center.x).toDouble()
                        ).toFloat()

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                            val d = hypot(change.position.x - center.x, change.position.y - center.y)
                            if (d > size.width * 0.06f) {
                                val curAng = atan2(
                                    (change.position.y - center.y).toDouble(),
                                    (change.position.x - center.x).toDouble()
                                ).toFloat()
                                var stepRad = curAng - prevAng
                                while (stepRad > Math.PI) stepRad -= (2.0 * Math.PI).toFloat()
                                while (stepRad < -Math.PI) stepRad += (2.0 * Math.PI).toFloat()
                                prevAng = curAng

                                val sensScale = latestMotion.sensitivity.coerceIn(0.6f, 2.2f)
                                val stepDeg = Math.toDegrees(stepRad.toDouble()).toFloat() * sensScale
                                accumDeg = (accumDeg + stepDeg).coerceIn(-180f, 180f)
                                dragDeg = accumDeg
                                onTouchSteer(true, (accumDeg / 180f).coerceIn(-1f, 1f))
                            }
                        }

                        // Asphalt-style spring-back return animation to 0° upon releasing wheel
                        val releaseDeg = dragDeg
                        touching = false
                        returning = true
                        returnJob = animScope.launch {
                            returnAnim.snapTo(releaseDeg)
                            try {
                                returnAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = 0.62f,
                                        stiffness = 240f
                                    )
                                ) {
                                    onTouchSteer(true, (value / 180f).coerceIn(-1f, 1f))
                                }
                            } finally {
                                dragDeg = 0f
                                onTouchSteer(false, 0f)
                                returning = false
                            }
                        }
                    }
                }
            }
            .then(if (editMode) Modifier.clickable { latestSelect() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val rimR = size.minDimension / 2f - 12f
            val rad = Math.toRadians(displayDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()

            fun rot(x: Float, y: Float) = Offset(
                center.x + x * cosA - y * sinA,
                center.y + x * sinA + y * cosA
            )

            // Full 360-degree telemetry ring
            val arcPad = 5f
            drawArc(
                color = Color(0xFF1E293B),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(arcPad, arcPad),
                size = Size(size.width - arcPad * 2, size.height - arcPad * 2),
                style = Stroke(width = 4f, cap = StrokeCap.Round)
            )
            if (abs(displayDeg) > 1f) {
                drawArc(
                    color = when {
                        returning -> Color(0xFF22C55E)
                        abs(displayDeg) > 130f -> Color(0xFFEF4444)
                        else -> Color(0xFF38BDF8)
                    },
                    startAngle = -90f,
                    sweepAngle = displayDeg.coerceIn(-180f, 180f),
                    useCenter = false,
                    topLeft = Offset(arcPad, arcPad),
                    size = Size(size.width - arcPad * 2, size.height - arcPad * 2),
                    style = Stroke(width = 5f, cap = StrokeCap.Round)
                )
            }

            // Carbon racing rim + 9 & 3 o'clock ergonomic bolsters
            drawCircle(color = Color(0xFF1E293B), radius = rimR, center = center, style = Stroke(width = 18f))
            drawArc(
                color = Color(0xFF334155),
                startAngle = displayDeg - 30f,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = Offset(center.x - rimR, center.y - rimR),
                size = Size(rimR * 2f, rimR * 2f),
                style = Stroke(width = 22f, cap = StrokeCap.Round)
            )
            drawArc(
                color = Color(0xFF334155),
                startAngle = displayDeg + 150f,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = Offset(center.x - rimR, center.y - rimR),
                size = Size(rimR * 2f, rimR * 2f),
                style = Stroke(width = 22f, cap = StrokeCap.Round)
            )

            val rimAccent = when {
                selected -> Color(0xFFF59E0B)
                editMode -> Color(0xFFFBBF24)
                returning -> Color(0xFF22C55E)
                else -> Color(0xFF38BDF8).copy(alpha = 0.85f)
            }
            drawCircle(color = rimAccent, radius = rimR, center = center, style = Stroke(width = if (selected) 3.5f else 2.5f))
            drawLine(color = Color(0xFFEF4444), start = rot(0f, -rimR + 8f), end = rot(0f, -rimR - 8f), strokeWidth = 10f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFF64748B), start = rot(-rimR + 8f, 0f), end = rot(rimR - 8f, 0f), strokeWidth = 8f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFF64748B), start = center, end = rot(0f, rimR - 8f), strokeWidth = 8f, cap = StrokeCap.Round)

            val hubR = (size.minDimension * 0.18f).coerceAtLeast(24f)
            drawCircle(color = Color(0xFF090D16), radius = hubR, center = center)
            drawCircle(color = Color(0xFFF59E0B), radius = hubR, center = center, style = Stroke(width = 2.5f))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (editMode) "DRAG" else if (degInt == 0) "0°" else "${if (degInt < 0) "L" else "R"} ${abs(degInt)}°",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = if (editMode) "${"%.1f".format(motion.sensitivity)}x" else "CENTER",
                color = Color(0xFFF59E0B),
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
