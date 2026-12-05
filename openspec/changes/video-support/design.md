# Design

## Context

See proposal.md for the motivation and the owner's decisions (play to the end, muted by default, all sources). What is
in place shapes the approach:

- `ImageFormats` (`core/.../platform/MediaEngine.kt`) decides by extension which files are looked at and by magic
  bytes what they are. HEIF is told apart from other ISO-BMFF files by its `ftyp` brands. The folder lister, the remote
  sync filter, uploads and the trash all ask `hasImageExtension`.
- `MediaEngine` has `probe`, `readMetadata`, `canDecode` and `render`. On Android it runs in the `:decode` process
  behind `RemoteMediaEngine` and `DecoderProtocol`, with a 60 s watchdog. The JVM fake uses ImageIO, TwelveMonkeys and
  metadata-extractor.
- `PhotoEntry` has no media type. It is stored through `StoreJson` (`ignoreUnknownKeys`, `encodeDefaults`), so a new
  field with a default loads from old files, and an older app ignores it.
- `SlideshowController` emits `SlideState.Showing(photo, file, step, seq)`, where `file` is the rendered display JPEG.
  One global timer (`armTimer`) sends `Tick` after the interval. Resume and every photo change arm a full interval.
- `SlideRenderer` shows photos in two stacked `ImageView`s, at most two bitmaps, and does transitions with
  `ViewPropertyAnimator` without a hardware layer.
- `RenderCache` renders THUMB, DISPLAY and FULL through `engine.render`, and `OriginalsStore` keeps the originals of
  remote sources within a budget per source.
- Image responses are `FileBody`, and `NanoHttpServer` already serves byte ranges for every `FileBody`.
- `:android` uses the framework only, minSdk 21. `:core` is checked against API 21.

## Goals / Non-Goals

**Goals:**

- A video is an item like a photo in the index, the order, the albums, the trash, the API and the web UI. Only
  probing, rendering a poster and showing on the frame know the difference.
- Everything except the actual playback is testable on the JVM: detection, probe results, size limits, the item time,
  the playback reports, the watchdog, the API, and the web UI.
- No new dependency in `:android` or `:core`.

**Non-Goals:**

- Transcoding, or streaming from a source.
- Animated GIFs (they stay still images).
- Live Photos as one item (the `.mov` of a Live Photo is a video of its own).
- A volume of openframe's own, and a sound switch per video.
- Changes in ha-openframe (see the proposal).

## Decisions

### 1. One item type with a media type

`PhotoEntry` gets `mediaType: MediaType = PHOTO` (`PHOTO`, `VIDEO`) and `durationMs: Long? = null`. The API's `Photo`
gets `mediaType` and `durationMs`, and `ImageUrls` gets `video` (`null` for a photo), all required in responses.

Alternative: a separate video entry with its own list and endpoints. Rejected: the order, albums, visibility, comment,
place, section, trash, batch changes and the Home Assistant integration would all need a second path. The word
"photo" stays in names and paths, as the proposal says.

### 2. Containers by magic bytes, playability by the device's decoders

`ImageFormat` becomes `MediaFormat` with a kind: the image formats and `MP4`, `QUICKTIME`, `THREE_GPP`, `WEBM`.
`detect` tells them apart by their `ftyp` brands (`isom`, `iso2`, `mp41`, `mp42`, `avc1`, `M4V `, `qt  `, `3gp*`,
`3g2*`, next to the HEIF brands already known) and by the EBML header `1A 45 DF A3` with DocType `webm`. The extension
list grows by `mp4`, `m4v`, `mov`, `3gp`, `webm`; `hasImageExtension` becomes `hasMediaExtension`.

The Android probe of a video runs in `:decode`:

- `MediaMetadataRetriever` gives width, height, rotation (API 17), length, creation date and ISO 6709 location.
- `MediaExtractor` gives the video track's format.
- `MediaCodecList(REGULAR_CODECS).findDecoderForFormat` and `VideoCapabilities.areSizeAndRateSupported` (all API 21)
  decide whether a decoder plays the track. On API 21 `findDecoderForFormat` fails when the format holds
  `KEY_FRAME_RATE`, so the frame rate is removed from the format and checked through the capabilities.
