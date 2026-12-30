package com.cookiesextractor.feature.odoo

import java.net.URI

/**
 * Pure-JVM routing rules deciding whether a WebView navigation belongs inside the
 * Odoo WebView, should be handed off to Chrome Custom Tabs for SSO, or should be blocked.
 */
object OdooSsoRouter {

    enum class Action {
        LOAD_IN_WEBVIEW,
        OPEN_CUSTOM_TAB_SSO,
        OPEN_EXTERNAL_DOWNLOAD,
        BLOCK,
    }

    /** Common SSO / OAuth identity-provider host suffixes that block embedded WebViews. */
    private val KNOWN_SSO_HOST_SUFFIXES = listOf(
        "accounts.google.com",
        "login.microsoftonline.com",
        "login.live.com",
        "appleid.apple.com",
        "github.com",
        "gitlab.com",
        "auth0.com",
        "okta.com",
        "oktapreview.com",
    )

    private val ODOO_SSO_PATH_PREFIXES = listOf(
        "/auth_oauth/",
        "/auth_saml/",
        "/auth_oidc/",
    )

    fun classify(targetUrl: String, odooServerUrl: String): Action {
        val uri = try {
            URI(targetUrl)
        } catch (_: Exception) {
            return Action.BLOCK
        }
        val scheme = uri.scheme?.lowercase() ?: return Action.BLOCK
        if (scheme == "blob") return Action.OPEN_EXTERNAL_DOWNLOAD
        if (scheme != "https" && scheme != "http") return Action.BLOCK

        val host = uri.host?.lowercase() ?: return Action.BLOCK
        val odooHost = OdooConfig.hostOf(odooServerUrl) ?: return Action.BLOCK
        val path = uri.path?.lowercase().orEmpty()

        // Explicit SSO / OAuth endpoints on the Odoo server itself
        if (host == odooHost && ODOO_SSO_PATH_PREFIXES.any { path.startsWith(it) }) {
            return Action.OPEN_CUSTOM_TAB_SSO
        }

        // Known external identity providers (block embedded WebView -> use Custom Tabs)
        if (KNOWN_SSO_HOST_SUFFIXES.any { host == it || host.endsWith(".$it") }) {
            return Action.OPEN_CUSTOM_TAB_SSO
        }

        // Same Odoo host (or subdomain) stays inside the Odoo WebView
        if (host == odooHost || host.endsWith(".$odooHost")) {
            return Action.LOAD_IN_WEBVIEW
        }

        // Everything else opens externally or is blocked; treat unknown cross-origin
        // top-level navigations during login as Custom Tab candidates.
        return Action.OPEN_CUSTOM_TAB_SSO
    }
}
