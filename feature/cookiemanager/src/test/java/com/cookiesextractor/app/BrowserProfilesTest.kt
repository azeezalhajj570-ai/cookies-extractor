package com.cookiesextractor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserProfilesTest {

    private val t0 = 1_000L
    private val seeded = BrowserProfiles.seed("id-1", t0)

    @Test
    fun seedCreatesPrimaryEngineProfile() {
        assertEquals("id-1", seeded.selectedId)
        assertEquals(1, seeded.profiles.size)
        assertEquals(BrowserProfiles.PRIMARY_ENGINE, seeded.profiles[0].engineName)
        assertEquals(BrowserProfiles.DEFAULT_DISPLAY_NAME, seeded.profiles[0].displayName)
    }

    @Test
    fun ensurePreservesLegacyDefaultProfileOnUpgrade() {
        val legacy = BrowserProfiles.seed("legacy-1", t0, engineName = BrowserProfiles.DEFAULT_ENGINE)
        val raw = BrowserProfiles.serialize(legacy)
        val restored = BrowserProfiles.ensure(raw, "new-id", t0 + 10)
        assertEquals("legacy-1", restored.selectedId)
        assertEquals(BrowserProfiles.DEFAULT_ENGINE, restored.profiles[0].engineName)
    }

    @Test
    fun roundTripJsonPreservesFields() {
        val created = (BrowserProfiles.create(
            seeded, "Work", "id-2", BrowserProfiles.engineNameFor("id-2"), t0 + 1,
        ) as BrowserProfileOutcome.Ok).state
        val json = BrowserProfiles.serialize(created)
        val parsed = BrowserProfiles.parse(json)!!
        assertEquals(created.selectedId, parsed.selectedId)
        assertEquals(created.profiles, parsed.profiles)
    }

    @Test
    fun parseNullYieldsNullAndEnsureSeeds() {
        assertNull(BrowserProfiles.parse(null))
        val ensured = BrowserProfiles.ensure(null, "fresh", 2L)
        assertEquals("fresh", ensured.selectedId)
        assertEquals(BrowserProfiles.PRIMARY_ENGINE, ensured.profiles[0].engineName)
    }

    @Test
    fun createRejectsBlankAndDuplicateNames() {
        val blank = BrowserProfiles.create(seeded, "  ", "x", "ce_x", t0)
        assertEquals(BrowserProfileError.BLANK_NAME, (blank as BrowserProfileOutcome.Err).error)
        val dup = BrowserProfiles.create(seeded, "profile 1", "x", "ce_x", t0)
        assertEquals(BrowserProfileError.DUPLICATE_NAME, (dup as BrowserProfileOutcome.Err).error)
    }

    @Test
    fun createRejectsProtectedEngineNames() {
        val errLegacy = BrowserProfiles.create(seeded, "Two", "x", BrowserProfiles.DEFAULT_ENGINE, t0)
        assertEquals(BrowserProfileError.DEFAULT_ENGINE, (errLegacy as BrowserProfileOutcome.Err).error)
        val errPrimary = BrowserProfiles.create(seeded, "Two", "x", BrowserProfiles.PRIMARY_ENGINE, t0)
        assertEquals(BrowserProfileError.DEFAULT_ENGINE, (errPrimary as BrowserProfileOutcome.Err).error)
    }

    @Test
    fun createHasNoAppImposedCap() {
        var state = seeded
        repeat(30) { i ->
            val id = "extra-$i"
            val outcome = BrowserProfiles.create(
                state, "P$i", id, BrowserProfiles.engineNameFor(id), t0 + i,
            )
            state = (outcome as BrowserProfileOutcome.Ok).state
        }
        assertEquals(31, state.profiles.size)
    }

    @Test
    fun renameKeepsEngineAndRejectsClash() {
        val two = (BrowserProfiles.create(
            seeded, "Work", "id-2", "ce_id-2", t0,
        ) as BrowserProfileOutcome.Ok).state
        val renamed = (BrowserProfiles.rename(two, "id-1", "Home") as BrowserProfileOutcome.Ok).state
        assertEquals("Home", renamed.profiles[0].displayName)
        assertEquals(BrowserProfiles.PRIMARY_ENGINE, renamed.profiles[0].engineName)
        val clash = BrowserProfiles.rename(renamed, "id-2", "home")
        assertEquals(BrowserProfileError.DUPLICATE_NAME, (clash as BrowserProfileOutcome.Err).error)
    }

    @Test
    fun deleteRefusesLastAndDefaultEngine() {
        val last = BrowserProfiles.delete(seeded, "id-1")
        assertEquals(BrowserProfileError.LAST_PROFILE, (last as BrowserProfileOutcome.Err).error)
        val two = (BrowserProfiles.create(
            seeded, "Work", "id-2", "ce_id-2", t0,
        ) as BrowserProfileOutcome.Ok).state
        val defaultDel = BrowserProfiles.delete(two, "id-1")
        assertEquals(BrowserProfileError.DEFAULT_ENGINE, (defaultDel as BrowserProfileOutcome.Err).error)
    }

    @Test
    fun deleteExtraQueuesPendingAndReselects() {
        val two = (BrowserProfiles.create(
            seeded, "Work", "id-2", "ce_id-2", t0,
        ) as BrowserProfileOutcome.Ok).state
        val selectedExtra = (BrowserProfiles.select(two, "id-2", "https://a.example/") as BrowserProfileOutcome.Ok).state
        val deleted = (BrowserProfiles.delete(selectedExtra, "id-2") as BrowserProfileOutcome.Ok).state
        assertEquals("id-1", deleted.selectedId)
        assertEquals(listOf("ce_id-2"), deleted.pendingDeletes)
        assertEquals(1, deleted.profiles.size)
        val flushed = BrowserProfiles.clearPendingDelete(deleted, "ce_id-2")
        assertTrue(flushed.pendingDeletes.isEmpty())
    }

    @Test
    fun selectPersistsPreviousLastUrl() {
        val two = (BrowserProfiles.create(
            seeded, "Work", "id-2", "ce_id-2", t0,
        ) as BrowserProfileOutcome.Ok).state
        val switched = (BrowserProfiles.select(two, "id-2", "https://one.example/") as BrowserProfileOutcome.Ok).state
        assertEquals("id-2", switched.selectedId)
        assertEquals("https://one.example/", switched.profiles.first { it.id == "id-1" }.lastUrl)
    }

    @Test
    fun suggestedNameSkipsTaken() {
        val two = (BrowserProfiles.create(
            seeded, "Profile 2", "id-2", "ce_id-2", t0,
        ) as BrowserProfileOutcome.Ok).state
        assertEquals("Profile 3", BrowserProfiles.suggestedName(two))
    }
}
