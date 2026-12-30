package com.cookiesextractor.feature.odoo

import android.content.Context
import android.content.Intent
import com.cookiesextractor.core.contract.FeatureEntry

/**
 * Entry contract implementation for the Odoo 19 WebView feature module.
 */
object OdooFeatureEntry : FeatureEntry {
    override val id: String = "odoo"

    override fun createLaunchIntent(context: Context): Intent =
        Intent(context, OdooWebViewActivity::class.java)
}
