# frame-settings Specification

## Purpose
Holds the settings and the identity of a frame. They are validated, survive restarts and updates, and can be read and changed through the API.

## Requirements

### Requirement: Settings model with defaults
The frame SHALL have a documented default value for every setting. If a setting is missing from the stored data, for example after an update that adds settings, the default value SHALL apply without losing existing values.

#### Scenario: First start
- **WHEN** the app starts without stored settings
- **THEN** all default values apply and the slideshow runs

#### Scenario: Update with a new setting
- **WHEN** a new app version introduces an additional setting
- **THEN** the frame keeps all previous values and the new setting has its default value

### Requirement: Scope of the settings
The display settings SHALL include at least: interval (5 s to 24 h, default 30 s), order, transition and transition duration (0 to 5000 ms), fill mode, orientation (`landscape` default, `portrait`) and clock (on/off, position, size 50 to 300 %, 12/24 h).

#### Scenario: Read display settings
- **WHEN** a paired client fetches the settings
- **THEN** the response contains all the display settings named above with their current values

### Requirement: Frame settings
The settings SHALL also include: language on the frame (`auto` for the system language, `de`, `en`) for the clock's date and all texts on the frame, the frame's name, the budget for cached image sizes (100 to 10,000 MB, default 1,000 MB), and automatic update checks on or off (default on, see `app-update`). Local-only mode is not a setting of the API, see `admin-access`.

#### Scenario: Read frame settings
- **WHEN** a paired client fetches the settings
- **THEN** the response contains language, name, cache budget and automatic update checks with their current values

#### Scenario: Update from a version without the switch
- **WHEN** a frame with stored settings from before automatic update checks existed is updated
- **THEN** automatic update checks are on and all other settings keep their values

### Requirement: Validation
Changes to the settings SHALL be validated completely before they are stored. Invalid changes SHALL be rejected with 400 and an error entry per field. No setting SHALL be applied partially.

#### Scenario: Invalid interval
- **WHEN** a client sets the interval to 1 second and the clock to off
- **THEN** the API answers with 400, names the interval field, and the clock also stays unchanged

#### Scenario: Unknown field
- **WHEN** a client sends an unknown field
- **THEN** the API answers with 400 and names the field

### Requirement: Partial changes
Clients SHALL be able to change individual settings without sending all settings. Settings that are not mentioned SHALL remain unchanged.

#### Scenario: Change only the interval
- **WHEN** a client sets only the interval to 60 s
- **THEN** the interval is 60 s and all other settings are unchanged

### Requirement: Durable, atomic storage
Stored settings SHALL survive restarts and app updates. A power loss while saving SHALL NOT lead to corrupted or empty settings. A stored file that cannot be read SHALL NOT be discarded: a read error SHALL be retried, the copy read at the last start SHALL serve as fallback, and before the file is first overwritten it SHALL be kept as a broken copy; the last three broken copies are kept.

#### Scenario: Restart after a change
- **WHEN** a setting is changed and the device is restarted afterwards
- **THEN** the changed value applies after startup

#### Scenario: Power loss while writing
- **WHEN** the write is interrupted
- **THEN** at the next start either the old or the new state applies, completely

#### Scenario: Short read error
- **WHEN** the settings file cannot be read once at start but can be read again later
- **THEN** it is not renamed or replaced, and the next start applies its values

#### Scenario: Damaged settings file
- **WHEN** the settings file is damaged and a copy from the last start exists
- **THEN** the frame starts with the values of that copy, and the damaged file is kept as a broken copy when the settings are next saved

### Requirement: Changes take effect immediately
Stored settings SHALL take effect without a restart. The API SHALL provide a settings version that clients can use to detect changes.

#### Scenario: Transition changed
- **WHEN** the transition is changed from `fade` to `slide`
- **THEN** the slideshow uses `slide` at the next change

### Requirement: Frame identity
Every frame SHALL receive a random, durable ID on first start that never changes. It SHALL have a changeable name, defaulting to the device model. ID, name, app version, screen resolution and Android version SHALL be retrievable without pairing. Control characters in the name SHALL become a space, and the length check SHALL apply after this.

#### Scenario: Fetch info
- **WHEN** a client without a token fetches the frame's info
- **THEN** it receives ID, name, app version, screen resolution and Android version, but no settings

#### Scenario: Change name
- **WHEN** the name is changed to "Living room"
- **THEN** the info shows the new name, and the ID is unchanged

#### Scenario: Name with a line break
- **WHEN** the name is changed to "Living\nroom"
- **THEN** the info shows the name "Living room"

### Requirement: Default fill mode
The default value of the fill mode SHALL be `auto`. A frame that already has stored settings when it is updated SHALL keep its stored fill mode.

#### Scenario: New frame
- **WHEN** the app starts without stored settings
- **THEN** the fill mode is `auto`

#### Scenario: Update of a frame in fill
- **WHEN** a frame whose stored fill mode is `fill` is updated to a version with `auto`
- **THEN** its fill mode is still `fill`

### Requirement: Caption settings
The display settings SHALL include the caption: album title on or off (default off), place on or off (default off) and the corner (default bottom left). The corner SHALL take the same four values as the clock's position. The comment itself SHALL have no switch: a photo's comment is always shown. Caption and clock SHALL be allowed to share a corner.

#### Scenario: Defaults
- **WHEN** a frame starts without stored settings, or with settings from before the caption existed
- **THEN** album title and place are off, the caption's corner is bottom left, and all other settings keep their values

#### Scenario: Same corner as the clock
- **WHEN** a client sets the caption's corner to the corner of the clock
- **THEN** the change is stored

#### Scenario: Invalid corner
- **WHEN** a client sets the caption's corner to `middle`
- **THEN** the API answers with 400 and names the field `caption.position`

### Requirement: Time zone of the frame
The state that paired clients read SHALL contain the device's current time zone as an ID browsers accept: an IANA ID such as `Europe/Berlin` as it is, a zone with a fixed offset as `UTC` or as an offset such as `+01:00`. A change of the device's zone SHALL show in the next state, without a restart. A zone the frame cannot read SHALL be reported as `UTC`. The info that needs no token SHALL NOT contain the zone.

#### Scenario: Zone of the frame
- **WHEN** the device's time zone is `Europe/Berlin` and a paired client reads the state
- **THEN** the state contains the time zone `Europe/Berlin`

#### Scenario: Zone changed on the device
- **WHEN** the device's time zone is changed from `Europe/Berlin` to `America/New_York` while the frame runs
- **THEN** the next state contains `America/New_York`, without a restart of the app

#### Scenario: Custom offset
- **WHEN** the device's time zone is the custom ID `GMT+01:00`
- **THEN** the state contains the time zone `+01:00`

#### Scenario: Plain UTC
- **WHEN** the device's time zone is `GMT`, `UTC` or a zero offset
- **THEN** the state contains the time zone `UTC`

#### Scenario: Zone the frame cannot read
- **WHEN** the device's time zone ID is unknown to the time zone data the frame uses
- **THEN** the state is answered as usual and contains the time zone `UTC`

#### Scenario: Info without a token
- **WHEN** a client without a token fetches the frame's info
- **THEN** the info contains no time zone

### Requirement: Sound of videos setting
The settings SHALL include `videoSound`, whether videos play their sound (default off). Settings stored before the
setting existed SHALL load with it off.

#### Scenario: Read the setting
- **WHEN** a paired client fetches the settings of a frame with default settings
- **THEN** the response contains `videoSound` false

#### Scenario: Update from a version without the setting
- **WHEN** a frame with stored settings from before `videoSound` existed is updated
- **THEN** `videoSound` is off and all other settings keep their values
