package com.cookiesextractor.app

import android.content.Context
import android.content.Intent
import com.cookiesextractor.core.contract.FeatureEntry

/**
 * Entry contract implementation for the Cookie Manager feature module.
 */
object CookieManagerFeatureEntry : FeatureEntry {
    override val id: String = "cookiemanager"

    override fun createLaunchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
}
