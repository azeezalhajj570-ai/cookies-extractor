package com.cookiesextractor.app

/**
 * User-visible browsing identity. [engineName] is the AndroidX WebKit profile
 * name: [BrowserProfiles.DEFAULT_ENGINE] for the upgrade-mapped session, or
 * `ce_<id>` for profiles this app created.
 */
data class BrowserProfile(
    val id: String,
    val displayName: String,
    val engineName: String,
    val lastUrl: String?,
    val createdAt: Long,
)

data class BrowserProfileState(
    val selectedId: String,
    val profiles: List<BrowserProfile>,
    val pendingDeletes: List<String> = emptyList(),
) {
    fun selected(): BrowserProfile? = profiles.find { it.id == selectedId }
}

enum class BrowserProfileError {
    BLANK_NAME,
    DUPLICATE_NAME,
    NOT_FOUND,
    LAST_PROFILE,
    DEFAULT_ENGINE,
}

sealed class BrowserProfileOutcome {
    data class Ok(val state: BrowserProfileState) : BrowserProfileOutcome()
    data class Err(val error: BrowserProfileError) : BrowserProfileOutcome()
}
