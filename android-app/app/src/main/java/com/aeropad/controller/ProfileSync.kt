package com.aeropad.controller

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

object ProfileSync {
    private val polling = AtomicBoolean(false)
    private var pollThread: Thread? = null

    fun sendAsync(
        host: String,
        profile: GameProfile,
        port: Int = 55124,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        Thread {
            var success = false
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 1500)
                    socket.getOutputStream().use { out ->
                        out.write(profile.toReceiverJson().toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                    success = true
                }
            } catch (_: Exception) {
                success = false
            }
            if (onResult != null) {
                Handler(Looper.getMainLooper()).post {
                    onResult(success)
                }
            }
        }.start()
    }

    fun pushToLibraryAsync(host: String, profile: GameProfile, port: Int = 55129) {
        Thread {
            try {
                val payload = JSONObject().apply {
                    put("action", "save")
                    put("profile", JSONObject(profile.toReceiverJson()))
                }.toString()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 1200)
                    socket.getOutputStream().use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    fun deleteFromLibraryAsync(host: String, profileId: String, port: Int = 55129) {
        Thread {
            try {
                val payload = JSONObject().apply {
                    put("action", "delete")
                    put("id", profileId)
                }.toString()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 1200)
                    socket.getOutputStream().use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    fun startPollingPc(
        host: String,
        pullPort: Int = 55127,
        receiverPort: Int = 55124,
        onProfileReceived: (GameProfile) -> Unit,
        onDisconnected: () -> Unit
    ) {
        stopPollingPc()
        polling.set(true)
        pollThread = Thread {
            var lastVersion = 0L
            while (polling.get()) {
                try {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(host, pullPort), 1000)
                        socket.soTimeout = 1000
                        val text = socket.getInputStream().bufferedReader(Charsets.UTF_8).readText()
                        if (text.isNotBlank()) {
                            val root = JSONObject(text)
                            val ver = root.optLong("version", 0L)
                            if (ver > lastVersion && root.has("profile")) {
                                lastVersion = ver
                                val parsed = GameProfile.fromJsonObject(root.getJSONObject("profile"))
                                Handler(Looper.getMainLooper()).post {
                                    onProfileReceived(parsed)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }

                try {
                    Thread.sleep(2000)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply { start() }
    }

    fun stopPollingPc() {
        polling.set(false)
        pollThread?.interrupt()
        pollThread = null
    }
}
