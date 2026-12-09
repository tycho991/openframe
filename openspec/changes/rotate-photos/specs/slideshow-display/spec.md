# Spec Delta

## ADDED Requirements

### Requirement: Rotation of a photo
A photo or video with its own rotation SHALL be shown turned clockwise by it, on top of its EXIF orientation or the rotation stored in the video. Section and fill mode SHALL apply to the turned picture, without distortion and with black borders. The poster of a turned video and the moving video SHALL show the same part.

#### Scenario: Scan on its side
- **WHEN** a landscape photo without EXIF orientation has the rotation 270 and the frame is in `landscape` in the fill mode `fit`
- **THEN** the frame shows it upright as a portrait picture, whole, with black borders on the left and right

#### Scenario: Clip upside down
- **WHEN** a video recorded upside down has the rotation 180
- **THEN** the frame plays it upright, and its poster shows the same part, upright as well

#### Scenario: Turned clip with a section
- **WHEN** a video of 1920×1080 pixels has the rotation 90 and the section x 0.5, y 0.3, zoom 1.5
- **THEN** the frame plays the part of the turned video around that focus point, the same part as its poster

## MODIFIED Requirements

### Requirement: Current part of the photo on screen
When the photo on screen shows a part made for an older section, rotation, fill mode or orientation, the frame SHALL render its current part at once and switch to it as soon as it is ready, while the photo is still on screen. This SHALL hold for a section set or removed or a rotation changed while the photo is on screen and for a photo brought back by a step. The switch SHALL NOT start the photo's interval over.

#### Scenario: Section of the photo on screen
- **WHEN** a client sets a section on the photo on screen
- **THEN** within a few seconds the frame shows that photo with the new section, and the next photo follows after the interval that was already running

#### Scenario: Back with previous
- **WHEN** a photo's section changed while another photo was on screen, and the user steps back to it with "previous"
- **THEN** the frame shows the photo, and within a few seconds it shows it with the new section, not the old part for as long as it stays on screen

#### Scenario: Section removed on screen
- **WHEN** a client removes the section of the photo on screen
- **THEN** within a few seconds the frame shows that photo in the fill mode again

#### Scenario: Next photo before the switch
- **WHEN** the slideshow moves on before the new part of the photo on screen is ready
- **THEN** the next photo appears as usual, and the photo shows its new part when it appears again

#### Scenario: Photo on screen turned
- **WHEN** a client sets the rotation 90 on the photo on screen
- **THEN** within a few seconds the frame shows that photo turned, and the next photo follows after the interval that was already running

#### Scenario: Video playing turned
- **WHEN** a client sets the rotation 180 on the video that is playing
- **THEN** the video goes on playing, turned upside down from then on, without starting over
