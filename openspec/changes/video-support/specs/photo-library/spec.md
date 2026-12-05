# Spec Delta

## ADDED Requirements

### Requirement: Supported videos
The library SHALL accept videos in the containers MP4 (also `.m4v`), QuickTime (`.mov`), 3GP and WebM, told by the
content, not by the file name. A video SHALL be accepted only if the device has a decoder that plays its video track
at its size and frame rate. A video the device cannot play SHALL be skipped with the reason `unsupported`. A video
without a video track SHALL be skipped as `corrupt`.

#### Scenario: Phone clip
- **WHEN** an MP4 file with H.264 video at 1920 × 1080 and 30 frames per second lies in the photo folder
- **THEN** the library accepts it as a video

#### Scenario: Codec the device cannot play
- **WHEN** a QuickTime file with HEVC video at 3840 × 2160 lies in the folder of a frame without a decoder for that
  size
- **THEN** it is not added to the index and appears in the list of skipped files with the reason "not supported"

#### Scenario: Size off the decoder's alignment
- **WHEN** an MP4 file with H.264 video at 1066 × 800 lies in the folder of a frame whose H.264 decoder declares
  sizes in steps of 8 pixels and plays 1072 × 800
- **THEN** the library accepts it as a video

#### Scenario: Sound only
- **WHEN** an MP4 file holds only an audio track
- **THEN** it appears in the list of skipped files with the reason "damaged"

### Requirement: Metadata of videos
For every video the index SHALL hold the same data as for a photo, and its length. Width and height SHALL be those
after the rotation stored in the file. The capture date SHALL come from the file's creation time, falling back to the
file date, and the position from the file's location, if present.

#### Scenario: Portrait clip
- **WHEN** a video of 1920 × 1080 pixels with a rotation of 90° and a length of 12.5 seconds is imported
- **THEN** the index holds 1080 × 1920 and a length of 12,500 milliseconds

#### Scenario: Clip with a location
- **WHEN** a video whose file holds the location 43.3188° N, 11.3308° E is imported
- **THEN** the index holds this position for the video, and it gets a place name like a photo

### Requirement: Video size limit
A video file larger than 1 GiB SHALL be skipped with the reason `too_large`; an upload of such a file SHALL be rejected
with 415 and the error code `video_too_large`, without keeping any part of it. The length of a video SHALL NOT be
limited.

#### Scenario: Large video in the folder
- **WHEN** a video file of 1.5 GiB is copied into the photo folder
- **THEN** it is listed as skipped with the reason `too_large`

#### Scenario: Upload over the limit
- **WHEN** a video of 1.2 GiB is uploaded
- **THEN** the API answers 415 with `video_too_large` and the photo folder holds no part of it

### Requirement: Poster of a video
The rendered sizes of a video SHALL be taken from a frame of the video: the display size from its first frame, the
thumbnail and the full size from the frame at one second, or at half its length if it is shorter than two seconds.
They SHALL be JPEG like those of a photo.

#### Scenario: Thumbnail of a clip
- **WHEN** the admin interface fetches the thumbnail of a video of 10 seconds
- **THEN** it receives a JPEG of the frame at one second with a longest edge of 400 px

#### Scenario: Display size of a clip
- **WHEN** the display size of a video is rendered
- **THEN** it shows the video's first frame with the video's section or the fill mode, at screen resolution

### Requirement: Video of an item through the API
Every video in the photo list SHALL carry its length and a signed URL of its file. The API SHALL serve that file with
its media type and with byte ranges, to a client with a token or with the item's image signature. For a photo it SHALL
answer 404.

#### Scenario: Browser plays a video
- **WHEN** a browser fetches the video URL from the photo list with a `Range` header
- **THEN** the API answers 206 with the requested bytes and the video's media type

#### Scenario: Video URL of a photo
- **WHEN** a client fetches the video of an item that is a photo
- **THEN** the API answers with 404

## MODIFIED Requirements

### Requirement: Supported formats
The library SHALL accept JPEG, PNG, WebP and GIF, and the videos of "Supported videos". GIF SHALL be taken over as a still image from its first frame. HEIC/HEIF SHALL be accepted only if the device can decode it. Other files SHALL be ignored without aborting the import. Files with an image or video extension that cannot be accepted (undecodable format or damaged file) SHALL appear, with relative path and reason, in a list of skipped files that the API provides.

#### Scenario: Mixed folder
- **WHEN** the photo folder contains `a.jpg`, `b.png`, `note.txt` and `c.mp4`, and the device can play `c.mp4`
- **THEN** the library accepts `a.jpg` and `b.png` as photos and `c.mp4` as a video, and ignores `note.txt`

#### Scenario: HEIC on an old device
- **WHEN** a HEIC file lies in the folder on a device with Android 6
- **THEN** it is not added to the index and appears in the list of skipped files with the reason "not supported"

#### Scenario: Large progressive JPEG on an old device
- **WHEN** a progressive JPEG of 4800 × 3000 pixels lies in the folder on a device with Android 5, whose decoder cannot decode it at any sample size
- **THEN** it appears in the list of skipped files with the reason "not supported", not as a damaged file

