# Design

## Context

See proposal.md for the motivation. The parts this change builds on:

- `PhotoEntry` (`core/.../library/PhotoIndex.kt`) holds `width` and `height` after the EXIF orientation of a photo or
  the rotation stored in a video, the section `crop`, and for a video `rotation`, the stored rotation the display
  needs where the platform does not turn the texture. `rotation` is not part of the API. `JsonStore` writes with
  `encodeDefaults = true` and reads with `ignoreUnknownKeys = true`.
- `Presentation.of(width, height, screen, crop, fillMode)` computes the window the frame shows. `RenderCache`
  calls it with the entry's dimensions (`presentation`, line 314) and sizes the thumbnail and full size from them
  (`target`, line 324). `DisplayActivity.presentation` (line 587) computes the same for the playing video.
- `MediaEngine.render(source, target, width, height, region, quality, frame)` renders a region in EXIF-rotated
  coordinates. `AndroidMediaEngine` maps the region to the stored image with `ExifOrientation.toStored` and draws it
  through `orientationMatrix`. A video frame comes from `MediaMetadataRetriever` already turned by the stored
  rotation. Rendering runs in the process `:decode` through `DecoderProtocol`. The JVM fake `JvmMediaEngine` rotates
  a `BufferedImage` by the EXIF orientation.
- Rendered files are named `id-v{version}-{w}x{h}.jpg` (thumbnail, full size) and `id-v{version}-p{key}.jpg`
  (display size, `Presentation.key` = output size and window). Image URLs carry `v`, and the display URL carries
  `p` as well. `GET /photos/{id}/image` answers `immutable` only when `v` (and `p`) match the current target, and
  takes its `ETag` from the file name.
- `VideoLayer` maps the presentation window onto the `TextureView` with `VideoTransform.values(view, window,
  videoWidth, videoHeight, turn)`. `turn` is the stored rotation where the texture holds the frames unturned, else 0
  (`VideoTransform.turn`). `update(photo, seq)` applies the transform again when the entry on screen changes, as it
  does for a new section.
- The web UI's `SectionEditor` shows `photo.urls.full` in a viewport and computes the window with
  `presentation.ts`, the TypeScript twin of `Presentation.of`. `PhotoDetail` plays a video in a `<video>` with the
  browser's controls, `object-fit: cover` and an `object-position` from `videoObjectPosition`.
- The Home Assistant integration has its own crop editor. It reads `width`, `height`, `crop` and `presentation`,
  shows the full size, and builds image URLs with `v` only.

## Goals / Non-Goals

**Goals:**

- One stored value per item, applied everywhere the item is drawn: renderings, the playing video, the web UI.
- Clients that do not know the rotation keep working: the section editor of Home Assistant edits a turned photo
  correctly without a change.
- No new rendering of the existing library at the update: items without a rotation keep their files and URLs.

**Non-Goals:**

- Turning in Home Assistant. Its editor works on turned photos, and a rotate button there can follow in
  `ha-openframe`.
- A rotation in `POST /photos/batch`.
- Free angles and mirroring (proposal, out of scope).

## Decisions

### 1. Stored in the index as `turn`, exposed as `rotation`

`PhotoEntry` gets `turn: Int = 0`, the item's own rotation clockwise in degrees (0, 90, 180, 270). The API calls it
`rotation`. The index cannot use that name, because `PhotoEntry.rotation` already holds the rotation stored in a
video, which stays internal. Like the section, the value lives only in the index: no file is written, so it works for
read-only sources, for every format and for videos.

Alternative: write the EXIF orientation into local JPEG files. That covers neither PNG, HEIC behind a decoder, videos
nor remote sources, and it changes the user's files. Rejected (asked and decided with the owner).

### 2. `PATCH` takes the absolute value

`PhotoPatch.rotation` is the new rotation, not a step. Repeating a request gives the same result, and two clients
cannot add their steps up by accident. The web UI counts its steps itself and sends the result. The value must be an
integer in {0, 90, 180, 270}. Anything else, including `90.0` written as a fraction or a string, gives 400 with the
field `rotation`. The parsing goes into `photoPatch` next to `cropOf` in `LibraryRoutes.kt`.

### 3. The API speaks in the turned picture

