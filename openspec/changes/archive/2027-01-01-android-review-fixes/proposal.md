# Proposal

## Why

A code review of `main` and device tests of `video-support` found several errors in `:android`. The review items
were found by reading the code and are not covered by tests.

1. **Device menu:** the entries for device administration and for the brightness permission start their system
   screen without checking that the device has an activity for it and without catching a failure, unlike the entry
   for Android's settings. On a firmware without such a screen the app crashes. The system-screen record written just
   before also keeps the display from coming back after that crash.
2. **Decoding process:** when a call finds the decoding process dead before it sends anything, it marks the connection
   dead without noting how many calls were in flight. Every call that was in flight then counts as having crashed the
   decoder itself and is not repeated alone, so a good file can be skipped as `crashed` together with the bad one.
3. **New view size during a change:** when the size of the slideshow's views changes (a new orientation) while the
   next photo is still being decoded, the renderer drops that decode and decodes the old photo again for the new
   size. The new photo never comes on screen until the next change. For a video, its start is lost too, so the
   slideshow skips it after its start timeout.
4. **Notification:** the notification of the foreground service and the scheduled display restart use the same
   `PendingIntent` (same request code, same activity). Withdrawing the restart cancels it, so a tap on the
   notification does nothing afterwards.
5. **HEVC on weak devices:** the probe accepts an HEVC video if any decoder lists it. On an Android 5 tablet the only
   HEVC decoder is a software decoder that crashes the decoding process on some streams, so such files end up as
   `crashed` instead of `unsupported`. On a frame with an RK3126 the only listed HEVC decoder is a software decoder that
   the firmware's player does not use, so a small HEVC clip passes the probe but never plays. A software decoder also
   decodes 1080p HEVC well below the clip's frame rate on such devices.
   A device test then showed a second cause of `crashed` on Android 5: it copies the parameter sets in a clip's header
   into a buffer of 1024 bytes without checking their length, so a clip encoded with x265's defaults ends the decoding
   process before any decoder is looked up.
6. **1080p on a weak GPU:** on a frame with an RK3126, an H.264 clip at 1080p plays at about 23 frames per second
   because copying the `TextureView` costs too much; 720p plays smoothly. This is a limit of the device, not an
   error, but the README does not say so.

## What Changes

- The device menu offers the entries for device administration and the brightness permission only where the device
  has an activity for them, and a failed start withdraws the system-screen record, logs a warning and keeps the
  slideshow in front instead of crashing.
- A death of the decoding process noticed by any call records how many calls were in flight, so each of them is
  repeated alone before its file counts as crashed.
- A new size of the views during a change keeps the change: the new photo comes on screen and is then decoded again
  for the new size if it was decoded for the old one; a video still plays after its poster.
- The display restart uses its own `PendingIntent`, so the notification keeps working.
- An HEVC video counts as playable only with a hardware decoder; with a software-only HEVC decoder it is skipped as
  `unsupported`.
- On Android 5, a video with parameter sets longer than 1024 bytes in its header is skipped as `unsupported` before
  the media framework reads it.
- The README says that 1080p clips can stutter on frames with a weak GPU and that 720p is the safe choice there.
- `:core` gets a small reader for the boxes of an MP4 file. No change to the API, the contract or the web UI.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `kiosk-host`: new requirements "System screen that cannot be opened", "Calls in flight when the decoder dies" and
  "Notification of the foreground service".
- `slideshow-display`: new requirement "New view size during a change".
- `photo-library`: new requirements "HEVC only with a hardware decoder" and "Video headers that Android 5 cannot
  read". "Supported videos" stays as it is.

## Impact

- `android/.../DisplayActivity.kt`: device menu entries and one way to open a system screen.
- `android/.../RemoteMediaEngine.kt`: `drop` records the calls in flight, `inFlight` counted under the lock.
- `android/.../SlideRenderer.kt`: `refit` no longer drops a pending `show`; a swap to a bitmap of the old size refits.
- `android/.../FrameApp.kt`: request code of the restart intent.
- `android/.../AndroidVideo.kt`: software-only HEVC decoders do not count; long parameter sets are refused on Android 5.
- `core/.../platform/ParameterSets.kt`: length of the parameter sets in an MP4 or QuickTime file.
- `README.md`: the note on 1080p clips.
- Tests: `AndroidSettingsMenuTest`, `RemoteMediaEngineTest`, `SlideRendererTest`, `SelfHealingAlarmsTest` or a new
  test of the notification, `AndroidVideoTest`.
