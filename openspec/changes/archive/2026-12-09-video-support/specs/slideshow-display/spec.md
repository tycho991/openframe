# Spec Delta

## MODIFIED Requirements

### Requirement: Change photos in fullscreen
The frame SHALL show the library's visible photos one after another in fullscreen and switch to the next photo after the configured interval. A video SHALL stay until it has played to its end, and at least for the interval (see `video-playback`). After the last photo the slideshow SHALL start over from the beginning.

#### Scenario: Change after interval
- **WHEN** the interval is set to 30 seconds and a photo has been shown for 30 seconds
- **THEN** the frame shows the next visible photo

#### Scenario: Video longer than the interval
- **WHEN** the interval is set to 30 seconds and the item on screen is a video of 90 seconds
- **THEN** the frame shows the next visible item when the video has ended

#### Scenario: Wrap-around
- **WHEN** the last photo of the order has been shown and the interval expires
- **THEN** the slideshow starts again with the first photo of the order
