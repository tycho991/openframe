# Proposal

## Why

On a kept-alive connection, a request without a query string is handled with the query parameters of the request
before it. `GET /api/v1/photos?visible=true` followed by `GET /api/v1/photos` on the same connection answers the
second request as if it had asked for visible photos only. The HTTP library behind the server (NanoHTTPD 2.3.1)
replaces its stored query string only when a request line contains `?`. The web UI always sends a query to the routes
that read one, so it is not affected. Clients that call a route without a query and keep their connection open, such
as Home Assistant or `curl` with several URLs, can get a wrong answer. This came up while writing the e2e tests of
`webadmin-robustness` and was reproduced in a `:core` test on `main`.

## What Changes

- Each request is handled with the query parameters of its own request line only. A request without a query string
  has no query parameters, also on a kept-alive connection.
- The server takes the query string from the library only when the library parsed parameters for that request;
  otherwise the query is empty. The query parser itself stays as it is.
- A `:core` test sends requests with and without a query on one connection, and an API test does the same with
  `GET /api/v1/photos`.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `admin-access`: a new requirement "Query parameters of each request", next to the other requirements on how the
  frame's server handles connections and requests.

## Impact

- `core/.../http/NanoHttpServer.kt`: where the request's query is built.
- Tests: `HttpPipelineTest` and `LibraryApiTest`.
- No change to the contract, the web UI, the display or stored data.
