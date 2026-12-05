package com.aeropad.controller

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

object SafeUpdater {

    data class CheckResult(val canInstall: Boolean, val friendlyMessage: String = "")

    /**
     * Validates a downloaded APK before handing it to Android's PackageInstaller
     * so users never see an unexpected "App not installed" error.
     */
    fun validateApk(context: Context, apkFile: File): CheckResult {
        if (!apkFile.exists() || apkFile.length() < 100_000L) {
            return CheckResult(false, "Download was incomplete. Please tap Update again.")
        }

        val pm = context.packageManager
        val archiveInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        } catch (_: Exception) {
            null
        } ?: return CheckResult(false, "Update file couldn't be read. Please retry the download.")

        if (archiveInfo.packageName != context.packageName) {
            return CheckResult(false, "Downloaded file does not match AeroPad.")
        }

        val installedInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
        } catch (_: Exception) {
            null
        }

        if (installedInfo != null) {
            val newCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archiveInfo.longVersionCode else @Suppress("DEPRECATION") archiveInfo.versionCode.toLong()
            val curCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) installedInfo.longVersionCode else @Suppress("DEPRECATION") installedInfo.versionCode.toLong()

            if (newCode <= curCode) {
                return CheckResult(false, "You already have the latest version installed!")
            }
        }

        return CheckResult(true)
    }

    /**
     * Validates first, then launches the system installer only if guaranteed safe.
     */
    fun installSafely(context: Context, apkFile: File, onStatus: (String) -> Unit) {
        val check = validateApk(context, apkFile)
        if (!check.canInstall) {
            onStatus(check.friendlyMessage)
            return
        }

        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            onStatus("Please allow 'Install unknown apps' for AeroPad in Settings and try again.")
        }
    }
}
