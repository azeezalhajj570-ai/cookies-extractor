# Quickstart: validating browser profiles

## JVM (required on every change)

```bash
./gradlew test
```

Expect new tests in `BrowserProfilesTest` (create/rename/delete/select/seed) and cookie-source tests proving extraction is wired to a profile-supplied cookie manager, not a global singleton.

## Device (supported WebView)

1. Install debug APK. Confirm one profile (existing session if upgrading).
2. Log into a test origin; share cookies; note a cookie name.
3. Create "Profile 2"; confirm the test origin is logged out.
4. Log into the same origin as a different user (or stay logged out).
5. Switch back; confirm original cookie still extracts.
6. Clear Profile 2; confirm Profile 1 cookies remain.
7. Rename Profile 2; force-stop; relaunch; name and selection persist.
8. Delete Profile 2; confirm Profile 1 remains.
9. Attempt to delete the Default-backed profile; confirm refusal.

## Device (unsupported)

Force by using a WebView provider without MULTI_PROFILE, or a test double that reports false:

1. Launch app.
2. Confirm unsupported message.
3. Confirm in-app share does not dump a shared cookie jar.
4. Debug build: Chrome mode still opens from overflow.

## Popup check

On a page that opens a new window, confirm the opened URL loads in the same selected profile (same cookies).
