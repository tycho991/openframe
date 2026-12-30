# video-playback Specification

## Purpose
How the frame plays a video item of the slideshow: when playback starts and ends, its sound, pause, next and previous
during playback, playback errors, the resources it may hold, and playback while the display is off or dark.

## Requirements

### Requirement: Video in the slideshow
When a video becomes the item on screen, the frame SHALL show its poster with the configured transition and SHALL
then play the video once from its start, in fullscreen. The change from the poster to the moving video SHALL NOT show
a black frame or a jump. The frame SHALL play a video only from a file on the device, never streamed from a source.

#### Scenario: Video after a photo
- **WHEN** the next item is a video of 20 seconds and the transition is `fade`
- **THEN** the frame fades from the photo to the video's first frame, and the video then plays from its start

#### Scenario: No black frame at the start
- **WHEN** a video starts playing after its transition
- **THEN** no black frame and no other picture appears between the poster and the moving video

### Requirement: Length of a video item
A video item SHALL stay on screen until the video has played to its end, however long it is, and at least for the
configured interval. A video shorter than the interval SHALL keep its last frame on screen until the interval is over.
The next item SHALL follow with the configured transition, starting from the last frame shown.

#### Scenario: Long video
- **WHEN** the interval is 30 seconds and a video of 3 minutes is played
- **THEN** the next item follows when the video ends, after about 3 minutes

#### Scenario: Short clip
- **WHEN** the interval is 30 seconds and a video of 4 seconds is played
- **THEN** its last frame stays on screen until 30 seconds have passed since the video item appeared, and then the next
  item follows

### Requirement: Presentation of a video
A video SHALL be shown like a photo of the same size: with its section if it has one, otherwise with the fill mode,
without distortion and with black borders. Its rotation from the file SHALL be applied. The poster and the moving
video SHALL show the same part of the picture.

#### Scenario: Portrait clip on a landscape frame
- **WHEN** a portrait video recorded with a rotation of 90° is shown on a landscape frame in the fill mode `fit`
- **THEN** the video appears upright and whole, with black borders on the left and right

#### Scenario: Video with a section
- **WHEN** a video has the section x 0.5, y 0.3, zoom 1.5
- **THEN** the frame plays the part of the video around that focus point, the same part as its poster

### Requirement: Sound of videos
Videos SHALL play muted unless the setting `videoSound` is on. With it on, a video SHALL play its sound at Android's
media volume. A change of the setting SHALL apply to a video that is playing. A video SHALL make no sound while the
display is off or dark.

#### Scenario: Default
- **WHEN** a video with a sound track plays on a frame with default settings
- **THEN** no sound is heard

#### Scenario: Sound switched on during playback
- **WHEN** a video plays muted and a client turns `videoSound` on
- **THEN** the video's sound is heard from that moment on, without the video starting over

### Requirement: Pause during playback
Pausing the slideshow during a video SHALL hold the video at its current frame. Resuming SHALL continue the video from
that frame, and the interval SHALL start over as it does for a photo.

#### Scenario: Pause and resume
- **WHEN** the interval is 5 seconds and the user pauses the slideshow 10 seconds into a video of 30 seconds and
  resumes it a minute later
- **THEN** the video holds its frame during the minute, then plays its last 20 seconds, and the next item follows

### Requirement: Next and previous during playback
Next and previous, from the frame or through the API, SHALL end the video at once and switch to the other item with
the configured transition, starting from the frame on screen. The video SHALL NOT continue in the background.

#### Scenario: Next in the middle of a video
- **WHEN** a client sends `next` while a video is playing
- **THEN** the frame switches to the next item from the frame on screen, and the video's sound stops

### Requirement: Playback errors
If the device cannot play a video, or playback fails part way, the frame SHALL show the next item as it does for a
photo that cannot be decoded, and the slideshow SHALL keep running. If the end of a video is not reported within its
length plus 30 seconds of playing time, the frame SHALL show the next item at once, also before the interval is over.

#### Scenario: Damaged video
- **WHEN** the next item is a video whose data are damaged after its first second
- **THEN** the frame plays it until the damage, then shows the next item, and logs the error

#### Scenario: Playback hangs
- **WHEN** a video of 20 seconds stops playing after 5 seconds without reporting an error
- **THEN** the next item follows at the latest 50 seconds after the video started playing

#### Scenario: Hang with a long interval
- **WHEN** the interval is 5 minutes and a video of 20 seconds stops playing after 5 seconds without reporting an error
- **THEN** the next item follows 50 seconds after the video started playing, without waiting for the interval, and the
  error is logged

### Requirement: Resources of playback
The frame SHALL play at most one video at a time and SHALL release the player when the video leaves the screen or has
ended. The memory limits of the slideshow SHALL also hold with videos in the order.

#### Scenario: Endurance with videos
- **WHEN** the slideshow runs for 24 hours with an interval of 5 seconds over an order in which every third item is a
  video of 10 seconds
- **THEN** memory use does not grow steadily and the app keeps running

### Requirement: No playback while the display is off or dark
No video SHALL play while the display is off or the frame shows a dark wake. When the display goes on, the video on
screen SHALL play again from its start.

#### Scenario: Off during a video
- **WHEN** the display goes off by the schedule while a video is playing
- **THEN** playback stops, and when the display goes on in the morning, the same video plays from its start

#### Scenario: Dark wake on a video
- **WHEN** the frame wakes dark for the network while a video is the item on screen
- **THEN** no video plays and no sound is heard

### Requirement: Slideshow goes on after a failed video
A video that failed, did not start in time or whose end was not reported SHALL no longer count as playing. If no other item is ready and rendering on demand fails, each later interval SHALL try the following items again, as for photos. The same SHALL hold when the video on screen left the order and the frame shows that it is loading.

#### Scenario: Failed video with the server offline
- **WHEN** a video fails while the next photos are not rendered and their source is unreachable, and the source comes back
- **THEN** within one interval after it is back, the next photo is shown without a swipe

#### Scenario: Video on screen deleted
- **WHEN** the video on screen is deleted while no other item is rendered and rendering them fails at first
- **THEN** the frame shows that it is loading, and once a photo can be rendered again it comes on screen within one interval
