# Tasks: Dynamic Browser Profiles

**Input**: Design documents from `/specs/001-browser-profiles/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/

**Tests**: Included (constitution: evidence before done; user requested automated tests).

**Organization**: Tasks grouped by user story.

## Format: `[ID] [P?] [Story] Description`

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Dependencies and layout hooks

- [x] T001 Add `androidx.webkit:webkit:1.14.0` in `app/build.gradle.kts`
- [x] T002 Replace the layout WebView with `webview_host` FrameLayout and an unsupported-message view in `app/src/main/res/layout/activity_main.xml`
- [x] T003 [P] Add profile UI strings in `app/src/main/res/values/strings.xml`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Pure model, persistence, capability gate

**⚠️ CRITICAL**: No user story work until this phase is complete

- [x] T004 [P] Add failing tests for seed/parse/create/rename/delete/select/lastUrl in `app/src/test/java/com/cookiesextractor/app/BrowserProfilesTest.kt`
- [x] T005 Implement `BrowserProfile` and `BrowserProfiles` state machine in `app/src/main/java/com/cookiesextractor/app/BrowserProfile.kt` and `app/src/main/java/com/cookiesextractor/app/BrowserProfiles.kt`
- [x] T006 Implement SharedPreferences persistence in `app/src/main/java/com/cookiesextractor/app/BrowserProfilesRepository.kt`
- [x] T007 Implement runtime MULTI_PROFILE check in `app/src/main/java/com/cookiesextractor/app/BrowserProfileGate.kt`

**Checkpoint**: `./gradlew test` covers metadata transitions

---

## Phase 3: User Story 1 - Isolated browsing and cookie extraction (Priority: P1) 🎯 MVP

**Goal**: Supported devices bind the seeded Default-backed profile, persist it, extract via that profile's cookie manager

**Independent Test**: Seeded state + cookie reader unit tests; on device, upgrade session still extracts

### Tests for User Story 1

- [x] T008 [P] [US1] Add failing cookie-reader tests in `app/src/test/java/com/cookiesextractor/app/BrowserProfileCookiesTest.kt`

### Implementation for User Story 1

- [x] T009 [US1] Implement `ProfileCookieReader` in `app/src/main/java/com/cookiesextractor/app/ProfileCookieReader.kt`
- [x] T010 [US1] Add WebView factory that calls `WebViewCompat.setProfile` before configuration in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`
- [x] T011 [US1] Route extract, structured extra-domain collection, and debug cookie reads through the selected profile cookie manager in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`

**Checkpoint**: Single-profile extraction no longer uses the global singleton when MULTI_PROFILE is on

---

## Phase 4: User Story 2 - Create and switch profiles (Priority: P1)

**Goal**: Unlimited create + switch by recreating the WebView

**Independent Test**: State machine create/select tests; UI can add a profile and switch

- [x] T012 [P] [US2] Extend `BrowserProfilesTest.kt` for unlimited sequential creates and uniqueness errors
- [x] T013 [US2] Implement profile manager dialog (list, create, select) in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`
- [x] T014 [US2] Recreate WebView on select, save/restore lastUrl, assign the same engine profile on popup WebViews in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`
- [x] T015 [US2] Show selected display name control in `app/src/main/res/layout/activity_main.xml` and `MainActivity.kt`

**Checkpoint**: Two profiles can be selected independently in the UI layer

---

## Phase 5: User Story 3 - Rename, clear, and delete (Priority: P2)

**Goal**: Rename without session reset; clear only selected; delete extra profiles safely

- [x] T016 [P] [US3] Tests for refuse-last, refuse-Default, rename uniqueness in `app/src/test/java/com/cookiesextractor/app/BrowserProfilesTest.kt`
- [x] T017 [US3] Wire rename/delete with confirmations in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`
- [x] T018 [US3] Clear session using profile `CookieManager` and `WebStorage` only in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`
- [x] T019 [US3] Destroy WebView before `ProfileStore.deleteProfile` for `ce_*` engines in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`

**Checkpoint**: Default-backed profile cannot be deleted; extras can

---

## Phase 6: User Story 4 - Unsupported fail-closed (Priority: P1)

**Goal**: No shared in-app session when MULTI_PROFILE is false

- [x] T020 [P] [US4] Tests that debug/extract helpers do not assume a global jar when unsupported in `app/src/test/java/com/cookiesextractor/app/BrowserProfileCookiesTest.kt`
- [x] T021 [US4] Show unsupported panel, skip WebView factory, disable in-app extract/clear in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`
- [x] T022 [US4] Keep Chrome mode overflow entry available on debug builds in `app/src/main/java/com/cookiesextractor/app/MainActivity.kt`

**Checkpoint**: Unsupported path never calls profile APIs or shared extract

---

## Phase 7: Polish & Cross-Cutting Concerns

- [x] T023 [P] Document profiles in `app/src/main/assets/guide.html` and keep `GuideAssetTest` passing
- [x] T024 [P] Update `PRD.md` and `README.md` for website-agnostic profiles
- [x] T025 Run `./gradlew test` and record evidence in `specs/001-browser-profiles/implementation-report.md`
- [x] T026 Open pull request with spec summary and test evidence

---

## Dependencies & Execution Order

- Setup (T001–T003) → Foundational (T004–T007) → US1 (T008–T011) → US2 (T012–T015) → US3 (T016–T019) → US4 (T020–T022) → Polish
- US4 UI can be sketched in parallel with US2 after T007, but MainActivity wiring is sequential (same file)
- T004, T008, T012, T016, T020 are parallelizable test files once T005 exists
- Chrome/ADB packages have no tasks (out of scope)

### Parallel opportunities

- T003 strings || T001 dependency
- T004 tests then T005 implementation (TDD)
- T023 guide || T024 PRD/README after UI strings exist

### MVP

T001–T011: one isolated profile, correct cookie manager, upgrade-safe Default mapping

---

## Notes

- Do not use `CookieManager.getInstance()` in MainActivity profile operations when supported
- Do not delete engine name `Default`
- Do not special-case websites in profile code
- Mark tasks `[x]` only with test or documented device evidence
