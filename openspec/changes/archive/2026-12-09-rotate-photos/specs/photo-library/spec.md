# Spec Delta

## ADDED Requirements

### Requirement: Rotation of a photo
It SHALL be possible to set a photo's own rotation through the API: 0, 90, 180 or 270 degrees clockwise, applied on top of the EXIF orientation of a photo or the rotation stored in a video. Any other value SHALL be rejected with 400 naming `rotation`. A photo without one SHALL have 0. The rotation SHALL survive restarts and rescans and SHALL be possible for photos of read-only sources too, without writing to the file or the source.

#### Scenario: Turn a photo on its side
- **WHEN** a client sets the rotation 90 on a photo of 4000×3000 pixels after EXIF rotation
- **THEN** the photo carries the rotation 90, its file is unchanged, and the slideshow shows it turned clockwise, at once if it is on screen, otherwise when it appears next

#### Scenario: Invalid rotation
- **WHEN** a client sets the rotation 45
- **THEN** the API answers with 400 and names `rotation`, and the photo keeps its previous rotation

#### Scenario: Turn back
- **WHEN** a client sets the rotation 0 on a photo with the rotation 270
- **THEN** the photo is shown as its file and EXIF orientation say

#### Scenario: Video of a share
- **WHEN** a client sets the rotation 180 on a video of a remote source
- **THEN** the video carries the rotation, and nothing is written to the source

### Requirement: Section when the rotation changes
When only a photo's rotation changes, its section SHALL turn with the picture: the focus point SHALL stay on the same spot of the picture, and the zoom SHALL stay. When a client sets rotation and section in one change, the section SHALL be taken as given, in the coordinates of the new rotation. A photo without a section SHALL stay without one.

#### Scenario: Turn a photo with a section
- **WHEN** a photo with the rotation 0 has the section x 0.5, y 0.2, zoom 1.5 and a client sets only the rotation 90
- **THEN** the photo has the rotation 90 and the section x 0.8, y 0.5, zoom 1.5

#### Scenario: Rotation and section together
- **WHEN** a client sets the rotation 90 and the section x 0.3, y 0.4, zoom 1 in one change
- **THEN** the photo has the rotation 90 and the section x 0.3, y 0.4, zoom 1

### Requirement: Rotation in the photo list
Every entry of the photo list SHALL contain the photo's rotation. Its width, height, section and presentation SHALL describe the photo as the frame shows it, after the rotation. The URLs of thumbnail, display size and full size SHALL change whenever the rotation changes.

#### Scenario: Turned landscape photo
- **WHEN** a client fetches a photo of 4000×3000 pixels after EXIF rotation that has the rotation 90
- **THEN** its entry has the rotation 90, width 3000 and height 4000

#### Scenario: Turned upside down, new images
- **WHEN** a client has cached a photo's thumbnail and full size and the photo's rotation is changed from 0 to 180
- **THEN** the photo list gives different URLs for both, and fetching them returns the turned images

## MODIFIED Requirements

### Requirement: Rendered image sizes
The library SHALL provide a thumbnail (longest edge 400 px), a display size and a full size for every photo. The display size SHALL be the part of the photo the frame shows, at screen resolution and never larger than that part of the original. The full size SHALL be the uncropped photo with a longest edge of at most 2048 px, never larger than the original. All sizes SHALL be EXIF-rotated, turned by the photo's own rotation and cached. The response SHALL be cacheable for the long term.

#### Scenario: Portrait photo on a landscape frame
- **WHEN** a photo of 3000×4000 pixels is rendered on a frame with 1920×1200 in `landscape` in the fill mode `fill`
- **THEN** the display size is 1920×1200 pixels and shows the middle 3000×1875 pixels of the photo

#### Scenario: Portrait photo with borders
- **WHEN** the same photo is rendered in the fill mode `auto`
- **THEN** the display size is 1200×1200 pixels and shows the middle 3000×3000 pixels of the photo; the borders are not part of the image

#### Scenario: Turned portrait photo
- **WHEN** a photo of 3000×4000 pixels with the rotation 90 is rendered on a frame with 1920×1200 in `landscape` in the fill mode `fill`
- **THEN** the display size is 1920×1200 pixels and shows the whole photo turned clockwise, as a picture of 4000×3000 pixels, cropped at the top and bottom of the turned picture

#### Scenario: Fetch thumbnail
- **WHEN** the admin interface fetches a photo's thumbnail
- **THEN** it receives a JPEG with a longest edge of 400 px and `Cache-Control: immutable`

