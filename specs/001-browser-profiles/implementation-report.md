# Implementation and validation report

**Feature**: Dynamic browser profiles (`specs/001-browser-profiles`)
**Date**: 2026-12-04
**Branch**: `001-browser-profiles`

## Spec Kit sequence

| Step | Artifact | Status |
|------|----------|--------|
| Constitution | `.specify/memory/constitution.md` v1.0.0 | Done |
| Specify | `specs/001-browser-profiles/spec.md` | Done |
| Clarify | Spec clarifications session 2026-12-04 | Done (PM defaults) |
| Plan | `plan.md`, `research.md`, `data-model.md`, `architecture.md`, contracts | Done |
| Tasks | `tasks.md` T001–T026 | Done |
| Analyze | See below | Pass with notes |
| Implement | App code + tests + PRD/README/guide | Done |

## Analysis notes (pre-implement)

- Constitution isolation and fail-closed gates are reflected in FR-009–FR-012 and tasks T007, T011, T018, T021.
- `ProfileStore.deleteProfile` can throw if the profile is still loaded in-process. Mitigation: `pendingDeletes` + retry on cold start.
- HTTP cache has no per-profile `clear()`; clear-session uses profile cookie manager, profile `WebStorage`, and `WebView.clearCache` on the bound view.
- No requirement left without a task. Chrome/ADB packages intentionally have no tasks.

## What shipped

- `androidx.webkit:webkit:1.14.0`
- Profile metadata state machine, persistence, runtime MULTI_PROFILE gate
- WebView created in code, `setProfile` before configure/load, recreate on switch
- Extract, structured extra-domains, debug cookies, and clear-session use `Profile.getCookieManager()` / `getWebStorage()`
- Fail-closed unsupported panel
- No website-specific profile logic
- First profile maps to engine `Default` (undeletable); extras are `ce_<uuid>`

## Automated tests

Command (release unit tests; debug variant needs unpublished `libadb`):

```bash
./gradlew testReleaseUnitTest --no-build-cache
```

Result: **BUILD SUCCESSFUL** (2026-12-04).

New suites:

- `BrowserProfilesTest` — 11 tests, 0 failures (seed, unlimited create, uniqueness, Default/last delete refusal, pending deletes, lastUrl)
- `BrowserProfileCookiesTest` — 4 tests, 0 failures (injected jars do not leak across profiles)

Existing suites in the same run reported 0 failures (CookieCollector, RedirectCapture, GuideAsset, Chrome/CDP/ADB unit tests, etc.).

## Device validation (not run here)

No WebView-capable emulator/device was attached in this environment. Follow `quickstart.md` on a phone with current Android System WebView for:

- two-profile login isolation
- restart persistence
- Default-profile delete refusal
- unsupported-provider message

## Residual risks

- Engine delete of a `ce_*` profile may wait until the next process start if `getProfile` loaded it this process.
- `WebView.clearCache` is not a documented per-profile API; cookies and DOM storage are.
