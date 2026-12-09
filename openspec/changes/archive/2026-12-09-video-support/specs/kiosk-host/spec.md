# Spec Delta

## MODIFIED Requirements

### Requirement: Decoding in a separate process
The app SHALL check, render and read the metadata of photos and videos in a separate process. A crash of that process SHALL NOT end the display or the server. The display SHALL only load images that the app rendered itself, and SHALL play videos only through Android's media framework, never decoding video frames in the app's own processes. While no decoding is needed, for example in safe mode, the separate process SHALL NOT run.

#### Scenario: Decoder crashes on a photo
- **WHEN** the decoding process crashes while rendering a photo
- **THEN** the server stays reachable, the slideshow shows the next photo, and the next decoding starts a new decoding process

#### Scenario: Decoder hangs
- **WHEN** a decoding does not finish within 60 seconds
- **THEN** the app ends the decoding process and treats the file as if the decoder had crashed on it

#### Scenario: Decoder cannot be started
- **WHEN** the decoding process cannot be started while new files are being checked
- **THEN** no file is listed as skipped because of it, the files are checked at a later scan or sync, and an upload answers 503 with `decoder_unavailable`

#### Scenario: Media framework fails during playback
- **WHEN** Android's media service ends while a video is playing
- **THEN** the display and the server keep running, and the slideshow shows the next item
