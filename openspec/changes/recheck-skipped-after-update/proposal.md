# Proposal

## Why

A file the frame skips is remembered with its size and modification time. It is checked again only when one of the
two changes. This is right for a damaged file, but not for a file the frame could not play or that crashed the
decoder. A later version of the app can play such a file, as 0.18.1 does with H.264 sizes off the decoder's alignment.
A clip skipped as `unsupported` under 0.18.0 stayed skipped after the update to 0.18.1, although the frame now plays
a copy of it. Today an update that widens the checks never reaches the files skipped before it, and the user can only
change each file on the server to get it checked again.

## What Changes

- Every skipped file is remembered with the version of the app that skipped it.
- After the app has changed its version, the frame checks each file skipped as `unsupported` or `crashed` once more,
  at the next scan of the photo folder or the next sync of its source. A file that passes joins the library. One that
  fails again keeps its entry, now with the new version, and is not checked again until the next update or a change
  of the file.
- A sync that the user asks for ("Sync now" in the web UI, or `POST /sources/{id}/sync` from Home Assistant) also
  checks each file of that source skipped as `unsupported` or `crashed` once more. This works without an update, for
  example after a system update of the device. Scheduled syncs, and syncs after a change or a network change, do not
  do this, so a frame does not download an unplayable video every 20 minutes.
- Files skipped as `corrupt` or `too_large` are not checked again after an update or on request. Whether such a file
  is damaged or too large depends on the file and the fixed limits, not on the decoders of the device.
- Entries stored by a build before this change carry no version. They count as made by another version, so the
  first update to a build with this change checks them once. That is how the clip in the example is reached.
- If the running build does not know its own version code, nothing is checked again because of the version.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `photo-library`:
  - New requirement "Skipped files after an update".
  - "Skipped after a decoder crash" allows another check after an update.
  - "Cost of an unchanged scan" allows opening those files once after an update.
- `remote-sources`:
  - "Undecodable formats are not downloaded" downloads the first bytes of such a file once more after an update and
    at a sync on request.
  - "Sync on request" checks these skipped files of the source once more.

## Impact

- `core/.../library/PhotoIndex.kt`: `SkippedFile` and its stored form get an optional `appVersionCode`.
  `PhotoIndexStore` stamps it on every new entry and decides whether a skip still holds.
- `core/.../library/LocalPhotoSource.kt` and `core/.../sources/RemoteSource.kt`: ask the index whether a skip still
  holds instead of comparing size and time themselves.
- `core/.../FrameCore.kt`: passes `platform.appVersionCode` to the index store.
- `core/.../library/LocalPhotoSource.kt` (`PhotoSource.scan`) and `core/.../sources/SourceScheduler.kt`: the scheduler
  tells the source whether the sync was asked for.
- `api/openapi.yaml`: the description of `syncSource` says that the sync checks these files again. Its shape does not
  change.
- The index stays readable by older builds. The stored index ignores unknown fields, and the new field is optional.
- No change to the shape of the API, to the web UI or to the display. `GET /skipped-files` keeps its shape.
- Tests: `PhotoIndexStoreTest`, `LocalPhotoSourceTest`, `RemoteSourceTest`, `SourceSchedulerTest`.
- Traffic: a source downloads each file skipped as `unsupported` or `crashed` once per update and once per "Sync
  now". For HEIC on Android 6 that is only the first bytes. A video the frame cannot play is downloaded in full
  (design.md, Risks).
