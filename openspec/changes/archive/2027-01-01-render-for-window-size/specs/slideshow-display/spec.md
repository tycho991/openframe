## MODIFIED Requirements

### Requirement: Orientation of the frame
The frame SHALL ask the system for the configured format, `landscape` (default) or `portrait`, and run in it where the system allows it. Within the format it MAY follow the orientation sensor, that is, rotate by 180°. A change of format SHALL take effect without restarting the app.

#### Scenario: Switch to portrait
- **WHEN** the orientation is changed from `landscape` to `portrait`
- **THEN** the slideshow keeps running in portrait without a restart, and the photos are rendered again for the new format

## ADDED Requirements

### Requirement: Format the system keeps
When the system keeps the frame's window in the other format than the configured orientation, for example on a large screen, the frame SHALL render photos and posters and lay out videos for the format of the window once the window has kept it for 2 seconds after the frame asked for the orientation. A rotation the system performs within that time SHALL NOT cause an extra rendering.

#### Scenario: Portrait kept in landscape
- **WHEN** the orientation is `portrait` and the system keeps the window in landscape
- **THEN** after 2 seconds the photo on screen is rendered again for landscape and fills the window as a landscape frame does

#### Scenario: Rotation performed by the system
- **WHEN** the orientation is changed to `portrait` and the system turns the window to portrait within a second
- **THEN** the photos are rendered for portrait once, as without this requirement

#### Scenario: Setting changed while the display is stopped
- **WHEN** the window was kept in landscape with `portrait` configured and a client changes the orientation while the display is off
- **THEN** the photos are rendered for the configured orientation until the display reports its window again
