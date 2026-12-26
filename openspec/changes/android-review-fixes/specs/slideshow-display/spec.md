## ADDED Requirements

### Requirement: New view size during a change
When the size of the slideshow's view changes, for example after the orientation changed, while the next photo is
being prepared for the screen, the display SHALL still show that photo, and the photo on screen SHALL be shown for the
new size. A video SHALL play after its poster as at any change.

#### Scenario: Orientation changes at a change of photo
- **WHEN** the orientation of the frame changes while the next photo is being prepared for the screen
- **THEN** that photo comes on screen, fitted to the new size, and not the photo shown before

#### Scenario: Orientation changes as a video comes
- **WHEN** the orientation of the frame changes while the poster of the next video is being prepared
- **THEN** the poster comes on screen and the video plays after it
