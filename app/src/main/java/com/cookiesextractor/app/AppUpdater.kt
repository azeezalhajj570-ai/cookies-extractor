package com.cookiesextractor.app

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

/**
 * Lightweight, pure-JVM APK update manifest parser, downloader, and SHA-256 verifier.
 * Independent of WebView and profile management so profiles, cookies, and sessions
 * are never touched.
 */
object AppUpdater {

    const val MANIFEST_URL = "https://apps.azeez-tech.com/app/version.json"
    const val DEFAULT_APK_URL = "https://apps.azeez-tech.com/app/latest.apk"

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
    private val SHA256_HEX_RE = Regex("^[0-9a-fA-F]{64}$")

    data class UpdateManifest(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val sha256: String,
        val mandatory: Boolean,
        val releaseNotes: String,
        val releaseNotesAr: String,
    ) {
        fun localizedReleaseNotes(isArabic: Boolean): String =
            if (isArabic && releaseNotesAr.isNotBlank()) releaseNotesAr else releaseNotes
    }

    fun parseManifest(raw: String): UpdateManifest? {
        val obj = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return null
        }
        val versionCode = when {
            obj.has("version_code") -> obj.optInt("version_code", -1)
            obj.has("versionCode") -> obj.optInt("versionCode", -1)
            else -> -1
        }
        if (versionCode <= 0) return null

        val versionName = obj.optString("version_name", "")
            .ifBlank { obj.optString("versionName", "") }
            .trim()
        if (versionName.isEmpty()) return null

        val sha256 = obj.optString("sha256", "").trim().lowercase()
        if (!SHA256_HEX_RE.matches(sha256)) return null

        val rawApkUrl = obj.optString("apk_url", "")
            .ifBlank { obj.optString("url", "") }
            .trim()
            .ifEmpty { DEFAULT_APK_URL }
        val apkUrl = normalizeHttpsUrl(rawApkUrl) ?: return null

        val mandatory = obj.optBoolean("mandatory", false)
        val releaseNotes = obj.optString("release_notes", "")
            .ifBlank { obj.optString("releaseNotes", "") }
            .trim()
        val releaseNotesAr = obj.optString("release_notes_ar", "")
            .ifBlank { obj.optString("releaseNotesAr", "") }
            .trim()

        return UpdateManifest(
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = apkUrl,
            sha256 = sha256,
            mandatory = mandatory,
            releaseNotes = releaseNotes,
            releaseNotesAr = releaseNotesAr,
        )
    }

    fun isUpdateAvailable(installedVersionCode: Int, manifest: UpdateManifest): Boolean =
        manifest.versionCode > installedVersionCode

    fun shouldShowUpdate(
        installedVersionCode: Int,
        dismissedVersionCode: Int,
        manifest: UpdateManifest,
    ): Boolean {
        if (!isUpdateAvailable(installedVersionCode, manifest)) return false
        if (manifest.mandatory) return true
        return manifest.versionCode > dismissedVersionCode
    }

    fun normalizeHttpsUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val uri = URI(trimmed)
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.host.isNullOrBlank()) return null
            trimmed
        } catch (_: Exception) {
            null
        }
    }

    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String =
        FileInputStream(file).use { sha256Hex(it) }

    fun matchesSha256(expectedHex: String, actualHex: String): Boolean {
        val expected = expectedHex.trim()
        val actual = actualHex.trim()
        return SHA256_HEX_RE.matches(expected) &&
            SHA256_HEX_RE.matches(actual) &&
            expected.equals(actual, ignoreCase = true)
    }

    /**
     * Fetches and parses [manifestUrl]. Returns null when offline, unreachable,
     * non-200, or invalid JSON so background launch checks fail gracefully.
     */
    fun fetchManifest(manifestUrl: String = MANIFEST_URL): UpdateManifest? {
        val safeUrl = normalizeHttpsUrl(manifestUrl) ?: return null
        val conn = (URL(safeUrl).openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseManifest(body)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Downloads [apkUrl] into [destFile] via a temporary sibling file.
     * Returns true if completed, false if cancelled. Throws [IOException] on failure.
     */
    fun downloadApk(
        apkUrl: String,
        destFile: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Boolean {
        val safeUrl = normalizeHttpsUrl(apkUrl) ?: throw IOException("HTTPS URL required")
        destFile.parentFile?.mkdirs()
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()

        val conn = (URL(safeUrl).openConnection() as? HttpURLConnection)
            ?: throw IOException("Failed to open connection")
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = DOWNLOAD_READ_TIMEOUT_MS
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP $code")
            }
            val totalBytes = conn.contentLengthLong
            var bytesRead = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            return false
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read > 0) {
                            output.write(buffer, 0, read)
                            bytesRead += read
                            onProgress(bytesRead, totalBytes)
                        }
                    }
                    output.flush()
                }
            }
            if (isCancelled()) {
                tmpFile.delete()
                return false
            }
            if (destFile.exists()) destFile.delete()
            if (!tmpFile.renameTo(destFile)) {
                throw IOException("Failed to finalize downloaded APK")
            }
            return true
        } catch (e: IOException) {
            tmpFile.delete()
            throw e
        } catch (e: Exception) {
            tmpFile.delete()
            throw IOException(e.message ?: "Download failed", e)
        } finally {
            conn.disconnect()
        }
    }
}
