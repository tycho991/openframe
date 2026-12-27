## ADDED Requirements

### Requirement: Unreadable folders during a scan
A scan SHALL NOT take a folder or file it cannot read for a deleted one: the photos and skipped files at and below it SHALL stay in the library with their hidden state, comment, section and rotation. The rest of the photo folder SHALL be scanned as usual. The log SHALL say how many entries could not be read. A folder that is gone SHALL still lose its photos.

#### Scenario: Subfolder unreadable for one scan
- **WHEN** the folder `holiday` cannot be listed during one scan and holds a hidden photo with a comment
- **THEN** the photo stays in the library, hidden and with its comment, during that scan and after the next one

#### Scenario: Other folders meanwhile
- **WHEN** the folder `holiday` cannot be listed, a photo was added to `garden` and another one deleted there
- **THEN** the scan adds the new photo and removes the deleted one

#### Scenario: Folder deleted during the scan
- **WHEN** the folder `holiday` is deleted over USB while the scan runs
- **THEN** its photos are removed from the library

### Requirement: Unreadable folders in the trash
The trash SHALL NOT take an entry whose folder cannot be listed for an empty one: the entry and its saved state SHALL be kept, and a restore SHALL report it as failed. Cleaning up an entry without files SHALL delete only empty folders. The retention of 7 days and the rules under storage pressure stay as they are.

#### Scenario: Entry unreadable during the hourly check
- **WHEN** the folder of a trash entry cannot be listed during a check and can be again at the next one
- **THEN** the entry is still in the trash with its file, its deleting device and its comment, and can be restored

#### Scenario: Restore of an unreadable entry
- **WHEN** a client restores an entry whose folder cannot be listed
- **THEN** the entry is reported as failed and stays in the trash
