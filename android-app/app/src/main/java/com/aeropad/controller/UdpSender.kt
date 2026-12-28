package com.aeropad.controller

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class UdpSender(private val context: Context? = null) {
    private val running = AtomicBoolean(false)
    private val buttonsMask = AtomicInteger(0)
    private val mouseFlags = AtomicInteger(0)
    private val lastAckMs = AtomicLong(0L)
    private val isLiveFlag = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var lx: Short = 0
    @Volatile var ly: Short = 0
    @Volatile var rx: Short = 0
    @Volatile var ry: Short = 0
    @Volatile var lt: Byte = 0
    @Volatile var rt: Byte = 0
    @Volatile var gyroRoll: Short = 0

    // Fires true when PC receiver is actively acknowledging, false if PC receiver stops/pauses
    @Volatile var onLiveStateChanged: ((Boolean) -> Unit)? = null
    @Volatile var onPingUpdated: ((Int) -> Unit)? = null
    @Volatile var onConnectionLost: (() -> Unit)? = null

    private var sendThread: Thread? = null
    private var ackThread: Thread? = null
    @Volatile private var activeSocket: DatagramSocket? = null
    @Volatile private var lastHostIp: String? = null
    @Volatile private var lastPort: Int = 55123
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    fun setButton(bitIndex: Int, pressed: Boolean) {
        if (bitIndex !in 0..31) return
        val bit = 1 shl bitIndex
        while (true) {
            val prev = buttonsMask.get()
            val next = if (pressed) prev or bit else prev and bit.inv()
            if (buttonsMask.compareAndSet(prev, next)) break
        }
    }

    private fun setMouseFlag(bit: Int, pressed: Boolean) {
        while (true) {
            val prev = mouseFlags.get()
            val next = if (pressed) prev or bit else prev and bit.inv()
            if (mouseFlags.compareAndSet(prev, next)) break
        }
    }

    fun setMouseLeft(pressed: Boolean) = setMouseFlag(0x01, pressed)
    fun setMouseRight(pressed: Boolean) = setMouseFlag(0x02, pressed)

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val ctx = context ?: return
        try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm?.createWifiLock(mode, "AeroPad:LowLatencyWifi")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}

        try {
            val pm = ctx.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AeroPad:StreamingWake")?.apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L) // Up to 6h session; released on manual stop()
            }
        } catch (_: Exception) {}
    }

    private fun releaseLocks() {
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (_: Exception) {}
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        wifiLock = null
        wakeLock = null
    }

    fun start(hostIp: String, port: Int = 55123) {
        stop()
        acquireLocks()
        lastHostIp = hostIp
        lastPort = port
        running.set(true)
        lastAckMs.set(System.currentTimeMillis())
        isLiveFlag.set(true)

        val sock = DatagramSocket().apply {
            soTimeout = 400
            trafficClass = 0x10 // IPTOS_LOWDELAY
        }
        activeSocket = sock

        // Background listener for PC receiver heartbeats
        ackThread = Thread {
            val rbuf = ByteArray(32)
            val rpkt = DatagramPacket(rbuf, rbuf.size)
            while (running.get() && !sock.isClosed) {
                try {
                    sock.receive(rpkt)
                    val msg = String(rpkt.data, 0, rpkt.length)
                    if (msg == "AEROPAD_ACK") {
                        lastAckMs.set(System.currentTimeMillis())
                        if (isLiveFlag.compareAndSet(false, true)) {
                            mainHandler.post { onLiveStateChanged?.invoke(true) }
                        }
                    } else if (msg.startsWith("PONG:")) {
                        lastAckMs.set(System.currentTimeMillis())
                        if (isLiveFlag.compareAndSet(false, true)) {
                            mainHandler.post { onLiveStateChanged?.invoke(true) }
                        }
                        val sentNs = msg.substring(5).toLongOrNull()
                        if (sentNs != null) {
                            val rttMs = ((System.nanoTime() - sentNs) / 1_000_000L).toInt().coerceIn(1, 999)
                            mainHandler.post { onPingUpdated?.invoke(rttMs) }
                        }
                    }
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                    if (!running.get()) break
                    Thread.sleep(50)
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        // 125 Hz input sender — never auto-disconnects on Wi-Fi hiccups; only stops on manual stop()
        sendThread = Thread {
            val buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
            var seq = 1
            var address: InetAddress? = null
            var lastPingSentMs = 0L

            while (running.get() && !sock.isClosed) {
                try {
                    if (address == null) {
                        address = InetAddress.getByName(hostIp)
                    }

                    // If PC stops replying for >2.5s, update status to Waiting/Paused without killing the session
                    if (System.currentTimeMillis() - lastAckMs.get() > 2500L) {
                        if (isLiveFlag.compareAndSet(true, false)) {
                            mainHandler.post {
                                onLiveStateChanged?.invoke(false)
                                onPingUpdated?.invoke(-1)
                            }
                        }
                    }

                    buf.clear()
                    buf.putShort(0x4150.toShort())
                    buf.put(1.toByte())
                    buf.put(mouseFlags.get().toByte())
                    buf.putInt(seq++)
                    buf.putInt(buttonsMask.get())
                    buf.putShort(lx)
                    buf.putShort(ly)
                    buf.putShort(rx)
                    buf.putShort(ry)
                    buf.put(lt)
                    buf.put(rt)
                    buf.putShort(gyroRoll)
                    buf.putShort(0.toShort())
                    buf.putShort(0.toShort())
                    buf.putInt(0)

                    val arr = buf.array()
                    sock.send(DatagramPacket(arr, arr.size, address, port))
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastPingSentMs >= 500L) {
                        lastPingSentMs = nowMs
                        val pingBytes = "PING:${System.nanoTime()}".toByteArray(Charsets.UTF_8)
                        sock.send(DatagramPacket(pingBytes, pingBytes.size, address, port))
                    }
                } catch (_: Exception) {
                    // Transient Wi-Fi error — stay alive and retry automatically
                    address = null
                    Thread.sleep(100)
                }
                try {
                    Thread.sleep(8)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun sendText(hostIp: String, text: String, pressEnter: Boolean, port: Int = 55123) {
        Thread {
            try {
                val payload = ("TYPE:" + text + if (pressEnter) "\n" else "").toByteArray(Charsets.UTF_8)
                val addr = InetAddress.getByName(hostIp)
                val sock = activeSocket ?: DatagramSocket()
                sock.send(DatagramPacket(payload, payload.size, addr, port))
                if (activeSocket == null) sock.close()
            } catch (_: Exception) {}
        }.start()
    }

    fun stop() {
        running.set(false)
        isLiveFlag.set(false)
        val ip = lastHostIp
        val p = lastPort
        if (ip != null) {
            Thread {
                try {
                    DatagramSocket().use { s ->
                        val msg = "DISCONNECT".toByteArray(Charsets.UTF_8)
                        s.send(DatagramPacket(msg, msg.size, InetAddress.getByName(ip), p))
                    }
                } catch (_: Exception) {}
            }.start()
        }
        try { activeSocket?.close() } catch (_: Exception) {}
        activeSocket = null
        sendThread?.interrupt()
        ackThread?.interrupt()
        sendThread = null
        ackThread = null
        releaseLocks()
        buttonsMask.set(0)
        mouseFlags.set(0)
        lx = 0; ly = 0; rx = 0; ry = 0; gyroRoll = 0
        mainHandler.post { onPingUpdated?.invoke(-1) }
    }
}
