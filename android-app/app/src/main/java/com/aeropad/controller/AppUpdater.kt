package com.aeropad.controller

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(val version: String, val apkUrl: String)

sealed class UpdateCheckResult {
    data class Available(val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdater {
    const val GITHUB_REPO = "prathaptech27/aeropad"

    fun currentVersion(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    private fun parseVersion(v: String): List<Int> =
        v.removePrefix("v").removePrefix("V").trim().split(".")
            .map { part -> part.filter { it.isDigit() }.toIntOrNull() ?: 0 }

    private fun isNewer(latest: String, current: String): Boolean {
        val a = parseVersion(latest)
        val b = parseVersion(current)
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun checkForUpdateDetailed(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        val curVer = currentVersion(context).removePrefix("v").removePrefix("V").trim()

        // Primary: github.com /releases/latest redirect (never rate-limited on mobile IPs)
        try {
            val conn = (URL("https://github.com/$GITHUB_REPO/releases/latest").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", "AeroPad-Android")
                connectTimeout = 6000
                readTimeout = 6000
            }
            val code = conn.responseCode
            val loc = conn.getHeaderField("Location")
            conn.disconnect()

            if (code in 301..308 && !loc.isNullOrBlank() && loc.contains("/releases/tag/")) {
                val tag = loc.substringAfter("/releases/tag/").substringBefore("?").trim('/')
                val latestVer = tag.removePrefix("v").removePrefix("V").trim()
                if (latestVer.isNotEmpty()) {
                    return@withContext if (isNewer(latestVer, curVer)) {
                        val apkUrl = "https://github.com/$GITHUB_REPO/releases/download/$tag/AeroPad.apk"
                        UpdateCheckResult.Available(ReleaseInfo(latestVer, apkUrl))
                    } else {
                        UpdateCheckResult.UpToDate(curVer)
                    }
                }
            }
        } catch (_: Exception) {
        }

        // Fallback: GitHub REST API
        try {
            val conn = (URL("https://api.github.com/repos/$GITHUB_REPO/releases/latest").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "AeroPad-Android")
                connectTimeout = 6000
                readTimeout = 6000
            }
            if (conn.responseCode != 200) {
                return@withContext UpdateCheckResult.Error("GitHub HTTP ${conn.responseCode}")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val latestTag = json.optString("tag_name").removePrefix("v").removePrefix("V").trim()
            if (latestTag.isEmpty() || !isNewer(latestTag, curVer)) {
                return@withContext UpdateCheckResult.UpToDate(curVer)
            }
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                        return@withContext UpdateCheckResult.Available(
                            ReleaseInfo(latestTag, asset.getString("browser_download_url"))
                        )
                    }
                }
            }
            UpdateCheckResult.Error("No APK attached to v$latestTag")
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Offline")
        }
    }

    suspend fun checkForUpdate(context: Context): ReleaseInfo? {
        return (checkForUpdateDetailed(context) as? UpdateCheckResult.Available)?.release
    }

    private fun openWithRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "AeroPad-Android")
                connectTimeout = 10000
                readTimeout = 20000
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("Empty redirect")
                conn.disconnect()
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                if (code != 200) throw IllegalStateException("HTTP $code downloading APK")
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    suspend fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit = {},
        onError: (String) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                withContext(Dispatchers.Main) {
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(permIntent)
                    onError("Enable 'Allow from this source' for AeroPad, then tap Update Now again.")
                }
                return@withContext
            }

            val outFile = File(context.getExternalFilesDir(null), "AeroPad-update.apk")
            if (outFile.exists()) outFile.delete()

            val conn = openWithRedirects(apkUrl)
            val total = conn.contentLength.coerceAtLeast(1)

            conn.inputStream.use { input ->
                outFile.outputStream().use { output ->
                    val buf = ByteArray(8192)
                    var downloaded = 0L
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        downloaded += read
                        onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 99))
                    }
                }
            }
            onProgress(100)

            val header = outFile.inputStream().use { s -> ByteArray(2).also { s.read(it) } }
            if (header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
                throw IllegalStateException("Downloaded file is not a valid APK")
            }

            @Suppress("DEPRECATION")
            val archiveInfo = context.packageManager.getPackageArchiveInfo(outFile.absolutePath, 0)
                ?: throw IllegalStateException("APK package parse failed")
            if (archiveInfo.packageName != context.packageName) {
                throw IllegalStateException("Package mismatch: ${archiveInfo.packageName}")
            }

            withContext(Dispatchers.Main) {
                val uri: Uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    outFile
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(intent)
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                onError(e.message ?: "Update failed")
            }
        }
    }
}
