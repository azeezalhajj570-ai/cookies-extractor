<!--
Sync Impact Report
- Version change: (none) → 1.0.0
- Modified principles: initial ratification from template placeholders
- Added sections: Core Principles I–VI; Session Isolation & Capability Gates;
  Development Workflow & Quality Gates; Governance
- Removed sections: template placeholders
- Templates requiring updates: ✅ none (templates already consume constitution at runtime)
- Follow-up TODOs: none
-->

# Cookies Extractor Constitution

## Core Principles

### I. Session Isolation (NON-NEGOTIABLE)
Each user-created browser profile MUST own an independent browsing session:
cookies, local storage, HTTP cache, and authentication state MUST NOT leak
across profiles. Profile-specific cookie and storage operations MUST use that
profile's own managers. Shared global cookie or storage APIs MUST NOT be used
for profile-specific reads, writes, extracts, or clears. Clearing or deleting
one profile MUST leave every other profile's session intact.

### II. Explicit Capability Gates (NON-NEGOTIABLE)
Runtime support for isolated profiles MUST be checked before any profile API
is used. If isolated profiles are unavailable, the app MUST fail closed: it
MUST show a clear unsupported-device message and MUST NOT silently fall back
to a shared session. Existing Chrome-mode extraction (when present) remains a
separate, explicitly labeled path and MUST NOT be presented as a substitute
for in-app profile isolation.

### III. Evidence Before "Done" (NON-NEGOTIABLE)
Work is complete only with evidence: automated tests for logic that can run
without a device, and documented validation for behavior that requires a
WebView provider. Tests for new behavior MUST fail before the implementation
that makes them pass. Do not mark tasks complete without that evidence.

### IV. Minimal Change and Backward Compatibility
Prefer the smallest change that satisfies the specification. Do not refactor
unrelated code. Existing extraction, sharing, bookmarks, OAuth capture, debug
channel, and experimental Chrome mode MUST keep working. Upgrading users MUST
keep their existing in-app session as the first profile when isolation is
supported. Features stay website-agnostic: do not special-case a particular
site in profile management.

### V. Security of Extracted Sessions
Session cookies and captured tokens are credentials. Never log them. Never
include them in toasts, screenshots meant for debugging, or crash reports.
Share and debug-channel egress remain user-initiated or token-gated as they
are today. Profile metadata (display names and identifiers) may persist;
session material stays inside the WebView profile store.

### VI. Simplicity
YAGNI: no artificial profile cap, no cloud sync, no account system, no
cross-device profile export. One in-app WebView is bound to the selected
profile at a time. Switch by replacing that WebView according to platform
lifecycle rules rather than multiplexing live WebViews.

## Session Isolation & Capability Gates

- Assign a profile to a WebView before navigation or session access.
- Recreate the WebView when switching profiles; do not call profile
  assignment twice on the same instance.
- Destroy WebViews that still reference a profile before deleting that
  profile. Never delete the platform default engine profile.
- Persist profile metadata (identity, display name, selection) across
  process death and app restarts.
- There is no maximum profile count imposed by this app.

## Development Workflow & Quality Gates

1. Spec Kit sequence: constitution → specify → clarify → plan → tasks →
   analyze → implement.
2. Spec Kit artifacts under `.specify/` and `specs/` are the source of truth.
3. TDD for JVM-testable profile metadata and isolation-selection logic.
4. `./gradlew test` MUST pass before a pull request.
5. Avoid unrelated refactors. Branch from `main`; do not commit secrets.

## Governance

This constitution supersedes informal practice. Amendments require a version
bump (MAJOR for incompatible principle changes, MINOR for new principles,
PATCH for wording), an updated Last Amended date, and a Sync Impact Report.
Pull requests that touch browser sessions MUST demonstrate isolation and
capability-gate compliance.

**Version**: 1.0.0 | **Ratified**: 2026-12-04 | **Last Amended**: 2026-12-04
