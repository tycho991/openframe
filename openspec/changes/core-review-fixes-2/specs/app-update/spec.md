## ADDED Requirements

### Requirement: Checks after the clock was ahead
If the frame's clock is set back to a time before the last attempt to check, the automatic checks SHALL go on: the frame SHALL check again within two minutes and then at the usual intervals.

#### Scenario: Clock a year ahead
- **WHEN** the frame checked while its clock was a year ahead, and the clock is then set right
- **THEN** the frame checks within two minutes and again 6 hours later
