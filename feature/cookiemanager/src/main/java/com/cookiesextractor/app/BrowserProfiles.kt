package com.cookiesextractor.app

import com.cookiesextractor.core.platform.WebViewProfileNames
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure profile-metadata transitions. No Android types, so JUnit can lock the
 * uniqueness, seed, and deletion rules without a WebView provider.
 */
object BrowserProfiles {
    /**
     * Legacy Chromium default profile name. Retained strictly so existing upgraded
     * installs keep their saved X login sessions with zero data loss.
     */
    const val DEFAULT_ENGINE = WebViewProfileNames.LEGACY_DEFAULT

    /** Primary profile engine name seeded for new installs (isolated from Odoo 19). */
    const val PRIMARY_ENGINE = WebViewProfileNames.COOKIE_MANAGER_PRIMARY

    const val DEFAULT_DISPLAY_NAME = "Profile 1"

    fun isProtectedEngine(engineName: String): Boolean =
        engineName == DEFAULT_ENGINE || engineName == PRIMARY_ENGINE

    fun seed(id: String, now: Long, engineName: String = PRIMARY_ENGINE): BrowserProfileState {
        val profile = BrowserProfile(
            id = id,
            displayName = DEFAULT_DISPLAY_NAME,
            engineName = engineName,
            lastUrl = null,
            createdAt = now,
        )
        return BrowserProfileState(selectedId = id, profiles = listOf(profile))
    }

    fun normalizeName(raw: String): String = raw.trim()

    fun suggestedName(state: BrowserProfileState): String {
        var n = state.profiles.size + 1
        while (state.profiles.any { nameKey(it.displayName) == nameKey("Profile $n") }) {
            n++
        }
        return "Profile $n"
    }

    fun engineNameFor(id: String): String = "ce_$id"

    fun create(
        state: BrowserProfileState,
        displayName: String,
        id: String,
        engineName: String,
        now: Long,
    ): BrowserProfileOutcome {
        val name = normalizeName(displayName)
        if (name.isEmpty()) return BrowserProfileOutcome.Err(BrowserProfileError.BLANK_NAME)
        if (isProtectedEngine(engineName)) {
            return BrowserProfileOutcome.Err(BrowserProfileError.DEFAULT_ENGINE)
        }
        if (state.profiles.any { nameKey(it.displayName) == nameKey(name) }) {
            return BrowserProfileOutcome.Err(BrowserProfileError.DUPLICATE_NAME)
        }
        val profile = BrowserProfile(
            id = id,
            displayName = name,
            engineName = engineName,
            lastUrl = null,
            createdAt = now,
        )
        return BrowserProfileOutcome.Ok(state.copy(profiles = state.profiles + profile))
    }

    fun rename(state: BrowserProfileState, id: String, displayName: String): BrowserProfileOutcome {
        val name = normalizeName(displayName)
        if (name.isEmpty()) return BrowserProfileOutcome.Err(BrowserProfileError.BLANK_NAME)
        val current = state.profiles.find { it.id == id }
            ?: return BrowserProfileOutcome.Err(BrowserProfileError.NOT_FOUND)
        if (state.profiles.any { it.id != id && nameKey(it.displayName) == nameKey(name) }) {
            return BrowserProfileOutcome.Err(BrowserProfileError.DUPLICATE_NAME)
        }
        val updated = state.profiles.map {
            if (it.id == id) current.copy(displayName = name) else it
        }
        return BrowserProfileOutcome.Ok(state.copy(profiles = updated))
    }

    fun select(state: BrowserProfileState, id: String, previousLastUrl: String?): BrowserProfileOutcome {
        if (state.profiles.none { it.id == id }) {
            return BrowserProfileOutcome.Err(BrowserProfileError.NOT_FOUND)
        }
        val withUrl = state.profiles.map {
            if (it.id == state.selectedId) it.copy(lastUrl = previousLastUrl) else it
        }
        return BrowserProfileOutcome.Ok(state.copy(selectedId = id, profiles = withUrl))
    }

