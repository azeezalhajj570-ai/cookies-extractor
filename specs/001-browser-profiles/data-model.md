# Data Model: Browser Profiles

## BrowserProfile

A user-visible browsing identity.

| Field | Type | Rules |
|-------|------|--------|
| id | string | UUID, immutable, unique |
| displayName | string | Trimmed; non-blank; unique case-insensitively among profiles |
| engineName | string | `"Default"` for the seeded upgrade profile; otherwise `ce_<uuid>` matching `[a-zA-Z0-9._-]+` |
| lastUrl | string? | Last loadable http(s) or asset URL for restore; null → app default URL |
| createdAt | long | Epoch millis |

## BrowserProfileState

Persisted document.

| Field | Type | Rules |
|-------|------|--------|
| selectedId | string | MUST equal one `profiles[].id` |
| profiles | list | Length ≥ 1 after seed; no duplicate ids or engine names |
| pendingDeletes | list of engine names | `ce_*` names to delete from the engine store on the next process start |

## State transitions

```text
(uninitialized) --seed--> one Default-backed profile selected
selected --create--> new ce_* profile (not auto-selected unless specified)
selected --select(id)--> that id selected; previous lastUrl saved
profile --rename--> displayName changes; engineName unchanged
extra profile --delete--> removed from list; engine profile deleted
Default-backed or last remaining --delete--> refused
selected extra --delete--> destroy WebView, delete engine, select another remaining
```

## Validation

- Reject blank / whitespace names.
- Reject duplicate display names (trim + case-insensitive).
- Reject deleting when `profiles.size == 1`.
- Reject deleting when `engineName == "Default"`.
- Creating never uses engine name `"Default"`.

## Persistence

JSON in SharedPreferences (`browser_profiles` / `state_json`), same resilience pattern as bookmarks: skip malformed entries; if the document is unusable, re-seed without wiping the engine Default session.

## Non-entities (out of this model)

Bookmarks, extra URLs, share template, monitor config remain their existing stores.
