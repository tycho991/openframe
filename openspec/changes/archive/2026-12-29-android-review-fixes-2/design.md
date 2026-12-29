# Design

## Context

- `DisplayActivity.attach` opens the hint for a requested code with `if (display.requested && !hintVisible)`, so an open
  hint keeps the auto-hide that the tap gave it. `onSingleTapConfirmed` opens the hint with auto-hide in any case.
- `dispatchTouchEvent` hands every touch to the gesture detector before the views get it, so a tap on `hint_pause` counts
  twice: as a click and as a tap that toggles the hint.
- The manifest lists `locale` in `configChanges`. `applySettings` builds the localized resources only when the language
  setting changes, and `onConfigurationChanged` only arranges the views.
- `AndroidPlatformInfo.interfaceAddresses` filters the interfaces with `isLoopback` and `isUp`. Both ask the kernel and
  throw a `SocketException` for an interface that is gone. The fallback of the surrounding `runCatching` filters the same
  list again, unprotected.
- `empty_state` is a horizontal `LinearLayout` in landscape whose first child, the text column, is `wrap_content` with a
  body of at most 640 dp. A `LinearLayout` measures its children in order, each with what the ones before it left.
- `updateEmpty` knows an address, a taken port and "no network"; local-only mode ends up in the last.
- `FrameService.startInForeground` posts one fixed text once.
- The manifest sets `allowBackup="false"` and no `dataExtractionRules`. Android documents for apps that target 31 or
  higher that this flag does not disable device-to-device transfers on devices from some manufacturers.

## Goals / Non-Goals

**Goals:** each of the eight points of the proposal, with a test that fails without the fix.

**Non-Goals:**

- The place name in the caption follows a new language only with the next photo or a change of the caption: the core
  computes it and does not know about Android's configuration.
- A layout for very large font scales or screens below about 320 dp in height.
- `fullBackupContent` rules for Android 11 and older: there `allowBackup="false"` stops both kinds of copies.

## Decisions

### 1. The request decides whether the hint hides itself

`attach` calls `setHintVisible(true, autoHide = false)` for a requested code whenever the hint is closed or would hide
itself; `setHintVisible` removes the pending timer. A tap that opens the hint passes `autoHide = false` while a request
holds. When the request ends, the existing rule closes a hint without a timer. Closing by a tap stays possible.

### 2. A tap on the pause button is no tap on the frame

`onSingleTapConfirmed` returns without toggling when the tap lies inside the visible bounds of `hint_pause`. The other
way, not handing touches on the button to the gesture detector, would also take away the swipe and the corner press that
may start there. The hint's timer keeps running as before: a tap has shown the hint "for a few seconds".

### 3. Language texts in one function

The texts that `applySettings` sets on a new language move to `applyLanguage`, together with the clock's locale.
`onConfigurationChanged` calls it when the language is `auto` and the system's locale differs from the one in use, then
refreshes hint and empty state. The device menu reads its texts when it opens. The system's locale comes from
`Resources.getSystem()`, which Android updates before it tells the activity.

### 4. Usable interfaces, each checked on its own

`AndroidPlatformInfo` gets its interfaces as `NetInterface(name, usable, addresses)` from a function that a test can
replace, because `java.net.NetworkInterface` is final. An interface whose check throws counts as not usable. The rest of
the lookup stays.

### 5. The QR code is measured first

In landscape the text column has a width of 0 with weight 1. For a `LinearLayout` of its own width that means: the QR code
takes its size, and the text gets at most the rest and no more than it needs, so a wide screen looks as before and the
pair stays centred. In portrait, where the QR code already comes first, the column keeps `wrap_content`. The size of the
QR code itself does not change (40 % of the short side, "Display of the pairing QR code" and `QrBitmap`).

### 6. Local-only mode before the taken port

`updateEmpty` checks: reachable, local-only mode, port taken, no network. The hint already names local-only mode first.
Two texts, as for the other cases: with a USB folder it names the folder, without one the way to switch the mode off.

### 7. A neutral notification

One text that is always true ("Shows photos and runs the admin page.") instead of a second one for local-only mode: the
old text is also wrong without a network and with a taken port, and a text that follows all of these would have to be
posted again on every change, for a notification that a frame hardly ever shows.

### 8. Extraction rules

`res/xml/data_extraction_rules.xml` excludes every domain, those of the device-protected storage included, under
`<cloud-backup>` and `<device-transfer>`. A section left out would mean "everything", so both are there. `allowBackup`
stays `false`. Older Android versions ignore the attribute.

## Risks / Trade-offs

- [The pause button's bounds are compared in window coordinates] → the hint is part of the activity's own window, and a
  test presses the button through `dispatchTouchEvent`.
- [A manufacturer's transfer tool may ignore the rules] → nothing more can be done in the app; the tokens are stored as
  hashes only.
