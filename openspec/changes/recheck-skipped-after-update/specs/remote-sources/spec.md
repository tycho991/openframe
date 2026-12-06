# Spec Delta

## MODIFIED Requirements

### Requirement: Undecodable formats are not downloaded
When the first bytes of a file show a format the device cannot decode, such as HEIC before Android 9, the frame SHALL
end its download and remember the file with its size and time as not supported. The format SHALL be told by the
content, not by the file name. After the app has changed its version, the frame SHALL fetch such a file once more
(`photo-library` › Skipped files after an update).

#### Scenario: HEIC on Android 6
- **WHEN** a source on a frame with Android 6 lists HEIC photos
- **THEN** each is ended after its first bytes, it is reported as not supported, and it is not downloaded again while
  its size and time stay the same and the app keeps its version

#### Scenario: JPEG with a HEIC name
- **WHEN** a file named `.heic` holds a JPEG
- **THEN** it is downloaded and shown

#### Scenario: HEIC after an update
- **WHEN** the frame of the scenario "HEIC on Android 6" is updated to another version
- **THEN** the next sync fetches the first bytes of each of these files once more, and they stay reported as not
  supported
