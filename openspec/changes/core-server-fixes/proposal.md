# Proposal

## Why

A code review of `main` found eight errors in `:core`, in the slideshow, the HTTP server, pairing and the update. All
were found by reading the code; the tests do not cover these cases.

1. **Slideshow stands after a failed video.** When a video fails, does not start or hangs, the frame looks for the
   next item but keeps the video as the one playing. If no other item is ready and rendering on demand fails (a
   Nextcloud source offline), every later tick only notes that the interval has passed, as for a video that is still
   playing, and the slideshow stands until someone swipes. The same happens when the video on screen is deleted while
   nothing else is ready: the frame stays on "Loading".
2. **A new interval waits for the old one.** The interval is read only when its timer starts. Changing it from 24 hours
   to 30 seconds leaves the photo on screen for up to 24 hours.
3. **Wrong answer for a known path with another method.** `GET /api/v1/sources/login` falls back to the route
   `/sources/{sourceId}` and answers 404 for a source called "login", instead of 405 with `Allow: POST`.
4. **Device name from the browser unfiltered.** Without a device name, pairing takes up to 32 characters of the
   User-Agent as they are, control characters included, and both ways of shortening a name can cut a character outside
   the Basic Multilingual Plane (an emoji) in half.
5. **Socket left open after a failed bind.** When the server cannot bind its port, the new server is dropped without
   being stopped; each retry leaves a socket open until the garbage collector finds it.
6. **Large JSON bodies time out while waiting for a handler.** The 10 seconds for a JSON body over 64 KiB start before
   the request gets one of the handler slots, so waiting for a slot counts against the client and can end in 408.
7. **Endless loop on a cycle of causes.** The helper that walks an error's causes stops only at an error that is its
   own cause; two errors that name each other as cause loop forever.
8. **Installation dialog expires right after it opens.** A request to install is accepted while a check runs. If that
   check downloads a newer release first, the 10 minutes of the dialog have already run while it waited; the dialog can
   expire as soon as it opens, and the state names the older version.

## What Changes

- A video that failed, did not start or hung no longer counts as playing: later ticks try the next item again. The
  same when the video on screen left the order and the frame shows "Loading".
- A changed interval applies to the interval that is running: the next change comes one new interval after the
  change.
- The router picks the path first and then the method: a path that exists with other methods answers 405 with `Allow`.
- The device name from the User-Agent goes through the same filter as a given name, and names are shortened only
  between whole characters.
- A server that could not bind is stopped before the next retry.
- The deadline of a JSON body over 64 KiB starts when the handler reads it.
- The walk over an error's causes ends at any error it has seen before.
- The 10 minutes of the installation dialog start when it opens, and the state names the version it installs.
- No new setting, no change to the contract, Android or the web UI.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `video-playback`: new requirement "Slideshow goes on after a failed video".
- `slideshow-display`: new requirement "New interval at once".
- `admin-access`: new requirements "Method not allowed on a known path", "Device name from the browser" and "Body
  deadline after waiting for the frame".
- `kiosk-host`: new requirements "Failed bind leaves no socket open" and "Errors with a cycle of causes".
- `app-update`: new requirement "Dialog time starts when the dialog opens".

## Impact

- `core/.../slideshow/SlideshowController.kt`: video end on failure and timeout, end of the video on "Loading", new
  command for an interval change.
- `core/.../http/Router.kt`, `core/.../http/NanoHttpServer.kt`, `core/.../http/FrameServer.kt`.
- `core/.../auth/AccessControl.kt`, `core/.../api/PairingRoutes.kt`, `core/.../SingleLine.kt`.
- `core/.../Throwables.kt`, `core/.../update/UpdateManager.kt`.
- Tests in `SlideshowControllerTest`, `HttpPipelineTest`, `ServerLimitsTest`, `LocalAccessTest`, `PairingTest`,
  a new `ThrowablesTest` and `UpdateInstallTest`.
- No change to storage, contract, Android or the web UI.
