## ADDED Requirements

### Requirement: Failed bind leaves no socket open
When the server cannot bind its port, it SHALL release every socket of that attempt before the next retry, so that the retries while the port is taken do not add up open sockets.

#### Scenario: Port taken for an hour
- **WHEN** another app holds the port and the frame retries many times
- **THEN** the number of open file descriptors of the app does not grow with the retries

### Requirement: Errors with a cycle of causes
An error whose causes form a cycle SHALL be handled like any other error: the frame SHALL inspect each cause once and SHALL NOT hang.

#### Scenario: Two errors name each other as cause
- **WHEN** a network error arrives whose cause names the error itself as its cause
- **THEN** the request fails with an error and the app goes on
