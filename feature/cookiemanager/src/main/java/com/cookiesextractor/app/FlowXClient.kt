package com.cookiesextractor.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

/**
 * Minimal HTTPS client for linking X accounts to Odoo (`azeez-tech.com`)
 * using the user's Odoo credentials and an encrypted TLS connection.
 *
 * Pure JVM (no Android imports) so all request/response handling and HTTPS
 * enforcement can be unit-tested under plain JUnit.
 */
object FlowXClient {

    const val DEFAULT_SERVER_URL = "https://azeez-tech.com"
    const val CONNECT_PATH = "/my/x-accounts/app-connect"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000

    data class XSessionTokens(
        val authToken: String,
        val ct0: String?,
    )

    data class AuthSession(
        val token: String,
        val username: String,
    )

    data class LinkedAccount(
        val username: String,
        val twitterUserId: String?,
    )

    sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Err(val code: Int, val message: String, val unauthorized: Boolean = false) : Result<Nothing>
    }

    /**
     * Normalizes and validates the server URL.
     * Enforces an encrypted HTTPS connection: non-HTTPS schemes are rejected.
     */
    fun normalizeHttpsServerUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return try {
            val uri = URI(withScheme)
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.host.isNullOrBlank()) return null
            withScheme
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Picks the best X session cookie string from the candidate URLs.
     * Returns null if no candidate contains `auth_token=`.
     */
    fun pickXSessionCookie(candidates: List<String?>): String? =
        candidates
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .firstOrNull { AUTH_TOKEN_RE.containsMatchIn(it) }

    /**
     * Extracts `auth_token` (required) and `ct0` (optional) from the first candidate
     * cookie header that contains a non-blank `auth_token`.
     */
    fun extractXSessionTokens(candidates: List<String?>): XSessionTokens? {
        for (raw in candidates) {
            val header = raw?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val parsed = CookieCollector.parseCookieHeader(header, "x.com")
            val authToken = parsed.firstOrNull { it.name == "auth_token" }?.value?.trim()
                ?.takeIf { it.isNotEmpty() } ?: continue
            val ct0 = parsed.firstOrNull { it.name == "ct0" }?.value?.trim()
                ?.takeIf { it.isNotEmpty() }
            return XSessionTokens(authToken = authToken, ct0 = ct0)
        }
        return null
    }

    /**
     * Builds the preconfigured Odoo portal connect URL with `auth_token` and `ct0`
     * query parameters so the user's default browser can authenticate to Odoo if needed
     * and continue directly to linking.
     */
    fun buildAppConnectUrl(
        serverUrl: String,
        authToken: String,
        ct0: String?,
        profileName: String? = null,
    ): String? {
        val base = normalizeHttpsServerUrl(serverUrl) ?: return null
        val cleanToken = authToken.trim()
        if (cleanToken.isEmpty()) return null
        val params = mutableListOf("auth_token=${encodeQueryParam(cleanToken)}")
        ct0?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("ct0=${encodeQueryParam(it)}")
        }
        profileName?.trim()?.takeIf { it.isNotEmpty() }?.let {
            params.add("profile_name=${encodeQueryParam(it)}")
        }
        return "$base$CONNECT_PATH?${params.joinToString("&")}"
    }

    private fun encodeQueryParam(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    fun login(
        serverUrl: String,
        identifier: String,
        password: String,
        transport: (method: String, url: String, sessionCookie: String?, body: String) -> HttpResponse = ::defaultHttpsTransport,
    ): Result<AuthSession> {
        val base = normalizeHttpsServerUrl(serverUrl)
            ?: return Result.Err(0, "Server URL must use https://")
        val cleanId = identifier.trim()
        if (cleanId.isEmpty() || password.isEmpty()) {
            return Result.Err(0, "Username/email and password are required")
        }

        val payload = JSONObject()
            .put("login", cleanId)
            .put("password", password)
            .toString()

        val resp = try {
            transport("POST", "$base/x_account/api/login", null, payload)
        } catch (e: IOException) {
            return Result.Err(0, "Connection failed: ${e.message ?: "network error"}")
        }

        return parseLoginResponse(resp, fallbackUsername = cleanId)
    }

    fun linkAccount(
        serverUrl: String,
        token: String,
        sessionCookie: String,
        transport: (method: String, url: String, sessionCookie: String?, body: String) -> HttpResponse = ::defaultHttpsTransport,
    ): Result<LinkedAccount> {
        val base = normalizeHttpsServerUrl(serverUrl)
            ?: return Result.Err(0, "Server URL must use https://")
        if (token.isBlank()) {
            return Result.Err(401, "Not signed in", unauthorized = true)
        }
        if (!AUTH_TOKEN_RE.containsMatchIn(sessionCookie)) {
            return Result.Err(400, "No X auth_token cookie found")
        }

        val payload = JSONObject()
            .put("sessionCookie", sessionCookie)
            .toString()

        val resp = try {
            transport("POST", "$base/x_account/api/link", token, payload)
        } catch (e: IOException) {
            return Result.Err(0, "Connection failed: ${e.message ?: "network error"}")
        }

        return parseLinkResponse(resp)
    }

    internal fun parseLoginResponse(resp: HttpResponse, fallbackUsername: String): Result<AuthSession> {
        if (resp.status !in 200..299) {
            return Result.Err(
                code = resp.status,
                message = extractErrorMessage(resp.body, "Sign in failed (HTTP ${resp.status})"),
                unauthorized = resp.status == 401,
            )
        }
        return try {
            val json = JSONObject(resp.body)
            val sessionCookie = extractSessionCookie(resp.setCookies)
                ?: json.optString("token", "").trim()
            if (sessionCookie.isEmpty()) {
                return Result.Err(resp.status, "Server did not return a session cookie")
            }
            val username = json.optString("username", "").takeIf { it.isNotBlank() }
                ?: json.optString("name", "").takeIf { it.isNotBlank() }
                ?: fallbackUsername
            Result.Ok(AuthSession(token = sessionCookie, username = username))
        } catch (_: Exception) {
            Result.Err(resp.status, "Invalid response from server")
        }
    }

    internal fun parseLinkResponse(resp: HttpResponse): Result<LinkedAccount> {
        if (resp.status !in 200..299) {
            return Result.Err(
                code = resp.status,
                message = extractErrorMessage(resp.body, "Link failed (HTTP ${resp.status})"),
                unauthorized = resp.status == 401,
            )
        }
        return try {
            val json = JSONObject(resp.body)
            val account = json.optJSONObject("account")
            val username = account?.optString("username", "")?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: account?.optString("name", "")?.trim().orEmpty()
            if (username.isEmpty()) {
                return Result.Err(resp.status, "Server did not return linked account")
            }
            val twitterUserId = account?.optString("twitterUserId", "")?.takeIf { it.isNotBlank() }
            Result.Ok(LinkedAccount(username = username, twitterUserId = twitterUserId))
        } catch (_: Exception) {
            Result.Err(resp.status, "Invalid response from server")
        }
    }

    internal fun extractSessionCookie(setCookies: List<String>): String? =
        setCookies
            .asSequence()
            .map { it.substringBefore(';').trim() }
            .firstOrNull { it.startsWith("session_id=") && it.length > "session_id=".length }

    /**
     * Extracts `session_id=<value>` from an Odoo WebView profile's `CookieManager.getCookie()`
     * header string. Used strictly as the `Cookie` auth header on `POST /x_account/api/link`.
     */
    fun extractOdooSessionCookieHeader(cookieHeader: String?): String? {
        if (cookieHeader.isNullOrBlank()) return null
        return cookieHeader
            .split(';')
            .asSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("session_id=") && it.length > "session_id=".length }
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        if (body.isBlank()) return fallback
        return try {
            val json = JSONObject(body)
            json.optString("error", "").takeIf { it.isNotBlank() }
                ?: json.optString("message", "").takeIf { it.isNotBlank() }
                ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    data class HttpResponse(
        val status: Int,
        val body: String,
        val setCookies: List<String> = emptyList(),
    )

    fun defaultHttpsTransport(
        method: String,
        url: String,
        sessionCookie: String?,
        body: String,
    ): HttpResponse {
        val parsed = URL(url)
        if (!parsed.protocol.equals("https", ignoreCase = true)) {
            throw IOException("Refusing non-HTTPS connection")
        }
        val conn = (parsed.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            if (!sessionCookie.isNullOrBlank()) {
                setRequestProperty("Cookie", sessionCookie)
            }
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

    private val AUTH_TOKEN_RE = Regex("(?:^|;\\s*)auth_token=[^;\\s]+")
}
