# Implementation Plan: Dynamic Browser Profiles

**Branch**: `001-browser-profiles` | **Date**: 2026-12-04 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-browser-profiles/spec.md`

## Summary

Replace the single global WebView cookie jar with AndroidX WebKit Multi-Profile. Users create unlimited named profiles, switch by recreating the WebView with `WebViewCompat.setProfile` before any navigation, extract/clear via `Profile.getCookieManager()` / `getWebStorage()`, and see a fail-closed unsupported UI when `WebViewFeature.MULTI_PROFILE` is false. Upgrade maps the existing session to the undeletable `Default` engine profile.

## Technical Context

**Language/Version**: Kotlin 2.2.0, JVM 21, AGP 8.10.0

**Primary Dependencies**: AndroidX WebKit 1.14.0 (`ProfileStore`, `Profile`, `WebViewCompat`, `WebViewFeature`); existing AppCompat, Material

**Storage**: SharedPreferences JSON for profile metadata; WebView engine profiles for session data

**Testing**: JUnit 4 unit tests (`./gradlew test`); device checks in quickstart.md

**Target Platform**: Android minSdk 24, compile/target 36; requires WebView provider with MULTI_PROFILE + multi-process

**Project Type**: Mobile application (single Android module `app/`)

**Performance Goals**: Profile switch (destroy + create WebView) completes on the UI thread without extra navigation before `setProfile`; metadata load < 50ms

**Constraints**: No silent shared-session fallback; no `CookieManager.getInstance()` / `WebStorage.getInstance()` for profile operations when supported; `setProfile` once per WebView instance before load; never delete engine `"Default"`; no app-imposed profile cap

**Scale/Scope**: One visible WebView; unbounded profile list; existing MainActivity features retained

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Status |
|-----------|--------|
| I. Session Isolation | Pass — Profile-scoped cookie/storage APIs only |
| II. Explicit Capability Gates | Pass — fail closed UI |
| III. Evidence Before Done | Pass — JVM tests + quickstart device evidence |
| IV. Minimal Change / website-agnostic | Pass — MainActivity + small types; Chrome mode untouched |
| V. Security of extracted sessions | Pass — no new logging of cookies |
| VI. Simplicity | Pass — one WebView, recreate on switch |

Post-design re-check: Pass. No new modules, no cloud, no per-profile bookmarks.

## Project Structure

### Documentation (this feature)

```text
specs/001-browser-profiles/
├── plan.md
├── research.md
├── data-model.md
├── architecture.md
├── quickstart.md
├── contracts/
│   ├── profile-ui.md
│   └── debug-channel.md
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
app/src/main/java/com/cookiesextractor/app/
├── BrowserProfile.kt
├── BrowserProfiles.kt
├── BrowserProfilesRepository.kt
├── BrowserProfileGate.kt
├── MainActivity.kt
└── ... existing files unchanged unless they use CookieManager in the in-app path

app/src/main/res/layout/activity_main.xml
app/src/main/res/values/strings.xml
app/build.gradle.kts

app/src/test/java/com/cookiesextractor/app/
├── BrowserProfilesTest.kt
└── BrowserProfileCookiesTest.kt
```

**Structure Decision**: Stay in the existing single Android application module. New types live next to `BookmarksRepository`. Chrome/ADB packages are not used for in-app profiles.

## Complexity Tracking

No constitution violations requiring justification.

## Phase 0 / Phase 1 outputs

- [research.md](./research.md) — API constraints and decisions
- [data-model.md](./data-model.md) — metadata schema
- [architecture.md](./architecture.md) — component diagram
- [contracts/](./contracts/) — UI and debug-channel contracts
- [quickstart.md](./quickstart.md) — validation

## Implementation notes (for tasks)

1. Add `androidx.webkit:webkit:1.14.0`.
2. Pure `BrowserProfiles` state machine first (TDD).
3. Gate + repository.
4. WebView factory + MainActivity wiring.
5. Manager UI.
6. Point extract/clear/debug at profile managers.
7. Unsupported panel.
8. Docs: PRD, README, in-app guide if it describes a single session.
