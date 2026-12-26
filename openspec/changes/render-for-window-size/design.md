# Design

## Context

`settings.orientation` (`landscape` or `portrait`) decides two things today:

- `DisplayActivity.applySettings` sets `requestedOrientation` to `SENSOR_LANDSCAPE` or `SENSOR_PORTRAIT`.
- The render size: `FrameCore` hands `RenderCache` the screen as `RenderSizes.screen(natural width, natural height,
  settings.orientation)`, and `RenderCache` computes every display rendering and its `Presentation` from it. The
  display computes the `Presentation` of a video the same way (`DisplayActivity.presentationOf`), and
  `SlideshowController` re-renders the photo on screen when fill mode or orientation change (`Command.Presentation`).

Android 16 ignores `requestedOrientation` on large screens for apps that target 36 unless they set
`PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY` (design decision 5 of `android-platform-fixes`); from targetSdk 37
the property is ignored as well. The user can also set an app's aspect ratio in the system settings of such a
device. In both cases the window keeps a format that differs from the setting, while the core renders for the
setting. `SlideRenderer` and `BitmapFit` then scale the rendering down into the view, so the photo is not cut, but
it is small with bars, and a video's crop and fill follow the wrong screen.

## Goals / Non-Goals

**Goals:**

- When the window keeps the other format, photos, posters and videos are rendered and laid out for the window.
- A rotation the system performs causes no extra rendering compared with today.
- Nothing depends on the manifest property for correctness, so the targetSdk bump is a decision about the format on
  large screens, not about broken rendering.

**Non-Goals:**

- Rendering for the window's exact pixel size (split screen, free-form windows, system bars). The render size stays
  the device's full screen in the window's format; `BitmapFit` scales down into a smaller window, as today. Following
  the pixel size would re-render the whole window ahead on every small size change.
- Rotating the content by 90° to force the configured format on a window the system keeps in the other one.
- Bumping targetSdk or removing the property.

## Decisions

### 1. The core takes a report of the window's format and decides the shown orientation

`FrameCore` gets `reportWindow(requested: Orientation, window: Orientation)` and `shownOrientation:
StateFlow<Orientation>`. The display reports which orientation it had asked for and which format its window has
(`Configuration.orientation`: portrait is portrait, everything else landscape). The shown orientation is the window's
format of the last report; without a report it is the configured orientation. A change of the configured orientation
drops the report, and a report whose `requested` is not the configured orientation is ignored (a display that has not
seen the change yet).

This covers a change of the setting while the display is stopped (display off at night): the old report is gone, so
the new setting applies at once, as the display-schedule requirement "Presentation changed while the display is off"
wants, and the display reports again when it runs, even if the setting went back to the value of the old report.

`RenderCache` gets the screen from `RenderSizes.screen(natural width, natural height, shownOrientation)`.
`SlideshowController` gets the shown orientation as a flow (default: the setting's orientation, so its tests stay as
they are) and sends `Command.Presentation` when fill mode or shown orientation change.

The report is kept in memory only. After a restart the configured orientation applies until the display reports;
on a device that keeps the other format this costs one re-render of the photo on screen after the settle time.

### 2. The display reports after the rotation, not before

`DisplayActivity` reports:

- on every `onConfigurationChanged` and when the display starts, if the window matches the requested orientation,
  at once;
- if it does not match, only once a settle time of 2 s has passed since the display last asked for an orientation
  or last came to the front (`onStart`); a check is posted for that moment after every new request and every start.

A stopped display reports nothing: the check is withdrawn in `onStop`, and a report needs the display attached to the
core. While the display is off at night a changed setting is applied by the system only when the display comes back,
so a report from the dark display would be a false mismatch and render twice.

When the system rotates the window, the configuration change arrives within the settle time with the requested
format, so the report agrees with the setting and nothing re-renders; the photo was already rendered for the setting
when it changed. When the system keeps the format, the check after 2 s reports the window's format, and the core
re-renders once. A later configuration change (for example when the user changes the system's override) is reported
at once, since the settle time has passed.

A rotation slower than 2 s would be reported as a mismatch first and then as a match, so it renders twice; that is
the cost of a short settle time, and only on a slow device.

### 3. Video layout follows the shown orientation

`presentationOf` in the display uses `core.shownOrientation` instead of `settings.orientation`, and the display
calls `VideoLayer.relayout()` when the shown orientation changes (today it does so when the setting changes).

### 4. Manifest property and targetSdk 37

The property and its `ManifestTest` check stay. The test `targetSdk stays at most 36 while the orientation opt-out
is needed` stays as a guard, with a new message: the bump to 37 means that large screens show the frame in the
format the system gives the window (this change makes that render correctly); the bump removes the property, its
manifest comment and both tests in one commit, after checking the large-screen device row on the new target.

## Risks / Trade-offs

- [The settle time is a guess] → 2 s covers the rotation on the frames in use (well under a second); a slower one
  only renders twice.
- [A report from a stale display after the setting changed] → ignored by decision 1, the setting applies.
- [Robolectric does not rotate the window when `requestedOrientation` changes] → that is the case the test needs:
  the window stays in its format, as on a large screen that ignores the request.
