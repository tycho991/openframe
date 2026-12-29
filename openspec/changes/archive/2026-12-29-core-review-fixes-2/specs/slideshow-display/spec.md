## ADDED Requirements

### Requirement: Hidden photo on screen deleted
When the photo on screen is deleted, the slideshow SHALL move on at once, also when the photo had been hidden before and when the slideshow is paused. While the display is off, this SHALL happen when it goes on.

#### Scenario: Hidden, then deleted
- **WHEN** a client hides the photo on screen, which stays until the next change, and then deletes it
- **THEN** the next photo appears at once

#### Scenario: Paused
- **WHEN** the slideshow is paused and a client hides and then deletes the photo on screen
- **THEN** the next photo appears and the slideshow stays paused
