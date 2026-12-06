# Spec Delta

## ADDED Requirements

### Requirement: Skipped files after an update
Every skipped file SHALL be remembered with the version of the app that skipped it. After the app has changed its
version, the frame SHALL check each file skipped as `unsupported` or `crashed` by another version once more at the
next scan or sync, even if its size and time are unchanged. A file that passes SHALL join the library. A file that
fails again SHALL keep its entry with the current version. Files skipped as `corrupt` or `too_large` SHALL NOT be
checked again for an update.

#### Scenario: Clip the new version plays
- **WHEN** a video was skipped as `unsupported` and the frame is updated to a version that plays it
- **THEN** the first scan after the update adds it to the library and removes it from the list of skipped files

#### Scenario: Still not supported
- **WHEN** a file skipped as `unsupported` is checked after an update and the new version cannot decode it either
- **THEN** it stays on the list of skipped files, and later scans of the same version do not check it again

#### Scenario: Damaged file
- **WHEN** the frame is updated while a damaged file is on the list of skipped files as `corrupt`
- **THEN** no scan checks it again until its size or modification time changes

#### Scenario: Entries from before this change
- **WHEN** the frame is updated from a version that did not remember the version with a skipped file
- **THEN** the first scan or sync after the update checks each file skipped as `unsupported` or `crashed` once more

#### Scenario: Own version not known
- **WHEN** the running app cannot tell its own version
- **THEN** skipped files are checked again only when their size or modification time changes, as before

## MODIFIED Requirements

### Requirement: Skipped after a decoder crash
If the decoding process crashes or hangs while a file from the photo folder or from a source is being checked, the file SHALL appear in the list of skipped files with the reason `crashed`, like any file that cannot be read; a changed file of a photo in the library loses its entry this way. It SHALL NOT be checked or downloaded again until its size or modification time changes, except once after an update ("Skipped files after an update") or at a sync on request (`remote-sources`).

#### Scenario: Poisoned file copied over USB
- **WHEN** a file is copied into the photo folder whose check crashes the decoder
- **THEN** the next scan lists it as skipped with the reason `crashed`, and later scans do not check it again

#### Scenario: File replaced
- **WHEN** a file skipped as `crashed` is replaced by a file of a different size
- **THEN** the next scan checks it again

#### Scenario: Crash again after an update
- **WHEN** a file skipped as `crashed` is checked once more after an update and crashes the decoder again
- **THEN** it stays on the list as `crashed`, and the frame does not check it again until the next update or a change of the file

### Requirement: Cost of an unchanged scan
A scan of the photo folder SHALL learn whether an entry is a file, its size and its modification time from one query to the system per entry, and SHALL NOT open a file whose size and modification time are unchanged, except a skipped file checked once more after an update (requirement "Skipped files after an update"). A new way of reading these facts SHALL NOT make files the index already knows count as changed.

#### Scenario: Nothing changed with 5,000 photos
- **WHEN** a scan runs over a photo folder with 5,000 known photos and none of them has changed
- **THEN** it queries each entry once, opens no file, and the library version stays the same

#### Scenario: Times read another way
- **WHEN** the faster way of reading modification times gives a different time for a known file than the way the index was built with
- **THEN** the frame keeps reading times the old way, and no known photo is read again
