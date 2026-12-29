## ADDED Requirements

### Requirement: Text of the notification
The text of the foreground service's notification SHALL be true in every state of the app. It SHALL NOT claim that the
admin interface is reachable on the network.

#### Scenario: Local-only mode
- **WHEN** local-only mode is on and someone opens Android's notifications
- **THEN** the notification says that openframe is running, and nothing about being reachable on the network

### Requirement: Address lookup while a network goes away
If a network interface disappears while the app looks up its addresses, the app SHALL leave that interface out and use
the addresses of the others. It SHALL NOT crash.

#### Scenario: VPN ends during the lookup
- **WHEN** the interface of a VPN disappears while the app looks up its address on the Wi-Fi
- **THEN** the app keeps running and shows the address on the Wi-Fi

### Requirement: App data stays on the device
The app SHALL exclude all of its private data, including pairings and the logins of photo sources, from Android's cloud
backup and from the transfer to another device, on every Android version that offers a way to do so.

#### Scenario: Transfer to a new device
- **WHEN** the user moves to a new device with the setup assistant of Android 12 or later
- **THEN** openframe on the new device starts as a new frame, without pairings, sources or settings of the old one
