## ADDED Requirements

### Requirement: Originals survive a power cut
The frame SHALL write an original to the storage completely before it takes it as present. An original of 0 bytes
SHALL count as missing, so that it is fetched again when it is needed.

#### Scenario: Power cut after a download
- **WHEN** the power fails shortly after the original of a remote photo was downloaded
- **THEN** after the start the original is either complete or missing, and a missing one is fetched again when the
  photo is rendered

#### Scenario: Original of 0 bytes
- **WHEN** the stored original of a remote photo has 0 bytes
- **THEN** a rendering of the photo fetches it again instead of failing on it, and a sync with an unchanged entity
  tag fetches it again while the budget has room

### Requirement: Quarantine kept by a sync
A sync that fetches the original of a photo whose file did not change SHALL leave its quarantine as it is in the
library when the result is applied.

#### Scenario: Crash during the sync
- **WHEN** a sync fetches the original of an unchanged photo again and the decoder crashes on that photo while the
  sync runs
- **THEN** the photo is still quarantined after the sync

#### Scenario: Retry during the sync
- **WHEN** a sync fetches the original of an unchanged quarantined photo again and a paired client retries the photo
  while the sync runs
- **THEN** the photo is not quarantined after the sync

### Requirement: A download holds up only its own photo
A download of an original SHALL hold up no rendering of another photo. Two downloads of the same original SHALL NOT
run at once.

#### Scenario: Long download
- **WHEN** a sync downloads a large original slowly and a rendering needs the original of another photo of the source
- **THEN** that rendering fetches its original without waiting for the slow download

#### Scenario: Same photo
- **WHEN** a sync and a rendering need the same original at once
- **THEN** it is downloaded once
