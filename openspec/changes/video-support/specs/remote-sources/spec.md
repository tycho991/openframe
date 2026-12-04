# Spec Delta

## ADDED Requirements

### Requirement: Videos from sources
A sync SHALL download a video whole before it can be shown. A video whose listed size is larger than 1 GiB SHALL be
remembered as `too_large` without a download. A downloaded video the device cannot play SHALL be remembered with its
size and time as not supported and SHALL NOT be downloaded again while they stay the same.

#### Scenario: Clip on a share
- **WHEN** an MP4 video the device can play is added to the folder of a source and a sync runs
- **THEN** it is downloaded, enters the index as a video and joins the slideshow

#### Scenario: Large video on a share
- **WHEN** the folder of a source lists a video of 2 GiB
- **THEN** it is reported as too large and nothing of it is downloaded

#### Scenario: HEVC on an old frame
- **WHEN** a source lists a HEVC video that the frame cannot play
- **THEN** it is downloaded once, reported as not supported, and not downloaded again while its size and time stay the
  same

### Requirement: Original of a video before it is shown
A video of a source SHALL be shown only while its original is on the device. When the original of an upcoming video
has been removed to keep the storage budget, the frame SHALL fetch it again as part of rendering ahead, and SHALL show
the items after it until it is there.

#### Scenario: Original removed by the budget
- **WHEN** the next item is a video of a source whose original was removed to keep the source's storage budget
- **THEN** the frame shows the item after it and downloads the video's original, and the video is played when it comes
  up again in the order after the download

## MODIFIED Requirements

### Requirement: Sync of a folder
A sync SHALL list the source's folder (and its subfolders if included) and make the photos of the source match the image and video files found there. Formats are those of `photo-library`. The folder path below the source's folder SHALL be the album, as for local photos, so folders of the same path in different sources are one album. Other files SHALL be ignored.

#### Scenario: New photo
- **WHEN** a photo is added to the folder of a source and a sync runs
- **THEN** it is downloaded, enters the index and joins the slideshow

#### Scenario: Same album name in two sources
- **WHEN** two sources both have a folder `holiday` with photos
- **THEN** the photos of both belong to the album `holiday`

#### Scenario: Nested subfolders as sub-albums
- **WHEN** the folder of a source holds `holiday/2024/may/beach.jpg` and subfolders are included
- **THEN** the photo belongs to the album `holiday/2024/may`, a sub-album of `holiday/2024` and `holiday`

#### Scenario: Other files
- **WHEN** the folder of a source holds `notes.txt` and `clip.mp4`
- **THEN** `notes.txt` is ignored and `clip.mp4` is taken as a video
