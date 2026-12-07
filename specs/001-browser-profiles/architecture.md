# Architecture: Dynamic Browser Profiles

## Current system

`MainActivity` hosts a single layout `WebView`, configures JS/DOM storage, and uses `CookieManager.getInstance()` for extract, structured extra-domain collection, debug `/cookies`, and `removeAllCookies`. `WebStorage.getInstance().deleteAllData()` wipes storage globally. Session reset, OAuth capture, bookmarks, and Chrome mode (`BrowserSessionActivity`) are unchanged concerns except where they touch the cookie jar.

## Target system

```text
MainActivity
  ├─ BrowserProfileGate          runtime MULTI_PROFILE check
  ├─ BrowserProfilesRepository   persist metadata
  ├─ BrowserProfiles             pure state transitions
  ├─ webview_host (FrameLayout)
  │    └─ WebView (recreated on switch)
  │         WebViewCompat.setProfile(engineName) BEFORE load
  └─ selected Profile
       ├─ getCookieManager()     extract / debug / clear
       ├─ getWebStorage()        clear
       └─ getHttpCache()         clear if feature present
```

Chrome mode stays on `browser/` and ADB/CDP. It does not use in-app profiles.

## Lifecycle

1. `onCreate`: gate. Unsupported → bind message view, skip WebView factory.
2. Supported: `ensureSeeded()`, inflate WebView into host, `setProfile`, configure, restore URL.
3. Switch: save `lastUrl` + capture aside (capture is activity state; discard UI capture when leaving a profile; restore none on the destination unless we later persist it — MVP drops capture on switch, which matches "capture belongs to session" as not shown on the other profile).
4. Delete extra: if selected, switch away first (destroy WebView), then `ProfileStore.deleteProfile(engineName)`, then remove metadata.
5. `onDestroy`: destroy WebView as today.

## Cookie path

Replace every `CookieManager.getInstance()` in `MainActivity` with `currentCookieManager()` that returns the selected `Profile.getCookieManager()` after the gate. Tests inject a fake manager.

## Files

| File | Role |
|------|------|
| `app/src/main/java/com/cookiesextractor/app/BrowserProfile.kt` | Data class |
| `app/src/main/java/com/cookiesextractor/app/BrowserProfiles.kt` | Pure store logic |
| `app/src/main/java/com/cookiesextractor/app/BrowserProfilesRepository.kt` | SharedPreferences |
| `app/src/main/java/com/cookiesextractor/app/BrowserProfileGate.kt` | Feature flag |
| `MainActivity.kt` | Bind UI, recreate WebView, extract/clear |
| `activity_main.xml` | `webview_host` + unsupported panel |
| `app/build.gradle.kts` | `androidx.webkit` |
| tests | `BrowserProfilesTest.kt`, `BrowserProfileCookiesTest.kt` |
