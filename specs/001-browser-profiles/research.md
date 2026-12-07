# Research: Dynamic Browser Profiles

## Decision: AndroidX WebKit Multi-Profile as the only isolation mechanism

**Decision**: Use `androidx.webkit` Multi-Profile (`ProfileStore`, `Profile`, `WebViewCompat.setProfile`) when `WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)` is true. Do not implement a homemade cookie-jar partition.

**Rationale**: Engine-level isolation is the only way cookies, localStorage, cache, and auth state stay separate. The constitution forbids silent shared-session fallbacks.

**Alternatives considered**:
- Multiple WebView processes without Profile API — still share `CookieManager.getInstance()`.
- Manual cookie copy between stores — incomplete (HttpOnly, partitioned cookies, cache, DOM storage).
- Always use a single session — contradicts the feature.

## Decision: Fail closed when MULTI_PROFILE is false

**Decision**: If the feature flag is false (missing WebView version, or multi-process not enabled), show an unsupported screen and do not bind a shared WebView for extraction.

**Rationale**: `MULTI_PROFILE` internally requires `MULTI_PROCESS` and `WebViewCompat.isMultiProcessEnabled()`. Silent fallback would mix sessions while appearing to offer profiles.

**Alternatives considered**:
- Offer the old single WebView with a warning — rejected (shared session, constitution II).
- Hide extraction only — still stores mixed sessions.

## Decision: First user profile maps to engine name `Default`

**Decision**: Seed one metadata record whose `engineName` is `Profile.DEFAULT_PROFILE_NAME` (`"Default"`). Additional profiles use `ce_<uuid>`. Never call `deleteProfile("Default")`.

**Rationale**: Existing installs already keep cookies in the default engine profile. `ProfileStore.deleteProfile` throws if asked to delete Default. Upgrade continuity (FR-015) requires this mapping.

**Alternatives considered**:
- Create only `ce_*` profiles and abandon existing cookies — breaks upgrades.
- Copy cookies into a new profile — `getCookie` cannot reconstruct the full jar.

## Decision: Recreate the WebView on every switch

**Decision**: `WebViewCompat.setProfile` must run before navigation, `getProfile`, and `evaluateJavascript`, and cannot be called twice on one instance. Switching destroys the current WebView and creates a new one in the host, then sets the profile, then configures settings, then loads the stored URL.

**Rationale**: Platform contract. Popup WebViews from `onCreateWindow` also receive `setProfile` with the selected engine name before they load.

**Alternatives considered**: Keep one WebView and hope to swap profiles — throws `IllegalStateException`.

## Decision: Per-profile CookieManager and WebStorage only

**Decision**: Extraction, debug `/cookies`, and clear-session use `Profile.getCookieManager()` and `Profile.getWebStorage()`. Never `CookieManager.getInstance()` or `WebStorage.getInstance()` while MULTI_PROFILE is supported.

**Rationale**: Global APIs are the default profile (or all data). Using them would mix or wipe every profile.

**Alternatives considered**: Keep global APIs for the Default-backed profile only — easy to misuse on extra profiles.

## Decision: App-global vs per-profile settings

**Decision**: As clarified in the spec: session material is per-profile; bookmarks, extra domains, share template, format/UA toggles, monitor, and debug channel stay app-global.

**Rationale**: Minimal change (constitution IV). Users asked for session isolation, not a full browser account system.

## Decision: Library version

**Decision**: Depend on `androidx.webkit:webkit:1.14.0` (MULTI_PROFILE added in 1.9.0). Keep existing AndroidX AppCompat/Material.

**Rationale**: Stable API surface; no need for experimental prefetch APIs.

## Technical risks

| Risk | Mitigation |
|------|------------|
| `deleteProfile` throws if the profile is still loaded via `getOrCreateProfile` or a live WebView | Destroy WebView first; avoid holding Profile instances across delete; call `deleteProfile` only for `ce_*` names |
| `setProfile` after any navigation | Factory method that always sets profile immediately after `WebView(context)` |
| HTTP cache not isolated if `HTTP_CACHE_MANAGER` missing | Use `Profile.getWebStorage` + cookie manager always; HttpCache only when the feature flag is true |
| Unit tests cannot load real WebView | Pure JVM store + a `CookieJar` interface; instrumented tests documented as device-gated |
| Popup WebView leaks until process death (existing residual) | Assign the same profile; still destroy after URL handoff as today |
