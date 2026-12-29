package com.aeropad.controller

import androidx.compose.ui.graphics.graphicsLayer

import android.content.pm.ActivityInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.text.input.PasswordVisualTransformation
import org.json.JSONObject
import java.io.File
import androidx.compose.runtime.LaunchedEffect
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private lateinit var udpSender: UdpSender
    private lateinit var gyroController: GyroController
    private val gyroRollState = mutableStateOf(0f)
    private val pingMsState = mutableIntStateOf(-1)
    @Volatile private var touchSteeringActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        udpSender = UdpSender(this).apply { onPingUpdated = { ms -> pingMsState.intValue = ms } }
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
                    pingMs = pingMsState.intValue,
                    onSteerSensitivityChanged = { sens -> gyroController.sensitivity = sens },
                    onStartStreaming = { ip ->
                        gyroController.start()
                        udpSender.start(ip)
                    },
                    onRegisterConnectionLost = { cb -> udpSender.onLiveStateChanged = { live -> if (!live) cb() } },
                    onSendText = { ip, text, enter ->
                        udpSender.sendText(ip, text, enter)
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
                    },
                    onTouchpadLeft = { pressed -> udpSender.setMouseLeft(pressed) },
                    onTouchpadRight = { pressed -> udpSender.setMouseRight(pressed) }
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

private val KEYCAP_PALETTE = listOf(
    0xFF38BDF8L, // Cyan
    0xFF22C55EL, // Emerald
    0xFFF59E0BL, // Amber
    0xFFFB7185L, // Rose
    0xFFA855F7L, // Purple
    0xFF60A5FAL, // Blue
    0xFF2DD4BFL, // Teal
    0xFFCBD5E1L  // Silver
)

