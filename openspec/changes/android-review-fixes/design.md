# Design

## Context

Five places in `:android` behave differently from what the specs and their own comments say:

- `DisplayActivity.openDeviceMenu` starts the screen for device administration and the brightness permission with a
  bare `startActivity`. Only Android's settings go through `openAndroidSettings`, which hides the entry without a
  resolving activity and withdraws the system-screen record when the start throws.
- `RemoteMediaEngine.connection()` drops a connection whose binder is no longer alive with `drop(c)`, which sets
  `dead` but not `callsAtDeath`. `died(c)` records the calls in flight only if the connection was not dead yet, so a
  call that comes back with `DeadObjectException` afterwards reads 0 and throws `CRASHED` at once. `inFlight` is also
  raised after `connection()` returned, outside the lock, so a death recorded in between can miss a call.
- `SlideRenderer.refit()` raises `generation`, the counter that `show()` uses to drop an outdated decode. A `show()`
  whose decode is still running when the views change size is dropped, and `refit` decodes the old `current` again.
  The `VideoStart` of a dropped `show()` is lost with it.
- `FrameService` builds the notification's content intent with `PendingIntent.getActivity(this, 0, DisplayActivity)`,
  and `FrameApp.restartIntent` builds the restart with request code 0 for the same activity. Intent flags do not count
  for `PendingIntent` identity, so both are one `PendingIntent`; `cancelRestart` cancels it, and
  `scheduleRestart` with `FLAG_CANCEL_CURRENT` replaces it.
- `AndroidVideo.videoDecoder` accepts any decoder that `findDecoderForFormat` names. Device tests found two HEVC cases
  where the named decoder is a software decoder that does not work for the frame: one crashes the decoding process
  (`SIGILL`) on some streams, the other is never used by the firmware's player, which sends HEVC to a broken hardware
  decoder.

## Goals / Non-Goals

**Goals:**

- No crash and no stale system-screen record from the device menu.
- Every call in flight at a decoder death is repeated alone, as "Decoding in a separate process" intends.
- A change of view size never drops the change that is under way.
- The notification works for the whole run.
- HEVC is taken only where it can be expected to play.

**Non-Goals:**

- Rendering videos faster on weak GPUs (a `SurfaceView` or a size limit). The README names the limit instead.
- A list of known-bad decoders by name. The rule is general: HEVC needs a hardware decoder.
- Any change in `:core`, the API or the web UI.

## Decisions

### 1. One way to open a system screen from the device menu

`openAndroidSettings` becomes `openSystemScreen(core, reason, intent)`: record the system screen, `startActivity`, and
on a `RuntimeException` (`ActivityNotFoundException`, `SecurityException`) withdraw the record and log a warning. The
entries for the brightness permission and for allowing device administration are built only when
`packageManager.resolveActivity(intent, MATCH_DEFAULT_ONLY)` finds an activity, like the entry for Android's settings.
The entry that withdraws device administration opens no screen and stays.

### 2. A dropped connection records its calls in flight

`drop(c)` sets `callsAtDeath = inFlight` the first time it marks a connection dead, so it no longer matters whether a
dead binder is noticed in `connection()` or in `died()`. `connection()` raises `inFlight` of the connection it hands
out while it holds the engine's lock, and `attempt` no longer raises it itself, so a death recorded under the lock
counts every call that holds the connection. The idle unbind already drops only a connection without calls, so it
records 0.

### 3. `refit` has no say over `show`

`refit` no longer raises `generation`; it already checks that `current` is still the photo it decoded for and that no
transition runs. A `show()` that was under way therefore completes. When a swap brings a bitmap decoded for a size that
is no longer the views' size (a decode that started before the change, or a photo decoded ahead), `swapTo` asks for a
refit: at once for an instant change, after the transition otherwise (`refitPending`). `refit` returns early when the
size is right, so asking twice costs nothing.

### 4. Own request code for the restart

`FrameApp.restartIntent` uses a request code of its own (`RESTART_REQUEST`), so `scheduleRestart` and `cancelRestart`
only ever touch the restart. The notification keeps request code 0.

### 5. HEVC needs a hardware decoder

After `findDecoderForFormat` (or `alignedDecoder`) named a decoder for an HEVC track, `videoDecoder` returns `null` if
that decoder decodes in software only. From API 29 that is `MediaCodecInfo.isSoftwareOnly`; below it the name tells:
`OMX.google.` and `c2.android.` are Android's software codecs, and vendor software decoders carry `.sw.`, `sw_vd` or
`.soft` in their names. For other codecs nothing changes: H.264 software decoders play small clips well, and the
H.264 hardware decoders of the target devices are listed first anyway.

Software HEVC is not worth keeping for the clips a frame gets: phone clips are 1080p or more, and the device tests
measured a software decoder at well below 30 frames per second for 1080p on frame hardware. The probe answering
`unsupported` also keeps a crashing software decoder out of the decoding process, which today ends as `crashed`.

### 6. Long parameter sets on Android 5

A device test of decision 5 on an Android 5.0.1 tablet still ended as `crashed`: the process dies before the decoder is
looked up. In Android 5.0.1, `convertMetaDataToMessage` (`media/libstagefright/Utils.cpp`), which
`MediaExtractor.getTrackFormat` calls, copies the parameter sets of a track into an `ABuffer(1024)` without checking
their length, and `setRange` then aborts. Android 6.0 grows the buffer, and so do late builds of 5.1. The encoder x265
writes its settings, about 2300 bytes, as an SEI message into `hvcC`, so every clip it encodes with its defaults is hit.

So `:core` reads the boxes itself (`ParameterSets`: `moov` down to `avcC` or `hvcC`, a few seeks per file) and the probe
answers `unsupported` below API 23 when a buffer would need more than 1024 bytes, before the retriever and the
extractor see the file. The rule holds for every codec and also with a hardware decoder, since the
probe cannot read such a track on these versions at all. A damaged file is left to the framework, which answers `corrupt` as before.

Looking only for an HEVC sample entry without a hardware decoder would cover this tablet too, but not H.264 clips with
long sets or a device with a hardware decoder.

## Risks / Trade-offs

- An Android 5 tablet that played some HEVC phone clips with its software decoder no longer takes them. They are
  listed as "not supported", and the README already recommends H.264 for frame clips.
- The name rule below API 29 can miss a vendor software decoder with another name. Such a decoder behaves as before.
