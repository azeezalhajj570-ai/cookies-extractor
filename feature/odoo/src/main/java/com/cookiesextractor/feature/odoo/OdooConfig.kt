package com.cookiesextractor.feature.odoo

import java.net.URI

/**
 * Configuration and strict HTTPS URL normalization for the Odoo 19 WebView client.
 * Never stores credentials (passwords or API keys).
 */
object OdooConfig {
    const val DEFAULT_SERVER_URL = "https://azeez-tech.com"
    const val SSO_CALLBACK_SCHEME = "flowxodoo"
    const val SSO_CALLBACK_HOST = "sso"
    const val SSO_CALLBACK_PATH = "/callback"
    const val SSO_CALLBACK_URI = "$SSO_CALLBACK_SCHEME://$SSO_CALLBACK_HOST$SSO_CALLBACK_PATH"
    const val SSO_EXCHANGE_PATH = "/auth_oauth/mobile_exchange"
    const val SSO_MOBILE_QUERY_PARAM = "mobile_app=1"

    /**
     * Validates and normalizes an Odoo server URL. Enforces HTTPS only.
     * Returns null for blank strings, invalid URIs, or non-HTTPS schemes.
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

    fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return try {
            URI(url).host?.lowercase()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }
}
