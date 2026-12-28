## ADDED Requirements

### Requirement: Login survives a short outage
While a login waits for the approval, a server that cannot be reached, answers with a server error or asks to wait SHALL leave the login pending until its 20 minutes are over. Any other error SHALL end the login as before.

#### Scenario: Wi-Fi drops during the approval
- **WHEN** the frame cannot reach the server for one minute while the user approves the access
- **THEN** the login stays pending, and the frame reports that it is connected once it reaches the server again

#### Scenario: Unexpected answer
- **WHEN** the server answers the frame's question for the approval with something that is no login answer
- **THEN** the login fails with `protocol`

### Requirement: Login time and a clock that is set
The 20 minutes of a login SHALL NOT depend on the frame's wall clock: setting it SHALL neither end a login early nor prolong it.

#### Scenario: Clock set during a login
- **WHEN** a login was started and the frame's clock is then set forward by a year
- **THEN** the login is still pending and completes when the user approves it
