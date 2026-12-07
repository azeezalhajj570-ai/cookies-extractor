package com.cookiesextractor.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed class OdooConnectResult {
    data class Success(val accountName: String, val handle: String) : OdooConnectResult()
    data class Error(val code: Int, val reason: String) : OdooConnectResult()
}

/**
 * Sends extracted X account cookies over HTTPS with Bearer authentication to XFlow Odoo.
 * Never logs tokens, cookies, or raw payloads.
 */
object OdooConnectClient {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    fun connect(
        endpointUrl: String,
        bearerToken: String,
        pageUrl: String?,
        profileName: String,
        cookiesPayload: String,
    ): OdooConnectResult {
        if (!OdooConnectRepository.isValidHttpsUrl(endpointUrl)) {
            return OdooConnectResult.Error(0, "https_required")
        }
        val bodyJson = JSONObject().apply {
            put("url", pageUrl ?: "")
            put("profile_name", profileName)
            put("cookies", cookiesPayload)
        }.toString()

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpointUrl.trim()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            conn.outputStream.use { out ->
                out.write(bodyJson.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = try {
                if (raw.isNotBlank()) JSONObject(raw) else null
            } catch (_: Exception) {
                null
            }
            if (code in 200..299 && json?.optBoolean("ok", true) != false) {
                OdooConnectResult.Success(
                    accountName = json?.optString("name").orEmpty(),
                    handle = json?.optString("handle").orEmpty(),
                )
            } else {
                val reason = json?.optString("reason")?.takeIf { it.isNotBlank() }
                    ?: json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "HTTP $code"
                OdooConnectResult.Error(code, reason)
            }
        } catch (e: IOException) {
            OdooConnectResult.Error(0, e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }
}
