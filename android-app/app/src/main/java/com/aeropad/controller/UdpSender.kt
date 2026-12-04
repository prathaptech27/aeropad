package com.aeropad.controller

import android.os.Handler
import android.os.Looper
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class UdpSender {
    private val running = AtomicBoolean(false)
    private val buttonsMask = AtomicInteger(0)
    private val lastAckMs = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var lx: Short = 0
    @Volatile var ly: Short = 0
    @Volatile var rx: Short = 0
    @Volatile var ry: Short = 0
    @Volatile var lt: Byte = 0
    @Volatile var rt: Byte = 0
    @Volatile var gyroRoll: Short = 0
    @Volatile var onConnectionLost: (() -> Unit)? = null

    private var sendThread: Thread? = null
    private var ackThread: Thread? = null
    @Volatile private var activeSocket: DatagramSocket? = null

    fun setButton(bitIndex: Int, pressed: Boolean) {
        if (bitIndex !in 0..31) return
        val bit = 1 shl bitIndex
        while (true) {
            val prev = buttonsMask.get()
            val next = if (pressed) prev or bit else prev and bit.inv()
            if (buttonsMask.compareAndSet(prev, next)) break
        }
    }

    fun start(hostIp: String, port: Int = 55123) {
        stop()
        running.set(true)
        lastAckMs.set(System.currentTimeMillis())

        val sock = DatagramSocket().apply { soTimeout = 400 }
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
                    }
                } catch (_: SocketTimeoutException) {
                    // Normal timeout; loop checks running flag
                } catch (_: Exception) {
                    break
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        // 125 Hz input sender + 1.8s heartbeat watchdog
        sendThread = Thread {
            try {
                val address = InetAddress.getByName(hostIp)
                val buf = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
                var seq = 1

                while (running.get() && !sock.isClosed) {
                    if (System.currentTimeMillis() - lastAckMs.get() > 1800L) {
                        running.set(false)
                        try { sock.close() } catch (_: Exception) {}
                        mainHandler.post { onConnectionLost?.invoke() }
                        break
                    }

                    buf.clear()
                    buf.put(1.toByte())
                    buf.put(0.toByte())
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
                    val pkt = DatagramPacket(arr, arr.size, address, port)
                    sock.send(pkt)
                    Thread.sleep(8)
                }
            } catch (_: Exception) {
                if (running.getAndSet(false)) {
                    mainHandler.post { onConnectionLost?.invoke() }
                }
            } finally {
                try { sock.close() } catch (_: Exception) {}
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
        try { activeSocket?.close() } catch (_: Exception) {}
        activeSocket = null
        sendThread?.interrupt()
        ackThread?.interrupt()
        sendThread = null
        ackThread = null
        buttonsMask.set(0)
        lx = 0; ly = 0; rx = 0; ry = 0; gyroRoll = 0
    }
}
