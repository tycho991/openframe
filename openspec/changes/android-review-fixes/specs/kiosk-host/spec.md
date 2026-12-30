## ADDED Requirements

### Requirement: System screen that cannot be opened
The device menu SHALL offer the entry that allows device administration and the entry for the brightness permission
only if the device has an activity for the screen it would open; the entry that withdraws device administration
stays. If starting a system screen from the device menu fails, the app SHALL withdraw the system-screen record, log a
warning and keep the slideshow in front, without crashing.

#### Scenario: No screen for the brightness permission
- **WHEN** the device has no activity for the permission to change system settings and someone opens the device menu
- **THEN** the menu has no entry for the brightness permission, and the other entries are there

#### Scenario: Start refused
- **WHEN** someone chooses the entry for device administration and Android refuses to start its screen
- **THEN** the app keeps running with the slideshow in front, the log has a warning, and no system-screen record is
  left

### Requirement: Calls in flight when the decoder dies
When the decoding process dies while several calls to it are in flight, the app SHALL repeat each of these calls on
its own in a new decoding process before its file counts as crashed, whichever call notices the death first. A file
SHALL be skipped as `crashed` only if the decoding process also dies on its repeated call alone.

#### Scenario: Death noticed by a new call
- **WHEN** two files are being decoded, the decoding process dies, and a third call notices it first and starts a new
  decoding process
- **THEN** the two files are decoded again one at a time, and a file that decodes then is not skipped

### Requirement: Notification of the foreground service
A tap on the notification of the foreground service SHALL bring the slideshow to the front, also after the app
scheduled or withdrew a restart of the display.

#### Scenario: Restart withdrawn
- **WHEN** the app withdrew a scheduled restart of the display because the display is there, and someone later taps
  the notification while another app is in front
- **THEN** the slideshow comes to the front
