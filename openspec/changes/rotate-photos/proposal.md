# Proposal

## Why

Some photos and clips reach the frame on their side or upside down: a scan, a photo whose camera wrote no EXIF
orientation, a clip recorded with the phone held the wrong way. The frame shows them as the file says, and the user
can only choose their section. To fix such an item today, the user has to edit the file on a computer. For a photo of
a Nextcloud share they may not even be allowed to. The section editor is already where the user decides how the frame
shows an item, so turning it belongs there too.

## What Changes

- Every photo and video gets its own rotation: 0°, 90°, 180° or 270° clockwise. It applies on top of the EXIF
  orientation of a photo or the rotation stored in a video. Like the section, it is kept in the frame's index and
  never written to the file. So it works for photos of read-only sources, for every image format and for videos.
- The API gets `rotation` in the photo record and in `PATCH /photos/{id}`. A value other than the four quarter turns
  is rejected with 400 naming `rotation`.
- Width, height, section and presentation in the API describe the item as the frame shows it, after its rotation.
  When the rotation changes, the section's focus point turns with the picture, so it stays on the same spot.
  **BREAKING** for clients that read `width` and `height` as the file's dimensions after EXIF: for an item with its
  own rotation of 90° or 270° they are swapped. No item has a rotation before this change.
- Thumbnail, display size and full size are rendered turned. Their URLs change with the rotation, so browsers do not
  keep a stale image.
- The frame shows a turned photo at once if it is on screen, otherwise when it appears next. A turned video plays
  turned, with poster and moving picture showing the same part.
- The section editor of the web UI gets "Rotate left" and "Rotate right". The preview turns at once, and rotation and
  section are saved together with "Save". "Automatic" removes only the section and keeps the rotation.
- The detail view shows a turned video turned as well.
- A replaced file keeps the rotation under the same rule as the section: kept if the aspect ratio stays, dropped if
  it changes. Deleting and restoring a photo keeps its rotation.

Out of scope: free angles for straightening a horizon, mirroring, turning several selected photos at once, and
writing the rotation into the file.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `photo-library`:
  - New requirements "Rotation of a photo", "Section when the rotation changes" and "Rotation in the photo list".
  - "Rendered image sizes", "Section of a photo" and "Section when the file changes" refer to the turned picture,
    and the file rule covers the rotation.
  - "Restore from the trash" keeps the rotation.
- `slideshow-display`:
  - New requirement "Rotation of a photo" for photos and videos on the frame.
  - "Current part of the photo on screen" also covers a changed rotation.
- `web-admin`:
  - New requirements "Rotate in the section editor" and "Turned video in the detail view".

The video requirements of the change `video-support`, which is not archived yet, are not modified. The rotation of a
video is added as a new requirement in `slideshow-display` and `web-admin`, so the two changes can be archived in any
order.

## Impact

- `api/openapi.yaml`: `rotation` in `Photo` (required) and `PhotoPatch`; new descriptions of `width`, `height`,
  `Crop` and `Presentation`; the parameter `r` of `GET /photos/{id}/image` for caches only.
- `:core`: `PhotoEntry` gets the own rotation and the dimensions as shown; `Crop` gets the turn of its focus point;
  `RenderCache` puts the rotation in file names and image URLs; `MediaEngine.render` gets a `turn`;
  `ExifOrientation` composes a turn with an EXIF orientation; `LibraryRoutes` validates and applies `rotation`.
- `:android`: `AndroidMediaEngine` renders turned photos and video posters; the decoder process protocol carries the
  turn; `VideoLayer` adds the own rotation to the matrix.
- JVM fake `JvmMediaEngine` renders turned as well.
- Web UI: `SectionEditor`, `PhotoDetail`, `presentation.ts`, two icons, texts in `en.json` and `de.json`, regenerated
  API types.
- Index: the new field is optional. Older builds ignore it and show the item unturned (design.md, Risks).
- Rendered files of items without a rotation keep their names, so the update does not render the library again.
- Device checklist in `../openframe-private/`: rows for turned photos and videos on both frames.
- Home Assistant integration: unchanged. It shows the display size, which comes turned.
