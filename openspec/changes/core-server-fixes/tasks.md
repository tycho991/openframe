# Tasks

The whole change goes into one implementation pull request, titled `fix: …`. It touches only `:core`: no contract,
no `:android`, no web UI. Check the places named here against `main` before editing. Each task starts with a test that
fails before the fix.

## 1. Slideshow

- [x] 1.1 In `core/.../slideshow/SlideshowController.kt`, call `endVideo()` before `show(+1)` on the report `FAILED`,
  on the start timeout and on the watchdog, and where `show` sets `Loading` (design decision 1). Verify:
  `SlideshowControllerTest` gets "After a failed video a later interval renders the next photo again" and "After the
  video on screen is deleted a later interval renders the next photo again".
- [x] 1.2 Re-arm the running timer when `intervalSeconds` changes (design decision 2). Verify: `SlideshowControllerTest`
  gets "A shorter interval applies from the change" (24 hours, change to 30 seconds after an hour, next photo 30 seconds
  later) and "An interval change while paused waits for the resume".

## 2. HTTP server

- [x] 2.1 In `core/.../http/Router.kt`, pick the most specific path first and then the method (design decision 3).
  The contract harness of the tests (`testing/Contract.kt`) picks its operation the same way and accepts only 405 for
  a path of the contract without the method. Verify: `HttpPipelineTest` gets "A known path with another method answers
  405 and does not fall back" (`GET /api/v1/sources/login`-like routes: 405 with `Allow: POST`), `SourcesApiTest` gets
  "GET on the login path answers 405 instead of looking for a source", and the existing routing tests stay green.
- [x] 2.2 In `core/.../http/FrameServer.kt`, stop the server whose bind failed (design decision 5). Verify:
  a new `FrameServerTest` gets "Retries on a taken port leave no socket open" (open file descriptors after 50
  failed starts at most a few more than before).
- [x] 2.3 In `core/.../http/NanoHttpServer.kt`, start the deadline of a JSON body over 64 KiB at its first read (design
  decision 6). Verify: `ServerLimitsTest` gets "A large JSON body waiting for a handler slot does not time out".

## 3. Pairing

- [x] 3.1 Filter the User-Agent fallback with `singleLine` and shorten device names with `takeChars` (design decision
  4). Verify: `PairingTest` gets "A name from the User-Agent has no control characters" and "A name is not cut inside a
  character".

## 4. Errors and update

- [x] 4.1 In `core/.../Throwables.kt`, stop `causes()` at a cause seen before (design decision 7). Verify: a new
  `ThrowablesTest` gets "A cycle of two causes ends".
- [x] 4.2 In `core/.../update/UpdateManager.kt`, set the dialog's version and deadline when it opens (design decision
  8). Verify: `UpdateInstallTest` gets "A newer update found during the request gets the dialog and its full time".

## 5. Checks

- [x] 5.1 `./gradlew check` is green, and `openspec validate core-server-fixes` ends with exit 0 and without warnings.
