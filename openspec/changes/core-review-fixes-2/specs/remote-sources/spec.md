## ADDED Requirements

### Requirement: Spaces in folder names
The frame SHALL keep spaces at the start and the end of a folder name inside the path of a source. It SHALL remove spaces around the whole input; a last name that ends with a space can be given with a `/` after it.

#### Scenario: Folder name with a space at its end
- **WHEN** a client sets the folder `/Trips /2026`
- **THEN** the source syncs the folder `2026` inside the folder `Trips ` with its space

#### Scenario: Space around the input
- **WHEN** a client sets the folder ` /Photos `
- **THEN** the source's folder is `/Photos`

#### Scenario: Last name ends with a space
- **WHEN** a client sets the folder `/Trips /`
- **THEN** the source syncs the folder `Trips ` with its space
