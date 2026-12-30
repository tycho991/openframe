## ADDED Requirements

### Requirement: Method not allowed on a known path
A request whose path matches an endpoint of the API SHALL be answered by that endpoint's methods only. If the most specific matching path does not have the request's method, the frame SHALL answer 405 `method_not_allowed` with an `Allow` header naming its methods, and SHALL NOT fall back to a less specific path.

#### Scenario: Login path with GET
- **WHEN** a client sends `GET /api/v1/sources/login`
- **THEN** the frame answers 405 with `Allow: POST`

### Requirement: Device name from the browser
When a device pairs without a name, the name the frame derives from its User-Agent SHALL go through the same filter as a given name: control characters become a space and end the name. Shortening a device name SHALL NOT split a character outside the Basic Multilingual Plane.

#### Scenario: User-Agent with a control character
- **WHEN** a device without a name pairs with a User-Agent whose product name contains a control character
- **THEN** the list of paired devices shows the product name up to that character, without control characters

#### Scenario: Emoji at the limit
- **WHEN** a device pairs with a name whose 64th UTF-16 unit is the first half of an emoji
- **THEN** it is paired under the first 63 units, without half a character

### Requirement: Body deadline after waiting for the frame
The 10 seconds within which a JSON body over 64 KiB SHALL arrive SHALL start when the frame begins to read it, not while the request waits for the frame to serve it.

#### Scenario: Large body while the frame is busy
- **WHEN** every request slot of the frame is busy for 15 seconds and a client sends a JSON body of 100 KiB at once
- **THEN** the frame serves the request once a slot is free, without 408
