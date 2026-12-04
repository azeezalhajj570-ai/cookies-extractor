# Feature Specification: Dynamic Browser Profiles

**Feature Branch**: `001-browser-profiles`

**Created**: 2026-12-04

**Status**: Specified

**Input**: User description: "Transform the existing single-session in-app browser into a dynamic, website-agnostic multi-profile browser with unlimited create/rename/delete/switch, independent persistent sessions, per-profile cookie extract/export, and fail-closed behavior when isolated profiles are unavailable."

## Clarifications

### Session 2026-12-04

- Q: What happens when isolated profiles are unavailable on the device? → A: Fail closed. Show a dedicated unsupported message; do not start a shared in-app session. Experimental Chrome mode remains a separate, labeled path when that build includes it.
- Q: How is the existing single session preserved after upgrade? → A: The first user-visible profile is the existing default engine session so current cookies survive. That engine default cannot be deleted. Additional profiles use distinct engine identities and can be deleted.
- Q: Which settings are per-profile versus app-global? → A: Per-profile: cookies, local storage, cache, authentication state, last loaded URL, and held OAuth capture. App-global: bookmarks, extra domains, share template, cookie format toggle, desktop-site toggle, session monitor, debug channel.
- Q: Is there a maximum number of profiles? → A: No app-imposed maximum. The device may still refuse additional profiles for storage or platform reasons; that failure is shown, not hidden.
- Q: Must profile management mention any particular website? → A: No. The feature is website-agnostic.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Isolated browsing and cookie extraction (Priority: P1)

A person opens the app, sees a current profile, logs into a site in the in-app browser, and extracts cookies. Those cookies belong only to that profile. After restarting the app they return to the same profile and the same session.

**Why this priority**: Without a bound, persistent, isolated session, no other profile action is trustworthy.

**Independent Test**: On a device that supports isolated profiles, log in under the initial profile, extract cookies, force-stop the app, reopen, confirm the session and extraction still reflect that login.

**Acceptance Scenarios**:

1. **Given** isolated profiles are supported and the app is freshly upgraded, **When** the user opens the in-app browser, **Then** they have one profile (the previous single session) already selected and can navigate and extract cookies as before.
2. **Given** a logged-in session in the selected profile, **When** the user extracts or shares cookies, **Then** the payload contains only that profile's cookies for the requested URLs.
3. **Given** a selected profile with a session, **When** the user force-stops and relaunches the app, **Then** the same profile is selected and the site still treats them as signed in.

---

### User Story 2 - Create and switch profiles (Priority: P1)

A person creates a new profile, switches to it, and browses as a different identity. The previous profile's session is unchanged. They can switch back.

**Why this priority**: Dynamic creation and switching is the core product change.

**Independent Test**: Create a second profile, log into a site there with different credentials (or remain logged out), switch back, confirm the first profile's cookies and page session are unchanged.

**Acceptance Scenarios**:

1. **Given** at least one existing profile, **When** the user creates a profile with a non-blank unique name, **Then** the new profile appears in the list with an empty session and no app-imposed count limit.
2. **Given** two profiles A (signed in) and B (empty), **When** the user switches from A to B, **Then** B's WebView has no A's cookies or local storage, and A's session remains when they switch back.
3. **Given** a profile switch, **When** the previous WebView is replaced, **Then** no navigation or cookie read occurs on a WebView that is not already assigned to the destination profile.

---

### User Story 3 - Rename, clear, and delete profiles (Priority: P2)

A person renames a profile, clears only that profile's session, and deletes a profile they no longer need. Other profiles are unaffected. They cannot delete the undeletable default engine profile or leave the app with zero profiles.

**Why this priority**: Lifecycle management is required for real use but depends on create/switch working.

**Independent Test**: With two profiles, clear one and confirm the other still has cookies; delete the extra profile and confirm the remaining profile still works; attempt to delete the last remaining / default engine-backed profile and confirm refusal.

**Acceptance Scenarios**:

1. **Given** a profile with a unique name, **When** the user renames it to another unique non-blank name, **Then** the new name is shown after restart and the session is unchanged.
2. **Given** profiles A and B with independent sessions, **When** the user clears A, **Then** A's cookies and site storage are gone and B is unchanged.
3. **Given** an extra (non-default-engine) profile that is not currently displayed, or after the current WebView is torn down, **When** the user deletes it, **Then** it disappears from the list and its session data is not usable afterward.
4. **Given** the default engine-backed profile or the last remaining profile, **When** the user attempts deletion, **Then** the app refuses with an explanation and does not wipe other profiles.

---

### User Story 4 - Unsupported devices fail closed (Priority: P1)

A person on a device whose WebView provider cannot isolate profiles opens the app. They see a clear explanation. The in-app browser does not start a shared cookie jar. They are not silently given a single shared session labeled as profiles.

**Why this priority**: Silent fallback would violate isolation and the constitution.

