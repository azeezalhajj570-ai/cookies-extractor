package com.cookiesextractor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class AppUpdaterTest {

    private val validSha = "a".repeat(64)

    @Test
    fun parseManifest_validWithDefaults_usesDefaultApkUrl() {
        val json = """
            {
              "version_code": 14,
              "version_name": "1.5.4",
              "sha256": "${validSha.uppercase()}",
              "mandatory": false,
              "release_notes": "Bug fixes",
              "release_notes_ar": "إصلاحات"
            }
        """.trimIndent()
        val manifest = AppUpdater.parseManifest(json)
        assertNotNull(manifest)
        assertEquals(14, manifest!!.versionCode)
        assertEquals("1.5.4", manifest.versionName)
        assertEquals(AppUpdater.DEFAULT_APK_URL, manifest.apkUrl)
        assertEquals(validSha, manifest.sha256)
        assertFalse(manifest.mandatory)
        assertEquals("Bug fixes", manifest.localizedReleaseNotes(isArabic = false))
        assertEquals("إصلاحات", manifest.localizedReleaseNotes(isArabic = true))
    }

    @Test
    fun parseManifest_rejectsNonHttpsOrBadShaOrMissingFields() {
        assertNull(AppUpdater.parseManifest("not json"))
        assertNull(AppUpdater.parseManifest("""{"version_code":0,"version_name":"1.0","sha256":"$validSha"}"""))
        assertNull(AppUpdater.parseManifest("""{"version_code":14,"version_name":"","sha256":"$validSha"}"""))
        assertNull(AppUpdater.parseManifest("""{"version_code":14,"version_name":"1.5.4","sha256":"short"}"""))
        assertNull(
            AppUpdater.parseManifest(
                """{"version_code":14,"version_name":"1.5.4","sha256":"$validSha","apk_url":"http://apps.azeez-tech.com/app/latest.apk"}"""
            )
        )
    }

    @Test
    fun shouldShowUpdate_respectsDismissedOptionalAndAlwaysShowsMandatory() {
        val optional = AppUpdater.UpdateManifest(
            versionCode = 14,
            versionName = "1.5.4",
            apkUrl = AppUpdater.DEFAULT_APK_URL,
            sha256 = validSha,
            mandatory = false,
            releaseNotes = "Notes",
            releaseNotesAr = "",
        )
        assertFalse(AppUpdater.shouldShowUpdate(installedVersionCode = 14, dismissedVersionCode = 0, optional))
        assertFalse(AppUpdater.shouldShowUpdate(installedVersionCode = 15, dismissedVersionCode = 0, optional))
        assertTrue(AppUpdater.shouldShowUpdate(installedVersionCode = 13, dismissedVersionCode = 0, optional))
        assertFalse(AppUpdater.shouldShowUpdate(installedVersionCode = 13, dismissedVersionCode = 14, optional))

        val mandatory = optional.copy(mandatory = true)
        assertTrue(AppUpdater.shouldShowUpdate(installedVersionCode = 13, dismissedVersionCode = 14, mandatory))
    }

    @Test
    fun sha256Hex_and_matchesSha256_verifyCorrectly() {
        val bytes = "flowx-connector-test".toByteArray(Charsets.UTF_8)
        val actual = AppUpdater.sha256Hex(ByteArrayInputStream(bytes))
        assertEquals(64, actual.length)
        assertTrue(AppUpdater.matchesSha256(actual.uppercase(), actual))
        assertFalse(AppUpdater.matchesSha256("b".repeat(64), actual))
        assertFalse(AppUpdater.matchesSha256("invalid", actual))
    }
}
