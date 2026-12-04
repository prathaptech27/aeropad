package com.aeropad.controller

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

class BluetoothHidController(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private var hidDevice: BluetoothHidDevice? = null
    @Volatile private var hostDevice: BluetoothDevice? = null
    @Volatile var isConnected: Boolean = false
        private set

    private val activeKeys = mutableSetOf<String>()
    private var mouseButtons: Int = 0
    private var timeoutRunnable: Runnable? = null

    var onStatusChanged: ((Boolean, String?) -> Unit)? = null

    // Standard Composite HID Report Descriptor: Report ID 1 = Keyboard, Report ID 2 = Mouse
    private val hidDescriptor = byteArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x01,
        0x05, 0x07, 0x19, 0xE0.toByte(), 0x29, 0xE7.toByte(), 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95.toByte(), 0x08, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x08, 0x81.toByte(), 0x01,
        0x95.toByte(), 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81.toByte(), 0x00,
        0xC0.toByte(),
        0x05, 0x01, 0x09, 0x02, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x02,
        0x09, 0x01, 0xA1.toByte(), 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95.toByte(), 0x03, 0x75, 0x01, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x05, 0x81.toByte(), 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x02, 0x81.toByte(), 0x06,
        0xC0.toByte(), 0xC0.toByte()
    )

    private fun cancelTimeout() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
    }

    private fun fail(reason: String) {
        cancelTimeout()
        disconnect()
        mainHandler.post { onStatusChanged?.invoke(false, reason) }
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> {
        return try {
            adapter?.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            fail("Bluetooth HID requires Android 9+")
            return
        }
        val btAdapter = adapter ?: run {
            fail("Bluetooth unavailable")
            return
        }
        if (!btAdapter.isEnabled) {
            fail("Turn on Bluetooth first")
            return
        }

        // Clean up any stale proxy before starting a fresh handshake
        disconnect()

        // 10-second handshake watchdog so UI never freezes
        val watchdog = Runnable {
            if (!isConnected) {
                fail("BT timeout — remove & re-pair PC while AeroPad is open")
            }
        }
        timeoutRunnable = watchdog
        mainHandler.postDelayed(watchdog, 10_000L)

        val okProxy = btAdapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val hid = proxy as BluetoothHidDevice
                hidDevice = hid
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "AeroPad", "AeroPad Wireless Controller", "AeroPad",
                    BluetoothHidDevice.SUBCLASS1_COMBO, hidDescriptor
                )
                val regStarted = hid.registerApp(sdp, null, null, executor, object : BluetoothHidDevice.Callback() {
                    override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
                        if (registered) {
                            val connOk = hid.connect(device)
                            if (!connOk) {
                                fail("BT connect rejected — re-pair PC in Bluetooth settings")
                            }
                        } else if (!isConnected) {
                            fail("BT HID registration failed — close other BT controller apps")
                        }
                    }

                    override fun onConnectionStateChanged(dev: BluetoothDevice, state: Int) {
                        if (state == BluetoothProfile.STATE_CONNECTED) {
                            cancelTimeout()
                            hostDevice = dev
                            isConnected = true
                            mainHandler.post { onStatusChanged?.invoke(true, dev.name ?: dev.address) }
                        } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                            cancelTimeout()
                            hostDevice = null
                            isConnected = false
                            activeKeys.clear()
                            mouseButtons = 0
                            mainHandler.post { onStatusChanged?.invoke(false, "Bluetooth disconnected") }
                        }
                    }
                })
                if (!regStarted) {
                    fail("Could not register Bluetooth HID app")
                }
            }

            override fun onServiceDisconnected(profile: Int) {
                fail("Bluetooth HID service disconnected")
            }
        }, BluetoothProfile.HID_DEVICE)

        if (!okProxy) {
            fail("Bluetooth HID profile not supported on this device")
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        cancelTimeout()
        val dev = hostDevice
        val hid = hidDevice
        isConnected = false
        hostDevice = null
        activeKeys.clear()
        mouseButtons = 0
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hid != null) {
                if (dev != null) hid.disconnect(dev)
                hid.unregisterApp()
                adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
            }
        } catch (_: Exception) {}
        hidDevice = null
    }

    fun setComboPressed(combo: String, pressed: Boolean) {
        if (!isConnected) return
        synchronized(activeKeys) {
            var mouseChanged = false
            for (part in combo.split("+")) {
                val k = part.trim()
                when (k) {
                    "MouseLeft" -> { mouseButtons = if (pressed) mouseButtons or 1 else mouseButtons and 1.inv(); mouseChanged = true }
                    "MouseRight" -> { mouseButtons = if (pressed) mouseButtons or 2 else mouseButtons and 2.inv(); mouseChanged = true }
                    "MouseMiddle" -> { mouseButtons = if (pressed) mouseButtons or 4 else mouseButtons and 4.inv(); mouseChanged = true }
                    else -> if (k.isNotEmpty()) {
                        if (pressed) activeKeys.add(k) else activeKeys.remove(k)
                    }
                }
            }
            sendKeyboardReport()
            if (mouseChanged) sendMouseReport(0, 0)
        }
    }

    fun moveMouse(dx: Int, dy: Int) {
        if (!isConnected || (dx == 0 && dy == 0)) return
        sendMouseReport(dx.coerceIn(-127, 127), dy.coerceIn(-127, 127))
    }

    fun typeText(text: String, pressEnter: Boolean) {
        if (!isConnected) return
        executor.execute {
            val full = text + if (pressEnter) "\n" else ""
            for (ch in full) {
                val (usage, shift) = charToHid(ch) ?: continue
                sendRawKey(if (shift) 0x02 else 0x00, usage)
                Thread.sleep(18)
                sendRawKey(0x00, 0x00)
                Thread.sleep(18)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendRawKey(mod: Int, usage: Int) {
        val hid = hidDevice ?: return
        val dev = hostDevice ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            hid.sendReport(dev, 1, byteArrayOf(mod.toByte(), 0, usage.toByte(), 0, 0, 0, 0, 0))
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendKeyboardReport() {
        val hid = hidDevice ?: return
        val dev = hostDevice ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        var mod = 0
        val codes = ByteArray(6)
        var idx = 0
        for (k in activeKeys) {
            when (k) {
                "CtrlLeft" -> mod = mod or 0x01
                "ShiftLeft" -> mod = mod or 0x02
                "AltLeft" -> mod = mod or 0x04
                else -> {
                    val u = logicalToHid(k)
                    if (u != 0 && idx < 6) codes[idx++] = u.toByte()
                }
            }
        }
        hid.sendReport(dev, 1, byteArrayOf(mod.toByte(), 0, codes[0], codes[1], codes[2], codes[3], codes[4], codes[5]))
    }

    @SuppressLint("MissingPermission")
    private fun sendMouseReport(dx: Int, dy: Int) {
        val hid = hidDevice ?: return
        val dev = hostDevice ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            hid.sendReport(dev, 2, byteArrayOf(mouseButtons.toByte(), dx.toByte(), dy.toByte()))
        }
    }

    private fun charToHid(c: Char): Pair<Int, Boolean>? = when (c) {
        in 'a'..'z' -> (0x04 + (c - 'a')) to false
        in 'A'..'Z' -> (0x04 + (c - 'A')) to true
        in '1'..'9' -> (0x1E + (c - '1')) to false
        '0' -> 0x27 to false
        ' ' -> 0x2C to false
        '\n', '\r' -> 0x28 to false
        '\t' -> 0x2B to false
        else -> null
    }

    private fun logicalToHid(name: String): Int = when (name) {
        "KeyA" -> 0x04; "KeyB" -> 0x05; "KeyC" -> 0x06; "KeyD" -> 0x07; "KeyE" -> 0x08; "KeyF" -> 0x09
        "KeyG" -> 0x0A; "KeyH" -> 0x0B; "KeyI" -> 0x0C; "KeyJ" -> 0x0D; "KeyK" -> 0x0E; "KeyL" -> 0x0F
        "KeyM" -> 0x10; "KeyN" -> 0x11; "KeyO" -> 0x12; "KeyP" -> 0x13; "KeyQ" -> 0x14; "KeyR" -> 0x15
        "KeyS" -> 0x16; "KeyT" -> 0x17; "KeyU" -> 0x18; "KeyV" -> 0x19; "KeyW" -> 0x1A; "KeyX" -> 0x1B
        "KeyY" -> 0x1C; "KeyZ" -> 0x1D
        "Digit1" -> 0x1E; "Digit2" -> 0x1F; "Digit3" -> 0x20; "Digit4" -> 0x21; "Digit5" -> 0x22
        "Digit6" -> 0x23; "Digit7" -> 0x24; "Digit8" -> 0x25; "Digit9" -> 0x26; "Digit0" -> 0x27
        "Enter" -> 0x28; "Escape" -> 0x29; "Backspace" -> 0x2A; "Tab" -> 0x2B; "Space" -> 0x2C
        "ArrowRight" -> 0x4F; "ArrowLeft" -> 0x50; "ArrowDown" -> 0x51; "ArrowUp" -> 0x52
        else -> 0
    }
}
