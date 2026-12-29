## ADDED Requirements

### Requirement: Brands of MP4 files
The library SHALL recognize an MP4 file by its major brand or, for a major brand it does not know, by a compatible brand at the start of the file that is one of MP4. Files that name themselves as audio, an AVIF image or a raw photo SHALL NOT count as MP4. Whether the device can play the video SHALL be decided as for every other video.

#### Scenario: Camera with its own brand
- **WHEN** an MP4 file with the major brand `XAVC` or `MSNV` lies in the photo folder and the device can play it
- **THEN** the library takes it as a video

#### Scenario: Unknown brand with a known compatible one
- **WHEN** a file names an unknown major brand and `mp42` among its first compatible brands
- **THEN** the library takes it as an MP4 video

#### Scenario: AVIF image
- **WHEN** a file names the major brand `avif`
- **THEN** it does not count as an MP4 video