- Both checks take the track's size rounded up to the decoder's `widthAlignment` and `heightAlignment`: a decoder
  rejects sizes off its alignment (8 × 8 on the Frameo's H.264 decoder), but an H.264 or HEVC stream is coded in
  whole blocks and cropped, so the decoder plays 1066 × 800 as 1072 × 800. If `findDecoderForFormat` finds no
  decoder for the size itself, it is asked again with the size rounded up for each decoder of the type in turn.
- The chosen decoder must also list the track's profile in its `profileLevels`: an H.264 High-profile clip is
  `UNSUPPORTED` on a decoder that plays only Baseline, as the software decoder of the API 21 emulator does. The
  profile comes from `KEY_PROFILE` or, for H.264, from the sequence parameter set in `csd-0`; without one, the check
  is left out.

A video with no decoder is `UNSUPPORTED`. A file with no video track, or with no length, is `CORRUPT`.

Alternative: accept every container and find out at playback. Rejected: unplayable files would only fail on screen,
over and over, and the user would never see why. With the probe they appear in the skipped list.

`canDecode(format)` stays true for video containers, because the header alone does not tell the codec. A remote
video is therefore downloaded before it can be judged (spec `remote-sources` › Videos from sources › HEVC on an old
frame).

### 3. Poster frames through `render`

`MediaEngine.render` gets a `frame: PosterFrame` (`FIRST`, `PREVIEW`) that is ignored for images. The render cache
passes `FIRST` for DISPLAY and `PREVIEW` for THUMB and FULL. `PREVIEW` is the frame at 1 s, or at half the length below
2 s. On Android, `getFrameAtTime` (`OPTION_CLOSEST` for the first frame, `OPTION_CLOSEST_SYNC` for the preview)
returns the rotated frame as a bitmap. The existing region and scaling code then turns it into the JPEG, so section
and fill mode work as for photos. `DecoderProtocol.RENDER` carries the new field.

Why the first frame for DISPLAY: the frame fades to the poster and then hands over to the playing video. When both
show the same frame, the handover has no jump. Thumbnails take a later frame because many clips start black.

### 4. Playback on a `TextureView` with the framework's `MediaPlayer`

`activity_display.xml` gets a `TextureView` above `photo_a`/`photo_b` and below the overlays, invisible by default.
`SlideRenderer` gains a `VideoLayer`:

1. The poster is shown with the normal transition in an `ImageView`.
2. When the transition ends, `MediaPlayer` (stream `STREAM_MUSIC`) prepares the file asynchronously on the texture's
   surface.
3. `setTransform` applies a matrix that maps the presentation window (`Presentation.of`, as for the poster) onto the
   screen.
4. On `MEDIA_INFO_VIDEO_RENDERING_START` (API 17) the texture becomes visible over the poster.
5. When the video leaves the screen or has ended, `TextureView.getBitmap()` captures the frame on screen into the
   current `ImageView`, in place of the poster bitmap. The texture is hidden and the player released, and the next
   transition starts from that bitmap. At most two bitmaps stay alive.

Alternatives:

- `SurfaceView`/`VideoView` cannot be faded or slid on API 21 and punch a hole into the view hierarchy, so transitions
  and the overlays (caption, clock, hint, dark) would break.
- ExoPlayer/Media3 is AndroidX-era and an external dependency, which is not allowed in `:android`.
- Decoding with `MediaCodec` into our own surface would decode in the app process, against `kiosk-host`, and would
  mean writing a player.

`MediaPlayer` decodes in Android's media server process. Its `MEDIA_ERROR_SERVER_DIED` is a playback error like any
other.

Rotation: the probe stores the track's rotation in the index (`PhotoEntry.rotation`, not part of the API), and the
display gets it with the item. Some platforms rotate the video on the surface texture, others do not: on the API 21
emulator `onVideoSizeChanged` reports the already rotated size while the texture's transform holds no rotation, so
the video would play sideways. The layer therefore adds the stored rotation to the matrix unless the texture's
transform already carries it. This is a device test row.

### 5. Item time in the controller

`SlideState.Showing` gets `video: File?`: the original to play, or `null` for a photo. `FrameCore` exposes
`videoStarted(seq)`, `videoEnded(seq)` and `videoFailed(seq)` to the display (direct calls, not HTTP, like the gestures).
For a video item the controller sends `Tick` only when both hold:

- the interval has passed since the item appeared or the last resume;
- the end has been reported, or the watchdog has fired.

The watchdog counts only the time the video is playing, since `videoStarted` and without pauses, and fires at
`durationMs + 30 s`. If `videoStarted` does not come within 30 s of the poster being on screen, that counts as a
failure. `videoFailed` and a watchdog failure go the existing `reportUndecodable` way: the next item is shown at once,
without waiting for the rest of the interval, and the error is logged. A hanging video is an error, not a photo that
stays until the interval is over.

Pause, rest and wake reuse the existing commands. The renderer collects `paused` and `resting` and pauses, stops or
restarts the player. On wake, `Showing` is emitted again for the same item, which starts the video from its beginning
(spec `display-schedule` › Slideshow rests while the display is off › Video in the evening).

### 6. A video is ready only with its original

`CachedDisplayImages.ready` holds for a video only when its display poster is rendered and its original is on disk: the
file itself for local items, the `OriginalsStore` entry for remote ones. Rendering ahead fetches a missing original as
it does today for a missing display size. `OriginalsStore` pins the originals of the item on screen and the next item,
so the budget never removes a video that is about to play or is playing.

### 7. Sound

`Settings.videoSound: Boolean = false`. The renderer sets the player's volume to 0 or 1 and collects the setting, so a
change applies to a running video. Android's media volume stays the user's: openframe does not write it, and no audio
focus is requested because nothing else on a kiosk plays sound.

### 8. Size limit

`MAX_VIDEO_BYTES = 1 GiB`, also in `api/fixtures/limits.json` under `media.maxVideoBytes`.

- Local scan: the file size is compared before the probe.
- Remote sync: the listed size is compared before the download (`too_large`, no download).
- Upload: the copy of one part stops at 1 GiB + 1 byte. The part is removed and the request answers 415 with
  `video_too_large`, or with `image_too_large` when the part's header is an image, which the pixel limit rejects anyway.

### 9. API

- `GET /photos/{photoId}/video` with access `TOKEN_OR_IMAGE_SIGNATURE`, the signature of the same photo ID. It answers
  a `FileBody` of the original with `video/mp4`, `video/quicktime`, `video/3gpp` or `video/webm`, ETag and
  `immutable` caching like the image endpoint when `v` matches, and 404 `not_a_video` for a photo. Byte ranges come
  from `NanoHttpServer`.
- Upload errors: 415 `unsupported_video` for a video the frame cannot play, so the web UI can say so (spec `web-admin`
  › Upload in the interface › Video the frame cannot play), and 415 `video_too_large`.
- `SkippedFile.reason` keeps its four values.
- Descriptions of upload, the photo list and the image endpoint name videos.

ha-openframe's contract copy is pinned to an older release and its client reads dictionaries, so the new required
response fields do not break it.

### 10. JVM fake and fixtures

`JvmMediaEngine` reads MP4 and QuickTime metadata with metadata-extractor (dimensions, rotation, duration, creation
time, location). It has a configurable set of playable codecs, to test `unsupported`, and renders a poster as a flat
grey JPEG of the presentation size. The JVM cannot decode video, and the tests only need the geometry. Fixtures are a
few tiny clips (under 50 KB each: H.264 MP4, rotated MP4, HEVC MOV, WebM, audio-only MP4) generated once with `ffmpeg`.
They are committed under `core/src/test/resources/`, and the command is recorded in a README next to them. They also
serve the dev server and the web UI's e2e tests.

### 11. Web UI

- `UploadPanel` accepts `video/mp4,video/quicktime,video/3gpp,video/webm,.mov,.m4v,.3gp`.
- `VirtualGrid` draws a play symbol and the length on video tiles.
- `PhotoDetail` puts a `<video muted controls playsinline preload="metadata">` with `poster` = display URL inside the
  same presentation box as the image (`presentation.ts` window, overflow hidden), with `object-fit: cover` and an
  `object-position` from the section, so it shows the frame's part. CSS cannot zoom a `<video>` without scaling its
  controls with it, so a section that zooms in further than `cover` shows the smallest part around it that fills the
  frame's ratio; the section editor shows the zoom.
- `SettingsView` gets the sound switch.
- `StaticAssets` adds `media-src 'self'` to the CSP.
- Texts in `en.json`/`de.json` say "photos and videos" where they mean both.

## Risks / Trade-offs

- [The TextureView costs one GPU copy per frame, which may drop frames on the Frameo or the Lenovo] → Device test rows
  for 720p and 1080p H.264 on both frames. If a frame cannot keep up, a follow-up change can use a `SurfaceView` there
  with a cut instead of a transition. The probe's capability check already rejects sizes the decoder claims it cannot
  play.
- [iPhones record HEVC by default, which the reference frames may not play smoothly or at all] → The probe rejects
  what the decoders do not claim, and the README advises "Most Compatible" (H.264) in the camera settings.
- [A long video holds the slideshow, which is the owner's choice] → Next and previous work during playback. The README
  says so.
- [Videos fill the originals budget of a source (default 2,000 MB) quickly, so originals are evicted and downloaded
  again when their video comes up] → The README advises a larger budget for shares with videos, and the pin keeps
  playing and upcoming videos.
- [`getFrameAtTime` returns a full-size bitmap (about 33 MB at 4K) in `:decode`] → Only sizes a decoder of the device
  claims are probed further. An out-of-memory error renders nothing and skips the item for that turn, as for photos.
- [`MediaMetadataRetriever` can hang on damaged files] → The existing 60 s watchdog of `:decode` ends it, and the file
  counts as `crashed`.
- [A rotated video may appear sideways on a device whose surface texture ignores the rotation] → The fallback in
  decision 4 and a device test row with a portrait clip.

## Migration Plan

Index files and settings load with the defaults (`PHOTO`, `durationMs` null, `videoSound` false), so nothing has to be
converted. The first scan or sync after the update finds the videos that were ignored before.

Rollback to an older version: it ignores the new fields. Its scan no longer sees video files as images and removes
their entries, and their rendered posters become orphans that the render cache's budget removes.
