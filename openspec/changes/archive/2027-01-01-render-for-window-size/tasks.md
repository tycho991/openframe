# Tasks

The whole change goes into one implementation pull request, titled `fix: …`. It touches `:core` and `:android`: no
contract, no web UI. Check the places named here against `main` before editing.

## 1. Shown orientation in the core

- [x] 1.1 In `FrameCore`, add `reportWindow(requested, window)` and `shownOrientation` (design decision 1); hand
  `RenderCache` the screen in the shown orientation and `SlideshowController` the shown orientation for
  `Command.Presentation`. Verify: `WindowFormatTest` "A window kept in the other format renders for the window", "A
  change of the setting drops the report" and "A report for another orientation than the configured one counts for
  nothing"; `SlideshowControllerTest` "A window kept in the other format renders the photo on screen again" and "A
  window in the configured format renders nothing again".

## 2. Report of the window on Android

- [x] 2.1 In `DisplayActivity`, report the window's format on configuration changes and at the start when it matches
  the request, and otherwise once 2 s have passed since the last request (design decision 2); use the shown
  orientation in `presentationOf` and relayout the video when it changes (design decision 3). Verify: Robolectric
  `WindowFormatOnDisplayTest` "A window kept in landscape while portrait is configured is reported after the settle
  time" (no report before 2 s, the shown orientation and the core's screen are landscape after it) and "A stopped
  display reports nothing".
- [x] 2.2 Update the message of the targetSdk guard in `ManifestTest` and the manifest comment (design decision 4).

## 3. Checks

- [x] 3.1 `./gradlew check` is green, and `openspec validate render-for-window-size` ends with exit 0 and without
  warnings.
- [x] 3.2 Device row in the private device checklist: on an Android 16 tablet with a large screen, with the system's
  aspect-ratio override for openframe set so that portrait is not honoured, `portrait` configured: after a few
  seconds the photos fill the landscape window, and a switch back to `landscape` renders once.
  Done on an emulator with Android 16 in tablet size, accepted by the owner in place of a tablet.
