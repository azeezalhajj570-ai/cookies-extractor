package com.cookiesextractor.app

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.cookiesextractor.core.contract.FeatureEntry
import com.cookiesextractor.feature.odoo.OdooFeatureEntry
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Locale

/**
 * Host Material 3 launcher shell for the merged APK.
 * Launches independent feature modules via [FeatureEntry] and owns the
 * direct-APK self-updater so feature modules never duplicate update logic.
 */
class HostActivity : AppCompatActivity() {

    private val entries: List<Pair<FeatureEntry, Int>> = listOf(
        CookieManagerFeatureEntry to R.string.host_open_cookie_manager,
        OdooFeatureEntry to R.string.host_open_odoo,
    )

    private var pendingUpdateManifest: AppUpdater.UpdateManifest? = null
    private var pendingInstallApkFile: File? = null

    private val installPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val manifest = pendingUpdateManifest
            val apkFile = pendingInstallApkFile
            if (manifest != null && apkFile != null && apkFile.isFile) {
                if (UpdateInstaller.canRequestPackageInstalls(this)) {
                    launchApkInstaller(apkFile)
                } else {
                    showInstallPermissionDialog(manifest, apkFile)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (24 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            addView(
                TextView(this@HostActivity).apply {
                    text = getString(R.string.app_name)
                    textSize = 24f
                    setPadding(0, 0, 0, pad)
                },
            )
            for ((entry, labelRes) in entries) {
                addView(
                    MaterialButton(this@HostActivity).apply {
                        text = getString(labelRes)
                        setOnClickListener {
                            startActivity(entry.createLaunchIntent(this@HostActivity))
                        }
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            bottomMargin = pad / 2
                        }
                    },
                )
            }
        }
        setContentView(container)

        if (!updateCheckedThisLaunch) {
            updateCheckedThisLaunch = true
            checkForAppUpdateOnLaunch()
        }
    }

    private fun checkForAppUpdateOnLaunch() {
        Thread {
            val manifest = AppUpdater.fetchManifest() ?: return@Thread
            val dismissed = UpdateInstaller.getDismissedVersionCode(this)
            if (!AppUpdater.shouldShowUpdate(BuildConfig.VERSION_CODE, dismissed, manifest)) {
                return@Thread
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                showUpdateAvailableDialog(manifest)
            }
        }.start()
    }

    private fun showUpdateAvailableDialog(manifest: AppUpdater.UpdateManifest) {
        val isArabic = isArabicLocale()
        val notes = manifest.localizedReleaseNotes(isArabic)
            .ifBlank { getString(R.string.update_no_notes) }
        val titleRes = if (manifest.mandatory) {
            R.string.update_mandatory_title_fmt
        } else {
            R.string.update_available_title_fmt
        }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(getString(titleRes, manifest.versionName))
            .setMessage(notes)
            .setPositiveButton(R.string.update_now_btn) { _, _ ->
                startUpdateDownload(manifest)
            }
            .setCancelable(!manifest.mandatory)
        if (!manifest.mandatory) {
            builder.setNegativeButton(R.string.update_later_btn) { _, _ ->
                UpdateInstaller.saveDismissedVersionCode(this, manifest.versionCode)
            }
            builder.setOnCancelListener {
                UpdateInstaller.saveDismissedVersionCode(this, manifest.versionCode)
            }
        }
        builder.show()
    }

