# Proposal

## Why

A review of the whole codebase at 0.22.0 found the following errors in `:core` and in the API contract. All were found
by reading the code; the tests do not cover these cases.

1. **A connection outlives the server.** A connection accepted while the server stops is started after the server closed
   its connections. It stays open, and the stopped server goes on answering on it, for example with the state from
   before a restart within the app. A flaky browser test in CI points to the same cause.
2. **A manual "on" is lost when the frame wakes itself.** A client switches the display on at night; when the
   installation dialog opens later, the display goes off a few minutes after it, because waking ends every manual
   choice and not only a manual "off".
3. **One network error ends a Nextcloud login.** While the user approves the access, a single failed request of the frame
   to the server ends the login, and it has to be started again.
4. **MP4 videos refused by their brand.** The frame knows six of the brands an MP4 file can name first. Videos of some
   cameras and tools name another one and are skipped as unknown, although the device could play them.
5. **A hidden photo that is deleted stays on screen.** Deleting the photo on screen moves the slideshow on at once, but
   not if the photo was hidden before; while paused it stays for good.
6. **Folder names with a space at an end.** The frame removes spaces at the start and end of every folder name in a
   source's path and then asks the server for a folder that does not exist.
7. **A new login expires when the clock is set.** The 20 minutes of a login run on the wall clock.
8. **No update checks after a wrong clock.** If the clock was ahead during a check and is set back, the automatic checks
   stop until the clock reaches that wrong time again or the app restarts.
9. **Converted schedules that dim through the next day.** Where a stored window touches or overlaps the next day's
   window, the converted dim time now holds to the end of the joined period, for example all Saturday.
10. **A dim time at midnight is lost.** A stored window across midnight with the dim time 00:00 no longer dims after the
    update.
11. **No on period found around the clock change.** If the week's only window falls into the hour that the spring change
    skips, the frame looks too few days ahead and reports no next switching time.
12. **Chunked request bodies.** A request with `Transfer-Encoding: chunked` is read as an empty body and gets a
    misleading error, and its body is then read as the next request.
13. **No answer to a malformed percent sign.** `GET /api/v1/photos?album=%zz` closes the connection without an answer.
14. **Contract and frame disagree.** The contract says that a 500 always carries `internal_error`, forbids device names
    over 64 characters that the frame accepts and shortens, and does not mention the 1024 characters of a source
    folder.
15. **A lost answer turns a finished login into an expired one.** The frame reports the result of a Nextcloud login once.
    If that answer does not reach the browser, the next question is answered with `expired`, although the account was
    added.

## What Changes

- A stopped server closes connections that arrive late.
- Waking ends only a manual "off".
- An unreachable server, a server error or a request to wait leaves a login pending until it expires.
- MP4 is recognized by more brands, and by the compatible brands a file names. Files skipped before are tried again after
  the update, as after every update.
- The slideshow moves on when the photo on screen is deleted, also if it was hidden.
- Spaces at the ends of folder names inside a path are kept; those around the whole input are still removed.
- The result of a login is reported again for 20 minutes to the device that started it.
- A login's 20 minutes and the update checks no longer depend on a clock that is set.
- The conversion of a stored schedule drops a dim time that would hold longer than before, with a log line, and keeps
  one at midnight as 23:59 of the day before.
- The schedule looks 15 days around the moment instead of 8.
- A request with `Transfer-Encoding` gets 411 `length_required`, a malformed percent sign 400 `bad_request`.
- The contract states the 411, the codes a 500 can carry, no length for `deviceName` and 1024 characters for a source's
  folder.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `admin-access`: new requirements "Late connections of a stopped server", "Request bodies without a length" and
  "Malformed percent signs".
- `display-schedule`: new requirements "Manual on kept when the frame wakes", "Converted dim times that would hold
  longer", "Converted dim time at midnight" and "Window skipped by the clock change".
- `nextcloud-source`: new requirements "Login survives a short outage", "Login time and a clock that is set" and
  "Result of a login asked for again".
- `photo-library`: new requirement "Brands of MP4 files".
- `slideshow-display`: new requirement "Hidden photo on screen deleted".
- `remote-sources`: new requirement "Spaces in folder names".
- `app-update`: new requirement "Checks after the clock was ahead".

## Impact

- `core/.../http/Connections.kt`, `core/.../http/NanoHttpServer.kt`
- `core/.../display/DisplayController.kt`, `core/.../display/DisplaySchedule.kt`,
  `core/.../settings/ScheduleConversion.kt`
- `core/.../nextcloud/NextcloudConnector.kt`, `core/.../sources/StoredSource.kt`
- `core/.../platform/MediaEngine.kt` (`MediaFormats`)
- `core/.../slideshow/SlideshowController.kt`, `core/.../FrameCore.kt`
- `core/.../update/UpdateManager.kt`
- `api/openapi.yaml`, the web UI's generated types and its text for `length_required`; README (the conversion of dim times)
- No new setting, no change to stored data. The frame accepts and sends what it did before, except for the 411 and the
  400 above. The web UI's own handling of a failed poll is not part of this change.
