package com.cookiesextractor.feature.odoo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OdooSsoRouterTest {

    private val odoo = "https://azeez-tech.com"

    @Test
    fun sameOriginOdooPagesLoadInWebView() {
        assertEquals(
            OdooSsoRouter.Action.LOAD_IN_WEBVIEW,
            OdooSsoRouter.classify("https://azeez-tech.com/web", odoo),
        )
        assertEquals(
            OdooSsoRouter.Action.LOAD_IN_WEBVIEW,
            OdooSsoRouter.classify("https://erp.azeez-tech.com/odoo/crm", odoo),
        )
    }

    @Test
    fun ssoAndIdpEndpointsRouteToCustomTabs() {
        assertEquals(
            OdooSsoRouter.Action.OPEN_CUSTOM_TAB_SSO,
            OdooSsoRouter.classify("https://azeez-tech.com/auth_oauth/signin", odoo),
        )
        assertEquals(
            OdooSsoRouter.Action.OPEN_CUSTOM_TAB_SSO,
            OdooSsoRouter.classify("https://accounts.google.com/o/oauth2/v2/auth", odoo),
        )
        assertEquals(
            OdooSsoRouter.Action.OPEN_CUSTOM_TAB_SSO,
            OdooSsoRouter.classify("https://login.microsoftonline.com/common/oauth2", odoo),
        )
    }

    @Test
    fun blobAndUnsupportedSchemesAreFlaggedOrBlocked() {
        assertEquals(
            OdooSsoRouter.Action.OPEN_EXTERNAL_DOWNLOAD,
            OdooSsoRouter.classify("blob:https://azeez-tech.com/1234-5678", odoo),
        )
        assertEquals(
            OdooSsoRouter.Action.BLOCK,
            OdooSsoRouter.classify("javascript:alert(1)", odoo),
        )
        assertEquals(
            OdooSsoRouter.Action.BLOCK,
            OdooSsoRouter.classify("file:///etc/passwd", odoo),
        )
    }

    @Test
    fun configEnforcesHttpsOnly() {
        assertEquals("https://azeez-tech.com", OdooConfig.normalizeHttpsServerUrl("azeez-tech.com/"))
        assertNull(OdooConfig.normalizeHttpsServerUrl("http://azeez-tech.com"))
        assertNull(OdooConfig.normalizeHttpsServerUrl(""))
    }

    @Test
    fun ssoCallbackParsesAndHardensSessionCookie() {
        val valid = "flowxodoo://sso/callback?session_id=abc12345_XYZ-99"
        assertTrue(OdooSessionCookieHandoff.isValidCallback(valid))
        assertEquals("abc12345_XYZ-99", OdooSessionCookieHandoff.extractSessionId(valid))
        val header = OdooSessionCookieHandoff.buildSessionCookieHeader("abc12345_XYZ-99")
        assertNotNull(header)
        assertTrue(header!!.contains("Secure"))
        assertTrue(header.contains("HttpOnly"))
        assertTrue(header.contains("SameSite=Lax"))

        assertFalse(OdooSessionCookieHandoff.isValidCallback("https://evil.example/callback?session_id=abc12345"))
        assertNull(OdooSessionCookieHandoff.extractSessionId("flowxodoo://sso/callback?session_id=bad;injected=1"))
    }

    @Test
    fun oneTimeCodeExtractionAndExchange() {
        val validCode = "AbCdEfGhIjKlMnOpQrStUvWxYz_0123456789"
        assertEquals(validCode, OdooSessionCookieHandoff.extractCode("flowxodoo://sso/callback?code=$validCode"))
        assertNull(OdooSessionCookieHandoff.extractCode("flowxodoo://sso/callback?code=too_short"))
        assertNull(OdooSessionCookieHandoff.extractCode("flowxodoo://sso/callback?code=$validCode;evil=1"))

        val exchanged = OdooSessionCookieHandoff.exchangeCodeForSessionId(
            serverUrl = "https://azeez-tech.com",
            code = validCode,
        ) { url, body ->
            assertEquals("https://azeez-tech.com/auth_oauth/mobile_exchange", url)
            assertTrue(body.contains(validCode))
            OdooSessionCookieHandoff.HttpResponse(
                status = 200,
                body = """{"ok":true}""",
                setCookies = listOf("session_id=fresh_sid_12345; Path=/; Secure; HttpOnly; SameSite=Lax"),
            )
        }
        assertEquals("fresh_sid_12345", exchanged)

        val rejected = OdooSessionCookieHandoff.exchangeCodeForSessionId(
            serverUrl = "https://azeez-tech.com",
            code = validCode,
        ) { _, _ -> OdooSessionCookieHandoff.HttpResponse(status = 401, body = """{"error":"expired"}""") }
        assertNull(rejected)

        val nonHttps = OdooSessionCookieHandoff.exchangeCodeForSessionId(
            serverUrl = "http://azeez-tech.com",
            code = validCode,
        )
        assertNull(nonHttps)
    }
}
