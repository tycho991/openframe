## ADDED Requirements

### Requirement: Requested code in an open hint
While a client's request to show a code holds, a hint that is open or that a tap opens SHALL stay up until the request
ends, and SHALL NOT hide itself after a few seconds. A tap SHALL still close it.

#### Scenario: Hint already open
- **WHEN** a tap opened the hint and the user chooses "Show code on frame" in a browser before the hint hides itself
- **THEN** the hint with the code stays up as long as after a request with the hint closed

#### Scenario: Hint opened again
- **WHEN** the user closes the hint of such a request with a tap and opens it again with another tap
- **THEN** the hint stays up until the request ends
