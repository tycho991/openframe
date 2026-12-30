## ADDED Requirements

### Requirement: New interval at once
When the interval is changed while a photo is on screen and the slideshow runs, the next change SHALL come one new interval after the change, not after the old interval. While paused, while the display is off, and while a video plays past its interval, the change SHALL apply to the next interval.

#### Scenario: From a day to 30 seconds
- **WHEN** the interval is 24 hours, a photo has been on screen for an hour, and the interval is set to 30 seconds
- **THEN** the next photo comes 30 seconds after the change
