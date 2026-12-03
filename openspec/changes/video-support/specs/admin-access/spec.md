# Spec Delta

## ADDED Requirements

### Requirement: Signed video URLs
The video of an item SHALL accept the item's image signature instead of the token, with the same limits as an image
request: for that one item only, for at most two hours, and only while the device it was issued to stays paired.

#### Scenario: Signed video URL
- **WHEN** a browser fetches the video URL of a video from the photo list without a token
- **THEN** the API serves the video as long as the signature is valid

#### Scenario: Signature of another item
- **WHEN** a client attaches the signature of one video to the video URL of another video
- **THEN** the API answers with 401
