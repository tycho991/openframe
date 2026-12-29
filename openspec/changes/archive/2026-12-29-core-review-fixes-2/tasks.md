# Tasks

One implementation pull request, titled `fix: …`. Each behaviour gets a test that fails before the fix.

## 1. HTTP server

- [x] 1.1 `BoundedAsyncRunner` closes a connection that comes after `closeAll()` (design decision 1). Verify:
  `ServerLimitsTest` "A connection accepted while the server stops is closed".
- [x] 1.2 411 `length_required` for `Transfer-Encoding`, with the body read away and the connection closed (design
  decision 10); `411` in the contract and a text for it in the web UI. Verify: `ServerLimitsTest` for a chunked JSON
  body, a chunked upload and the closed connection.
- [x] 1.3 400 for a malformed percent sign in path and query (design decision 11). Verify: `ServerLimitsTest`, with the
  security headers and without an error in the log.

## 2. Display and schedule

- [x] 2.1 `woken()` ends only a manual off (design decision 2). Verify: `DisplayControllerTest` "A manual on at night
  survives the installation dialog".
- [x] 2.2 `ScheduleConversion` drops dim times that would hold longer and moves 00:00 to 23:59 (design decision 8);
  README. Verify: `ScheduleConversionTest` for the scenarios, and "Same periods as before" with overlapping windows in
  which the dropped days are left out.
- [x] 2.3 `SEARCH_DAYS` 15 (design decision 9). Verify: `DisplayScheduleTest` "The only window in the skipped hour".

## 3. Sources

- [x] 3.1 A login stays pending through an outage and runs on the monotonic clock (design decision 3). Verify:
  `NextcloudConnectorTest` for each kind of error and for a clock set during the login.
- [x] 3.2 `normalizeFolder` keeps spaces inside the path (design decision 6). Verify: `SourceConfigTest`.

- [x] 3.3 The result of an ended login is given again (design decision 13); contract, then `npm run gen:api`. Verify:
  `NextcloudConnectorTest` for a done and a failed login, the time limit, another device, a new login and a revoked
  pairing.

## 4. Library, slideshow and update

- [x] 4.1 More MP4 brands and the compatible brands (design decision 4). Verify: `JvmMediaEngineTest`.
- [x] 4.2 The slideshow moves on when the photo on screen is gone from the library (design decision 5). Verify:
  `SlideshowControllerTest` for hidden then deleted, also paused, and a test through `FrameCore`.
- [x] 4.3 `nextAttemptAt` ignores an attempt in the future (design decision 7). Verify: `UpdateCheckTest`.

## 5. Contract

- [x] 5.1 `InternalError`, `deviceName` and `folder` (design decision 12), then `npm run gen:api`. Verify:
  `LimitsFixtureTest`, `npm run lint` and `npm run typecheck`.

## 6. Checks

- [x] 6.1 `./gradlew check`, `npm run lint`, `npm run typecheck` and `npm test` are green, and `openspec validate
  core-review-fixes-2` ends with exit 0 and without warnings.
