## ADDED Requirements

### Requirement: Query parameters of each request
The frame SHALL handle every request with only the query parameters of its own request line. A request without a query string SHALL be handled as having no query parameters, also when it follows another request on the same kept-alive connection.

#### Scenario: Request without a query after one with a query
- **WHEN** a client sends `GET /api/v1/photos?visible=true` and then `GET /api/v1/photos` on the same kept-alive connection
- **THEN** the second answer lists the same photos as `GET /api/v1/photos` on a new connection

#### Scenario: Request with another query
- **WHEN** a client sends a request with one query string and then a request with another on the same connection
- **THEN** the second request is handled with only its own query parameters
