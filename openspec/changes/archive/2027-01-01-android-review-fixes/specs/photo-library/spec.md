## ADDED Requirements

### Requirement: HEVC only with a hardware decoder
A video with HEVC video SHALL be accepted only if the decoder that would play it is a hardware decoder. A decoder that
decodes in software only SHALL count as no decoder for HEVC, so such a video is skipped with the reason
`unsupported`. Other codecs SHALL be checked as "Supported videos" says.

#### Scenario: Only a software decoder for HEVC
- **WHEN** an MP4 file with HEVC video lies in the folder of a frame whose only HEVC decoder decodes in software
- **THEN** it appears in the list of skipped files with the reason "not supported", not "crashed"

#### Scenario: Hardware decoder for HEVC
- **WHEN** an MP4 file with HEVC video at 1920 × 1080 lies in the folder of a frame with a hardware HEVC decoder for
  that size
- **THEN** the library accepts it as a video

#### Scenario: H.264 with a software decoder
- **WHEN** an MP4 file with H.264 video lies in the folder of a frame whose H.264 decoder decodes in software and takes
  the clip's size and frame rate
- **THEN** the library accepts it as a video

### Requirement: Video headers that Android 5 cannot read
On Android 5 a video whose header holds parameter sets longer than the 1024 bytes that Android reserves for them SHALL be skipped with the reason `unsupported`, whatever its codec, and an upload of it SHALL be refused as a video the frame cannot play. The frame SHALL find this out without handing the file to Android's media framework. On later versions such a video SHALL be checked as "Supported videos" says.

#### Scenario: HEVC clip with the encoder's settings in its header
- **WHEN** an MP4 file whose HEVC header holds 2400 bytes of parameter sets and encoder settings lies in the folder of a frame with Android 5
- **THEN** it appears in the list of skipped files with the reason "not supported", not "crashed", and the decoding process keeps running

#### Scenario: The same clip on a later version
- **WHEN** the same file lies in the folder of a frame with Android 6 or later and a hardware HEVC decoder for its size
- **THEN** the library accepts it as a video