fun resolveVibrantAccent(btn: ControlButton): Color {
    val cid = btn.id.trim().lowercase()
    val lbl = btn.label.trim().uppercase()
    val raw = btn.colorHex
    val isNeutral = raw == 0xFF9CA3AFL || raw == 0xFFD1D5DBL || raw == 0L
    if (!isNeutral) return Color(raw)

    return when {
        cid in setOf("tri", "triangle") || lbl in setOf("△", "TRI") -> Color(0xFF4ADE80)
        cid in setOf("sqr", "square") || lbl in setOf("□", "SQR") -> Color(0xFFF472B6)
        cid in setOf("cir", "circle") || lbl in setOf("○", "CIR") -> Color(0xFFFB7185)
        cid in setOf("crs", "cross") || lbl in setOf("✕", "X") -> Color(0xFF60A5FA)
        cid in setOf("gas", "medkit") || lbl in setOf("GAS", "MED") -> Color(0xFF22C55E)
        cid in setOf("brake", "fire", "l_fire", "r_fire") || lbl in setOf("BRK", "BRAKE", "FIRE") -> Color(0xFFEF4444)
        cid in setOf("hbrake", "nade") || lbl in setOf("DRIFT", "NADE") -> Color(0xFFF59E0B)
        cid in setOf("nitro", "scope", "ads", "reload", "gloo", "cam") || lbl in setOf("NITRO", "AIM", "SCOPE", "RELOAD", "GLOO", "CAM") -> Color(0xFF38BDF8)
        cid in setOf("l1", "r1", "gear_dn", "gear_up") -> Color(0xFF818CF8)
        cid in setOf("up", "down", "left", "right") -> Color(0xFF38BDF8)
        cid in setOf("start", "select", "play", "pause") -> Color(0xFFA78BFA)
        else -> Color(0xFF38BDF8)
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

fun nextKeyColor(currentHex: Long): Long {
    val idx = KEYCAP_PALETTE.indexOf(currentHex)
    return KEYCAP_PALETTE[(idx + 1) % KEYCAP_PALETTE.size]
}

@Composable
fun AeroPadApp(
    autoRotate: Boolean,
    onToggleRotate: () -> Unit,
    defaultIp: String,
    gyroRoll: Float,
    pingMs: Int,
    onSteerSensitivityChanged: (Float) -> Unit,
    onStartStreaming: (String) -> Unit,
    onRegisterConnectionLost: ((() -> Unit)) -> Unit,
    onSendText: (String, String, Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onSyncProfile: (String, GameProfile) -> Unit,
    onRecenter: () -> Unit,
    onTouchSteer: (Boolean, Float) -> Unit,
    onButtonChange: (Int, Boolean) -> Unit,
    onLeftStick: (Float, Float) -> Unit,
    onRightStick: (Float, Float) -> Unit,
    onTouchpadLeft: (Boolean) -> Unit = {},
    onTouchpadRight: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(ProfileStore.load(context)) }
    var activeIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val walkIdx = profiles.indexOfFirst {
            it.id != "gta-driving" && !it.name.equals("GTA Driving", ignoreCase = true)
        }
        if (walkIdx != -1) {
            val walkProf = profiles[walkIdx]
            if (walkProf.controls.isNotEmpty() && walkProf.controls.none { it.key.equals("KeyF", ignoreCase = true) }) {
                val usedBits = walkProf.controls.map { it.bitIndex }.toSet()
                val nextBit = (0..31).firstOrNull { it !in usedBits } ?: walkProf.controls.size
                val carBtn = walkProf.controls.first().copy(
                    id = "enter_car",
                    label = "CAR F",
                    key = "KeyF",
                    bitIndex = nextBit,
                    x = 0.04f,
                    y = 0.18f,
                    width = 0.10f,
                    height = 0.14f
                )
                val updatedList = profiles.toMutableList()
                updatedList[walkIdx] = walkProf.copy(controls = walkProf.controls + carBtn)
                profiles = updatedList
                ProfileStore.save(context, profiles)
            }
        }
        if (profiles.none { it.id == "gta-driving" || it.name.equals("GTA Driving", ignoreCase = true) }) {
            val base = profiles.firstOrNull()
            if (base != null && base.controls.isNotEmpty()) {
                val c0 = base.controls.first()
                val driving = base.copy(
                    id = "gta-driving",
                    name = "GTA Driving",
                    motion = base.motion.copy(enabled = true),
                    leftStick = base.leftStick.copy(enabled = false),
                    rightStick = base.rightStick.copy(enabled = false),
                    controls = listOf(
                        c0.copy(id = "gas", label = "GAS", key = "KeyW", bitIndex = 0, x = 0.84f, y = 0.56f, width = 0.13f, height = 0.34f),
                        c0.copy(id = "brake", label = "BRAKE", key = "KeyS", bitIndex = 1, x = 0.03f, y = 0.56f, width = 0.13f, height = 0.34f),
                        c0.copy(id = "handbrake", label = "DRIFT", key = "Space", bitIndex = 2, x = 0.69f, y = 0.72f, width = 0.12f, height = 0.18f),
                        c0.copy(id = "exit_car", label = "EXIT F", key = "KeyF", bitIndex = 3, x = 0.04f, y = 0.18f, width = 0.10f, height = 0.14f),
                        c0.copy(id = "horn", label = "HORN", key = "KeyE", bitIndex = 4, x = 0.17f, y = 0.74f, width = 0.10f, height = 0.15f),
                        c0.copy(id = "cam", label = "CAM V", key = "KeyV", bitIndex = 5, x = 0.86f, y = 0.18f, width = 0.10f, height = 0.14f),
                        c0.copy(id = "look_back", label = "REAR C", key = "KeyC", bitIndex = 6, x = 0.74f, y = 0.18f, width = 0.10f, height = 0.14f),
                        c0.copy(id = "boost", label = "NITRO", key = "ShiftLeft", bitIndex = 7, x = 0.69f, y = 0.52f, width = 0.12f, height = 0.16f)
                    )
                )
                profiles = profiles + driving
                ProfileStore.save(context, profiles)
            }
        }
    }
    val activeProfile = profiles.getOrElse(activeIndex) { profiles.first() }
    val latestProfile by rememberUpdatedState(activeProfile)
    val latestProfiles by rememberUpdatedState(profiles)

    var ipText by remember { mutableStateOf(defaultIp) }
    var connected by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var connError by remember { mutableStateOf<String?>(null) }

    var showMenu by remember { mutableStateOf(true) }
    var showTypeDialog by remember { mutableStateOf(false) }
    var typeInput by remember { mutableStateOf("") }
    var typeAutoEnter by remember { mutableStateOf(true) }
    val prefs = remember { context.getSharedPreferences("aeropad_prefs", Context.MODE_PRIVATE) }
    var lookSensitivity by remember { mutableStateOf(prefs.getFloat("look_sens", 0.40f)) }
    var showLookSensPanel by remember { mutableStateOf(false) }
    var tiltHoldMs by remember { mutableStateOf(0L) }
    LaunchedEffect(tiltHoldMs) {
        GyroController.maxHoldMs = tiltHoldMs
    }
    var autoSwitchDriving by remember { mutableStateOf(prefs.getBoolean("auto_switch_driving", false)) }
    var lastWalkIndex by remember { mutableStateOf(0) }
    var lastCarSwitchMs by remember { mutableStateOf(0L) }
    var typedHistory by remember {
        val raw = prefs.getString("typed_history", "") ?: ""
        mutableStateOf(raw.split("\n").filter { it.isNotBlank() })
    }
    var activeTab by remember { mutableStateOf("CONNECT") } // CONNECT | PROFILES | SETTINGS | LAYOUT
    var editMode by remember { mutableStateOf(false) }
    var editBarBottom by remember { mutableStateOf(false) }
    var selectedItemId by remember { mutableStateOf<String?>(null) }
    var editingBtn by remember { mutableStateOf<ControlButton?>(null) }
    var showSensPanel by remember { mutableStateOf(false) }
    var showNewProfileDialog by remember { mutableStateOf(false) }
    var showPresetsDialog by remember { mutableStateOf(false) }
    var showCarGyroDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { CampusGlassTheme.load(context); CarGyroEngine.loadPrefs(context) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var lockReconnectEnabled by remember { mutableStateOf(prefs.getBoolean("lock_auto_reconnect", false)) }
    var showLockStartupTip by remember { mutableStateOf(!prefs.getBoolean("seen_lock_tip", false)) }

    var loggedInEmail by remember { mutableStateOf(prefs.getString("acct_email", "") ?: "") }
    var loggedInUserId by remember { mutableStateOf(prefs.getString("acct_uid", "") ?: "") }
    var loggedInToken by remember { mutableStateOf(prefs.getString("acct_token", "") ?: "") }
    var authEmail by remember { mutableStateOf("") }
    var authPassword by remember { mutableStateOf("") }
    var authStatus by remember { mutableStateOf("") }
    var authBusy by remember { mutableStateOf(false) }

    fun packSettingsJson(): String {
        return JSONObject()
            .put("look_sens", lookSensitivity.toDouble())
            .put("tilt_hold_ms", tiltHoldMs)
            .put("auto_switch_driving", autoSwitchDriving)
            .put("typed_history", typedHistory.joinToString("\n"))
            .toString()
    }

    fun applySettingsJson(raw: String) {
        try {
            val obj = JSONObject(raw)
            lookSensitivity = obj.optDouble("look_sens", 0.40).toFloat()
            tiltHoldMs = obj.optLong("tilt_hold_ms", 1000L)
            autoSwitchDriving = obj.optBoolean("auto_switch_driving", false)
            val hist = obj.optString("typed_history", "").split("\n").filter { it.isNotBlank() }
            typedHistory = hist
            prefs.edit()
                .putFloat("look_sens", lookSensitivity)
                .putLong("tilt_hold_ms", tiltHoldMs)
                .putBoolean("auto_switch_driving", autoSwitchDriving)
                .putString("typed_history", hist.joinToString("\n"))
                .apply()
        } catch (_: Exception) {}
    }

    fun readLocalProfilesRaw(): String {
        val f = File(context.filesDir, "profiles.json")
        return if (f.exists()) f.readText() else "[]"
    }

    fun writeLocalProfilesRaw(raw: String) {
        if (raw.isNotBlank() && raw != "[]") {
            File(context.filesDir, "profiles.json").writeText(raw)
            profiles = ProfileStore.load(context)
            activeIndex = 0
        }
    }

    var activeTutorialKey by remember { mutableStateOf<String?>(null) }
    fun triggerTutorialIfNew(key: String) {
        if (!prefs.getBoolean("tut_done_$key", false) && !prefs.getBoolean("tut_skip_all", false)) {
            activeTutorialKey = key
        }
    }
    fun markTutorialDone(key: String) {
        prefs.edit().putBoolean("tut_done_$key", true).apply()
        if (activeTutorialKey == key) activeTutorialKey = null
    }
    fun skipAllTutorials() {
        prefs.edit().putBoolean("tut_skip_all", true).apply()
        activeTutorialKey = null
    }

    // Trigger Gameplay HUD tutorial once on first launch
    LaunchedEffect(showMenu) {
        if (!showMenu) {
            triggerTutorialIfNew("GAMEPLAY")
        }
    }

    LaunchedEffect(activeIndex) {
        if (activeProfile.motion.enabled) {
            CarGyroEngine.captureNextAsCenter()
        }
    }
    var newProfileName by remember { mutableStateOf("") }
    var showKeyVault by remember { mutableStateOf(false) }
    var vaultReplaceMode by remember { mutableStateOf(false) }
    var actionFxEnabled by remember { mutableStateOf(prefs.getBoolean("action_fx_enabled", true)) }
    LaunchedEffect(actionFxEnabled) {
        RoyalKeyVault.actionFxEnabled = actionFxEnabled
    }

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
                editMode = false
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

    // Two-way full profile library merge on port 55128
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

    LaunchedEffect(Unit) {
        onRegisterConnectionLost {
            if (connected) {
                ProfileSync.stopPollingPc()
                onDisconnect()
                connected = false
                connError = "PC RECEIVER STOPPED"
                showMenu = true
            }
        }
        runScan()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF07132B), Color(0xFF02040A), Color(0xFF000000))
                )
            )
    ) {
        // Subtle precision grid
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

        // Subtle center brand watermark
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "AEROPAD",
                color = Color.White.copy(alpha = 0.11f),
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
                    connected -> Color(0xFF22C55E).copy(alpha = 0.8f)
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

            // Empty-space laptop-style touchpad: move + single/double click + tap-drag + 2-finger right click
            if (!editMode) {
                val lookScope = rememberCoroutineScope()
                val latestTouchLeft by rememberUpdatedState(onTouchpadLeft)
                val latestTouchRight by rememberUpdatedState(onTouchpadRight)
                val latestMotionEnabled by rememberUpdatedState(activeProfile.motion.enabled)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            var stopJob: Job? = null
                            var activeClickJob: Job? = null
                            var lastTapUpMs = 0L
                            var lastTapPos = Offset.Zero

                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = true)
                                val downTime = System.currentTimeMillis()
                                val startPos = down.position
                                var lastPos = down.position
                                var totalMove = 0f
                                var movedBeyondSlop = false
                                var isDraggingHold = false

                                val ignoredIds = currentEvent.changes
                                    .filter { it.id != down.id && it.pressed && it.isConsumed }
                                    .map { it.id }
                                    .toSet()
                                val touchpadIds = mutableSetOf(down.id)
                                currentEvent.changes
                                    .filter { it.id != down.id && it.pressed && !it.isConsumed }
                                    .forEach { touchpadIds.add(it.id) }
                                var maxPointers = touchpadIds.size

                                val canDragOnMove = !latestMotionEnabled && (downTime - lastTapUpMs) in 1L..260L &&
                                    hypot(startPos.x - lastTapPos.x, startPos.y - lastTapPos.y) < 80f

                                while (true) {
                                    val event = awaitPointerEvent()
                                    for (ch in event.changes) {
                                        if (ch.id !in ignoredIds && ch.pressed && !ch.isConsumed) {
                                            touchpadIds.add(ch.id)
                                        }
                                    }
                                    val activeTouchpad = event.changes.filter { it.id in touchpadIds && it.pressed }
                                    if (activeTouchpad.size > maxPointers) {
                                        maxPointers = activeTouchpad.size
                                    }
                                    if (activeTouchpad.isEmpty()) break

                                    if (maxPointers == 1) {
                                        val change = activeTouchpad.firstOrNull { it.id == down.id }
                                        if (change != null && !change.isConsumed) {
                                            val dx = change.position.x - lastPos.x
                                            val dy = change.position.y - lastPos.y
                                            lastPos = change.position
                                            change.consume()

                                            if (dx != 0f || dy != 0f) {
                                                totalMove += hypot(dx, dy)
                                                val elapsed = System.currentTimeMillis() - downTime
                                                if (totalMove > 22f) {
                                                    movedBeyondSlop = true
                                                    if (canDragOnMove && !isDraggingHold) {
                                                        isDraggingHold = true
                                                        val prev = activeClickJob
                                                        activeClickJob = lookScope.launch {
                                                            if (prev != null && prev.isActive) {
                                                                prev.join()
                                                                delay(35)
                                                            }
                                                            if (isDraggingHold) latestTouchLeft(true)
                                                        }
                                                    }
                                                }
                                                // Guard against micro finger wobble during quick taps
                                                if (totalMove > 12f || elapsed >= 120L) {
                                                    val vx = (dx / 6f).coerceIn(-1f, 1f)
                                                    val vy = (dy / 6f).coerceIn(-1f, 1f)
                                                    onRightStick((vx * lookSensitivity).coerceIn(-1f, 1f), (vy * lookSensitivity).coerceIn(-1f, 1f))
                                                    stopJob?.cancel()
                                                    stopJob = lookScope.launch {
                                                        delay(25)
                                                        onRightStick(0f, 0f)
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        activeTouchpad.forEach { if (!it.isConsumed) it.consume() }
                                    }
                                }

                                stopJob?.cancel()
                                onRightStick(0f, 0f)
                                val upTime = System.currentTimeMillis()
                                val duration = upTime - downTime

                                when {
                                    isDraggingHold -> {
                                        isDraggingHold = false
                                        lastTapUpMs = 0L
                                        val prev = activeClickJob
                                        activeClickJob = lookScope.launch {
                                            prev?.join()
                                            latestTouchLeft(false)
                                        }
                                    }
                                    !latestMotionEnabled && maxPointers >= 2 && duration <= 280L && totalMove < 40f -> {
                                        lastTapUpMs = 0L
                                        val prev = activeClickJob
                                        activeClickJob = lookScope.launch {
                                            prev?.join()
                                            latestTouchRight(true)
                                            delay(45)
                                            latestTouchRight(false)
                                        }
                                    }
                                    !latestMotionEnabled && maxPointers == 1 && !movedBeyondSlop && duration <= 220L -> {
                                        lastTapUpMs = upTime
                                        lastTapPos = startPos
                                        val prev = activeClickJob
                                        activeClickJob = lookScope.launch {
                                            if (prev != null && prev.isActive) {
                                                prev.join()
                                                delay(40)
                                            }
                                            latestTouchLeft(true)
                                            delay(45)
                                            latestTouchLeft(false)
                                        }
                                    }
                                }
                            }
                        }
                )
            }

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
                    onPressChange = { pressed ->
                        onButtonChange(btn.bitIndex, pressed)
                        val nowMs = System.currentTimeMillis()
                        if (!pressed && autoSwitchDriving && btn.key.equals("KeyF", ignoreCase = true) && nowMs - lastCarSwitchMs > 1000L) {
                            lastCarSwitchMs = nowMs
                            val drivingIdx = profiles.indexOfFirst {
                                it.id == "gta-driving" || it.name.equals("GTA Driving", ignoreCase = true)
                            }
                            if (drivingIdx != -1 && profiles.size > 1) {
                                val targetIdx = if (activeIndex == drivingIdx) {
                                    if (lastWalkIndex in profiles.indices && lastWalkIndex != drivingIdx) lastWalkIndex
                                    else profiles.indices.firstOrNull { it != drivingIdx } ?: 0
                                } else {
                                    lastWalkIndex = activeIndex
                                    drivingIdx
                                }
                                activeIndex = targetIdx
                                selectedItemId = null
                                if (connected) onSyncProfile(ipText.trim(), profiles[targetIdx])
                            }
                        }
                    },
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

        // Compact floating pill HUD during gameplay
        if (!showMenu && !editMode) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xD909101E))
                    .border(1.dp, Color(0xD91E2B4A), RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.clickable {
                        showSensPanel = false
                        showMenu = true
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (connected) Color(0xFF22C55E) else Color(0xFF64748B))
                    )
                    Text(
                        text = "MENU",
                        color = Color(0xFFF1F5F9),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )
                }

                if (connected) {
                    val pingColor = when {
                        pingMs in 1..25 -> Color(0xFF4ADE80)
                        pingMs in 26..60 -> Color(0xFFFBBF24)
                        else -> Color(0xFFF87171)
                    }
                    Text(
                        text = if (pingMs > 0) "${pingMs}ms" else "--ms",
                        color = pingColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                if (profiles.size > 1) {
                    val drivingIdx = profiles.indexOfFirst {
                        it.id == "gta-driving" || it.name.equals("GTA Driving", ignoreCase = true)
                    }
                    val isDriving = drivingIdx != -1 && activeIndex == drivingIdx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isDriving) Color(0x33F59E0B) else Color(0x3338BDF8))
                            .border(1.dp, if (isDriving) Color(0x99F59E0B) else Color(0x9938BDF8), RoundedCornerShape(12.dp))
                            .clickable {
                                val targetIdx = if (drivingIdx != -1) {
                                    if (isDriving) {
                                        if (lastWalkIndex in profiles.indices && lastWalkIndex != drivingIdx) lastWalkIndex
                                        else profiles.indices.firstOrNull { it != drivingIdx } ?: 0
                                    } else {
                                        lastWalkIndex = activeIndex
                                        drivingIdx
                                    }
                                } else {
                                    (activeIndex + 1) % profiles.size
                                }
                                activeIndex = targetIdx
                                selectedItemId = null
                                if (connected) onSyncProfile(ipText.trim(), profiles[targetIdx])
                            }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        val pillLabel = if (drivingIdx != -1) {
                            if (isDriving) "🚶 WALK" else "🚗 CAR"
                        } else {
                            "⇄ ${activeProfile.name.take(10).uppercase()}"
                        }
                        Text(
                            pillLabel,
                            color = if (isDriving) Color(0xFFFCD34D) else Color(0xFF7DD3FC),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (activeProfile.motion.enabled) {
                    val holdOptions = listOf(300L, 500L, 1000L, 2000L, 3000L, 4000L, 0L)
                    val holdLabel = when (tiltHoldMs) {
                        0L -> "HOLD ∞"
                        in 1L..999L -> "HOLD 0.${tiltHoldMs / 100}s"
                        else -> "HOLD ${tiltHoldMs / 1000}s"
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x3310B981))
                            .border(1.dp, Color(0x9910B981), RoundedCornerShape(12.dp))
                            .clickable {
                                val curIdx = holdOptions.indexOf(tiltHoldMs)
                                val nextMs = holdOptions[(curIdx + 1) % holdOptions.size]
                                tiltHoldMs = nextMs
                                GyroController.maxHoldMs = nextMs
                                prefs.edit().putLong("tilt_hold_ms", nextMs).apply()
                            }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(holdLabel, color = Color(0xFF6EE7B7), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x33A855F7))
                        .border(1.dp, Color(0x99A855F7), RoundedCornerShape(12.dp))
                        .clickable { showLookSensPanel = !showLookSensPanel }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("360° ${(lookSensitivity * 100).toInt()}%", color = Color(0xFFD8B4FE), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x3322C55E))
                        .border(1.dp, Color(0x9922C55E), RoundedCornerShape(12.dp))
                        .clickable { showTypeDialog = true }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("⌨ TYPE", color = Color(0xFF4ADE80), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }

                if (activeProfile.motion.enabled) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x33F59E0B))
                            .border(1.dp, Color(0x99F59E0B), RoundedCornerShape(12.dp))
                            .clickable { onRecenter() }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("⌖ CENTER", color = Color(0xFFFBBF24), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x3338BDF8))
                            .border(1.dp, Color(0x9938BDF8), RoundedCornerShape(12.dp))
                            .clickable { showSensPanel = !showSensPanel }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("${"%.1f".format(activeProfile.motion.sensitivity)}x", color = Color(0xFF38BDF8), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Quick floating sensitivity slider overlay during racing gameplay
        if (showLookSensPanel && !showMenu && !editMode) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xE60F172A))
                    .border(1.dp, Color(0x99A855F7), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("360° LOOK", color = Color(0xFFD8B4FE), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Slider(
                    value = lookSensitivity,
                    onValueChange = {
                        lookSensitivity = it
                        prefs.edit().putFloat("look_sens", it).apply()
                    },
                    valueRange = 0.10f..1.50f,
                    modifier = Modifier.width(150.dp)
                )
                Text("${(lookSensitivity * 100).toInt()}%", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (showSensPanel && !showMenu && !editMode && activeProfile.motion.enabled) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 44.dp)
                    .width(270.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF009101E))
                    .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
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

        // Clean Categorized Tabbed Command Drawer (Never Congested)
        if (showMenu || editMode) {
            Column(
                modifier = Modifier
                    .align(if (editMode && editBarBottom) Alignment.BottomCenter else Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color(0xF2060B15))
                    .border(1.dp, Color(0xD91E2B4A))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Top Row: Clean Category Tabs + Active Profile Badge + Play/Hide
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val tabs = listOf(
                            Triple("CONNECT", "CONNECT", if (connected) Color(0xFF22C55E) else Color(0xFF38BDF8)),
                            Triple("PROFILES", "PROFILES", Color(0xFF6366F1)),
                            Triple("SETTINGS", "SETTINGS", Color(0xFFA855F7)),
                            Triple("ADVANCED", "ADVANCED", Color(0xFF10B981)),
                            Triple("LAYOUT", "EDIT LAYOUT", Color(0xFFF59E0B))
                        )
                        tabs.forEach { (id, label, accent) ->
                            val isSelected = activeTab == id
                            HudChipButton(
                                text = label,
                                bg = if (isSelected) accent.copy(alpha = 0.25f) else Color(0xEB141D31),
                                border = if (isSelected) accent else Color(0xD91E2B4A),
                                textColor = if (isSelected) Color.White else Color(0xFF94A3B8),
                                onClick = {
                                    activeTab = id
                                    val nowEdit = (id == "LAYOUT")
                                    if (editMode && !nowEdit) {
                                        editBarBottom = false
                                        selectedItemId = null
                                        if (connected) onSyncProfile(ipText.trim(), latestProfile)
                                    }
                                    editMode = nowEdit
                                }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        if (editMode) {
                            HudChipButton(
                                text = "DONE",
                                bg = Color(0xFF10B981),
                                border = Color(0xFF4ADE80),
                                onClick = {
                                    editMode = false
                                    editBarBottom = false
                                    selectedItemId = null
                                    activeTab = "CONNECT"
                                    if (connected) onSyncProfile(ipText.trim(), latestProfile)
                                }
                            )
                        } else {
                            HudChipButton(
                                text = "▶ PLAY",
                                bg = Color(0xD91E2B4A),
                                border = Color(0xFF38BDF8),
                                textColor = Color(0xFF38BDF8),
                                onClick = { showMenu = false }
                            )
                        }
                    }
                }

                // Sub-Panel: Shows ONLY the choices for the selected category tab
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0B1221))
                        .border(1.dp, Color(0xD91E2B4A), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    when (activeTab) {
                        "CONNECT" -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                HudChipButton(
                                    text = "⌨ TYPE",
                                    bg = Color(0xFF14532D),
                                    border = Color(0xFF4ADE80),
                                    onClick = { showTypeDialog = true }
                                )
                                Row(
                                    modifier = Modifier
                                        .width(154.dp)
                                        .height(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF050912))
                                        .border(1.dp, Color(0xFF33476E), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 9.dp),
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
                                    text = if (scanning) "SCANNING..." else "AUTO SCAN",
                                    bg = Color(0xD91E2B4A),
                                    border = Color(0xFF33476E),
                                    enabled = !connected && !scanning,
                                    onClick = { runScan() }
                                )

                                HudChipButton(
                                    text = "QR SCAN",
                                    bg = Color(0xFF312E81),
                                    border = Color(0xFF6366F1),
                                    enabled = !connected,
                                    onClick = { scanQrAndConnect() }
                                )

                                HudChipButton(
                                    text = when {
                                        connected -> "DISCONNECT"
                                        connecting -> "CONNECTING..."
                                        else -> "CONNECT"
                                    },
                                    bg = if (connected) Color(0xFFDC2626) else Color(0xFF10B981),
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
                                        text = updateProgress?.let { "$it%" } ?: "⬇ UPD v${rel.version}",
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
                                        bg = Color(0xEB141D31),
                                        border = Color(0xFF33476E),
                                        textColor = if (checkingUpdate) Color(0xFF38BDF8) else Color(0xFF94A3B8),
                                        enabled = !checkingUpdate,
                                        onClick = { checkUpdatesNow(reopenDialog = true) }
                                    )
                                }
                            }
                        }

                        "PROFILES" -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                profiles.forEachIndexed { idx, prof ->
                                    val isActive = idx == activeIndex
                                    HudChipButton(
                                        text = if (isActive) "● ${prof.name}" else prof.name,
                                        bg = if (isActive) Color(0xFF4F46E5) else Color(0xFF141D31),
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
                                    text = "+ NEW PROFILE",
                                    bg = Color(0xFF1E3A8A),
                                    border = Color(0xFF60A5FA),
                                    onClick = {
                                        newProfileName = ""
                                        showNewProfileDialog = true
                                    }
                                )
                                HudChipButton(
                                    text = "PRESETS",
                                    bg = Color(0xFF312E81),
                                    border = Color(0xFF818CF8),
                                    onClick = { showPresetsDialog = true }
                                )
                            }
                        }

                        "SETTINGS" -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                HudChipButton(
                                    text = if (activeProfile.motion.enabled) "TILT STEER: ON" else "TILT STEER: OFF",
                                    bg = if (activeProfile.motion.enabled) Color(0xFF0369A1) else Color(0xD91E2B4A),
                                    border = if (activeProfile.motion.enabled) Color(0xFF38BDF8) else Color(0xFF33476E),
                                    onClick = {
                                        val m = activeProfile.motion
                                        updateActiveProfile { it.copy(motion = m.copy(enabled = !m.enabled)) }
                                    }
                                )

                                if (activeProfile.motion.enabled) {
                                    HudChipButton(
                                        text = "SENS -",
                                        bg = Color(0xD91E2B4A),
                                        border = Color(0xFF475569),
                                        onClick = {
                                            val nextS = (((activeProfile.motion.sensitivity - 0.1f) * 10f).roundToInt() / 10f).coerceIn(0.5f, 2.5f)
                                            updateActiveProfile { it.copy(motion = it.motion.copy(sensitivity = nextS)) }
                                        }
                                    )
                                    HudChipButton(
                                        text = "SENS ${"%.1f".format(activeProfile.motion.sensitivity)}x",
                                        bg = Color(0xEB141D31),
                                        border = Color(0xFF38BDF8),
                                        textColor = Color(0xFF38BDF8),
                                        onClick = {
                                            updateActiveProfile { it.copy(motion = it.motion.copy(sensitivity = 1.0f)) }
                                        }
                                    )
                                    HudChipButton(
                                        text = "SENS +",
                                        bg = Color(0xD91E2B4A),
                                        border = Color(0xFF475569),
                                        onClick = {
                                            val nextS = (((activeProfile.motion.sensitivity + 0.1f) * 10f).roundToInt() / 10f).coerceIn(0.5f, 2.5f)
                                            updateActiveProfile { it.copy(motion = it.motion.copy(sensitivity = nextS)) }
                                        }
                                    )
                                    HudChipButton(
                                        text = if (activeProfile.motion.invert) "INVERT: ON" else "INVERT: OFF",
                                        bg = if (activeProfile.motion.invert) Color(0xFF9A3412) else Color(0xD91E2B4A),
                                        border = if (activeProfile.motion.invert) Color(0xFFFB923C) else Color(0xFF33476E),
                                        onClick = {
                                            val m = activeProfile.motion
                                            updateActiveProfile { it.copy(motion = m.copy(invert = !m.invert)) }
                                        }
                                    )
                                }

                                Box(modifier = Modifier.width(1.dp).height(20.dp).background(Color(0xFF33476E)))

                                HudChipButton(
                                    text = "L-STICK: ${activeProfile.leftStick.mode.uppercase()}",
                                    bg = if (activeProfile.leftStick.enabled) Color(0xFF0C4A6E) else Color(0xEB141D31),
                                    border = if (activeProfile.leftStick.enabled) Color(0xFF38BDF8) else Color(0xFF33476E),
                                    onClick = {
                                        val (en, mode) = nextStickMode(activeProfile.leftStick.mode)
                                        updateActiveProfile { it.copy(leftStick = it.leftStick.copy(enabled = en, mode = mode)) }
                                    }
                                )

                                HudChipButton(
                                    text = "R-STICK: ${activeProfile.rightStick.mode.uppercase()}",
                                    bg = if (activeProfile.rightStick.enabled) Color(0xFF4C1D95) else Color(0xEB141D31),
                                    border = if (activeProfile.rightStick.enabled) Color(0xFFA855F7) else Color(0xFF33476E),
                                    onClick = {
                                        val (en, mode) = nextStickMode(activeProfile.rightStick.mode)
                                        updateActiveProfile { it.copy(rightStick = it.rightStick.copy(enabled = en, mode = mode)) }
                                    }
                                )

                                HudChipButton(
                                    text = if (autoRotate) "ROTATE: AUTO" else "ROTATE: LOCK",
                                    bg = Color(0xD91E2B4A),
                                    border = Color(0xFF475569),
                                    onClick = onToggleRotate
                                )
                            }
                        }

                        "ADVANCED" -> {
                            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                            var batteryUnrestricted by remember {
                                mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) == true)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                HudChipButton(
                                    text = if (batteryUnrestricted) "BATTERY: UNRESTRICTED ✓" else "DISABLE BATTERY OPT",
                                    bg = if (batteryUnrestricted) Color(0xFF14532D) else Color(0xFF9A3412),
                                    border = if (batteryUnrestricted) Color(0xFF4ADE80) else Color(0xFFFB923C),
                                    onClick = {
                                        try {
                                            val intent = Intent(
                                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                Uri.parse("package:${context.packageName}")
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            context.startActivity(intent)
                                        } catch (_: Exception) {
                                            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            context.startActivity(fallback)
                                        }
                                        batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                                    }
                                )

                                HudChipButton(
                                    text = "APP BATTERY SETTINGS",
                                    bg = Color(0xD91E2B4A),
                                    border = Color(0xFF38BDF8),
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }
                                )

                                HudChipButton(
                                    text = if (autoSwitchDriving) "AUTO CAR SWITCH (F): ON" else "AUTO CAR SWITCH (F): OFF",
                                    bg = if (autoSwitchDriving) Color(0xFF14532D) else Color(0xD91E2B4A),
                                    border = if (autoSwitchDriving) Color(0xFF4ADE80) else Color(0xFF475569),
                                    onClick = {
                                        autoSwitchDriving = !autoSwitchDriving
                                        prefs.edit().putBoolean("auto_switch_driving", autoSwitchDriving).apply()
                                    }
                                )

                                HudChipButton(
                                    text = "RESET TUTORIALS",
                                    bg = Color(0xD91E2B4A),
                                    border = Color(0xFF64748B),
                                    onClick = {
                                        prefs.edit()
                                            .putBoolean("tut_skip_all", false)
                                            .remove("tut_done_GAMEPLAY")
                                            .remove("tut_done_CONNECT")
                                            .remove("tut_done_PROFILES")
                                            .remove("tut_done_SETTINGS")
                                            .remove("tut_done_ADVANCED")
                                            .remove("tut_done_LAYOUT")
                                            .apply()
                                        activeTutorialKey = "ADVANCED"
                                    }
                                )

                                HudChipButton(
                                    text = if (loggedInEmail.isNotEmpty()) "ACCOUNT: ${loggedInEmail.substringBefore("@").take(10).uppercase()}" else "LOGIN / CLOUD SYNC",
                                    bg = if (loggedInEmail.isNotEmpty()) Color(0xFF0C4A6E) else Color(0xFF312E81),
                                    border = if (loggedInEmail.isNotEmpty()) Color(0xFF38BDF8) else Color(0xFF818CF8),
                                    onClick = {
                                        authStatus = ""
                                        showAccountDialog = true
                                    }
                                )

                                HudChipButton(
                                    text = "CONTACT VPIQ",
                                    bg = Color(0xD91E2B4A),
                                    border = Color(0xFF38BDF8),
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://vpiq-official.vercel.app"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }
                                )

                                HudChipButton(
                                    text = if (lockReconnectEnabled) "LOCK RECONNECT: ON" else "LOCK RECONNECT: OFF",
                                    bg = if (lockReconnectEnabled) Color(0xFF063B2D) else Color(0xD91E2B4A),
                                    border = if (lockReconnectEnabled) Color(0xFF10B981) else Color(0xFF64748B),
                                    onClick = {
                                        lockReconnectEnabled = !lockReconnectEnabled
                                        prefs.edit().putBoolean("lock_auto_reconnect", lockReconnectEnabled).apply()
                                    }
                                )

                                HudChipButton(
                                    text = "🚗 CAR GYRO",
                                    bg = Color(0xFF063B2D),
                                    border = Color(0xFF34D399),
                                    onClick = {
                                        showMenu = false
                                        showCarGyroDialog = true
                                    }
                                )

                                HudChipButton(
                                    text = "WI-FI SETTINGS",
                                    bg = Color(0xD91E2B4A),
                                    border = Color(0xFF475569),
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_WIFI_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }
                                )
                            }
                        }

                        else -> { // LAYOUT (Edit Mode)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                HudChipButton(
                                    text = "↕ DOCK BAR",
                                    bg = Color(0xFF33476E),
                                    border = Color(0xFF64748B),
                                    onClick = { editBarBottom = !editBarBottom }
                                )
                                HudChipButton(
                                    text = "ROYAL VAULT",
                                    bg = Color(0xFF4F46E5),
                                    border = Color(0xFFFACC15),
                                    onClick = {
                                        vaultReplaceMode = false
                                        showKeyVault = true
                                    }
                                )
                                HudChipButton(
                                    text = if (actionFxEnabled) "FX: ON" else "GLOW ONLY",
                                    bg = if (actionFxEnabled) Color(0xFF6D28D9) else Color(0xFF1E293B),
                                    border = if (actionFxEnabled) Color(0xFFA855F7) else Color(0xFF64748B),
                                    onClick = {
                                        actionFxEnabled = !actionFxEnabled
                                        prefs.edit().putBoolean("action_fx_enabled", actionFxEnabled).apply()
                                    }
                                )
                                if (showKeyVault) {
                                    androidx.compose.ui.window.Dialog(
                                        onDismissRequest = { showKeyVault = false },
                                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                                    ) {
                                        RoyalKeyVaultDialog(
                                            onDismiss = { showKeyVault = false },
                                            onSelectTemplate = { tpl ->
                                                val targetId = selectedItemId
                                                if (vaultReplaceMode && targetId != null && targetId != "wheel") {
                                                    updateActiveProfile { prof ->
                                                        prof.copy(
                                                            controls = prof.controls.map { c ->
                                                                if (c.id == targetId) {
                                                                    c.copy(
                                                                        label = tpl.label,
                                                                        icon = tpl.iconId,
                                                                        fx = tpl.fx.id,
                                                                        colorHex = tpl.colorLong,
                                                                        shape = if (tpl.preferCircle) "circle" else "rect"
                                                                    )
                                                                } else c
                                                            }
                                                        )
                                                    }
                                                } else {
                                                    val used = activeProfile.controls.map { it.bitIndex }.toSet()
                                                    val nextBit = (0..31).firstOrNull { it !in used } ?: activeProfile.controls.size
                                                    val newBtn = ControlButton(
                                                        id = "${tpl.iconId}_${System.currentTimeMillis() % 10000}",
                                                        bitIndex = nextBit,
                                                        label = tpl.label,
                                                        key = tpl.defaultKey,
                                                        x = 0.44f,
                                                        y = 0.42f,
                                                        width = if (tpl.preferCircle) 0.088f else 0.115f,
                                                        height = if (tpl.preferCircle) 0.145f else 0.125f,
                                                        colorHex = tpl.colorLong,
                                                        shape = if (tpl.preferCircle) "circle" else "rect",
                                                        icon = tpl.iconId,
                                                        fx = tpl.fx.id
                                                    )
                                                    updateActiveProfile { it.copy(controls = it.controls + newBtn) }
                                                    selectedItemId = newBtn.id
                                                }
                                                showKeyVault = false
                                            }
                                        )
                                    }
                                }
                                HudChipButton(
                                    text = "+ ADD KEY",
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
                                        text = "WHEEL +",
                                        bg = Color(0xD91E2B4A),
                                        border = Color(0xFF38BDF8),
                                        onClick = {
                                            updateActiveProfile { prof ->
                                                val ns = (prof.motion.wheelSize + 0.02f).coerceIn(0.14f, 0.36f)
                                                prof.copy(motion = prof.motion.copy(wheelSize = ns))
                                            }
                                        }
                                    )
                                    HudChipButton(
                                        text = "WHEEL -",
                                        bg = Color(0xD91E2B4A),
                                        border = Color(0xFF38BDF8),
                                        onClick = {
                                            updateActiveProfile { prof ->
                                                val ns = (prof.motion.wheelSize - 0.02f).coerceIn(0.14f, 0.36f)
                                                prof.copy(motion = prof.motion.copy(wheelSize = ns))
                                            }
                                        }
                                    )
                                } else {
                                    val selBtn = selectedItemId?.let { id -> activeProfile.controls.firstOrNull { it.id == id } }
                                    if (selBtn != null) {
                                        HudChipButton(
                                            text = "ICON",
                                            bg = Color(0xFF312E81),
                                            border = Color(0xFFFACC15),
                                            onClick = {
                                                vaultReplaceMode = true
                                                showKeyVault = true
                                            }
                                        )
                                        val curFx = KeyFxType.fromId(selBtn.fx)
                                        HudChipButton(
                                            text = "FX: ${curFx.id.uppercase()}",
                                            bg = Color(0xFF4C1D95),
                                            border = Color(0xFFC084FC),
                                            onClick = {
                                                val allFx = KeyFxType.entries
                                                val nextFx = allFx[(allFx.indexOf(curFx) + 1) % allFx.size]
                                                updateActiveProfile { prof ->
                                                    prof.copy(
                                                        controls = prof.controls.map { c ->
                                                            if (c.id == selBtn.id) c.copy(fx = nextFx.id) else c
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                        HudChipButton(
                                            text = "COLOR",
                                            bg = resolveVibrantAccent(selBtn).copy(alpha = 0.35f),
                                            border = resolveVibrantAccent(selBtn),
                                            onClick = {
                                                val nextCol = nextKeyColor(selBtn.colorHex)
                                                updateActiveProfile { prof ->
                                                    prof.copy(controls = prof.controls.map {
                                                        if (it.id == selBtn.id) it.copy(colorHex = nextCol) else it
                                                    })
                                                }
                                            }
                                        )
                                        HudChipButton(
                                            text = "SHAPE: ${selBtn.shape.uppercase()}",
                                            bg = Color(0xD91E2B4A),
                                            border = Color(0xFF38BDF8),
                                            onClick = {
                                                val nextShape = nextButtonShape(selBtn.shape)
                                                updateActiveProfile { prof ->
                                                    prof.copy(controls = prof.controls.map {
                                                        if (it.id == selBtn.id) it.copy(shape = nextShape) else it
                                                    })
                                                }
                                            }
                                        )
                                        HudChipButton(
                                            text = "SIZE +",
                                            bg = Color(0xD91E2B4A),
                                            border = Color(0xFF64748B),
                                            onClick = {
                                                updateActiveProfile { prof ->
                                                    prof.copy(controls = prof.controls.map {
                                                        if (it.id == selBtn.id) it.copy(
                                                            width = (it.width + 0.015f).coerceIn(0.05f, 0.32f),
                                                            height = (it.height + 0.02f).coerceIn(0.07f, 0.45f)
                                                        ) else it
                                                    })
                                                }
                                            }
                                        )
                                        HudChipButton(
                                            text = "SIZE -",
                                            bg = Color(0xD91E2B4A),
                                            border = Color(0xFF64748B),
                                            onClick = {
                                                updateActiveProfile { prof ->
                                                    prof.copy(controls = prof.controls.map {
                                                        if (it.id == selBtn.id) it.copy(
                                                            width = (it.width - 0.015f).coerceIn(0.05f, 0.32f),
                                                            height = (it.height - 0.02f).coerceIn(0.07f, 0.45f)
                                                        ) else it
                                                    })
                                                }
                                            }
                                        )
                                        HudChipButton(
                                            text = "DELETE",
                                            bg = Color(0xFF991B1B),
                                            border = Color(0xFFF87171),
                                            onClick = {
                                                updateActiveProfile { prof ->
                                                    prof.copy(controls = prof.controls.filterNot { it.id == selBtn.id })
                                                }
                                                selectedItemId = null
                                            }
                                        )
                                    } else {
                                        Text(
                                            text = "Drag any key, stick, or wheel to move · Tap a key to edit bind & color",
                                            color = Color(0xFF94A3B8),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Keyboard / Cheat Code Typing Popup (with scrollable history)
        if (showTypeDialog) {
            AlertDialog(
                onDismissRequest = { showTypeDialog = false },
                containerColor = Color(0xEB141D31),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = { Text("Type Word or Cheat Code", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = typeInput,
                            onValueChange = { typeInput = it },
                            singleLine = true,
                            label = { Text("Enter text or cheat code (e.g. HESOYAM)") },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF38BDF8),
                                unfocusedBorderColor = Color(0xFF33476E),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { typeAutoEnter = !typeAutoEnter }
                        ) {
                            Checkbox(
                                checked = typeAutoEnter,
                                onCheckedChange = { typeAutoEnter = it },
                                colors = CheckboxDefaults.colors(checkedColor = Color(0xFF22C55E))
                            )
                            Text("Press Enter after typing", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                        }
                        if (typedHistory.isNotEmpty()) {
                            Text("RECENT (SCROLL & TAP TO SEND)", color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            typedHistory.forEach { item ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xD91E2B4A))
                                        .border(1.dp, Color(0xFF33476E), RoundedCornerShape(8.dp))
                                        .clickable {
                                            onSendText(ipText.trim(), item, typeAutoEnter)
                                            showTypeDialog = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                ) {
                                    Text(item, color = Color(0xFFE2E8F0), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        onClick = {
                            val clean = typeInput.trim()
                            if (clean.isNotEmpty()) {
                                onSendText(ipText.trim(), clean, typeAutoEnter)
                                val updated = (listOf(clean) + typedHistory.filter { it != clean }).take(20)
                                typedHistory = updated
                                prefs.edit().putString("typed_history", updated.joinToString("\n")).apply()
                                typeInput = ""
                                showTypeDialog = false
                            }
                        }
                    ) { Text("Send to PC") }
                },
                dismissButton = {
                    TextButton(onClick = { showTypeDialog = false }) {
                        Text("Close", color = Color(0xFF94A3B8))
                    }
                }
            )
        }

        // Preset Profiles Picker Dialog
        if (showPresetsDialog) {
            val base = activeProfile
            val c0 = base.controls.firstOrNull()
            val presetBuilders = if (c0 != null) listOf(
                "GTA Walking (Sticks + CAR F)" to {
                    base.copy(
                        id = "preset-gta-walk-${System.currentTimeMillis()}",
                        name = "GTA Walking",
                        motion = base.motion.copy(enabled = false),
                        leftStick = base.leftStick.copy(enabled = true),
                        rightStick = base.rightStick.copy(enabled = false),
                        controls = listOf(
                            c0.copy(id = "jump", label = "JUMP", key = "Space", bitIndex = 0, x = 0.84f, y = 0.68f, width = 0.11f, height = 0.16f),
                            c0.copy(id = "sprint", label = "RUN", key = "ShiftLeft", bitIndex = 1, x = 0.71f, y = 0.68f, width = 0.11f, height = 0.16f),
                            c0.copy(id = "shoot", label = "FIRE", key = "MouseLeft", bitIndex = 2, x = 0.84f, y = 0.46f, width = 0.11f, height = 0.18f),
                            c0.copy(id = "aim", label = "AIM", key = "MouseRight", bitIndex = 3, x = 0.71f, y = 0.46f, width = 0.11f, height = 0.18f),
                            c0.copy(id = "reload", label = "R", key = "KeyR", bitIndex = 4, x = 0.84f, y = 0.24f, width = 0.10f, height = 0.14f),
                            c0.copy(id = "enter_car", label = "CAR F", key = "KeyF", bitIndex = 5, x = 0.04f, y = 0.18f, width = 0.10f, height = 0.14f),
                            c0.copy(id = "enter", label = "ENTER", key = "Enter", bitIndex = 6, x = 0.16f, y = 0.18f, width = 0.10f, height = 0.14f),
                            c0.copy(id = "crouch", label = "CTRL", key = "CtrlLeft", bitIndex = 7, x = 0.58f, y = 0.68f, width = 0.10f, height = 0.15f)
                        )
                    )
                },
                "GTA Driving (Tilt Steer + Pedals)" to {
                    base.copy(
                        id = "gta-driving",
                        name = "GTA Driving",
                        motion = base.motion.copy(enabled = true),
                        leftStick = base.leftStick.copy(enabled = false),
                        rightStick = base.rightStick.copy(enabled = false),
                        controls = listOf(
                            c0.copy(id = "gas", label = "GAS", key = "KeyW", bitIndex = 0, x = 0.84f, y = 0.56f, width = 0.13f, height = 0.34f),
                            c0.copy(id = "brake", label = "BRAKE", key = "KeyS", bitIndex = 1, x = 0.03f, y = 0.56f, width = 0.13f, height = 0.34f),
                            c0.copy(id = "handbrake", label = "DRIFT", key = "Space", bitIndex = 2, x = 0.69f, y = 0.72f, width = 0.12f, height = 0.18f),
                            c0.copy(id = "exit_car", label = "EXIT F", key = "KeyF", bitIndex = 3, x = 0.04f, y = 0.18f, width = 0.10f, height = 0.14f),
                            c0.copy(id = "horn", label = "HORN", key = "KeyE", bitIndex = 4, x = 0.17f, y = 0.74f, width = 0.10f, height = 0.15f),
                            c0.copy(id = "cam", label = "CAM V", key = "KeyV", bitIndex = 5, x = 0.86f, y = 0.18f, width = 0.10f, height = 0.14f),
                            c0.copy(id = "look_back", label = "REAR C", key = "KeyC", bitIndex = 6, x = 0.74f, y = 0.18f, width = 0.10f, height = 0.14f),
                            c0.copy(id = "boost", label = "NITRO", key = "ShiftLeft", bitIndex = 7, x = 0.69f, y = 0.52f, width = 0.12f, height = 0.16f)
                        )
                    )
                },
                "FPS Shooter (WASD + 360° Aim)" to {
                    base.copy(
                        id = "preset-fps-${System.currentTimeMillis()}",
                        name = "FPS Shooter",
                        motion = base.motion.copy(enabled = false),
                        leftStick = base.leftStick.copy(enabled = true),
                        rightStick = base.rightStick.copy(enabled = false),
                        controls = listOf(
                            c0.copy(id = "fire", label = "FIRE", key = "MouseLeft", bitIndex = 0, x = 0.83f, y = 0.54f, width = 0.13f, height = 0.24f),
                            c0.copy(id = "ads", label = "ADS", key = "MouseRight", bitIndex = 1, x = 0.69f, y = 0.54f, width = 0.12f, height = 0.20f),
                            c0.copy(id = "jump", label = "JUMP", key = "Space", bitIndex = 2, x = 0.84f, y = 0.26f, width = 0.11f, height = 0.16f),
                            c0.copy(id = "reload", label = "RELOAD", key = "KeyR", bitIndex = 3, x = 0.70f, y = 0.26f, width = 0.11f, height = 0.16f),
                            c0.copy(id = "crouch", label = "CROUCH", key = "KeyC", bitIndex = 4, x = 0.57f, y = 0.70f, width = 0.10f, height = 0.15f),
                            c0.copy(id = "use", label = "USE E", key = "KeyE", bitIndex = 5, x = 0.04f, y = 0.20f, width = 0.10f, height = 0.14f)
                        )
                    )
                },
                "Racing Wheel (Pure Tilt + Pedals)" to {
                    base.copy(
                        id = "preset-racing-${System.currentTimeMillis()}",
                        name = "Racing Wheel",
                        motion = base.motion.copy(enabled = true),
                        leftStick = base.leftStick.copy(enabled = false),
                        rightStick = base.rightStick.copy(enabled = false),
                        controls = listOf(
                            c0.copy(id = "gas", label = "GAS", key = "KeyW", bitIndex = 0, x = 0.83f, y = 0.48f, width = 0.14f, height = 0.42f),
                            c0.copy(id = "brake", label = "BRAKE", key = "KeyS", bitIndex = 1, x = 0.03f, y = 0.48f, width = 0.14f, height = 0.42f),
                            c0.copy(id = "drift", label = "DRIFT", key = "Space", bitIndex = 2, x = 0.68f, y = 0.72f, width = 0.12f, height = 0.18f),
                            c0.copy(id = "nitro", label = "NOS", key = "ShiftLeft", bitIndex = 3, x = 0.68f, y = 0.48f, width = 0.12f, height = 0.18f),
                            c0.copy(id = "cam", label = "CAM", key = "KeyC", bitIndex = 4, x = 0.85f, y = 0.18f, width = 0.10f, height = 0.14f)
                        )
                    )
                }
            ) else emptyList()

            AlertDialog(
                onDismissRequest = { showPresetsDialog = false },
                containerColor = Color(0xEB141D31),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = { Text("Preset Profiles", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        presetBuilders.forEach { (title, buildPreset) ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xD91E2B4A))
                                    .border(1.dp, Color(0xFF33476E), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    HudChipButton(
                                        text = "APPLY TO CURRENT",
                                        bg = Color(0xFF4F46E5),
                                        border = Color(0xFF38BDF8),
                                        onClick = {
                                            val built = buildPreset()
                                            val updated = profiles.toMutableList()
                                            updated[activeIndex] = built.copy(id = activeProfile.id, name = activeProfile.name)
                                            profiles = updated
                                            ProfileStore.save(context, profiles)
                                            if (connected) onSyncProfile(ipText.trim(), profiles[activeIndex])
                                            showPresetsDialog = false
                                        }
                                    )
                                    HudChipButton(
                                        text = "+ ADD AS NEW",
                                        bg = Color(0xFF10B981),
                                        border = Color(0xFF4ADE80),
                                        onClick = {
                                            val built = buildPreset()
                                            profiles = profiles + built
                                            activeIndex = profiles.lastIndex
                                            ProfileStore.save(context, profiles)
                                            if (connected) onSyncProfile(ipText.trim(), built)
                                            showPresetsDialog = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showPresetsDialog = false }) {
                        Text("Close", color = Color(0xFF94A3B8))
                    }
                }
            )
        }

        // One-Time Contextual Tutorial Popup
        if (activeTutorialKey != null) {
            val tKey = activeTutorialKey!!
            val (tTitle, tBody) = when (tKey) {
                "GAMEPLAY" -> "Gameplay HUD Quick Guide" to (
                    "• Empty Space: Swipe anywhere on empty screen to look 360°.\n" +
                    "• 360° % Pill: Tap to adjust camera look sensitivity.\n" +
                    "• 🚗 CAR / 🚶 WALK: One-tap switch between Walking and GTA Driving.\n" +
                    "• HOLD Pill (Driving): Tap to set tilt-steer pulse time (0.3s–4s or ∞).\n" +
                    "• ⌨ TYPE: Send words or GTA cheat codes to your PC (scrollable history)."
                )
                "CONNECT" -> "Connect to Your PC" to (
                    "• Start AeroPad Receiver on your Windows or Linux PC first.\n" +
                    "• Make sure your phone and PC are on the same Wi-Fi or Hotspot.\n" +
                    "• Tap SCAN to auto-find your PC, or enter the PC IP shown in AeroPad Studio.\n" +
                    "• Tap CONNECT to start playing."
                )
                "PROFILES" -> "Profiles & Presets" to (
                    "• Tap any profile chip to switch layouts and sync keys to your PC.\n" +
                    "• Tap PRESETS to load ready-made templates (GTA Walking, GTA Driving, FPS, Racing).\n" +
                    "• Tap + NEW to create a custom profile from scratch."
                )
                "SETTINGS" -> "Controller Settings" to (
                    "• Adjust motion/tilt steering sensitivity and deadzone.\n" +
                    "• Toggle virtual sticks or motion steering per profile."
                )
                "ADVANCED" -> "Advanced Options" to (
                    "• DISABLE BATTERY OPT: Prevents Android from pausing AeroPad in the background.\n" +
                    "• AUTO CAR SWITCH (F): Automatically flips between Walking & GTA Driving when you tap CAR F (Enter stays strictly for menus/buying)."
                )
                else -> "Edit Layout Mode" to (
                    "• Drag any button to reposition it on screen.\n" +
                    "• Tap a button to change its label, PC key binding, or size.\n" +
                    "• Exit Edit Layout when finished to save and sync to your PC."
                )
            }

            AlertDialog(
                onDismissRequest = { markTutorialDone(tKey) },
                containerColor = Color(0xEB141D31),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = { Text(tTitle, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(tBody, color = Color(0xFFE2E8F0), fontSize = 13.sp, lineHeight = 19.sp)
                    }
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                        onClick = { markTutorialDone(tKey) }
                    ) { Text("Got it") }
                },
                dismissButton = {
                    TextButton(onClick = { skipAllTutorials() }) {
                        Text("Skip All", color = Color(0xFF94A3B8))
                    }
                }
            )
        }

        // User-Isolated Account & Cloud Sync Portal
        if (showAccountDialog) {
            val mainHandler = remember { Handler(Looper.getMainLooper()) }
            AlertDialog(
                onDismissRequest = { if (!authBusy) showAccountDialog = false },
                containerColor = Color(0xFF0B1120),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = {
                    Text(
                        if (loggedInEmail.isEmpty()) "AeroPad Cloud Account" else "Cloud Sync — VPIQ",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (loggedInEmail.isEmpty()) {
                            Text(
                                "Sign in with Email & Password to save or restore your personal profiles and settings. Remember your password—there is no password recovery.",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                            OutlinedTextField(
                                value = authEmail,
                                onValueChange = { authEmail = it },
                                singleLine = true,
                                label = { Text("Email") },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF38BDF8),
                                    unfocusedBorderColor = Color(0xFF33476E),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            OutlinedTextField(
                                value = authPassword,
                                onValueChange = { authPassword = it },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                label = { Text("Password (min 6 chars)") },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF38BDF8),
                                    unfocusedBorderColor = Color(0xFF33476E),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !authBusy && authEmail.contains("@") && authPassword.length >= 6,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                                    onClick = {
                                        authBusy = true
                                        authStatus = "Signing in..."
                                        val em = authEmail.trim()
                                        val pw = authPassword
                                        Thread {
                                            val res = CloudSync.signIn(em, pw)
                                            if (res.ok) {
                                                val backup = CloudSync.pullBackup(res.userId, res.token)
                                                mainHandler.post {
                                                    loggedInEmail = em
                                                    loggedInUserId = res.userId
                                                    loggedInToken = res.token
                                                    prefs.edit()
                                                        .putString("acct_email", em)
                                                        .putString("acct_uid", res.userId)
                                                        .putString("acct_token", res.token)
                                                        .apply()
                                                    if (backup != null) {
                                                        writeLocalProfilesRaw(backup.profilesJson)
                                                        applySettingsJson(backup.settingsJson)
                                                        authStatus = "Logged in & restored your cloud backup!"
                                                    } else {
                                                        authStatus = "Logged in! Tap Backup to save your setup."
                                                    }
                                                    authPassword = ""
                                                    authBusy = false
                                                }
                                            } else {
                                                mainHandler.post {
                                                    authStatus = res.error
                                                    authBusy = false
                                                }
                                            }
                                        }.start()
                                    }
                                ) { Text("Log In") }

                                Button(
                                    enabled = !authBusy && authEmail.contains("@") && authPassword.length >= 6,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                    onClick = {
                                        authBusy = true
                                        authStatus = "Creating isolated account..."
                                        val em = authEmail.trim()
                                        val pw = authPassword
                                        val pRaw = readLocalProfilesRaw()
                                        val sRaw = packSettingsJson()
                                        Thread {
                                            val res = CloudSync.signUp(em, pw)
                                            if (res.ok) {
                                                CloudSync.pushBackup(res.userId, res.token, pRaw, sRaw)
                                                mainHandler.post {
                                                    loggedInEmail = em
                                                    loggedInUserId = res.userId
                                                    loggedInToken = res.token
                                                    prefs.edit()
                                                        .putString("acct_email", em)
                                                        .putString("acct_uid", res.userId)
                                                        .putString("acct_token", res.token)
                                                        .apply()
                                                    authPassword = ""
                                                    authStatus = "Account created & current setup backed up!"
                                                    authBusy = false
                                                }
                                            } else {
                                                mainHandler.post {
                                                    authStatus = res.error
                                                    authBusy = false
                                                }
                                            }
                                        }.start()
                                    }
                                ) { Text("Create Account") }
                            }
                        } else {
                            Text("Signed in as: $loggedInEmail", color = Color(0xFF38BDF8), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !authBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                                    onClick = {
                                        authBusy = true
                                        authStatus = "Backing up..."
                                        val uid = loggedInUserId
                                        val tok = loggedInToken
                                        val pRaw = readLocalProfilesRaw()
                                        val sRaw = packSettingsJson()
                                        Thread {
                                            val ok = CloudSync.pushBackup(uid, tok, pRaw, sRaw)
                                            mainHandler.post {
                                                authStatus = if (ok) "Backup saved to cloud!" else "Backup failed (check internet)."
                                                authBusy = false
                                            }
                                        }.start()
                                    }
                                ) { Text("Backup Now") }

                                Button(
                                    enabled = !authBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                    onClick = {
                                        authBusy = true
                                        authStatus = "Restoring..."
                                        val uid = loggedInUserId
                                        val tok = loggedInToken
                                        Thread {
                                            val backup = CloudSync.pullBackup(uid, tok)
                                            mainHandler.post {
                                                if (backup != null) {
                                                    writeLocalProfilesRaw(backup.profilesJson)
                                                    applySettingsJson(backup.settingsJson)
                                                    authStatus = "Restored your cloud profiles & settings!"
                                                } else {
                                                    authStatus = "No cloud backup found yet."
                                                }
                                                authBusy = false
                                            }
                                        }.start()
                                    }
                                ) { Text("Restore") }
                            }

                            Button(
                                enabled = !authBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF991B1B)),
                                onClick = {
                                    // Strict user isolation: wipe local prefs & custom profiles on logout
                                    prefs.edit().clear().apply()
                                    File(context.filesDir, "profiles.json").delete()
                                    loggedInEmail = ""
                                    loggedInUserId = ""
                                    loggedInToken = ""
                                    lookSensitivity = 0.40f
                                    tiltHoldMs = 1000L
                                    autoSwitchDriving = false
                                    typedHistory = emptyList()
                                    profiles = ProfileStore.load(context)
                                    activeIndex = 0
                                    authStatus = "Logged out & local data wiped cleanly."
                                }
                            ) { Text("Log Out & Wipe Local Data") }
                        }

                        if (authStatus.isNotEmpty()) {
                            Text(authStatus, color = Color(0xFFFCD34D), fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(enabled = !authBusy, onClick = { showAccountDialog = false }) {
                        Text("Close", color = Color(0xFF94A3B8))
                    }
                }
            )
        }

        // Startup Feature Knowledge: Lock Auto-Reconnect ON / OFF
        if (showLockStartupTip) {
            AlertDialog(
                onDismissRequest = {
                    prefs.edit().putBoolean("seen_lock_tip", true).apply()
                    showLockStartupTip = false
                },
                containerColor = Color(0xFF0B1120),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = {
                    Text("Lock Auto-Reconnect Feature", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                },
                text = {
                    Text(
                        "If your connection drops during play, Lock Auto-Reconnect automatically reconnects without asking permission—even if disconnected—until you turn Lock OFF. You can toggle it anytime under Menu -> Advanced.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                        onClick = {
                            lockReconnectEnabled = true
                            prefs.edit()
                                .putBoolean("lock_auto_reconnect", true)
                                .putBoolean("seen_lock_tip", true)
                                .apply()
                            showLockStartupTip = false
                        }
                    ) {
                        Text("Turn ON")
                    }
                },
                dismissButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF33476E)),
                        onClick = {
                            lockReconnectEnabled = false
                            prefs.edit()
                                .putBoolean("lock_auto_reconnect", false)
                                .putBoolean("seen_lock_tip", true)
                                .apply()
                            showLockStartupTip = false
                        }
                    ) {
                        Text("Keep OFF")
                    }
                }
            )
        }

        // Dedicated Asphalt-Grade Car Gyro Studio
        if (showCarGyroDialog) {
            CarGyroDialog(
                context = context,
                onDismiss = { showCarGyroDialog = false }
            )
        }

        // Create New Profile Dialog
        if (showNewProfileDialog) {
            AlertDialog(
                onDismissRequest = { showNewProfileDialog = false },
                containerColor = Color(0xEB141D31),
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = { Text("Create Game Profile", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                text = {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        singleLine = true,
                        label = { Text("Profile Name (e.g. Asphalt Legends)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF38BDF8),
                            unfocusedBorderColor = Color(0xFF33476E),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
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
                containerColor = Color(0xEB141D31),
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
                                trackColor = Color(0xD91E2B4A)
                            )
                            Text("Downloading update... $pct%", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = updateProgress == null,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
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
            .clip(RoundedCornerShape(50))
            .background(if (enabled) bg else bg.copy(alpha = 0.6f))
            .border(1.dp, if (enabled) border else border.copy(alpha = 0.4f), RoundedCornerShape(50))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 11.dp),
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
    val haptic = LocalHapticFeedback.current
    val latestBtn by rememberUpdatedState(btn)
    val latestDrag by rememberUpdatedState(onDrag)
    val latestEditTap by rememberUpdatedState(onEditTap)

    val pxX = (btn.x * areaW).roundToInt()
    val pxY = (btn.y * areaH).roundToInt()
    val widthDp = maxWidthDp * btn.width
    val heightDp = maxHeightDp * btn.height
    val accent = resolveVibrantAccent(btn)

    val cid = btn.id.trim().lowercase()
    val lbl = btn.label.trim().uppercase()
    val isPedal = (cid in setOf("gas", "brake", "hbrake", "b0", "b1", "b2") ||
        lbl in setOf("GAS", "BRK", "BRAKE", "DRIFT", "ACCEL")) &&
        (btn.icon.isBlank() || btn.icon in setOf("gas", "brake", "drift"))

    val shape = when {
        isPedal -> RoundedCornerShape(18.dp)
        btn.shape == "circle" -> CircleShape
        btn.shape == "pill" -> RoundedCornerShape(50)
        else -> RoundedCornerShape(18.dp)
    }

    val keyScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && !editMode) 0.92f else 1.0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "royalKeyScale"
    )
    val fxType = KeyFxType.fromId(btn.fx)
    val resolvedIcon = btn.icon.ifBlank { RoyalKeyVault.inferIconId(btn.label, btn.key) ?: "" }
    val isSymbolicLabel = btn.label in setOf("△", "○", "✕", "□", "▲", "▼", "◀", "▶", "◁", "▷", "▽")
    val minSideDp = if (widthDp < heightDp) widthDp else heightDp

    val borderColor = when {
        selected -> Color(0xFF38BDF8)
        editMode -> Color(0xFFF59E0B)
        pressed -> Color.White.copy(alpha = 0.92f)
        isPedal -> accent.copy(alpha = 0.45f)
        else -> accent.copy(alpha = 0.52f)
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(pxX, pxY) }
            .size(widthDp, heightDp)
            .graphicsLayer {
                scaleX = keyScale
                scaleY = keyScale
            }
            .clip(shape)
            .border(
                width = if (pressed || selected || editMode) 2.2.dp else 1.3.dp,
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
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPressChange(true)
                        waitForUpOrCancellation()
                        pressed = false
                        onPressChange(false)
                    }
                }
            }
            .then(if (editMode) Modifier.clickable { latestEditTap() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (isPedal) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        if (pressed) listOf(accent.copy(alpha = 0.35f), Color(0xFF1F2937), Color(0xEB141D31))
                        else listOf(Color(0xFF273244), Color(0xFF141D31), Color(0xFF0B1120))
                    ),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                )
                drawRoundRect(
                    color = if (pressed) Color.White else accent.copy(alpha = 0.65f),
                    topLeft = Offset(w * 0.16f, h * 0.05f),
                    size = Size(w * 0.68f, 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
                val grooveCount = 7
                val startY = h * 0.18f
                val endY = h * 0.80f
                val step = (endY - startY) / (grooveCount - 1)
                for (i in 0 until grooveCount) {
                    val gy = startY + i * step
                    drawLine(
                        color = Color(0xFF04070D),
                        start = Offset(w * 0.16f, gy),
                        end = Offset(w * 0.84f, gy),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White.copy(alpha = if (pressed) 0.28f else 0.10f),
                        start = Offset(w * 0.16f, gy + 1.5.dp.toPx()),
                        end = Offset(w * 0.84f, gy + 1.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
            RoyalKeyFxOverlay(
                pressed = pressed && !editMode,
                accent = accent,
                fxType = if (btn.fx.isNotBlank() && btn.fx != "glow") fxType else if (lbl == "BRAKE" || lbl == "BRK") KeyFxType.GLOW else KeyFxType.FLAME,
                fxEnabled = RoyalKeyVault.actionFxEnabled,
                isCircle = false,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = btn.label,
                    color = if (pressed) Color.White else accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                if (editMode) {
                    Text(
                        text = formatComboLabel(btn.key).take(7),
                        color = Color(0xFFFBBF24),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = if (pressed) {
                                listOf(accent.copy(alpha = 0.72f), Color(0xE60B1120))
                            } else {
                                listOf(accent.copy(alpha = 0.16f), Color(0xFF11192D), Color(0xF5060A14))
                            }
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Subtle glass bevel specular highlight
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawLine(
                        color = Color.White.copy(alpha = if (pressed) 0.45f else 0.18f),
                        start = Offset(size.width * 0.22f, size.height * 0.10f),
                        end = Offset(size.width * 0.78f, size.height * 0.10f),
                        strokeWidth = 2f,
                        cap = StrokeCap.Round
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (resolvedIcon.isNotEmpty()) {
                        RoyalVectorIcon(
                            iconId = resolvedIcon,
                            tint = if (pressed) Color.White else accent,
                            glow = pressed,
                            modifier = Modifier.size((minSideDp * 0.52f).coerceIn(20.dp, 46.dp))
                        )
                        if (!isSymbolicLabel && btn.label.isNotBlank()) {
                            Text(
                                text = btn.label.take(7),
                                color = if (pressed) Color.White else Color(0xFFE2E8F0),
                                fontSize = 8.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp,
                                maxLines = 1
                            )
                        }
                    } else {
                        ControlIcon(
                            id = btn.id,
                            label = btn.label,
                            tint = if (pressed) Color.White else accent
                        )
                    }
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
                RoyalKeyFxOverlay(
                    pressed = pressed && !editMode,
                    accent = accent,
                    fxType = fxType,
                    fxEnabled = RoyalKeyVault.actionFxEnabled,
                    isCircle = btn.shape == "circle",
                    modifier = Modifier.fillMaxSize()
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
            val knobR = size.minDimension * 0.32f

            // Deep 3D recessed stick socket
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF020408), Color(0xFF0E1525)),
                    center = center,
                    radius = outerR
                ),
                radius = outerR,
                center = center
            )
            drawCircle(
                color = when {
                    editMode -> Color(0xFFF59E0B)
                    active -> accentColor
                    else -> Color(0xD91E2B4A)
                },
                radius = outerR,
                center = center,
                style = Stroke(width = if (active) 3f else 2f)
            )

            // 3D Concave rubberized thumbstick cap
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF2D3748), Color(0xFF141D31), Color(0xFF05080F)),
                    center = knobCenter - Offset(knobR * 0.25f, knobR * 0.25f),
                    radius = knobR * 1.2f
                ),
                radius = knobR,
                center = knobCenter
            )
            // Inner concave dish ring
            drawCircle(
                color = Color(0xFF0B1120),
                radius = knobR * 0.72f,
                center = knobCenter
            )
            drawCircle(
                color = if (active) accentColor else Color(0xFF475569),
                radius = knobR * 0.72f,
                center = knobCenter,
                style = Stroke(width = 2.2f)
            )
            drawCircle(
                color = if (active) accentColor.copy(alpha = 0.8f) else Color(0xFF33476E),
                radius = knobR,
                center = knobCenter,
                style = Stroke(width = 2f)
            )
        }
        if (label.isNotEmpty() && editMode) {
            Text(
                text = label,
                color = Color(0xFFFBBF24),
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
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
                HudChipButton("CLEAR", Color(0xFF33476E), Color(0xFF64748B)) { selectedKeys = mutableListOf() }
                HudChipButton("CANCEL", Color(0xFF991B1B), Color(0xFFF87171)) { onDismiss() }
                HudChipButton("APPLY", Color(0xFF10B981), Color(0xFF4ADE80)) {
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
                                        active -> Color(0xFF10B981)
                                        isMouseBtn -> Color(0xFF1E1B4B)
                                        else -> Color(0xEB141D31)
                                    }
                                )
                                .border(1.dp, if (active) Color(0xFF4ADE80) else Color(0xFF33476E), RoundedCornerShape(7.dp))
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
    var lastDetentZone by remember { mutableStateOf(0) }
    val returnAnim = remember { Animatable(0f) }
    val animScope = rememberCoroutineScope()
    var returnJob by remember { mutableStateOf<Job?>(null) }
    val haptic = LocalHapticFeedback.current

    val latestMotion by rememberUpdatedState(motion)
    val latestDrag by rememberUpdatedState(onDragPosition)
    val latestSelect by rememberUpdatedState(onSelectInEdit)

    val diameterDp = maxWidthDp * motion.wheelSize
    val pxX = (motion.wheelX * areaW).roundToInt()
    val pxY = (motion.wheelY * areaH).roundToInt()

    val maxVisDeg = 105f
    val displayDeg = when {
        editMode -> 0f
        touching -> dragDeg
        returning -> returnAnim.value
        else -> (gyroRoll * maxVisDeg).coerceIn(-maxVisDeg, maxVisDeg)
    }
    val degInt = displayDeg.roundToInt()
    val steerNorm = (abs(displayDeg) / maxVisDeg).coerceIn(0f, 1f)
    val trimDeg = CarGyroEngine.adaptiveTrimDeg

    val detentZone = when {
        abs(displayDeg) <= 2.5f -> 0
        displayDeg >= maxVisDeg - 6f -> 2
        displayDeg <= -(maxVisDeg - 6f) -> -2
        else -> if (displayDeg > 0f) 1 else -1
    }
    LaunchedEffect(detentZone, editMode) {
        if (!editMode && detentZone != lastDetentZone) {
            if (detentZone == 0 || abs(detentZone) == 2) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            lastDetentZone = detentZone
        }
    }

    val stripeColor = when {
        returning -> Color(0xFF10B981)
        steerNorm <= 0.04f -> Color(0xFF10B981)
        steerNorm >= 0.85f -> Color(0xFFEF4444)
        else -> Color(0xFF6366F1)
    }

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
                        if (dist < size.width * 0.21f) {
                            returnJob?.cancel()
                            returning = false
                            dragDeg = 0f
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTouchSteer(false, 0f)
                            onRecenter()
                            waitForUpOrCancellation()
                            return@awaitEachGesture
                        }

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
                                accumDeg = (accumDeg + stepDeg).coerceIn(-maxVisDeg, maxVisDeg)
                                dragDeg = accumDeg
                                val absDeg = abs(accumDeg)
                                val steerVal = if (absDeg < 1.5f) 0f else (sign(accumDeg) * ((absDeg - 1.5f) / (maxVisDeg - 1.5f))).coerceIn(-1f, 1f)
                                onTouchSteer(true, steerVal)
                            }
                        }

                        val releaseDeg = dragDeg
                        touching = false
                        returning = true
                        returnJob = animScope.launch {
                            returnAnim.snapTo(releaseDeg)
                            try {
                                returnAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 460f)
                                ) {
                                    val absV = abs(value)
                                    val sv = if (absV < 1.5f) 0f else (sign(value) * ((absV - 1.5f) / (maxVisDeg - 1.5f))).coerceIn(-1f, 1f)
                                    onTouchSteer(true, sv)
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
            val outerR = size.minDimension / 2f - 4f
            val rimR = size.minDimension / 2f - 17f
            val rad = Math.toRadians(displayDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()

            fun rot(x: Float, y: Float) = Offset(
                center.x + x * cosA - y * sinA,
                center.y + x * sinA + y * cosA
            )

            // 1. Cockpit bezel track & calibrated tick marks
            drawArc(
                color = Color(0xFF1E293B).copy(alpha = 0.72f),
                startAngle = -195f,
                sweepAngle = 210f,
                useCenter = false,
                topLeft = Offset(center.x - outerR, center.y - outerR),
                size = Size(outerR * 2f, outerR * 2f),
                style = Stroke(width = 3.5f, cap = StrokeCap.Round)
            )
            for (tick in listOf(-90f, -60f, -30f, 0f, 30f, 60f, 90f)) {
                val a = Math.toRadians((tick - 90f).toDouble())
                val inner = outerR - if (tick == 0f) 7f else 4f
                drawLine(
                    color = if (tick == 0f) Color(0xFF10B981) else Color(0xFF64748B).copy(alpha = 0.65f),
                    start = Offset(center.x + (cos(a) * inner).toFloat(), center.y + (sin(a) * inner).toFloat()),
                    end = Offset(center.x + (cos(a) * outerR).toFloat(), center.y + (sin(a) * outerR).toFloat()),
                    strokeWidth = if (tick == 0f) 3f else 1.5f,
                    cap = StrokeCap.Round
                )
            }

            // 2. Live F1-style segmented top-rim LED angle bar (13 LEDs)
            val ledCount = 13
            val mid = ledCount / 2
            for (i in 0 until ledCount) {
                val frac = (i - mid).toFloat() / mid.toFloat() // -1..+1
                val degPos = frac * 62f - 90f
                val a = Math.toRadians(degPos.toDouble())
                val lx = center.x + (cos(a) * outerR).toFloat()
                val ly = center.y + (sin(a) * outerR).toFloat()
                val activeLed = when {
                    i == mid -> steerNorm <= 0.05f
                    displayDeg > 2f && frac > 0f -> frac <= steerNorm
                    displayDeg < -2f && frac < 0f -> (-frac) <= steerNorm
                    else -> false
                }
                val ledColor = when {
                    !activeLed -> Color(0xFF1E293B)
                    abs(frac) <= 0.25f -> Color(0xFF10B981)
                    abs(frac) <= 0.55f -> Color(0xFF38BDF8)
                    abs(frac) <= 0.80f -> Color(0xFFF59E0B)
                    else -> Color(0xFFEF4444)
                }
                drawCircle(color = ledColor, radius = if (activeLed) 3.4f else 2.2f, center = Offset(lx, ly))
            }

            // 3. Continuous outer sweep telemetry arc
            if (abs(displayDeg) > 1.5f) {
                drawArc(
                    color = stripeColor.copy(alpha = 0.82f),
                    startAngle = -90f,
                    sweepAngle = displayDeg.coerceIn(-120f, 120f),
                    useCenter = false,
                    topLeft = Offset(center.x - outerR + 3f, center.y - outerR + 3f),
                    size = Size((outerR - 3f) * 2f, (outerR - 3f) * 2f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )
            }

            // 4. Sculpted 3-spoke forged carbon / brushed titanium GT hub
            drawLine(color = Color(0xFF1E293B), start = rot(-rimR + 6f, 5f), end = rot(rimR - 6f, 5f), strokeWidth = 17f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFF475569), start = rot(-rimR + 8f, 3f), end = rot(rimR - 8f, 3f), strokeWidth = 8f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFF94A3B8).copy(alpha = 0.7f), start = rot(-rimR + 12f, 2f), end = rot(rimR - 12f, 2f), strokeWidth = 2.5f, cap = StrokeCap.Round)
            // Lower split sport spoke
            drawLine(color = Color(0xFF1E293B), start = rot(-10f, 6f), end = rot(-18f, rimR - 8f), strokeWidth = 10f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFF1E293B), start = rot(10f, 6f), end = rot(18f, rimR - 8f), strokeWidth = 10f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFF64748B), start = rot(-10f, 8f), end = rot(-17f, rimR - 10f), strokeWidth = 3f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFF64748B), start = rot(10f, 8f), end = rot(17f, rimR - 10f), strokeWidth = 3f, cap = StrokeCap.Round)
            // Mini glowing rotary switch pips on spokes
            drawCircle(color = Color(0xFFEF4444), radius = 3.2f, center = rot(-rimR * 0.56f, 4f))
            drawCircle(color = Color(0xFF38BDF8), radius = 3.2f, center = rot(rimR * 0.56f, 4f))
            drawCircle(color = Color(0xFFFACC15), radius = 2.8f, center = rot(-rimR * 0.43f, 4f))
            drawCircle(color = Color(0xFF10B981), radius = 2.8f, center = rot(rimR * 0.43f, 4f))

            // 5. Carbon-leather outer rim with inner stitched bevel
            drawCircle(color = Color(0xFF060910), radius = rimR, center = center, style = Stroke(width = 23f))
            drawCircle(color = Color(0xFF1A2233), radius = rimR, center = center, style = Stroke(width = 17f))
            drawCircle(color = Color(0xFF475569).copy(alpha = 0.55f), radius = rimR - 6f, center = center, style = Stroke(width = 2f))
            drawCircle(color = Color(0xFF94A3B8).copy(alpha = 0.18f), radius = rimR + 6f, center = center, style = Stroke(width = 1.5f))

            // 6. Sculpted Alcantara 9 & 3 o'clock thumb-grip bolsters + stitch accents
            for (baseStart in listOf(-30f, 150f)) {
                drawArc(
                    color = Color(0xFF28354F),
                    startAngle = displayDeg + baseStart,
                    sweepAngle = 60f,
                    useCenter = false,
                    topLeft = Offset(center.x - rimR, center.y - rimR),
                    size = Size(rimR * 2f, rimR * 2f),
                    style = Stroke(width = 21f, cap = StrokeCap.Round)
                )
                for (st in listOf(12f, 24f, 36f, 48f)) {
                    val sa = Math.toRadians((displayDeg + baseStart + st).toDouble())
                    drawCircle(
                        color = stripeColor.copy(alpha = 0.55f),
                        radius = 1.6f,
                        center = Offset(center.x + (cos(sa) * (rimR - 7f)).toFloat(), center.y + (sin(sa) * (rimR - 7f)).toFloat())
                    )
                }
            }

            // 7. Color-shifting 12-o'clock motorsport center alignment stripe
            drawLine(color = stripeColor, start = rot(0f, -rimR + 10f), end = rot(0f, -rimR - 10f), strokeWidth = 10f, cap = StrokeCap.Round)
            drawLine(color = Color.White.copy(alpha = 0.7f), start = rot(0f, -rimR + 6f), end = rot(0f, -rimR - 6f), strokeWidth = 2.5f, cap = StrokeCap.Round)

            // 8. Center metallic horn hub
            val hubR = (size.minDimension * 0.21f).coerceAtLeast(27f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF1F2A40), Color(0xFF070B14)),
                    center = center,
                    radius = hubR
                ),
                radius = hubR,
                center = center
            )
            drawCircle(
                color = if (selected || editMode) Color(0xFFF59E0B) else stripeColor.copy(alpha = 0.9f),
                radius = hubR,
                center = center,
                style = Stroke(width = 2.8f)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (editMode) "DRAG" else if (degInt == 0) "0°" else "${if (degInt < 0) "L" else "R"} ${abs(degInt)}°",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = when {
                    editMode -> "${"%.1f".format(motion.sensitivity)}x"
                    abs(trimDeg) >= 0.8f -> "TRIM ${if (trimDeg > 0f) "+" else ""}${trimDeg.roundToInt()}°"
                    else -> "CENTER"
                },
                color = if (!editMode && abs(trimDeg) >= 0.8f) Color(0xFF38BDF8) else Color(0xFFF59E0B),
                fontSize = 7.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
