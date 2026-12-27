## ADDED Requirements

### Requirement: Renderings survive a power cut
The frame SHALL write a rendering to the storage completely before it takes it as present. A rendering of 0 bytes
SHALL count as missing and SHALL never be sent.

#### Scenario: Rendering of 0 bytes at start
- **WHEN** the frame starts and a rendering in the cache has 0 bytes
- **THEN** it is removed, and the photo is rendered again when the size is needed

### Requirement: No leftovers of failed renderings
A rendering that fails SHALL leave no temporary file behind.

#### Scenario: Decoder fails
- **WHEN** the rendering of a photo fails after the decoder began to write its output
- **THEN** no temporary file of that rendering stays in the cache folder
