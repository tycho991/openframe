# Tasks

The whole change goes into one implementation pull request, titled `feat: rotate photos and videos`. Line references
are to `main` at 3e58c37; check them again before editing. The change touches `:core`, `:android`, the contract and
the web UI. New parameters default to 0 (`turn`), so existing constructions and calls in tests stay as they are.

## 1. Rotation in the index

- [x] 1.1 In `core/.../library/PhotoIndex.kt`, add `turn: Int = 0` as the last field of `PhotoEntry` (line 62), with
  KDoc: the item's own rotation clockwise (0, 90, 180, 270), the API's `rotation`, not to be confused with
  `rotation`. Add `shownWidth` and `shownHeight`, which swap `width`/`height` for 90 and 270 (design decisions 1
  and 4). Verify: `PhotoIndexStoreTest` › "An entry keeps its turn, and one without it loads with 0" is green (save
  with 90, reload, and load stored JSON without the field).
- [x] 1.2 In `core/.../library/Presentation.kt`, add `Crop.turned(from: Int, to: Int): Crop`, which turns the focus
  point in quarter steps and keeps the zoom (design decision 5). Verify: `PresentationTest` › "A section turns with
  the picture" is green: (0.5, 0.2) from 0 to 90 gives (0.8, 0.5); from 0 to 270 gives (0.2, 0.5); from 90 to 0 gives
  the start back; four single steps give the start; the zoom is unchanged.
- [x] 1.3 Make `Crop.carriedOver` (line 36) one aspect ratio check, and let `PhotoEntry.withStateOf` (line 79) keep
  `turn` exactly when it keeps the section's condition, also without a section (design decision 6). Verify:
  `PhotoIndexStoreTest` or `LocalPhotoSourceTest` › "A replaced file keeps section and turn at the same aspect ratio
  and drops both when the axes swap" is green. It covers photo-library › Section when the file changes › Edited
  photo of the same size and › Photo turned elsewhere.
- [x] 1.4 `TrashApiTest` › "A hidden photo with a comment, a section and a rotation comes back with its ID and state
  and never shows meanwhile" is green without a change to `TrashStore` (photo-library › Restore from the trash ›
  Restore a hidden photo with a comment). It sets the rotation through `PATCH`, so it lands with 3.3.

## 2. Rendering turned

- [x] 2.1 In `core/.../platform/ExifOrientation.kt`, add `turned(orientation: Int, turn: Int): Int` (1 → 6 → 3 → 8 →
  1 and 2 → 7 → 4 → 5 → 2 per clockwise quarter, unknown orientations as 1) and `ofTurn(turn: Int): Int` (0, 90,
  180, 270 → 1, 6, 3, 8), with KDoc (design decision 7). Verify: `ExifOrientationTest` › "A turn composes with every
  orientation" is green. For each of the eight orientations and each turn, mapping a marked corner through
  `toStored(turned(o, t), …)` equals turning it by `t` after `o`.
- [x] 2.2 In `core/.../platform/MediaEngine.kt` (line 208), add `turn: Int = 0` to `render`, with KDoc: turned
  clockwise after the EXIF orientation or the stored rotation; region and size in the turned picture.
- [x] 2.3 In the JVM fake `core/src/test/.../testing/JvmMediaEngine.kt` (line 140), render photos with the composed
  orientation, and record every turn in `turns`. Its video poster is flat grey of the requested size, so a turned
  video frame is checked on the device engine (4.1). Verify: `JvmMediaEngineTest` › "A turned render is the picture
  turned" is green for a photo with EXIF orientation 6 and turn 90 and for a region with turns 90 and 180, each
  checked by colour.
- [x] 2.4 In `core/.../library/RenderCache.kt`:
  - `presentation` (line 314) and the sizes in `target` (line 324) use `shownWidth`/`shownHeight`.
  - The file names get `-r{turn}` before `.jpg` when `turn` is not 0, and `RenderTarget` carries the turn.
  - The render call (line 1002) passes `entry.turn`.
  - The KDoc of `target` explains why `FORMAT` stays (design decision 8).

  Verify: `RenderCacheTest` › "A turned photo renders turned sizes under their own names, and an unturned one keeps
  its names" is green. It covers photo-library › Rendered image sizes › Turned portrait photo (display size
  1920×1200 of the turned 4000×3000 picture). `RenderCache.parse` (line 1177) still returns ID
  and version for a name with `r90-`.

