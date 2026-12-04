package com.cookiesextractor.app

import androidx.webkit.WebViewFeature

/**
 * Runtime gate for isolated WebView profiles. Callers MUST fail closed when this
 * is false: never start a shared in-app session labeled as profiles.
 */
object BrowserProfileGate {
    fun isSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
}