**Independent Test**: Simulate unsupported capability; confirm the blocking message, that no shared in-app session is used for extraction, and that Chrome mode (if the build includes it) is still reachable as a distinct feature.

**Acceptance Scenarios**:

1. **Given** isolated profiles are not supported, **When** the user opens the main screen, **Then** they see a persistent unsupported message and cannot navigate an in-app WebView against a shared session.
2. **Given** that state, **When** they try to extract in-app cookies, **Then** the app does not read a shared cookie jar as if profiles existed.
3. **Given** a debug build that includes Chrome mode, **When** isolated profiles are unsupported, **Then** Chrome mode remains available as itself, not as a hidden fallback for in-app profiles.

---

### Edge Cases

- Blank, whitespace-only, or duplicate (case-insensitive) display names are rejected with a visible error; the list is unchanged.
- Creating a profile when the platform refuses additional engine profiles shows the failure; existing profiles keep working.
- Switching away from a profile with a held OAuth capture keeps that capture with the profile; it is not shown under the destination profile.
- `window.open` / new-window requests in the in-app browser attach to the same selected profile, never to a shared default session.
- Process death during a switch leaves metadata consistent: one selected profile, no half-deleted records.
- Clearing a profile does not clear bookmarks, extra domains, or the share template.
- Deleting the currently selected extra profile switches to another remaining profile after the WebView is destroyed.
- Rapid create/switch/delete does not leave a live WebView bound to a deleted engine profile.
- Experimental Chrome mode continues to read Chrome's own profile, not in-app profiles.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: Users MUST be able to create profiles dynamically with a display name they choose, with no app-imposed maximum count.
- **FR-002**: Users MUST be able to rename a profile to a unique non-blank display name without resetting its session.
- **FR-003**: Users MUST be able to delete a profile that is not the undeletable default engine profile and not the last remaining profile.
- **FR-004**: Users MUST be able to switch the in-app browser to any stored profile.
- **FR-005**: Each profile MUST persist an independent session (cookies, local storage, cache, authentication state) across app restarts.
- **FR-006**: Cookie extraction and export (flat, structured, and debug-channel cookie reads) MUST use only the selected profile's cookie manager.
- **FR-007**: Clear-session MUST wipe only the selected profile's cookies and WebView storage.
- **FR-008**: Profile metadata (id, display name, engine identity, selection, last URL) MUST persist across restarts.
- **FR-009**: The app MUST check isolated-profile support at runtime before using profile APIs.
- **FR-010**: When support is missing, the app MUST show a clear unsupported message and MUST NOT silently use a shared session.
- **FR-011**: A WebView MUST be assigned its profile before navigation or session access; switching MUST follow destroy-then-recreate rules.
- **FR-012**: Profile deletion MUST occur only after WebViews using that profile are destroyed, and MUST NOT attempt to delete the platform default engine profile.
- **FR-013**: The feature MUST be website-agnostic (no site-specific profile logic).
- **FR-014**: Existing app features listed as app-global MUST keep working unchanged in scope.
- **FR-015**: Upgrade MUST map the pre-existing in-app session to the first user-visible profile.

### Key Entities

- **Browser profile**: A named, persistent browsing identity. Attributes: stable id, display name, engine identity, selected flag (exactly one selected), last URL, created time.
- **Engine session**: Platform-owned store of cookies, site storage, and cache keyed by engine identity.
- **Capability gate**: Runtime fact: isolated profiles supported or not.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: On a supported device, a user can create a new profile and complete a distinct login in under two minutes without affecting the previous profile's cookies.
- **SC-002**: After force-stop and relaunch, the previously selected profile is restored and a previously stored session cookie for a test site is still present.
- **SC-003**: Extracting cookies from profile A never includes cookies that exist only in profile B (verified with two test origins).
- **SC-004**: Clearing profile A leaves profile B's cookie count unchanged.
- **SC-005**: 100% of unsupported-capability launches show the blocking message and perform zero shared-session in-app extractions.
- **SC-006**: Users can create more profiles than any documented product cap (there is none); creation stops only on a visible platform/storage failure.
- **SC-007**: Existing non-profile flows (bookmarks, share template, Chrome mode in debug) remain usable after the change.

## Assumptions

- The typical user runs a current Android System WebView / Chrome WebView that supports isolated profiles and multi-process WebView.
- One in-app WebView is visible at a time.
- Profile display names are local-only and not synced.
- The experimental Chrome mode stays out of in-app profile isolation.
- Automated JVM tests cover metadata and manager-selection logic; full engine isolation is validated where a WebView provider is available.

## Out of Scope

- Cloud backup or export of entire engine profiles
- Concurrent visible WebViews for multiple profiles
- Per-profile bookmarks or extra-domain lists
- Changing Chrome mode to use in-app profiles
- Site-specific profile packs or recommended names