`width`, `height`, `crop` and `presentation` in the API describe the item after its own rotation. A client then draws
the full size, which comes turned, with the section as it is, and never has to know the rotation. That is what keeps
the editor of Home Assistant correct without a change.

Alternative: the API keeps the file's coordinates and every client applies the rotation itself. Every client (web UI,
Home Assistant) would need the turn math in its editor, and Home Assistant would place sections wrongly on turned
photos until it is updated. Rejected.

### 4. The index keeps the file's dimensions

`PhotoEntry.width`/`height` stay as the file gives them (after EXIF or the stored rotation). New derived properties
`shownWidth`/`shownHeight` swap them for a turn of 90 or 270. The file's dimensions remain right for the size checks
of `RemoteSource` (line 152), for `VideoTransform.turn`, and for the aspect ratio rule when a file is replaced. The
places that draw use the shown dimensions:

- `RenderCache.presentation` and `RenderCache.target` (thumbnail and full size).
- `PhotoDtos.dto`.
- `DisplayActivity.presentation`.
- `VideoLayer.applyTransform` (for `values`, not for `turn`).

The section is stored in the turned picture's coordinates, as the API gives it.

### 5. The focus point turns with the picture

`Crop.turned(from, to)` turns the focus point in quarter steps: clockwise `(x, y) → (1 − y, x)`, counterclockwise
`(x, y) → (y, 1 − x)`. The zoom stays. It is relative to `fill`, and `Presentation.of` clamps it to the range of the
turned picture at every use, as it does after a change of the screen's format.

The patch applies it like this:

- `rotation` alone: the stored section is turned from the old rotation to the new one.
- `rotation` with `crop`: the given section is taken as it is.
- `crop` alone: as before.

`presentation.ts` gets the same function, and both sides test the same vectors: (0.5, 0.2) clockwise gives (0.8, 0.5),
and four steps give the start again.

### 6. A replaced file keeps or drops section and rotation together

`PhotoEntry.withStateOf` keeps the turn under the same aspect ratio rule as the section. `Crop.carriedOver` becomes
one check, used for both: the file's aspect ratio stayed within 1 %. If a file is replaced by one turned elsewhere,
its axes swap, so the rule drops the own rotation, which would otherwise turn it twice. A file turned by 180° outside
keeps the same aspect ratio, so the rule cannot see it (Risks). The trash stores the whole entry, so restoring keeps
the turn without a change to `TrashStore`.

### 7. `MediaEngine.render` gets a `turn`

`render(..., turn: Int = 0)`: the picture is turned clockwise by `turn` after the EXIF orientation or the stored
rotation, and `region`, `width` and `height` are in the turned picture.

- **Photo:** `ExifOrientation.turned(orientation, turn)` composes the turn with the EXIF orientation into another
  orientation code. EXIF orientations are the eight symmetries of the rectangle, so turning by 90° clockwise maps
  1 → 6 → 3 → 8 → 1 and 2 → 7 → 4 → 5 → 2. After that, `renderDecoded` runs unchanged with the composed code: region
  decoding, sampling and the memory bound of "Rendering a section within memory" stay as they are.
- **Video frame:** the frame comes turned by the stored rotation. `ExifOrientation.toStored(ExifOrientation.ofTurn(turn),
  region)` maps the region back into it, and a matrix draws it turned to the target.
- **Decoder process:** `DecoderProtocol` writes the turn with every render request. Both processes come from the same
  APK, so the protocol needs no version.
- **`JvmMediaEngine`:** composes in the same way, so contract tests and the dev server render turned images.

Alternative: render unturned and turn the JPEG afterwards in `RenderCache`. That means decoding and encoding twice, and
on the Frameo a second full-size bitmap. Rejected.

### 8. File names and URLs carry the turn only when there is one

Rendered files of a turned item get `-r{turn}` before `.jpg`: `id-v{version}-{w}x{h}-r90.jpg` and
`id-v{version}-p{key}-r180.jpg`. Items with turn 0 keep their names. So the update renders nothing again, and
`FORMAT` stays: the output for turn 0 does not change. The suffix goes at the end, not after the version, because
`peekAnyDisplay` finds an older display size of the same version by the prefix `id-v{version}-p`, and the thumbnail
and full size are told from it by the digit after the version. The name parser takes the ID before the first
`-v<digits>-`, so it is not affected.

