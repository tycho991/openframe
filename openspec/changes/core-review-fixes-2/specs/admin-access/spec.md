## ADDED Requirements

### Requirement: Late connections of a stopped server
When the server stops, for example to bind anew after a network change, it SHALL close every connection, also one that it accepted while it was stopping. A stopped server SHALL NOT answer any more requests.

#### Scenario: Connection accepted while the server stops
- **WHEN** a client's connection is accepted at the moment the server stops, and the server then starts anew
- **THEN** that connection is closed, and the client's next request reaches the new server

### Requirement: Request bodies without a length
A request with a `Transfer-Encoding` header SHALL get 411 `length_required`, and the frame SHALL close the connection after the answer. The bytes of its body SHALL NOT be taken as another request.

#### Scenario: Chunked upload
- **WHEN** a paired client sends a photo to `POST /api/v1/photos` with `Transfer-Encoding: chunked`
- **THEN** the frame answers 411 `length_required`, stores nothing and closes the connection

#### Scenario: Chunked JSON
- **WHEN** a client sends the JSON of `POST /api/v1/pairing` with `Transfer-Encoding: chunked`
- **THEN** the frame answers 411 `length_required` and does not count a failed pairing attempt

### Requirement: Malformed percent signs
A request whose path or query contains a percent sign that does not begin a valid escape SHALL get 400 `bad_request` with the security headers of every answer.

#### Scenario: Broken query
- **WHEN** a client requests `/api/v1/info?x=%zz`
- **THEN** the frame answers 400 `bad_request` without an error entry in the log
