# Spec Delta

## ADDED Requirements

### Requirement: Videos in the overview
The overview SHALL show a video by its thumbnail with a play symbol and its length in minutes and seconds, so that
videos and photos can be told apart. Selecting, hiding, deleting and moving to the trash SHALL work for videos as for
photos.

#### Scenario: Clip in the grid
- **WHEN** the overview shows a video of 75 seconds
- **THEN** its tile shows the thumbnail with a play symbol and "1:15"

### Requirement: Video in the detail view
The detail view of a video SHALL play it muted with the browser's controls, in the frame's aspect ratio with the same
black borders as the frame. It SHALL show the frame's part; where a section zooms in further than filling the frame's
aspect ratio needs, it SHALL show the smallest part around it that fills that ratio. Its data SHALL include the length.

#### Scenario: Open a clip
- **WHEN** the user opens a video in the detail view
- **THEN** the video can be played there without sound until the user turns it up, and the part shown is the one the
  frame shows

#### Scenario: Clip with a zoomed section
- **WHEN** the user opens a video whose section has the zoom 1.5
- **THEN** the detail view shows a larger part of the video than the frame, centred on the frame's part, and the
  section editor shows the zoom

### Requirement: Sound of videos in the interface
The settings SHALL offer "Sound of videos" as a switch for `videoSound`, with the note that the frame plays at
Android's media volume and stays silent while the display is off or dark.

#### Scenario: Switch on the sound
- **WHEN** the user switches on "Sound of videos" and saves
- **THEN** `videoSound` is on, and the next video on the frame plays with sound

## MODIFIED Requirements

### Requirement: Upload in the interface
It SHALL be possible to upload photos and videos by file selection and by drag and drop, optionally into an existing album at any depth or into a new album, also below an existing one. Progress SHALL be visible per file. Errors SHALL be reported per file without aborting the other uploads. With "New album" chosen, the upload SHALL NOT start before the new album has a name, and the name field SHALL say so.

#### Scenario: Partial failure
- **WHEN** the user uploads five files, one of which is a text file
- **THEN** four are uploaded and an error message appears for the text file

#### Scenario: New sub-album
- **WHEN** the user uploads a photo into a new album `2025` below `family`
- **THEN** the photo appears in the album `family/2025`

#### Scenario: New album without a name
- **WHEN** the user chooses "New album", adds a photo and leaves the name empty
- **THEN** "Start upload" is disabled, the name field says that a name is needed, and nothing is uploaded

#### Scenario: Video the frame cannot play
- **WHEN** the user uploads a photo and a video that the frame cannot play
- **THEN** the photo is uploaded, and the video's row says that the frame cannot play this video
