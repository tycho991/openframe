# Spec Delta

## ADDED Requirements

### Requirement: Sound of videos setting
The settings SHALL include `videoSound`, whether videos play their sound (default off). Settings stored before the
setting existed SHALL load with it off.

#### Scenario: Read the setting
- **WHEN** a paired client fetches the settings of a frame with default settings
- **THEN** the response contains `videoSound` false

#### Scenario: Update from a version without the setting
- **WHEN** a frame with stored settings from before `videoSound` existed is updated
- **THEN** `videoSound` is off and all other settings keep their values
