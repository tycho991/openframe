# Proposal

## Why

Android 16 ignores the orientation an app asks for on large screens (smallest width of 600 dp and more): the window
keeps the format the system gives it. Since `android-platform-fixes` the frame opts out with the manifest property
`PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY`, but Android honours that property only for apps that target API 36.
With targetSdk 37 the opt-out ends, and a user can also override an app's orientation in the system settings of a
large-screen device today.

The frame then still renders for the configured orientation instead of the window it has: with `portrait` configured
and the window kept in landscape, every photo is rendered for a portrait screen and shown scaled down into the
landscape window, with wide bars left and right, and videos get the presentation of the wrong format. `ManifestTest`
guards targetSdk at 36 until this is solved.

## What Changes

- The display tells the core which format its window has. The core renders photos and video posters for the format
  of the window, and the display lays out videos for it, as soon as a window that differs from the configured
  orientation has stayed that way for a short settle time after the frame asked for the orientation.
- A rotation that the system performs is not reported as a different format while it is under way, so a normal
  change of orientation renders once, as today.
- Without a report from the display (before the display first starts, and in the core's tests), and after the
  orientation setting changed since the last report, the configured orientation applies as today.
- The manifest property stays for now; nothing depends on it any more for correctness. `ManifestTest` keeps the
  targetSdk guard with a new message that names what the bump to 37 still has to do.
- No new setting and no change to the API, the contract or the web UI.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `slideshow-display`: "Orientation of the frame" asks the system for the configured format and names the exception;
  new requirement "Format the system keeps".

## Impact

- `:core`: `FrameCore` takes the display's report of the window's format and gives the orientation the frame shows
  in; `RenderCache` (screen size) and `SlideshowController` (re-render on a change of presentation) use it instead of
  `settings.orientation`.
- `:android`: `DisplayActivity` reports the window's format on configuration changes and after a settle time after
  each request, and uses the shown orientation for the presentation of videos.
- Tests: core tests for the shown orientation and the render size; a Robolectric test of the display whose window
  stays in landscape while `portrait` is configured; `ManifestTest` message.
- A device row for a large-screen tablet in the private device checklist.
