package com.aeropad.controller

import android.os.Handler
import android.os.Looper
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object DiscoveryClient {
    fun scanAsync(port: Int = 55125, onResult: (String?) -> Unit) {
        Thread {
            var foundIp: String? = null
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 1800

                    val payload = "AEROPAD_DISCOVER".toByteArray(Charsets.UTF_8)
                    val targets = mutableSetOf<InetAddress>()

                    // Collect subnet broadcast addresses from all active IPv4 interfaces (Wi-Fi / Hotspot)
                    val interfaces = NetworkInterface.getNetworkInterfaces()
                    while (interfaces.hasMoreElements()) {
                        val iface = interfaces.nextElement()
                        if (!iface.isUp || iface.isLoopback) continue
                        for (ifAddr in iface.interfaceAddresses) {
                            val addr = ifAddr.address
                            val bcast = ifAddr.broadcast
                            if (addr is Inet4Address && bcast != null) {
                                targets.add(bcast)
                            }
                        }
                    }
                    targets.add(InetAddress.getByName("255.255.255.255"))

                    for (target in targets) {
                        try {
                            socket.send(DatagramPacket(payload, payload.size, target, port))
                        } catch (_: Exception) {
                        }
                    }

                    val recvBuf = ByteArray(64)
                    val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(recvPacket)

                    val reply = String(recvPacket.data, 0, recvPacket.length, Charsets.UTF_8)
                    if (reply == "AEROPAD_HERE") {
                        foundIp = recvPacket.address.hostAddress
                    }
                }
            } catch (_: Exception) {
            }

            Handler(Looper.getMainLooper()).post {
                onResult(foundIp)
            }
        }.start()
    }
}
