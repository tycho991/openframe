# Tasks

## 1. Contract (first, `api/openapi.yaml` before the code)

- [x] 1.1 `Photo`: `mediaType` (enum `MediaType`: `photo`, `video`) and `durationMs` (integer or `null`), both
  required; `ImageUrls.video` (string or `null`), required. `Settings.videoSound` (boolean, required) and the optional
  field in the settings patch. Verify: `npm run lint` in `webadmin/` (Redocly) is green.
- [x] 1.2 `GET /photos/{photoId}/video` with the image signature as security alternative, like the image endpoint.
  Responses: 200 and 206 with `video/mp4`, `video/quicktime`, `video/3gpp`, `video/webm`; 304, 401, 404
  `not_a_video`, 416, 503 `safe_mode`. Upload: 415 `unsupported_video` and `video_too_large`.
  Descriptions of upload, the photo list, the image endpoint (the poster of a video) and the skip reasons name videos.
  Verify: `npm run lint` is green, and `RouteAccessTest` fails until 5.3 adds the route (expected).
- [x] 1.3 `npm run gen:api` in `webadmin/`. Verify: `npm run typecheck` is green.

## 2. Formats, fixtures and limits

- [x] 2.1 Fixture clips under `core/src/test/resources/video/`, each under 50 KB: H.264 MP4 1280×720 2 s with an AAC
  track, the same with rotation 90° and an ISO 6709 location, H.264 MP4 shorter than 2 s, HEVC MOV, VP8 WebM,
  audio-only MP4, and a truncated MP4. Add a README there with the `ffmpeg` commands. Verify: `git status --ignored`
  shows none of them as ignored, and the total size is under 400 KB.
- [x] 2.2 `MediaFormat` with kind (design decision 2): the video containers by `ftyp` brands and the EBML/WebM
  header, the extension list, `hasMediaExtension` replacing `hasImageExtension` at every caller (folder lister, remote
  filter, upload naming, trash). Verify: `JvmMediaEngineTest` and `FolderListerTest` detect every fixture by content
  (also an MP4 named `.jpg`), keep HEIC as HEIF, ignore `note.txt`; the old "mp4 is ignored" assertions are turned
  into "mp4 is a video"; `./gradlew :core:check` (API 21 check) is green.
- [x] 2.3 `MAX_VIDEO_BYTES = 1 GiB` as a constant and in `api/fixtures/limits.json` (in the structure the file already
  has), and in `webadmin/src/lib/limits.ts`. Verify: `LimitsFixtureTest` and `limits.test.ts` compare them and are
  green.

## 3. Index and engine

- [x] 3.1 `PhotoEntry.mediaType` (default `PHOTO`) and `durationMs` (default `null`). Verify: a `PhotoIndexStore`
  test loads an index file written before the change as photos; one written with the new fields round-trips.
- [x] 3.2 `MediaEngine.probe` returns `mediaType` and `durationMs`. `render` takes `PosterFrame` (design decision 3).
  `JvmMediaEngine` implements both for video (decision 10) with a configurable set of playable codecs. Verify: tests
  with the fixtures cover `photo-library` › Supported videos (› Phone clip, › Codec the device cannot play, › Sound
  only) and › Metadata of videos (› Portrait clip, › Clip with a location); the truncated MP4 is `corrupt`.
- [x] 3.3 Local scan and upload use the probe for videos and check `MAX_VIDEO_BYTES` (decision 8). Upload answers 415
  `unsupported_video` or `video_too_large` and removes the part. Verify: `LocalPhotoSourceTest` and upload API tests
  with the contract check cover `photo-library` › Supported formats › Mixed folder, › Video size limit (both, with
  a sparse file of 1 GiB + 1 for the folder case and a streamed body for the upload), › Upload › Upload of a video,
  › Upload › Unsupported format (HEVC fixture with the codec not playable), › Names of uploaded files (a long name
  ending in `.mov` keeps `.mov`).
- [x] 3.4 Render cache: `FIRST` for DISPLAY, `PREVIEW` for THUMB and FULL. Trash entries accept one image or video
  file, and their thumbnail is the poster. Verify: `RenderCacheTest` checks which frame each size asks for;
  `TrashStoreTest` covers `photo-library` › Entries of the trash › Deleted video and keeps › Entry with two files
  (an image and a video in one entry are damaged).

## 4. Remote sources

- [x] 4.1 Sync takes video files; a listed size over 1 GiB is skipped as `too_large` without a download; a downloaded
  video the probe rejects is remembered as `unsupported` by size and time. Verify: `RemoteSourceTest` covers
  `remote-sources` › Sync of a folder › Other files, › Videos from sources (all three); the old "Videos and other files
  are ignored" test is replaced.
- [x] 4.2 A video is ready only with its original on disk; rendering ahead fetches a missing original; `OriginalsStore`
  pins the originals of the item on screen and the next item (design decision 6). Verify: tests cover `remote-sources`
  › Original of a video before it is shown › Original removed by the budget, and that a pinned original survives a
  budget purge.

## 5. Slideshow, settings and API

- [x] 5.1 `Settings.videoSound` (default false) and the patch. Verify: `SettingsApiTest` with the contract check covers
  `frame-settings` › Sound of videos setting (both scenarios).
