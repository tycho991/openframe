# Spec Delta

## MODIFIED Requirements

### Requirement: Undecodable formats are not downloaded
When the first bytes of a file show a format the device cannot decode, such as HEIC before Android 9, the frame SHALL
end its download and remember the file with its size and time as not supported. The format SHALL be told by the
content, not by the file name. The frame SHALL fetch such a file once more after the app has changed its version
(`photo-library` › Skipped files after an update) and at a sync on request.

#### Scenario: HEIC on Android 6
- **WHEN** a source on a frame with Android 6 lists HEIC photos
- **THEN** each is ended after its first bytes, it is reported as not supported, and it is not downloaded again while
  its size and time stay the same, the app keeps its version and no sync is requested

#### Scenario: JPEG with a HEIC name
- **WHEN** a file named `.heic` holds a JPEG
- **THEN** it is downloaded and shown

#### Scenario: HEIC after an update
- **WHEN** the frame of the scenario "HEIC on Android 6" is updated to another version
- **THEN** the next sync fetches the first bytes of each of these files once more, and they stay reported as not
  supported

### Requirement: Sync on request
The API SHALL start a sync of one source on request and answer at once. If one is already running for that source, the
request SHALL NOT start another and SHALL say so. A sync started on request SHALL check each file of that source
skipped as `unsupported` or `crashed` once more, even if its size and time are unchanged. A sync on the schedule, after
a change or after a network change SHALL NOT.

#### Scenario: Sync now
- **WHEN** a client asks for a sync of a source
- **THEN** the API answers 202 and the status of that source shows that a sync is running

#### Scenario: Clip checked again on request
- **WHEN** a video of a source is skipped as `unsupported` and the user chooses "Sync now" for that source
- **THEN** that sync downloads and checks the video once more, adds it if the frame can play it now, and otherwise
  keeps it on the list of skipped files

#### Scenario: Scheduled sync
- **WHEN** the same source syncs on its schedule afterwards, with the file unchanged
- **THEN** that sync does not download the video