#### Scenario: Repeated request
- **WHEN** the same thumbnail is requested a second time with `If-None-Match`
- **THEN** the API answers with 304 without rendering again

### Requirement: Section of a photo
It SHALL be possible to set and remove a photo's section through the API: a focus point `x`, `y` (fractions of width and height of the photo as shown, after EXIF rotation and its own rotation, 0 to 1) and a zoom (greater than 0, at most 4). Invalid values SHALL be rejected with 400 and the field. The section SHALL survive restarts and rescans and SHALL be possible for photos of read-only sources too, without writing to the source.

#### Scenario: Set a section
- **WHEN** a client sets the section x 0.5, y 0.2, zoom 1.5 on a photo
- **THEN** the photo carries this section, and the slideshow shows it with it at once if the photo is on screen, otherwise when it appears next

#### Scenario: Invalid focus point
- **WHEN** a client sets a section with x 1.2
- **THEN** the API answers with 400 and names `crop.x`, and the photo keeps its previous section

#### Scenario: Remove a section
- **WHEN** a client removes a photo's section
- **THEN** the photo has no section, and the fill mode applies to it again

#### Scenario: Photo of a share
- **WHEN** a client sets a section on a photo of a remote source
- **THEN** the photo carries the section, and nothing is written to the source

#### Scenario: Section of a turned photo
- **WHEN** a client sets the section x 0.5, y 0.1, zoom 1 on a photo with the rotation 90
- **THEN** the frame shows the part around the top of the turned picture, which is the left edge of the file's picture

### Requirement: Section when the file changes
If a photo's file is replaced by one with the same aspect ratio (within 1 %), the photo SHALL keep its section and its rotation. If the aspect ratio changes, the section and the rotation SHALL be removed, because the focus point would refer to another picture and the file may have been turned elsewhere.

#### Scenario: Edited photo of the same size
- **WHEN** a photo with a section and the rotation 90 is replaced by an edited file of the same dimensions
- **THEN** its image version increases and its section and rotation are kept

#### Scenario: Photo cropped elsewhere
- **WHEN** a photo of 4000×3000 pixels with a section is replaced by a file of 3000×3000 pixels at the same path
- **THEN** the photo has no section any more, and the fill mode applies to it

#### Scenario: Photo turned elsewhere
- **WHEN** a photo of 4000×3000 pixels with the rotation 90 is replaced by a file of 3000×4000 pixels at the same path
- **THEN** the photo has the rotation 0 and no section, and is shown as the new file says

### Requirement: Restore from the trash
Every paired device SHALL be able to restore one or several trash entries. A restored photo SHALL return to its path with its ID, a new image version, its hidden state, comment, section, rotation and quarantine, and SHALL be in the index at once. A missing album folder SHALL be created again. On a taken path the photo SHALL get a unique name and so a new ID, keeping its state. An entry that cannot be restored SHALL stay in the trash. In safe mode restoring SHALL answer 503 `safe_mode`.

#### Scenario: Restore a hidden photo with a comment
- **WHEN** a hidden photo with a comment, a section and the rotation 90 is deleted and then restored
- **THEN** it has its old ID, a new image version, is hidden, and has its comment, section and rotation, and the slideshow never showed it in between

#### Scenario: Path taken meanwhile
- **WHEN** `holiday/beach.jpg` is deleted, a new `holiday/beach.jpg` is uploaded, and the deleted one is restored
- **THEN** the upload keeps its name, and the restored photo is `holiday/beach (1).jpg` with a new ID and its old state

#### Scenario: Album folder gone
- **WHEN** the only photo of the album `trip/2024` is deleted, the empty folder is removed over USB, and the photo is restored
- **THEN** the folder `trip/2024` exists again and the photo belongs to the album `trip/2024`

#### Scenario: Album folder in another letter case
- **WHEN** the only photo of `Trip` is deleted, the folder is removed, a photo is uploaded into the album `trip`, and the deleted photo is restored
- **THEN** it lies in the folder `trip` and belongs to the album `trip`

#### Scenario: Restore after a restart
- **WHEN** a photo is deleted and the frame restarts before it is restored
- **THEN** it is still in the trash and is restored with its ID and state

#### Scenario: Safe mode
- **WHEN** a client restores a trash entry while the frame is in safe mode
- **THEN** the API answers 503 with `safe_mode` and the entry stays in the trash
