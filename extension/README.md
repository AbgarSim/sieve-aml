# Sieve browser extension

Select a name on any page and screen it against the sanctions lists Sieve collects every night.

- **Right-click** a selection: *Screen “…” with Sieve*
- **Alt+Shift+S**: screen the selection on the current page
- **Address bar**: type `sieve`, a space and a name
- **Toolbar button** (Alt+Shift+A): a search box and your recent names

Results open in a small window beside the page (or in a tab, set in the popup), on the Sieve search page. The
screening runs in that page, in your browser: the extension sends names nowhere else, and keeps recent names on
this device only. A self-hosted Sieve dashboard can be set as the site in the popup's settings.

Permissions: `contextMenus` (the right-click item), `storage` (settings and recent names), `activeTab` and
`scripting` (to read the selection when you press Alt+Shift+S, on that tab only).

## Install

Until it is in the browser stores, load it unpacked (Chrome, Edge, Brave and other Chromium browsers):

1. Download `sieve-extension.zip` from https://sieveaml.org/sieve-extension.zip and unzip it, or use this folder of a clone.
2. Open `chrome://extensions`, turn on **Developer mode**, click **Load unpacked** and pick the folder.

The nightly Dashboard workflow zips this folder into the site as `sieve-extension.zip`.
