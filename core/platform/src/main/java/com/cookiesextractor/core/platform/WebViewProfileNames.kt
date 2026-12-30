package com.cookiesextractor.core.platform

/**
 * Single source of truth for WebView profile names across all modules.
 * Guarantees strict cookie/storage isolation between Cookie Manager and Odoo 19.
 */
object WebViewProfileNames {
    /**
     * Legacy Chromium default profile. Retained strictly for existing upgraded
     * Cookie Manager installs that already hold real users' X sessions here.
     * Never used by new installs or by Odoo.
     */
    const val LEGACY_DEFAULT = "Default"

    /** Primary profile name seeded for new Cookie Manager installs. */
    const val COOKIE_MANAGER_PRIMARY = "cm_primary"

    /** Dedicated isolated profile for the Odoo 19 WebView client (Stage 2b). */
    const val ODOO_19 = "odoo_19"
}
