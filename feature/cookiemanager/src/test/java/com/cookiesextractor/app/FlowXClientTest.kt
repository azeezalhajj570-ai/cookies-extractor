package com.cookiesextractor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class FlowXClientTest {

    @Test
    fun `normalizeHttpsServerUrl enforces https and rejects http`() {
        assertEquals("https://azeez-tech.com", FlowXClient.normalizeHttpsServerUrl("https://azeez-tech.com/"))
        assertEquals("https://azeez-tech.com", FlowXClient.normalizeHttpsServerUrl("azeez-tech.com"))
        assertNull(FlowXClient.normalizeHttpsServerUrl("http://azeez-tech.com"))
        assertNull(FlowXClient.normalizeHttpsServerUrl("ftp://azeez-tech.com"))
        assertNull(FlowXClient.normalizeHttpsServerUrl("   "))
    }

    @Test
    fun `pickXSessionCookie requires auth_token`() {
        assertNull(FlowXClient.pickXSessionCookie(listOf(null, "", "ct0=abc; guest_id=123")))
        assertEquals(
            "ct0=abc; auth_token=secret123",
            FlowXClient.pickXSessionCookie(listOf("guest_id=1", "ct0=abc; auth_token=secret123")),
        )
    }

    @Test
    fun `login captures odoo session_id cookie and username`() {
        val result = FlowXClient.login(
            serverUrl = "https://azeez-tech.com",
            identifier = "azeez@azeez-tech.com",
            password = "password123",
        ) { method, url, sessionCookie, _ ->
            assertEquals("POST", method)
            assertEquals("https://azeez-tech.com/x_account/api/login", url)
            assertNull(sessionCookie)
            FlowXClient.HttpResponse(
                status = 200,
                body = """{"ok":true,"uid":2,"username":"azeez@azeez-tech.com","name":"Azeez"}""",
                setCookies = listOf("session_id=odoo-sess-123; Path=/; HttpOnly; Secure"),
            )
        }
        assertTrue(result is FlowXClient.Result.Ok)
        val session = (result as FlowXClient.Result.Ok).value
        assertEquals("session_id=odoo-sess-123", session.token)
        assertEquals("azeez@azeez-tech.com", session.username)
    }

    @Test
    fun `linkAccount sends session cookie and parses linked account`() {
        val result = FlowXClient.linkAccount(
            serverUrl = "https://azeez-tech.com",
            token = "session_id=odoo-sess-123",
            sessionCookie = "auth_token=tok; ct0=csrf",
        ) { method, url, sessionCookie, body ->
            assertEquals("POST", method)
            assertEquals("https://azeez-tech.com/x_account/api/link", url)
            assertEquals("session_id=odoo-sess-123", sessionCookie)
            assertTrue(body.contains("auth_token=tok"))
            FlowXClient.HttpResponse(
                200,
                """{"ok":true,"account":{"id":98,"name":"My X","username":"myxhandle","twitterUserId":"42"}}""",
            )
        }
        assertTrue(result is FlowXClient.Result.Ok)
        val linked = (result as FlowXClient.Result.Ok).value
        assertEquals("myxhandle", linked.username)
        assertEquals("42", linked.twitterUserId)
    }

    @Test
    fun `linkAccount surfaces 401 as unauthorized`() {
        val result = FlowXClient.linkAccount(
            serverUrl = "https://azeez-tech.com",
            token = "session_id=expired",
            sessionCookie = "auth_token=tok",
        ) { _, _, _, _ ->
            FlowXClient.HttpResponse(401, """{"error":"Authentication required"}""")
        }
        assertTrue(result is FlowXClient.Result.Err)
        val err = result as FlowXClient.Result.Err
        assertTrue(err.unauthorized)
        assertEquals("Authentication required", err.message)
    }

    @Test
    fun `login handles network failure cleanly`() {
        val result = FlowXClient.login(
            serverUrl = "https://azeez-tech.com",
            identifier = "azeez",
            password = "pw",
        ) { _, _, _, _ ->
            throw IOException("timeout")
        }
        assertTrue(result is FlowXClient.Result.Err)
        assertEquals(0, (result as FlowXClient.Result.Err).code)
    }

    @Test
    fun `extractXSessionTokens parses auth_token and ct0`() {
        assertNull(FlowXClient.extractXSessionTokens(listOf(null, "", "ct0=only_csrf; guest_id=1")))
        val tokens = FlowXClient.extractXSessionTokens(
            listOf("guest_id=1", "ct0=csrf_val; auth_token=tok_val; twid=u%3D1"),
        )
        assertEquals(FlowXClient.XSessionTokens(authToken = "tok_val", ct0 = "csrf_val"), tokens)
        val withoutCt0 = FlowXClient.extractXSessionTokens(listOf("auth_token=tok_only"))
        assertEquals(FlowXClient.XSessionTokens(authToken = "tok_only", ct0 = null), withoutCt0)
    }

    @Test
    fun `buildAppConnectUrl encodes parameters and rejects non-https`() {
        assertNull(FlowXClient.buildAppConnectUrl("http://azeez-tech.com", "tok", "csrf"))
        assertNull(FlowXClient.buildAppConnectUrl("https://azeez-tech.com", "   ", "csrf"))
        assertEquals(
            "https://azeez-tech.com/my/x-accounts/app-connect?auth_token=tok%2B1&ct0=csrf%3D2&profile_name=My+X",
            FlowXClient.buildAppConnectUrl(
                serverUrl = "https://azeez-tech.com/",
                authToken = "tok+1",
                ct0 = "csrf=2",
                profileName = "My X",
            ),
        )
    }

    @Test
    fun `extractOdooSessionCookieHeader extracts only session_id`() {
        assertNull(FlowXClient.extractOdooSessionCookieHeader(null))
        assertNull(FlowXClient.extractOdooSessionCookieHeader(""))
        assertNull(FlowXClient.extractOdooSessionCookieHeader("frontend_lang=en_US; session_id="))
        assertEquals(
            "session_id=abc123",
            FlowXClient.extractOdooSessionCookieHeader("frontend_lang=en_US; session_id=abc123; tz=UTC"),
        )
    }
}
