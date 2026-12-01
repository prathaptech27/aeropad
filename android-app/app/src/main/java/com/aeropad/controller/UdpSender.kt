package com.aeropad.controller

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class UdpSender {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    val buttonMask = AtomicInteger(0)
    @Volatile var lx: Short = 0
    @Volatile var ly: Short = 0
    @Volatile var rx: Short = 0
    @Volatile var ry: Short = 0
    @Volatile var gyroRoll: Short = 0

    fun setButton(bitIndex: Int, pressed: Boolean) {
        while (true) {
            val current = buttonMask.get()
            val updated = if (pressed) current or (1 shl bitIndex) else current and (1 shl bitIndex).inv()
            if (buttonMask.compareAndSet(current, updated)) break
        }
    }

    fun start(host: String, port: Int = 55123) {
        if (running.getAndSet(true)) return
        thread = Thread {
            val socket = DatagramSocket()
            val address = try { InetAddress.getByName(host) } catch (_: Exception) {
                running.set(false)
                socket.close()
                return@Thread
            }

            val buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
            val bytes = ByteArray(32)
            val packet = DatagramPacket(bytes, 32, address, port)
            var seq = 1

            try {
                while (running.get()) {
                    buf.clear()
                    buf.putShort(0x4150.toShort()) // Magic "AP"
                    buf.put(1)                     // Version
                    buf.put(0)                     // Flags
                    buf.putInt(seq++)              // Sequence
                    buf.putInt(buttonMask.get())   // Buttons bitmask
                    buf.putShort(lx)               // lx
                    buf.putShort(ly)               // ly
                    buf.putShort(rx)               // rx
                    buf.putShort(ry)               // ry
                    buf.put(0)                     // lt
                    buf.put(0)                     // rt
                    buf.putShort(gyroRoll)         // gyro_roll
                    buf.putShort(0)                // gyro_pitch
                    buf.putShort(0)                // gyro_yaw
                    buf.putInt(1234)               // session_token

                    buf.flip()
                    buf.get(bytes)
                    socket.send(packet)
                    Thread.sleep(8) // ~125 Hz
                }
            } catch (_: Exception) {
            } finally {
                socket.close()
            }
        }.apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
        thread = null
    }
}
