package com.cookiesextractor.feature.odoo

import androidx.core.content.FileProvider

/**
 * Distinct FileProvider subclass so :feature:odoo's camera-capture provider
 * never collides with :app's FileProvider during Android manifest merging.
 */
class OdooFileProvider : FileProvider()