Image URLs get `&r={turn}` for a turned item. `GET /photos/{id}/image` treats a missing `r` as 0 and answers
`immutable` only if `v`, `p` (display) and `r` match the current target. Without `r`, a 180° turn would keep thumbnail
and full size URLs, and browsers would keep the unturned image for a year.

Home Assistant builds its URLs with `v` only. For a turned photo it gets `no-cache` and an `ETag` that holds the turn,
so it revalidates and gets the turned image. The contract gets `r` as a query parameter "for caches only", like `v`.

### 9. The display turns only videos itself

A photo's display size is rendered turned, so `SlideRenderer` needs nothing. `SlideshowController.refreshShown`
compares the current file with the shown one. A new turn gives a new file name, so a photo on screen switches as it
does for a new section.

For a video, `VideoLayer.applyTransform` passes the shown dimensions and `(VideoTransform.turn(...) + photo.turn) % 360`
to `VideoTransform.values`. The texture holds either the stored frames (platform turn) or upright frames (0). The
shown picture is the upright one turned by the own rotation, so the two turns add up. `update(photo, seq)` already
applies the transform again for a changed entry, so a video turned while it plays goes on playing turned, without
starting over. The poster comes from the display size, rendered turned by decision 7.

### 10. Section editor: turn locally, save once

`SectionEditor` holds `turn` next to `crop`, starting at `photo.rotation`. Its `<img>` shows `photo.urls.full`, which
the frame rendered with the saved rotation.

- **Preview:** the viewport lays out the picture at the turned size: the axes swap when the difference to the saved
  rotation is 90 or 270. A CSS `rotate()` of that difference around the image's centre turns the image. Zoom range,
  sharp zoom and warning use the turned size.
- **Buttons:** "Rotate left" and "Rotate right" (icons `rotate_left`/`rotate_right` from Material Symbols Rounded,
  added to `icons.ts` as the comment there describes) step `turn` and turn `crop` with the function of decision 5.
- **Save:** sends `rotation` and `crop` together when the turn changed, otherwise only `crop` as before. "Automatic"
  sets `crop` to `null` and leaves `turn`.

Alternative: save each turn at once and load the new full size. The rotation would then be stored before "Save", which
breaks "Nothing SHALL be stored before Save". Rejected.

### 11. Detail view of a turned video

For a video without its own rotation, `PhotoDetail` stays as it is.

For a turned one, the `<video>` sits in a box of the shown area with `overflow: hidden`:

- **Layout:** it is laid out with the box's size, swapped for 90 and 270 (in pixels from `bind:clientWidth`/
  `clientHeight`), centred, and turned with `transform: rotate()`.
- **Part:** its `object-position` comes from `videoObjectPosition`, with the presentation window turned back into the
  unturned video by the inverse turn (the rectangle form of decision 5).
- **Controls:** the browser's controls would turn with the element, so the turned video has none. Upright buttons in
  the box replace them: play/pause and sound on/off, muted at the start.

Alternative: draw the video into a `<canvas>` frame by frame. That costs CPU and needs more code for the same result.
Rejected.

## Risks / Trade-offs

- [A downgrade to a build before this change ignores `turn`. It shows turned items unturned, with a focus point that
  was turned (decision 5), so it shows the wrong part.] → Downgrades are rare and need a manual install. After going
  back up, the stored values apply again. The release notes need nothing beyond the feature.
- [`width` and `height` in the API change their meaning for turned items (proposal, BREAKING).] → No item has a
  rotation before the update. The only other client, Home Assistant, profits from the change (decision 3).
- [A file turned by 180° outside the frame keeps its aspect ratio, so the own rotation stays and turns it back
  upside down.] → The user turns it back in the editor. Comparing the pixels would be needed to see it.
- [The detail view of a turned video has play, pause and sound, but no seek bar.] → The frame plays clips from the
  start anyway. A seek bar can follow if missed.
- [Platforms differ in whether the texture holds turned frames (design decision 4 of `video-support`). An own
  rotation adds to both paths.] → `VideoTransformTest` covers both paths with each own rotation. Device rows on the
  Frameo (API 21 path) and the Lenovo.

## Migration Plan

None. The field defaults to 0, the files of unturned items keep their names, and the API only gains fields. Rollback
is a downgrade, with the risk above.