- [x] 5.2 `SlideState.Showing.video`, `FrameCore.videoStarted/videoEnded/videoFailed`, the item time and the watchdog
  (design decision 5). Verify: `SlideshowControllerTest` with `TestClock` covers `video-playback` › Length of a video
  item (› Long video, › Short clip), › Pause during playback › Pause and resume, › Next and previous during playback
  (the core side: a `next` emits the next item at once), › Playback errors (› Damaged video via `videoFailed`,
  › Playback hangs via the watchdog, and no `videoStarted` within 30 s), `slideshow-display` › Change photos in
  fullscreen › Video longer than the interval, and `display-schedule` › Slideshow rests while the display is off
  › Video in the evening (a new `Showing` with the same item and seq change on wake).
- [x] 5.3 `GET /photos/{photoId}/video` (design decision 9) and `urls.video`, `mediaType`, `durationMs` in the photo
  DTOs. Verify: API tests with the contract check cover `photo-library` › Video of an item through the API (both),
  › Photo list through the API › Video in the list, `admin-access` › Signed video URLs (both); `RouteAccessTest` is
  green.

## 6. Android

- [x] 6.1 `AndroidMediaEngine`: video probe (`MediaMetadataRetriever`, `MediaExtractor`, `MediaCodecList`, with the API
  21 frame-rate rule of design decision 2) and poster rendering through `getFrameAtTime`. `DecoderProtocol` carries
  `PosterFrame` and the new probe fields. Verify: Robolectric tests for the protocol round trip and for the decoder
  choice with a format that holds `KEY_FRAME_RATE`; `./gradlew :android:lint` is green.
- [x] 6.2 `TextureView` in `activity_display.xml` and `VideoLayer` in `SlideRenderer` (design decision 4): prepare
  after the transition, the presentation matrix, reveal on the first rendered frame, capture the frame on screen when
  leaving or at the end, release, pause and resume from `paused`, stop on `resting`, volume from `videoSound`, and
  calling `videoStarted/Ended/Failed`. Verify: Robolectric tests for the matrix of a 1920×1080 video in `fit`, `fill`
  and with a section on a 1024×600 screen, and for the order of calls with a fake player; the emulator shows a fixture
  clip with a fade in and out (screenshot to a folder outside the repository).
- [x] 6.3 The dev server and the emulator image get two fixture clips in the sample library. Verify: `docs/EMULATOR.md`
  names them, and they play on the emulator.

## 7. Web UI

- [x] 7.1 `UploadPanel` accepts video types; errors `unsupported_video` and `video_too_large` have texts. `VirtualGrid`
  shows the play symbol and the length. `PhotoDetail` plays the video in the presentation box (design decision 11).
  `SettingsView` gets "Sound of videos" with its note. The CSP gets `media-src 'self'`. Texts in `en.json` and
  `de.json`. Verify: `npm test` covers the length format (`0:04`, `1:15`, `1:02:03`); `StaticAssetsTest` checks the
  CSP; `npm run lint` and `npm run typecheck` are green.
- [x] 7.2 e2e (own `OPENFRAME_E2E_PORT`): upload a photo and the fixture clip, plus the HEVC fixture with the dev
  server's engine set to reject HEVC; the grid shows the clip with "0:02"; the detail view has a muted `<video>`
  that loads (`readyState` ≥ 1); the sound switch saves. Verify: `npm run e2e` is green and covers `web-admin`
  › Upload in the interface › Video the frame cannot play, › Videos in the overview › Clip in the grid, › Video in the
  detail view › Open a clip, › Sound of videos in the interface › Switch on the sound.

## 8. Documentation

- [x] 8.1 README: supported videos (containers, H.264 everywhere, HEVC and 4K depending on the device, "Most
  Compatible" on iPhones), playing to the end with next and previous, sound and Android's media volume, the 1 GiB
  limit, and the originals budget for shares with videos. `CHANGELOG` stays with release-please. Verify: the text
  reads correctly in the diff and names no real device, share or photo.

## 9. Checks

- [x] 9.1 Run `./gradlew check` and, in `webadmin/`, `npm run lint`, `npm run typecheck`, `npm test` and `npm run e2e`;
  run `openspec validate video-support`. Verify: all are green and the validator reports no warning.

## 10. Devices (each persistent device change only with the owner's consent at that moment)

- [x] 10.1 Add rows to `../openframe-private/DEVICE_TEST.md`, each with its spec reference, for the Lenovo and the
  Frameo:
  - probe results for 720p and 1080p H.264, 1080p HEVC and 4K H.264 clips (`photo-library` › Supported videos);
  - smooth playback of 720p and 1080p H.264 (dropped frames from `dumpsys gfxinfo`), and the fade in and out
    (`video-playback` › Video in the slideshow);
  - no black frame and no jump at the handover (› No black frame at the start);
  - a portrait clip upright in `fit` (› Presentation of a video › Portrait clip on a landscape frame);
  - sound off by default, on through the setting during playback (› Sound of videos);
  - pause and next during playback, from the frame and from Home Assistant (› Pause during playback, › Next and
    previous during playback);
  - display off by the schedule during a video, and the morning (› No playback while the display is off or dark);
  - the endurance run with every third item a clip of 10 s (› Resources of playback).

  Verify: the rows exist with their references, without names of real clips or places.
- [x] 10.2 Run the rows of 10.1 after the release, updating through the updater with the owner's consent for the update
  and for copying the test clips into the photo folder. Afterwards the test clips are removed with consent. Verify:
  results are entered, and anything that differs gets a finding in the private findings list.
  Done on 0.18.x and 0.19.0 except two rows, which stay open in the private checklist by the owner's decision of
  9 Dec 2026: the phone recording of the start of a video (no black frame) and the 24-hour endurance run with clips.

## Workflow follow-up

- After the release: a change in `ha-openframe` for a video marker on the card, playable videos in the media browser,
  and a switch for `videoSound`.
- Archive the change after the device rows of 10.2 are done.
