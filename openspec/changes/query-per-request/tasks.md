# Tasks

One implementation pull request for the whole change, titled `fix: …`. Line references are to `main` at b2f72be;
check them again before editing. No contract change, no web UI change and no device rows: the server code and the
library are the same on the frame.

## 1. Failing test first

- [ ] 1.1 In `HttpPipelineTest`, add a public route `GET /api/v1/query` that answers with the sorted query keys, and
  the test "Each request on a connection has its own query" (`admin-access` › Query parameters of each request): one
  `http.rawSequence` with `?a=1`, no query, `?` and `?b=2` gives `a`, nothing, nothing and `b`. Verify: on today's
  server it fails on the second request (`a`). Note this in the pull request.

## 2. The server

- [ ] 2.1 In `core/.../http/NanoHttpServer.kt` (line 118), build the query as an empty map when
  `session.parameters` is empty and with `HttpRequest.parseQuery(session.queryParameterString)` otherwise, with a
  comment that NanoHTTPD 2.3.1 keeps the previous query string on a kept-alive connection (design decision 1).
  Verify: the test of 1.1 and the rest of the `http` tests are green.
- [ ] 2.2 In `LibraryApiTest`, add "A request without a query on a kept-alive connection" (`admin-access` › Query
  parameters of each request › Request without a query after one with a query): two photos, one hidden, then one
  `frame.http.rawSequence` with the frame's `Authorization` header: `GET /api/v1/photos?visible=true` has `total` 1,
  the following `GET /api/v1/photos` has `total` 2. Verify: the test is green and its answers are checked against the
  contract.

## 3. Checks

- [ ] 3.1 Run `./gradlew check` and, in `webadmin/`, `npm run lint`. Verify: both green. `npm run e2e` is not needed
  (no web UI change); CI runs it.
- [ ] 3.2 `openspec validate query-per-request` ends with exit 0 and no warnings. Write a short "After
  implementation" section in `design.md` with any deviation. Verify: the section is there.

## Workflow follow-up

- Close finding 105 in the private findings list after the merge, with the pull request number.
- Archive the change after the release that contains it. No device rows are needed.
