# Spec Delta

## ADDED Requirements

### Requirement: Rotate in the section editor
The section editor SHALL offer "Rotate left" and "Rotate right", for photos and videos. Each SHALL turn the picture in the viewport by a quarter turn at once, counterclockwise or clockwise, with the section turning with it, and the zoom range and the warning SHALL follow the turned picture. "Save" SHALL store rotation and section together, closing without saving SHALL keep both, and "Automatic" SHALL remove only the section.

#### Scenario: Turn a photo and save
- **WHEN** the user opens the editor for a landscape photo of 4000×3000 pixels, chooses "Rotate right" and saves
- **THEN** the frame shows the photo turned clockwise, and the detail view shows it turned with the dimensions 3000 × 4000

#### Scenario: Turn and cancel
- **WHEN** the user chooses "Rotate left" in the editor and closes it without saving
- **THEN** the photo's rotation and section are unchanged

#### Scenario: Turned section stays on the spot
- **WHEN** the editor shows a photo with a section on a face near the top and the user chooses "Rotate right"
- **THEN** the viewport shows the turned photo with the face still in view, now near the right edge of the photo

#### Scenario: Automatic after turning
- **WHEN** the user chooses "Rotate right", then "Automatic", and saves
- **THEN** the photo has the new rotation and no section, and the fill mode applies to the turned photo

#### Scenario: Turn on the phone
- **WHEN** the editor is open at 360 px width
- **THEN** "Rotate left" and "Rotate right" are visible without horizontal scrolling and at least 44 px high and wide

### Requirement: Turned video in the detail view
The detail view SHALL play a video with its own rotation turned, with the same part and the same black borders as the frame and muted until the user turns the sound on. Its controls for playing, pausing and sound SHALL stay upright and inside the visible box.

#### Scenario: Open a turned clip
- **WHEN** the user opens a video with the rotation 90 in the detail view
- **THEN** the video plays turned clockwise as the frame shows it, and play, pause and sound can be used with upright controls
