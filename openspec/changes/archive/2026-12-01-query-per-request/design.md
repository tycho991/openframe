# Design

## Context

`NanoHttpServer` builds each `HttpRequest` with `HttpRequest.parseQuery(session.queryParameterString)`. In NanoHTTPD
2.3.1 one `HTTPSession` serves all requests of a connection. `execute()` gives every request a new parameter map
(`session.parameters`), but `queryParameterString` is written only in `decodeParms`, and `decodeHeader` calls that
only when the request line contains `?`. A request without `?` therefore keeps the query string of the request before
it. A `:core` test on `main` with one connection and the requests `?visible=true`, none and `?` saw the queries
`{visible=[true]}`, `{visible=[true]}` and `{}`. NanoHTTPD 2.3.1 is the last release, so there is no fixed version to
move to.

Routes that read the query today: `GET /photos` (`limit`, `cursor`, `sort`, `album`, `visible`, `subalbums`,
`noalbum`), the image route (`size`, `v`, `p`, and the image signature `t`), and a few others with `limit`.

## Goals / Non-Goals

**Goals:**

- Every request gets exactly the query parameters of its own request line.
- A test that fails with today's server, independent of timing.

**Non-Goals:**

- Replacing NanoHTTPD or changing how the query is parsed.
- Any other state that NanoHTTPD might keep between requests. Headers, method and URI are set per request already
  (`execute()` clears the headers and reads the request line anew).

## Decisions

### 1. The per-request parameter map tells whether there was a query

The server uses `session.queryParameterString` only when `session.parameters` is not empty; otherwise the query is
empty. The map is new for every request and filled only by `decodeParms` for this request line. The server never
calls `parseBody`, so nothing else fills it. A query that the library parses into no parameters at all (`?`, `?&`)
also parses to an empty map with `HttpRequest.parseQuery`, so the result is the same as today for every request that
has a query.

Alternatives considered:

- **Build the query from `session.parameters`.** NanoHTTPD trims keys and treats a part without `=` slightly
  differently, so odd queries would parse differently from today. Keeping the project's parser keeps one way to read
  a query.
- **Reset the private field by reflection** before each request. That depends on a private field name and on when
  NanoHTTPD reads the request line, and it is easy to break unnoticed.
- **Fork or patch NanoHTTPD**, or replace it. Far larger than the defect, and a new dependency needs its own
  verification metadata and review.

### 2. Tests on one connection

`HttpPipelineTest` gets a route that echoes the query keys and a test with `TestHttp.rawSequence` on one connection:
`?a=1`, no query, `?`, `?b=2` must give `a`, nothing, nothing, `b`. Before the fix the second request gives `a`, every
time. `LibraryApiTest` gets an API test against the contract: with one of two photos hidden,
`GET /api/v1/photos?visible=true` lists one photo and the following `GET /api/v1/photos` on the same connection lists
both.

## Risks / Trade-offs

- [A later NanoHTTPD fills `parameters` differently] → The project pins 2.3.1, and the test of decision 2 fails if the
  behaviour changes.
- [The image signature `t` could have been carried over] → In practice not: the image route requires `size`, so a
  request without any query gets 400 before the signature matters, and a connection belongs to one client. The fix
  removes the case anyway.

## Migration Plan

None. Nothing stored changes. The fix ships with the next release.

## After implementation

No deviation from the decisions. `NanoHttpServer` builds the query as an empty map when `session.parameters` is empty
and parses `session.queryParameterString` otherwise. Before the fix the new `HttpPipelineTest` gave `[a, a, , b]`
instead of `[a, , , b]`, and the new `LibraryApiTest` listed 1 photo instead of 2 for the request without a query;
with the fix both pass, the API test against the contract.