### Requirement: Upload
It SHALL be possible to upload photos and videos through the API, one or several, optionally into an album. Uploads SHALL be streamed to disk instead of being held in memory. File names and album paths SHALL be sanitized so that no file can end up outside the photo folder. An album path SHALL have one or more folder levels separated by `/` and at most 255 characters. An upload after which less free storage than the storage reserve would remain SHALL be rejected.

#### Scenario: Upload into album
- **WHEN** two JPEG files are uploaded with the album `family`
- **THEN** they lie in `family/`, are in the index immediately and the response contains their IDs

#### Scenario: Upload of a video
- **WHEN** an MP4 video the device can play is uploaded with the album `family`
- **THEN** it lies in `family/`, is in the index immediately as a video and the response contains its ID

#### Scenario: Upload into a sub-album
- **WHEN** a JPEG file is uploaded with the album `family/2025`
- **THEN** it lies in `family/2025/` and belongs to the album `family/2025`

#### Scenario: Album path too long
- **WHEN** a file is uploaded with an album path of more than 255 characters
- **THEN** the API answers with 400 naming the field `album` and stores nothing

#### Scenario: Path traversal
- **WHEN** a file named `../../evil.jpg` is uploaded, or a file is uploaded into the album `../../x` or `a/../../x`
- **THEN** it ends up sanitized in a folder below the photo folder or the upload is rejected with 400, and no file is created outside the photo folder

#### Scenario: Same name
- **WHEN** a file is uploaded whose name already exists in the target folder
- **THEN** the existing file is not overwritten, instead the new file receives a unique name

#### Scenario: Unsupported format
- **WHEN** a file is uploaded that has no supported format, or a video the device cannot play
- **THEN** the API answers with 415 and stores nothing

#### Scenario: Storage full
- **WHEN** less free storage than the storage reserve would remain after an upload
- **THEN** the API answers with 507, stores nothing and leaves no partial file behind

### Requirement: Names of uploaded files
The name of an uploaded file SHALL be shortened to at most 200 bytes in UTF-8 without splitting a code point, keeping its image or video extension. If a level of the album path exists as a file, the API SHALL answer with 400 `invalid_album` naming the field `album`. If one file of an upload of several cannot be stored, no file of the request SHALL stay and the library SHALL be unchanged.

#### Scenario: Long name in another script
- **WHEN** a file named with 90 Japanese characters and `.jpg` is uploaded
- **THEN** it is stored with a name of at most 200 bytes that ends in `.jpg`

#### Scenario: Emoji at the cut
- **WHEN** a file is uploaded whose name has an emoji of one code point where it would be cut
- **THEN** the stored name has the whole emoji or none of it, and is valid UTF-8

#### Scenario: Album level is a file
- **WHEN** a file is uploaded into the album `family/2025` and `family` is a file in the photo folder
- **THEN** the API answers with 400 `invalid_album` naming the field `album` and stores nothing

#### Scenario: Second file fails
- **WHEN** two files are uploaded and the second cannot be put in place
- **THEN** neither file is in the photo folder or in the index, and the library version is unchanged

### Requirement: Photo list through the API
The API SHALL deliver the photos page by page, filterable by album and visibility and sortable by capture date or name. The album filter SHALL include the album's sub-albums unless only the album itself is asked for. Every entry SHALL contain ID, media type, album, visibility, dimensions, capture date, image version and server-signed URLs for the thumbnail and the display size. A library of 10,000 photos SHALL page without noticeable delay.

#### Scenario: Fetch page
- **WHEN** page 2 with 100 entries from the album `holiday` is fetched
- **THEN** the response contains at most 100 photos from `holiday` and its sub-albums, the total count and a link to the next page

#### Scenario: Only the album itself
- **WHEN** the photos of the album `holiday` are fetched without sub-albums
- **THEN** the response contains only photos that lie directly in `holiday/`

#### Scenario: Video in the list
- **WHEN** the list contains a video of 12.5 seconds
- **THEN** its entry has the media type `video`, the length 12,500 milliseconds, a thumbnail URL that returns a JPEG and a video URL

### Requirement: Entries of the trash
Only a folder directly in `.trash` whose name has the form of a trash entry SHALL count as one; the frame SHALL leave every other file and folder in `.trash` alone, never list, move or delete it, and SHALL NOT follow symbolic links there. An entry SHALL hold exactly one image or video file; an entry with none or several SHALL be listed as damaged and SHALL NOT be restorable.

#### Scenario: A folder of the user's own
- **WHEN** the user has copied a folder `.Trash` with files into `.trash` over USB
- **THEN** the trash does not list it, and no purge or restore touches it

#### Scenario: Entry with two files
- **WHEN** a second image file is copied into the folder of a trash entry over USB
- **THEN** the trash lists the entry as damaged, and restoring it reports it as failed and moves nothing

#### Scenario: Deleted video
- **WHEN** a video is deleted and then restored from the trash
- **THEN** the trash lists it with a thumbnail from the video, and after the restore it is back in its album as a video
