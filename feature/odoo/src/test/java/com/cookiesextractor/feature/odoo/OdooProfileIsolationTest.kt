package com.cookiesextractor.feature.odoo

import com.cookiesextractor.core.platform.WebViewProfileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OdooProfileIsolationTest {

    /** Fake in-memory multi-profile cookie store mirroring Chromium ProfileStore isolation. */
    private class FakeProfileCookieStore {
        private val jars = mutableMapOf<String, MutableMap<String, String>>()

        fun setCookie(profile: String, url: String, cookie: String) {
            jars.getOrPut(profile) { mutableMapOf() }[url] = cookie
        }

        fun getCookie(profile: String, url: String): String? = jars[profile]?.get(url)

        fun removeAllCookies(profile: String) {
            jars[profile]?.clear()
        }
    }

    @Test
    fun odooProfileNameIsDistinctFromAllCookieManagerProfiles() {
        assertNotEquals(WebViewProfileNames.ODOO_19, WebViewProfileNames.LEGACY_DEFAULT)
        assertNotEquals(WebViewProfileNames.ODOO_19, WebViewProfileNames.COOKIE_MANAGER_PRIMARY)
        assertTrue(!WebViewProfileNames.ODOO_19.startsWith("ce_"))
    }

    @Test
    fun clearingCookieManagerDoesNotTouchOdooSession() {
        val store = FakeProfileCookieStore()
        store.setCookie(WebViewProfileNames.LEGACY_DEFAULT, "https://x.com", "auth_token=legacy_x")
        store.setCookie(WebViewProfileNames.COOKIE_MANAGER_PRIMARY, "https://x.com", "auth_token=primary_x")
        store.setCookie(WebViewProfileNames.ODOO_19, "https://azeez-tech.com", "session_id=odoo_session_1")

        // Simulate clearing both legacy "Default" and "cm_primary"
        store.removeAllCookies(WebViewProfileNames.LEGACY_DEFAULT)
        store.removeAllCookies(WebViewProfileNames.COOKIE_MANAGER_PRIMARY)

        assertNull(store.getCookie(WebViewProfileNames.LEGACY_DEFAULT, "https://x.com"))
        assertNull(store.getCookie(WebViewProfileNames.COOKIE_MANAGER_PRIMARY, "https://x.com"))
        assertEquals(
            "session_id=odoo_session_1",
            store.getCookie(WebViewProfileNames.ODOO_19, "https://azeez-tech.com"),
        )
    }

    @Test
    fun clearingOrReloggingOdooDoesNotTouchCookieManagerSessions() {
        val store = FakeProfileCookieStore()
        store.setCookie(WebViewProfileNames.LEGACY_DEFAULT, "https://x.com", "auth_token=legacy_x")
        store.setCookie(WebViewProfileNames.COOKIE_MANAGER_PRIMARY, "https://x.com", "auth_token=primary_x")
        store.setCookie(WebViewProfileNames.ODOO_19, "https://azeez-tech.com", "session_id=old_odoo")

        // Simulate Odoo clear + re-login
        store.removeAllCookies(WebViewProfileNames.ODOO_19)
        store.setCookie(WebViewProfileNames.ODOO_19, "https://azeez-tech.com", "session_id=new_odoo")

        assertEquals("session_id=new_odoo", store.getCookie(WebViewProfileNames.ODOO_19, "https://azeez-tech.com"))
        assertEquals("auth_token=legacy_x", store.getCookie(WebViewProfileNames.LEGACY_DEFAULT, "https://x.com"))
        assertEquals("auth_token=primary_x", store.getCookie(WebViewProfileNames.COOKIE_MANAGER_PRIMARY, "https://x.com"))
    }
}