    fun saveLastUrl(state: BrowserProfileState, url: String?): BrowserProfileState {
        val updated = state.profiles.map {
            if (it.id == state.selectedId) it.copy(lastUrl = url) else it
        }
        return state.copy(profiles = updated)
    }

    fun delete(state: BrowserProfileState, id: String): BrowserProfileOutcome {
        if (state.profiles.size <= 1) {
            return BrowserProfileOutcome.Err(BrowserProfileError.LAST_PROFILE)
        }
        val target = state.profiles.find { it.id == id }
            ?: return BrowserProfileOutcome.Err(BrowserProfileError.NOT_FOUND)
        if (isProtectedEngine(target.engineName)) {
            return BrowserProfileOutcome.Err(BrowserProfileError.DEFAULT_ENGINE)
        }
        val remaining = state.profiles.filterNot { it.id == id }
        val selectedId = if (state.selectedId == id) remaining.first().id else state.selectedId
        val pending = (state.pendingDeletes + target.engineName).distinct()
        return BrowserProfileOutcome.Ok(
            state.copy(selectedId = selectedId, profiles = remaining, pendingDeletes = pending),
        )
    }

    fun clearPendingDelete(state: BrowserProfileState, engineName: String): BrowserProfileState =
        state.copy(pendingDeletes = state.pendingDeletes.filterNot { it == engineName })

    fun parse(json: String?): BrowserProfileState? {
        if (json.isNullOrBlank()) return null
        val obj = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        val arr = obj.optJSONArray(KEY_PROFILES) ?: return null
        val profiles = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString(KEY_ID).trim()
                val display = o.optString(KEY_DISPLAY).trim()
                val engine = o.optString(KEY_ENGINE).trim()
                if (id.isEmpty() || display.isEmpty() || engine.isEmpty()) continue
                val last = o.optString(KEY_LAST_URL, "").trim().ifEmpty { null }
                add(
                    BrowserProfile(
                        id = id,
                        displayName = display,
                        engineName = engine,
                        lastUrl = last,
                        createdAt = o.optLong(KEY_CREATED, 0L),
                    ),
                )
            }
        }
        if (profiles.isEmpty()) return null
        val pending = obj.optJSONArray(KEY_PENDING)?.let { pendingArr ->
            buildList {
                for (i in 0 until pendingArr.length()) {
                    val name = pendingArr.optString(i).trim()
                    if (name.isNotEmpty() && !isProtectedEngine(name)) add(name)
                }
            }
        } ?: emptyList()
        val selected = obj.optString(KEY_SELECTED).trim()
            .takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.first().id
        return BrowserProfileState(selectedId = selected, profiles = profiles, pendingDeletes = pending.distinct())
    }

    fun serialize(state: BrowserProfileState): String {
        val arr = JSONArray()
        state.profiles.forEach { p ->
            arr.put(
                JSONObject()
                    .put(KEY_ID, p.id)
                    .put(KEY_DISPLAY, p.displayName)
                    .put(KEY_ENGINE, p.engineName)
                    .put(KEY_LAST_URL, p.lastUrl ?: "")
                    .put(KEY_CREATED, p.createdAt),
            )
        }
        val pending = JSONArray()
        state.pendingDeletes.forEach { pending.put(it) }
        return JSONObject()
            .put(KEY_SELECTED, state.selectedId)
            .put(KEY_PROFILES, arr)
            .put(KEY_PENDING, pending)
            .toString()
    }

    fun ensure(json: String?, id: String, now: Long): BrowserProfileState =
        parse(json) ?: seed(id, now)

    private fun nameKey(name: String) = normalizeName(name).lowercase()

    private const val KEY_SELECTED = "selectedId"
    private const val KEY_PROFILES = "profiles"
    private const val KEY_PENDING = "pendingDeletes"
    private const val KEY_ID = "id"
    private const val KEY_DISPLAY = "displayName"
    private const val KEY_ENGINE = "engineName"
    private const val KEY_LAST_URL = "lastUrl"
    private const val KEY_CREATED = "createdAt"
}
