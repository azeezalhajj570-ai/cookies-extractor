package com.cookiesextractor.app

import android.content.Context
import com.cookiesextractor.core.platform.PrefsNames
import java.util.UUID

/** Persists [BrowserProfileState] in SharedPreferences. */
class BrowserProfilesRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PrefsNames.BROWSER_PROFILES, Context.MODE_PRIVATE)

    fun load(): BrowserProfileState {
        val raw = prefs.getString(KEY, null)
        // Existing upgraded installs preserve their saved "Default" engine name untouched;
        // fresh installs seed BrowserProfiles.PRIMARY_ENGINE ("cm_primary").
        val state = BrowserProfiles.ensure(raw, UUID.randomUUID().toString(), System.currentTimeMillis())
        if (raw == null || BrowserProfiles.parse(raw) == null) save(state)
        return state
    }

    fun save(state: BrowserProfileState) {
        prefs.edit().putString(KEY, BrowserProfiles.serialize(state)).apply()
    }

    companion object {
        private const val KEY = "state_json"
    }
}
