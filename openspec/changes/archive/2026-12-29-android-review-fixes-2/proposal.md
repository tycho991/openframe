# Proposal

## Why

A review of the whole codebase at release 0.22.0 found eight errors in `:android`. All were found by reading the code; none
is covered by a test.

1. **Requested pairing code:** a code that a browser asks for stays up for 5 minutes only if the hint was closed. A hint
   that a tap opened just before keeps its 8-second timer and takes the code away with it.
2. **Pause in the hint:** pressing "Pause" also counts as a tap on the photo, so it closes the hint, including a pairing
   code that a browser asked for.
3. **Android's language:** with the frame's language on `auto`, a change of Android's language does not reach the texts
   and the clock's date. The display is not created anew for it, and it reads the language only when the setting changes.
4. **Address lookup:** the frame looks at every network interface to find its address. An interface that disappears
   meanwhile, such as a VPN or USB tethering, makes the lookup throw, also in its fallback, and the app crashes.
5. **QR code of a new frame:** in landscape, the text of the empty state is measured first and may take up to 640 dp. On
   a screen with few dp nothing is left for the pairing QR code, which is cut off or missing.
6. **Empty frame in local-only mode:** it says "No network", although the network works.
7. **Notification:** it says that the admin page is reachable on the network, also in local-only mode and without a network.
8. **Copies of the app's data:** the manifest forbids backups, but on Android 12 and later that flag alone does not stop a
   transfer from one device to another on every manufacturer's devices. The app's data holds the hashes of the pairing
   tokens and the logins of the photo sources.

## What Changes

- A requested code stays up for as long as the request holds, also when the hint was open already or is opened again by a
  tap. A tap still closes it.
- The pause button only pauses and resumes; the hint stays as it is.
- With the language on `auto`, the texts and the clock follow a change of Android's language at once.
- An interface that is gone is left out of the address lookup instead of crashing the app.
- In landscape, the QR code of the empty state gets its full size first and the text wraps into the rest.
- The empty frame in local-only mode says so and names the way to switch it off, in both languages.
- The notification gets a text that is true in every mode, in both languages.
- Rules for Android 12 and later exclude all of the app's data from cloud backups and from device transfers.
- No change to the API, the contract, `:core` or the web UI.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `admin-access`: new requirement "Requested code in an open hint".
- `slideshow-display`: new requirements "Pause button in the hint", "Change of Android's language", "QR code next to the
  text of the empty state" and "Empty state in local-only mode".
- `kiosk-host`: new requirements "Text of the notification", "Address lookup while a network goes away" and "App data
  stays on the device".

## Impact

- `android/.../DisplayActivity.kt`: hint, tap on the pause button, language, layout of the empty state, its texts.
- `android/.../AndroidPlatform.kt`: address lookup.
- `android/src/main/res/`: texts in `values` and `values-de`, new `xml/data_extraction_rules.xml`; `AndroidManifest.xml`.
- Tests: `PairingOnDisplayTest`, new `EmptyStateOnDisplayTest`, `LanguageOnDisplayTest` and `AndroidAddressesTest`,
  `ServiceNotificationTest`, `ManifestTest`.