    private fun startUpdateDownload(manifest: AppUpdater.UpdateManifest) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
        }
        val statusText = TextView(this).apply {
            text = getString(R.string.update_downloading_title)
            setPadding(0, 0, 0, pad / 2)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad / 2)
            addView(statusText)
            addView(progressBar)
        }
        var cancelled = false
        val progressDialogBuilder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_downloading_title)
            .setView(container)
            .setCancelable(false)
        if (!manifest.mandatory) {
            progressDialogBuilder.setNegativeButton(android.R.string.cancel) { _, _ ->
                cancelled = true
            }
        }
        val progressDialog = progressDialogBuilder.create()
        progressDialog.show()

        Thread {
            val apkFile = UpdateInstaller.apkCacheFile(this)
            try {
                val completed = AppUpdater.downloadApk(
                    apkUrl = manifest.apkUrl,
                    destFile = apkFile,
                    isCancelled = { cancelled || isDestroyed },
                    onProgress = { bytesRead, totalBytes ->
                        runOnUiThread {
                            if (isFinishing || isDestroyed || !progressDialog.isShowing) return@runOnUiThread
                            if (totalBytes > 0) {
                                val pct = ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                progressBar.isIndeterminate = false
                                progressBar.progress = pct
                                statusText.text = getString(R.string.update_progress_fmt, pct)
                            } else {
                                progressBar.isIndeterminate = true
                                val mb = bytesRead / (1024f * 1024f)
                                statusText.text = getString(R.string.update_progress_bytes_fmt, mb)
                            }
                        }
                    },
                )
                if (!completed) {
                    apkFile.delete()
                    return@Thread
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && progressDialog.isShowing) {
                        progressBar.isIndeterminate = true
                        statusText.text = getString(R.string.update_verifying)
                    }
                }
                val actualSha256 = AppUpdater.sha256Hex(apkFile)
                val validSha = AppUpdater.matchesSha256(manifest.sha256, actualSha256)
                val validPkgAndSig = validSha && UpdateInstaller.verifyApkPackageAndSignature(this, apkFile)
                if (!validPkgAndSig) {
                    apkFile.delete()
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        progressDialog.dismiss()
                        showUpdateErrorDialog(manifest, R.string.update_verify_failed_msg)
                    }
                    return@Thread
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progressDialog.dismiss()
                    proceedToInstall(manifest, apkFile)
                }
            } catch (_: Exception) {
                apkFile.delete()
                if (cancelled) return@Thread
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progressDialog.dismiss()
                    showUpdateErrorDialog(manifest, R.string.update_download_failed_msg)
                }
            }
        }.start()
    }

    private fun showUpdateErrorDialog(manifest: AppUpdater.UpdateManifest, messageRes: Int) {
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_failed_title)
            .setMessage(messageRes)
            .setPositiveButton(R.string.update_retry_btn) { _, _ ->
                startUpdateDownload(manifest)
            }
            .setCancelable(!manifest.mandatory)
        if (!manifest.mandatory) {
            builder.setNegativeButton(R.string.update_later_btn) { _, _ ->
                UpdateInstaller.saveDismissedVersionCode(this, manifest.versionCode)
            }
        }
        builder.show()
    }

    private fun proceedToInstall(manifest: AppUpdater.UpdateManifest, apkFile: File) {
        pendingUpdateManifest = manifest
        pendingInstallApkFile = apkFile
        if (UpdateInstaller.canRequestPackageInstalls(this)) {
            launchApkInstaller(apkFile)
        } else {
            showInstallPermissionDialog(manifest, apkFile)
        }
    }

    private fun showInstallPermissionDialog(manifest: AppUpdater.UpdateManifest, apkFile: File) {
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_permission_title)
            .setMessage(R.string.update_permission_msg)
            .setPositiveButton(R.string.update_permission_settings_btn) { _, _ ->
                pendingUpdateManifest = manifest
                pendingInstallApkFile = apkFile
                installPermissionLauncher.launch(UpdateInstaller.buildInstallPermissionIntent(this))
            }
            .setCancelable(!manifest.mandatory)
        if (!manifest.mandatory) {
            builder.setNegativeButton(R.string.update_later_btn) { _, _ ->
                pendingUpdateManifest = null
                pendingInstallApkFile = null
                UpdateInstaller.saveDismissedVersionCode(this, manifest.versionCode)
            }
        }
        builder.show()
    }

    private fun launchApkInstaller(apkFile: File) {
        pendingUpdateManifest = null
        pendingInstallApkFile = null
        try {
            startActivity(UpdateInstaller.buildInstallApkIntent(this, apkFile))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.update_installer_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun isArabicLocale(): Boolean {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val lang = if (!appLocales.isEmpty) {
            appLocales[0]?.language
        } else {
            Locale.getDefault().language
        }
        return lang.equals("ar", ignoreCase = true)
    }

    private companion object {
        @Volatile
        private var updateCheckedThisLaunch = false
    }
}
