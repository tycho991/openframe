# Design

## Context

Separate, small errors in `:core` and three mismatches between contract and frame. Each decision below stands alone; all
of them go into one implementation pull request.

## Goals / Non-Goals

**Goals:**

- Each fix is the smallest change that removes the error, with a test that fails before it.

**Non-Goals:**

- Decoding chunked request bodies. No client of the frame sends them, and the frame checks the size of an upload before
  it reads it.
- The web UI: its polling of a login and its forms are handled in a change of their own.
- Asking the server for the user again after an approved login. The app password is revoked and the login fails, as
  before.
- Schedules that were already converted: the frame no longer has the former windows.

## Decisions

### 1. The runner knows that it is closed

`BoundedAsyncRunner.closeAll()` sets `closed` under the lock that `exec` takes. `exec` then closes the new connection
without a slot or a thread. `FrameServer` makes a new `NanoHttpServer` for every start, so the flag never has to be
reset.

### 2. Waking ends a manual off only

`DisplayController.woken()` clears the override only if it is an "off". A manual "on" then stays the decision, until the
next switching time as before.

### 3. A login stays pending through an outage

`NextcloudConnector.pollLogin` answers `pending` for the kinds `UNREACHABLE`, `SERVER` and `THROTTLED` and keeps the
flow. Everything else, such as a protocol error or a certificate that is not trusted, ends the login as before. The
flow ends after 20 minutes in any case.

If the lost answer was the one with the app password, the server has forgotten the login and the frame stays pending
until the 20 minutes are over. That is rare, and the user can start again at any time.

The start of a flow is kept on the monotonic clock, as for pairing; only the reported `expiresAt` uses the wall clock.

### 4. Brands of MP4

`MediaFormats` gets more major brands (`iso3` to `iso9`, `mp71`, `MSNV`, `XAVC`, `dash`, `M4VH`, `M4VP`). For another
major brand the compatible brands within the first 32 bytes and within the `ftyp` box decide: one that is a known MP4
brand makes the file an MP4. Known files that are no video name such a brand too, so the major brands of audio (`M4A `,
`M4B `, `M4P `), AVIF (`avif`, `avis`) and Canon raw photos (`crx `) stay unknown. Whether the device can play the file
is still the decoder's answer.

### 5. The library tells the slideshow what is gone

The visible photos do not change when a hidden photo is deleted, so `SlideshowController` gets a flow that emits on every
change of the library. On each, it checks whether the photo on screen still exists and otherwise sends itself a command
that moves on as for a deleted photo. If the order still holds the photo, the update of the visible photos is on its way
and does it. While the display is off nothing happens; `wake` already looks for a photo that is gone.

### 6. Spaces in folder names

`normalizeFolder` trims the input as a whole, since phone keyboards add a space after a word, and then only drops empty
segments. A folder whose last name ends with a space is entered with a `/` after it. The contract says so.

### 7. Attempts in the future

`UpdateManager.nextAttemptAt` treats a last attempt that lies more than a minute after now as missing, so the next check
is due at once, behind its other gates. Within that minute it counts as before: a clock corrected by a second right
after a check must not start another one.

### 8. Dim times of a converted schedule

After building the week, the conversion compares for every kept dim time the end of its former period with the end of the
dim period in the week, in minutes and without regard to time changes: the end of the day's window, or, if that is 24:00,
the end of the next day's window from 00:00 on, day by day, except that a next day that is on all day ends it at
midnight. If the new end is later, the dim time is dropped and logged.

Alternatives: ending the window a minute earlier would switch the display off and on; keeping the dim time leaves the
photos dark all day, which is worse than an evening that is not dimmed. The week cannot say when a dim period ends.

A dim time of 00:00 on a window across midnight becomes 23:59 of the day the window starts on, one minute early. A day's
dim time has to lie after the start of a window, and changing that rule for one minute would touch the API, the web UI
and Home Assistant. If the window itself starts at 23:59, the dim time is dropped as before.

### 9. Fifteen days

A window that exists once a week and is skipped once leaves 14 days between two on periods. `SEARCH_DAYS` becomes 15.

### 10. Requests with `Transfer-Encoding`

`NanoHttpServer.serve` answers 411 `length_required` before it looks at the body. RFC 9112 allows this for a body without
a length. It closes the connection, as the bytes that follow belong to no request. A client that is still sending would
lose the answer to a reset of the connection, so the body is read away first: until the last chunk, at most 8 MiB and for
the drain deadline. `411` joins the answers of every operation with a body in the contract.

### 11. Malformed percent signs

NanoHTTPD decodes the path and the query while it reads the headers, before `serve`, and lets the exception end the
connection. `Connection.run` therefore runs the session loop itself, with the same end as NanoHTTPD's, and on an
`IllegalArgumentException` writes a 400 `bad_request` with the usual headers and closes the connection.

### 12. Contract

- `InternalError` names `delete_failed`, `move_failed` and `album_unreadable` besides `internal_error`.
- `PairingRequest.deviceName` loses `maxLength`, as `SettingsPatch.name` has none: the frame shortens the name.
- `SourceSettings.folder` gets `maxLength: 1024`, the patch names it in its description, and `LimitsFixtureTest` compares
  it with the frame's constant.

### 13. The result of a login is kept

`NextcloudConnector` keeps the last result per device, with the flow's ID, for 20 minutes on the monotonic clock. The
server gives the app password once, so the frame cannot ask it again; without this a lost answer turned a finished login
into an expired one. An unexpected error (500) is not kept: that flow is unknown afterwards, as before. The kept result
renews no permission to widen a folder. Alternative: keep it until the browser confirms it. Rejected: a new request for a
case that a time limit covers.

## Risks / Trade-offs

- [A converted schedule loses a dim time that someone wanted] → it is logged and can be set again in the week plan; it
  concerns only windows that touch the next day's.
- [A client that sent chunked bodies] → it never worked; now it learns why.
- [A server that always answers with an error during a login keeps it pending for 20 minutes] → the user can cancel by
  starting again.
