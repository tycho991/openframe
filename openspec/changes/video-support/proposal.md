# Proposal

## Why

openframe shows photos only. Videos in the photo folder, in an upload or on a Nextcloud share are ignored, although
phones record short clips next to the photos and a frame that shows them is what the owner wants. Video was planned
from the start: `bootstrap-openframe-core` left it as a follow-up and `nextcloud-sync` put off videos from Nextcloud.

## What Changes

- **Videos join the library** from every source: the photo folder, uploads and remote sources. Accepted containers are
  MP4 (also `.m4v`), QuickTime (`.mov`), 3GP and WebM, told by their content. A video is accepted only if a decoder of
  the device plays its video track at its size and frame rate. Otherwise it is skipped as `unsupported`, for example
  HEVC at 4K on the Frameo. There is no transcoding.
- **Videos are items of the slideshow** like photos, with the same order, album, visibility, comment, place, section
  and fill mode, the same trash and the same delete and hide actions. The API keeps the word "photo" for every item.
  Each item gets a `mediaType` (`photo` or `video`), and a video also gets its length and a signed URL of the video
  itself.
- **Length (owner's decision):** a video plays once and to its end, however long it is. A video shorter than the
  interval keeps its last frame until the interval is over, so an item is on screen for the longer of the interval and
  the video's length. Next, previous and pause work during playback.
- **Sound (owner's decision):** videos play muted by default. A new setting `videoSound` turns sound on for all
  videos, at Android's media volume. A video never makes a sound while the display is off or dark.
- **Poster frame:** every video gets still images like a photo (thumbnail, display size, full size), taken from the
  video. The image endpoints keep answering with JPEG, so the web UI grid, the trash and Home Assistant's card and
  image entity keep working without a change.
- **Size limit:** a video file larger than 1 GiB is skipped as `too_large`, and its upload is rejected with 415
  `video_too_large`. There is no limit on the length.
- **Display off:** playback stops while the slideshow rests, and the same video plays from its start when the display
  goes on.
- **Web UI:** uploads accept videos. The grid marks videos with a play symbol and their length. The detail view plays
  the video muted, with controls, as the frame shows it. The settings get "Sound of videos", and texts say "photos and
  videos" where they mean both.
- **Separate process:** posters and metadata come from the decoding process as for photos. Playback runs in Android's
  media framework, which decodes in its own process. The app process never decodes video frames itself.

Not breaking: index files and settings without the new fields load as photos and with sound off. API clients that do
not know the new fields keep working, and every image URL still returns a JPEG.

## Capabilities

### New Capabilities

- `video-playback`: how the frame plays a video in the slideshow: its length, sound, pause, next and previous, playback
  errors, and playback while the display is off or dark.

### Modified Capabilities

- `photo-library`: supported formats include videos; video metadata (size after rotation, length, capture date,
  position), the 1 GiB limit, the poster in the rendered sizes, uploads of videos, trash entries with a video file.
- `remote-sources`: a sync takes videos as well; videos are downloaded whole before they are played, and an evicted
  original is fetched again before its video is shown.
- `slideshow-display`: a video item stays on screen for the longer of the interval and its length.
- `display-schedule`: while the slideshow rests no video plays, and on wake the video starts over.
- `kiosk-host`: video posters and metadata come from the decoding process; playback runs only in Android's media
  framework.
- `frame-settings`: the new setting `videoSound`.
- `admin-access`: the image signature also opens the video of the same item (a new requirement, so the existing one
  stays unchanged).
- `web-admin`: upload of videos, video marker in the grid, playback in the detail view, the sound setting.

## Impact

- `api/openapi.yaml`: `Photo.mediaType`, `Photo.durationMs`, `ImageUrls.video`, `Settings.videoSound` and the patch
  schema, `GET /photos/{photoId}/video` with byte ranges, the skip reasons, the 415 `video_too_large`, and descriptions
  that name videos. Then `npm run gen:api`.
- `:core`: `MediaFormat` next to `ImageFormat` (container detection by magic bytes), `PhotoEntry.mediaType` and
  `durationMs`, `MediaEngine` (probe and poster of a video), the folder lister, remote sync filter, upload checks and
  naming, the trash, the render cache (poster frame per size), `SlideshowController` (item time and the
  playback-ended report), `Settings.videoSound`, the video route.
- `:android`: `AndroidMediaEngine` with `MediaMetadataRetriever`, `MediaExtractor` and `MediaCodecList` (all API 21),
  the decoder protocol, `SlideRenderer` with a `TextureView` and `MediaPlayer` above the two `ImageView`s.
- `webadmin/`: `UploadPanel` (accepted types), `VirtualGrid` (marker), `PhotoDetail` (player), `SettingsView`, `en.json`
  and `de.json`, CSP `media-src 'self'`.
- `api/fixtures/limits.json`: the 1 GiB video limit.
- README: supported videos (H.264 everywhere; HEVC and 4K depend on the device), sound, storage of videos from sources
  and the originals budget.
- `ha-openframe`: keeps working unchanged, because it sees the poster. A video marker on the card and playable videos in
  the media browser follow as their own change in that repository after the release.
- Device checklist in `../openframe-private/`: playback, poster-to-video handover, rotation, sound, the endurance run
  with videos and the decoder capability check on both reference frames.
