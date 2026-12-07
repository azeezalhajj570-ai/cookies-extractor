# UI contract: in-app browser profiles

Not a network API. Surfaces the user can operate.

## Capability: supported

### Toolbar

- Control showing the selected profile's display name.
- Activating it opens the profile manager.

### Profile manager (dialog)

Actions:

| Action | Input | Result |
|--------|--------|--------|
| List | none | All profiles; selected marked |
| Select | profile id | Closes manager; WebView rebound; last URL of destination loaded |
| Create | display name | New empty profile in the list; error if name invalid |
| Rename | id + name | Name updates; session unchanged |
| Delete | id | Confirm; then delete or refuse with reason |
| Clear session | (existing overflow item) | Confirms; wipes only selected profile |

Errors are visible (dialog message or toast). No silent ignore.

### Extraction

Share FAB and debug cookie endpoints read the selected profile's cookies only.

## Capability: unsupported

- Full-screen or persistent message explaining that isolated profiles are unavailable.
- In-app WebView is not started against a shared session.
- In-app extract/share of WebView cookies is disabled.
- Overflow may still open Guide (asset) and, in debug builds, Chrome mode.
