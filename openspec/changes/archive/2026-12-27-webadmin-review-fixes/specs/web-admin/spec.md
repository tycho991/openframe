## ADDED Requirements

### Requirement: Skipped files with the same path
The list of skipped files SHALL show every skipped file, also when two sources skipped a file with the same relative path. Such a list SHALL NOT break the photo view.

#### Scenario: Same path in two sources
- **WHEN** two sources each skipped a file with the same relative path
- **THEN** the list of skipped files shows both entries and the photo view keeps working

### Requirement: Stale unauthorized answer
A 401 answer SHALL end the pairing in the interface only if the token the request was sent with is still the stored token. A 401 for a token that has been replaced since SHALL leave the stored token and the session as they are.

#### Scenario: Slow request after pairing again through a link
- **WHEN** a request sent with an old token answers 401 after the browser was paired again through a pairing link
- **THEN** the new token stays stored and the interface stays paired

### Requirement: Restart notice with a slow frame
While the safe mode banner says that the frame restarts, the interface SHALL ask the frame again only when no earlier ask is still running, so that an answer slower than the restart poll is applied.

#### Scenario: State answers after three seconds
- **WHEN** the frame restarted in normal mode and each `/state` answer takes three seconds
- **THEN** the banner disappears once an answer reports normal mode

### Requirement: Comment error stays with its photo
An error from saving a comment SHALL be shown only while the photo it was saved for is open. The draft of that photo SHALL stay.

#### Scenario: Save fails after opening another photo
- **WHEN** the user saves a comment, opens another photo, and the save then fails
- **THEN** the other photo shows no error, and the draft of the first photo is kept

### Requirement: Paired-as notice after the pairing is lost
When the pairing ends in the interface, the notice under which name the device was paired SHALL go with it.

#### Scenario: Paired again with a code
- **WHEN** the device was paired through a link, the pairing was lost, and the user pairs again with a code
- **THEN** no notice names the earlier device

### Requirement: Focus on the display controls
The display switch and the brightness slider SHALL keep the keyboard focus while their request runs. They SHALL be marked as busy instead of disabled; a click on the switch SHALL do nothing meanwhile, and the latest change of the slider SHALL be sent after the running request.

#### Scenario: Switch the display with the keyboard
- **WHEN** the user switches the display with the keyboard
- **THEN** the focus stays on the switch during and after the request

#### Scenario: Slider moved during a request
- **WHEN** the user changes the brightness again while the previous change is being sent
- **THEN** the focus stays on the slider and the frame ends at the latest level

### Requirement: New share stays visible
After a share was added, an answer of a sources poll that started before the add SHALL NOT replace the list.

#### Scenario: Poll running while a share is added
- **WHEN** a sources poll is running while the user adds a share, and the poll answers after the add without it
- **THEN** the new source stays in the list

### Requirement: Oversized video refused before the upload
The upload SHALL refuse a video file over the frame's video size limit in the list of files, with the text for a video that is too large, before any of it is sent, and SHALL NOT offer to try it again.

#### Scenario: Video over the limit
- **WHEN** the user adds a video file larger than 1 GiB to the upload
- **THEN** the list marks it as too large at once, and the upload sends nothing for it
