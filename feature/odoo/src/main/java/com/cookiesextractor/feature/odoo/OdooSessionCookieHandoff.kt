package com.cookiesextractor.feature.odoo

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder

/**
 * Pure-JVM helpers for parsing the SSO Custom Tab redirect callback, exchanging
 * a short-lived single-use opaque code for an Odoo session cookie over HTTPS POST,
 * and building a safe, host-scoped cookie header for the isolated "odoo_19" profile.
 *
 * Security invariants:
 * - Never writes to a global CookieManager; callers must inject strictly into the
 *   "odoo_19" profile's CookieManager.
 * - Prefers single-use opaque `code` exchange over raw `session_id` in custom URLs.
 * - Rejects blank, malformed, or semicolon-injected values.
 * - Marks injected cookies with Secure, HttpOnly, and SameSite=Lax.
 */
object OdooSessionCookieHandoff {

    private val SAFE_SESSION_ID_RE = Regex("^[A-Za-z0-9._~-]{8,256}$")
    private val SAFE_CODE_RE = Regex("^[A-Za-z0-9_-]{24,128}$")
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    data class HttpResponse(
        val status: Int,
        val body: String,
        val setCookies: List<String> = emptyList(),
    )

    fun isValidCallback(callbackUrl: String?): Boolean {
        if (callbackUrl.isNullOrBlank()) return false
        return try {
            val uri = URI(callbackUrl)
            uri.scheme.equals(OdooConfig.SSO_CALLBACK_SCHEME, ignoreCase = true) &&
                uri.host.equals(OdooConfig.SSO_CALLBACK_HOST, ignoreCase = true) &&
                uri.path == OdooConfig.SSO_CALLBACK_PATH
        } catch (_: Exception) {
            false
        }
    }

    /** Extracts and validates the single-use `code` from `flowxodoo://sso/callback?code=...`. */
    fun extractCode(callbackUrl: String?): String? =
        extractQueryParam(callbackUrl, "code")?.takeIf { SAFE_CODE_RE.matches(it) }

    /**
     * Extracts and validates `session_id` from a legacy `flowxodoo://sso/callback?session_id=...`
     * URI. Kept only as a helper while transitioning to the one-time code exchange.
     */
    fun extractSessionId(callbackUrl: String?): String? =
        extractQueryParam(callbackUrl, "session_id")?.takeIf { SAFE_SESSION_ID_RE.matches(it) }

    private fun extractQueryParam(callbackUrl: String?, targetKey: String): String? {
        if (!isValidCallback(callbackUrl)) return null
        val query = try {
            URI(callbackUrl!!).rawQuery
        } catch (_: Exception) {
            return null
        } ?: return null

        for (pair in query.split("&")) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = URLDecoder.decode(pair.substring(0, eq), Charsets.UTF_8.name())
            if (key != targetKey) continue
            return URLDecoder.decode(pair.substring(eq + 1), Charsets.UTF_8.name()).trim()
        }
        return null
    }

    /**
     * Exchanges a single-use opaque SSO `code` for a fresh Odoo `session_id` via HTTPS POST
     * to `/auth_oauth/mobile_exchange`. Returns the validated `session_id` or null on failure.
     */
    fun exchangeCodeForSessionId(
        serverUrl: String,
        code: String,
        transport: (url: String, body: String) -> HttpResponse = ::defaultHttpsPost,
    ): String? {
        val base = OdooConfig.normalizeHttpsServerUrl(serverUrl) ?: return null
        val cleanCode = code.trim()
        if (!SAFE_CODE_RE.matches(cleanCode)) return null

        val payload = JSONObject().put("code", cleanCode).toString()
        val resp = try {
            transport("$base${OdooConfig.SSO_EXCHANGE_PATH}", payload)
        } catch (_: IOException) {
            return null
        }
        if (resp.status !in 200..299) return null

        val fromHeader = resp.setCookies
            .asSequence()
            .map { it.substringBefore(';').trim() }
            .firstOrNull { it.startsWith("session_id=") }
            ?.removePrefix("session_id=")
            ?.trim()
            ?.takeIf { SAFE_SESSION_ID_RE.matches(it) }
        if (fromHeader != null) return fromHeader

        return try {
            val json = JSONObject(resp.body)
            json.optString("session_id", "").trim().takeIf { SAFE_SESSION_ID_RE.matches(it) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Builds the Set-Cookie string scoped strictly to the Odoo host with Secure,
     * HttpOnly, and SameSite=Lax attributes.
     */
    fun buildSessionCookieHeader(sessionId: String): String? {
        val clean = sessionId.trim()
        if (!SAFE_SESSION_ID_RE.matches(clean)) return null
        return "session_id=$clean; Path=/; Secure; HttpOnly; SameSite=Lax"
    }

    fun defaultHttpsPost(url: String, body: String): HttpResponse {
        val parsed = URL(url)
        if (!parsed.protocol.equals("https", ignoreCase = true)) {
            throw IOException("Refusing non-HTTPS connection")
        }
        val conn = (parsed.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val cookies = conn.headerFields
                ?.entries
                ?.filter { it.key.equals("Set-Cookie", ignoreCase = true) }
                ?.flatMap { it.value.orEmpty() }
                .orEmpty()
            HttpResponse(code, text, cookies)
        } finally {
            conn.disconnect()
        }
    }
}