## 3. API

- [x] 3.1 In `api/openapi.yaml`:
  - `Photo` gets the required `rotation` (`type: integer, enum: [0, 90, 180, 270]`, described as the photo's own
    clockwise rotation on top of EXIF or the video's stored rotation, kept on the frame only).
  - `PhotoPatch` gets the optional `rotation` with the rule of design decision 5.
  - The descriptions of `width`, `height`, `Crop` and `Presentation` say "as shown, after the photo's rotation".
  - `patchPhoto` (line 400) names `rotation` among the fields, and its summary mentions it.
  - `getPhotoImage` (line 456) gets the query parameter `r` "Rotation, for caches only".

  Run `npm run gen:api` in `webadmin/`. Verify: `npm run lint` is green, and `RouteAccessTest` is green.
- [x] 3.2 In `core/.../api/PhotoDtos.kt`, `PhotoDto` gets `rotation`, and `width`/`height` take `shownWidth`/
  `shownHeight` (line 64). `urls` adds `&r={turn}` to the three image URLs when `turn` is not 0. Verify:
  `LibraryApiTest` › "A turned photo lists its rotation, the shown dimensions and new image URLs" is green with
  `checkContract = true`. It covers photo-library › Rotation in the photo list › Turned landscape photo and › Turned
  upside down, new images.
- [x] 3.3 In `core/.../api/LibraryRoutes.kt`, `photoPatch` (line 469) parses `rotation` (an integer in 0, 90, 180, 270,
  else the error `rotation`) and applies design decision 5: alone it turns the stored section, with `crop` it takes
  the given section. The message for an empty body names `rotation`. Verify: `LibraryApiTest` gets these tests, all
  with the contract check:
  - "Rotation 90 is stored, the file is untouched": photo-library › Rotation of a photo › Turn a photo on its side.
  - "Rotation 45, a string and 90 point 5 are rejected with the field rotation": › Invalid rotation.
  - "Rotation of a remote video writes nothing to the source": › Video of a share.
  - "Rotation alone turns the section, with a section it takes it as given": photo-library › Section when the
    rotation changes, both scenarios.
- [x] 3.4 In the image route (`LibraryRoutes.kt`, line 358), `current` also needs `r` to match the turn, a missing
  `r` counting as 0. Verify: `LibraryApiTest` › "The image of a turned photo is immutable only with its r, and an
  old URL revalidates to the turned image" is green. Without `r` it answers `no-cache`, with an `ETag` that differs
  from the unturned one.

## 4. Frame

- [x] 4.1 In `android/.../AndroidMediaEngine.kt`, `render` takes `turn`:
  - `renderDecoded` (line 117) uses `ExifOrientation.turned(orientation, turn)` in place of `orientation`.
  - `renderVideo` (line 148) maps the region with `toStored(ofTurn(turn), region)` and draws it turned.

  Verify: `AndroidMediaEngineTest` › `aTurnedPhotoRendersTurned` and `AndroidVideoTest` › "The poster of a turned
  video is turned and cut in the turned picture" are green (Robolectric, checked by colour as in 2.3).
- [x] 4.2 In `android/.../DecoderProtocol.kt` (line 51 and line 157), carry `turn` in the render request, and pass it
  in `RemoteMediaEngine`. Verify: `RemoteMediaEngineTest` › "The turn reaches the decoder process" is green.
- [x] 4.3 In `android/.../VideoLayer.kt`, `applyTransform` (line 326) passes `shownWidth`/`shownHeight` and
  `(turnOf(r) + r.photo.turn) % 360` to `VideoTransform.values`. `turnOf` keeps the file's dimensions. In
  `DisplayActivity.presentation` (line 587), use the shown dimensions (design decision 9). Verify:
  - `VideoTransformTest` › "An own rotation adds to the platform's turn" is green for each own rotation, with
    platform turn 0 and with platform turn 90.
  - `VideoLayerTest` › "Turning the playing video applies the new transform without starting over" is green. It
    covers slideshow-display › Current part of the photo on screen › Video playing turned.
- [x] 4.4 `SlideshowControllerTest` › "A photo on screen switches to its turned part without starting the interval
  over" is green without a change to the controller. It covers slideshow-display › Current part of the photo on
  screen › Photo on screen turned.
- [x] 4.5 In `../openframe-private/DEVICE_TEST.md`, add the section "Rotation (change `rotate-photos`)" in a commit
  of that repository. Rows, each with its spec scenario:
  - A turned photo on the Lenovo and on the Frameo (slideshow-display › Rotation of a photo › Scan on its side).
  - A clip turned by 90° and one by 180° on both frames, with the Frameo on the API 21 path (› Clip upside down,
    › Turned clip with a section). Convert clips off the device; no codec test on the Frameo.
  - Turning the video that is playing (› Current part of the photo on screen › Video playing turned).
  - Turning in the editor on a phone at 360 px (web-admin › Rotate in the section editor › Turn on the phone).

  Verify: the rows are in the private repository, and nothing of it is in this one.

## 5. Web UI

- [x] 5.1 In `webadmin/src/lib/presentation.ts`, add `turnCrop(crop, from, to)` and `turnedSize(size, from, to)` with
  the formulas of design decision 5, and a function that turns the presentation window back by a turn for the video
  (decision 11). Verify: `presentation.test.ts` › the same vectors as 1.2 and a window test are green.
- [x] 5.2 Add `rotateLeft` and `rotateRight` (Material Symbols Rounded `rotate_left`/`rotate_right`, weight 400) to
  `webadmin/src/lib/icons.ts`. Add texts `section.rotateLeft` "Rotate left" / "Nach links drehen",
  `section.rotateRight` "Rotate right" / "Nach rechts drehen", and an updated `section.hint` that mentions turning,
  in `en.json` and `de.json`. Verify: `npm run lint` and `npm test` (the i18n key check) are green.
- [x] 5.3 In `webadmin/src/components/SectionEditor.svelte`, implement design decision 10: `turn` state, the two
  buttons next to "Automatic" (at least 44 px), the turned layout with the CSS rotation of the difference, zoom range
  and warning from the turned size, and `onsave` with rotation and section. Adapt `PhotoDetail`'s `onsave` and the
  client call. The draft logic sits in `webadmin/src/lib/sectionEdit.ts`. Verify: `sectionEdit.test.ts` covers
  turning the draft and what is saved ("Only the section is sent when the rotation did not change" among them),
  `SectionEditor.test.ts` › "Rotate in the section editor" checks the buttons and the unturned start, and the
  interactions run in Playwright (5.5): web-admin › Rotate in the section editor › Turn a photo and save, Turn and
  cancel, Turned section stays on the spot, Automatic after turning.
- [x] 5.4 In `webadmin/src/components/PhotoDetail.svelte`, implement design decision 11 for a video whose `rotation`
  is not 0: the turned `<video>` without the browser's controls, upright play/pause and sound buttons, muted at the
  start. Videos without a rotation keep their markup. Verify: `VideoItems.test.ts` › "A turned video plays turned
  with its own upright controls" is green. It covers web-admin › Turned video in the detail view › Open a turned
  clip. The existing video tests stay green.
- [x] 5.5 Playwright: in `webadmin/e2e/section.spec.ts`, turn a photo right in the editor, save, and check the API's
  rotation and section, the detail view's dimensions, and that the editor fits 360 px with both buttons. In
  `videos.spec.ts`, open a turned clip and play it with the upright button. Verify: `npm run e2e` is green, with your
  own `OPENFRAME_E2E_PORT`.

## 6. Documentation and checks

- [x] 6.1 In `README.md`, mention turning next to the section where the README lists what the web UI can do with a
  photo (line 246 for videos as well). Say that the rotation stays on the frame and is not written to the file.
  Verify: the README renders and names no real data.
- [x] 6.2 Run `./gradlew check`, and in `webadmin/` `npm run lint`, `npm run typecheck`, `npm test` and `npm run e2e`.
  Verify: all green.
- [x] 6.3 Run `openspec validate rotate-photos`. Verify: exit 0 without warnings.

## Workflow follow-up

- First the proposal pull request `docs: propose rotate-photos` with only `openspec/changes/rotate-photos/`, merged
  with `gh pr merge --squash`.
- After the release that contains the feature, run the rows of 4.5 on the frames with the owner's OK for the update.
  Then tick them in the private repository.
- Archive with `chore: archive rotate-photos`. The change modifies no requirement of `video-support`, so the two can
  be archived in any order.
