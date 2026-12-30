## ADDED Requirements

### Requirement: New credentials stored before the old are revoked
After a new login of a source the frame SHALL write the new credentials to its storage before it asks the server to
revoke the old app password. If they cannot be written, the old app password SHALL NOT be revoked.

#### Scenario: Log in again
- **WHEN** an account that is a source logs in again
- **THEN** the new credentials are stored before the old app password is revoked

#### Scenario: Storage cannot be written
- **WHEN** an account logs in again and the list of sources cannot be written
- **THEN** the old app password is not revoked

### Requirement: Redirects of a sync stay on the port
A redirect during a sync SHALL keep host and port. Only a redirect from `http` to `https` on the same host MAY change
the port. Otherwise the sync SHALL fail with a protocol error, and the credentials SHALL NOT be sent to the new
address.

#### Scenario: Redirect to another port
- **WHEN** the server answers a request of a sync with a redirect to another port on the same host
- **THEN** the redirect is not followed and the sync fails with a protocol error

#### Scenario: Upgrade to https
- **WHEN** the server answers a request over `http` with a redirect to `https` on the same host
- **THEN** the redirect is followed

### Requirement: Malformed login answers
A login answer of the wrong shape SHALL end the login with a protocol error, not with an internal error. Any failure
after the user approved the access SHALL revoke the new app password.

#### Scenario: Wrong shape of the user answer
- **WHEN** the user approved the access and the server's answer about the user has an array where an object belongs
- **THEN** the login reports a protocol error and the new app password is revoked on the server

#### Scenario: Wrong shape of the start answer
- **WHEN** the server answers the start of a login with a text where the poll object belongs
- **THEN** the login reports that the server does not answer like a Nextcloud server
