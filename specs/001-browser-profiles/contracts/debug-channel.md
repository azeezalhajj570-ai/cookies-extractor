# Contract: debug channel vs profiles

Existing debug HTTP cookie and clear commands keep their paths and JSON shapes.

When MULTI_PROFILE is supported:

- `Cookies` (flat and structured) MUST read `Profile.getCookieManager()` for the selected profile.
- `Clear` MUST clear only that profile's cookie manager and web storage.

When MULTI_PROFILE is not supported:

- Those commands MUST NOT read or clear `CookieManager.getInstance()` as a hidden shared session.
- They return an error outcome that names the unsupported capability.

No new endpoints are required for MVP. Profile CRUD is UI-first.
