## ADDED Requirements

### Requirement: Slideshow goes on after a failed video
A video that failed, did not start in time or whose end was not reported SHALL no longer count as playing. If no other item is ready and rendering on demand fails, each later interval SHALL try the following items again, as for photos. The same SHALL hold when the video on screen left the order and the frame shows that it is loading.

#### Scenario: Failed video with the server offline
- **WHEN** a video fails while the next photos are not rendered and their source is unreachable, and the source comes back
- **THEN** within one interval after it is back, the next photo is shown without a swipe

#### Scenario: Video on screen deleted
- **WHEN** the video on screen is deleted while no other item is rendered and rendering them fails at first
- **THEN** the frame shows that it is loading, and once a photo can be rendered again it comes on screen within one interval
