package com.cookiesextractor.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.cookiesextractor.core.platform.PrefsNames
import java.io.File
import java.security.MessageDigest

/**
 * Android-specific APK verification, install-permission checks, and installer launch.
 * Uses its own SharedPreferences ("app_updater") so profile and WebView data are untouched.
 */
object UpdateInstaller {

    private const val PREFS = PrefsNames.APP_UPDATER
    private const val KEY_DISMISSED_VERSION = "dismissed_version_code"

    fun getDismissedVersionCode(context: Context): Int =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_DISMISSED_VERSION, 0)

    fun saveDismissedVersionCode(context: Context, versionCode: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DISMISSED_VERSION, versionCode)
            .apply()
    }

    fun apkCacheFile(context: Context): File =
        File(File(context.cacheDir, "updates"), "update.apk")

    fun verifyApkPackageAndSignature(context: Context, apkFile: File): Boolean {
        if (!apkFile.isFile) return false
        val pm = context.packageManager
        val flags = signingFlags()
        val installedInfo = getInstalledPackageInfo(pm, context.packageName, flags) ?: return false
        val archiveInfo = getArchivePackageInfo(pm, apkFile.absolutePath, flags) ?: return false
        if (archiveInfo.packageName != context.packageName) return false

        val installedSigners = extractSignerDigests(installedInfo)
        val archiveSigners = extractSignerDigests(archiveInfo)
        return installedSigners.isNotEmpty() &&
            archiveSigners.isNotEmpty() &&
            installedSigners == archiveSigners
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun buildInstallPermissionIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.updater.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

    @Suppress("DEPRECATION")
    private fun getInstalledPackageInfo(
        pm: PackageManager,
        packageName: String,
        flags: Int,
    ): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(packageName, flags)
        }
    } catch (_: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    private fun getArchivePackageInfo(
        pm: PackageManager,
        archivePath: String,
        flags: Int,
    ): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(archivePath, flags)
        }
    } catch (_: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    private fun extractSignerDigests(info: PackageInfo): Set<String> {
        val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        if (signatures.isNullOrEmpty()) return emptySet()
        return signatures.map { sig ->
            val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
            digest.joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
