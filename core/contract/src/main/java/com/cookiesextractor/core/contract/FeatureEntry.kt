package com.cookiesextractor.core.contract

import android.content.Context
import android.content.Intent

/**
 * Minimal entry-screen contract implemented by each feature module.
 * Allows :app to launch features without any feature-to-feature dependency.
 */
interface FeatureEntry {
    /** Stable identifier for the feature (e.g., "cookiemanager", "odoo"). */
    val id: String

    /** Builds the Intent that opens this feature's entry screen. */
    fun createLaunchIntent(context: Context): Intent
}
