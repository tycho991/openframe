# Design

## Context

Eight separate errors in `:core`, each small. They share no code, so each decision below stands alone. All of them
are fixed in one implementation pull request; none changes the contract, the stored data, Android or the web UI.

## Goals / Non-Goals

**Goals:**

- The slideshow never stands for good after a failed or removed video.
- Each fix is the smallest change that removes the error, with a test that fails before it.

**Non-Goals:**

- Bidirectional formatting characters in device names (`U+202E` and the like). A given name keeps them today as well;
  filtering them is a question of its own for both kinds of names.
- Rename's length check, which counts UTF-16 units. It does not cut a name, so it splits no character.
- Any other change to the timing of videos, the update loop or the server's limits.

## Decisions

### 1. A failed video ends as a video

`SlideshowController` keeps the video on screen in `videoSeq` and `videoDone`; a tick while the video plays only sets
`intervalDone`. On the report `FAILED`, on the start timeout and on the watchdog, the controller now calls `endVideo()`
before `show(+1)`, which sets `videoSeq = -1` and cancels the video timer. A later tick then calls `show(+1)` as for a
photo, so the next search renders on demand again (spec "Bounded rendering ahead").

`show` also calls `endVideo()` where it sets the state to `Loading` (the item on screen left the order and nothing else
is ready): no video is on screen then, so none can hold back a tick.

The failed video can stay on screen while the search runs, as a photo that failed to render does. A late report of it
is stale, because `videoSeq` is -1. When the display comes on, `wake` plays it again as today.

Alternative: set only `videoDone`. Rejected: the watchdog and a late `ENDED` would still treat the video as current, and
the "Loading" case would need a second check.

### 2. An interval change restarts the running interval

A new collector on `settings.intervalSeconds` (distinct, without the first value) sends a command. Its handler calls
`armTimer()` only if the timer is running (`timer?.isActive`): not while paused, resting, during "Loading" without a
timer, or after the interval of a video has passed and only its end is awaited. The next change then comes one new
interval after the change.

Alternative: count the new interval from when the photo appeared, so a shorter interval that has already passed
changes the photo at once. Rejected: the controller measures intervals with the scheduler's `delay`, not with a clock it
could ask how long the photo has been on screen; restarting is simple and bounded by the new interval.

### 3. Path first, then method

`Router.match` sorts the matching routes by their number of literal segments and then, as a tie-break, by the first
segment where one has a literal and the other a parameter. The best path is the first one; the routes with exactly its
segments decide: a route with the method is found, otherwise `MethodNotAllowed` with their methods. A less specific
path is no longer used for another method. `GET /sources/login` answers 405 with `Allow: POST`.

### 4. One filter for both device names

`DeviceName.fromUserAgent` passes its last fallback through `singleLine` before it cuts the product token at the first
space or slash, so control characters become a space and end the token. A new helper `takeChars(n)` in `SingleLine.kt`
cuts a string to at most `n` UTF-16 units and drops a high surrogate left at the end. Pairing uses it for a given name
(64) and the fallback (32).

### 5. Stop the server that could not bind

`FrameServer.start` calls `s.stop()` in the `catch` of `startServer()`. NanoHTTPD's `stop` closes the server socket and
joins its thread, which has already ended after the failed bind.

### 6. The body deadline starts with the first read

For a JSON body over 64 KiB, `NanoHttpServer.serve` no longer calls `beginBody` before the handler runs. The body
stream calls it on its first read instead, which happens in the handler once it has a slot. Reading away an unread
body (`drain`) clears this so that the drain phase keeps its own deadline. Smaller JSON bodies are still read before
the handler, and other bodies keep their timeout per read.

### 7. Causes until one repeats

`Throwable.causes()` keeps an identity set of the errors it has returned and stops at the first cause already in it.

### 8. The dialog's time starts at its opening

`UpdateManager.Dialog` gets a mutable `version` and `untilMono`. `install` sets them as today, so the state shows a
deadline at once. `openDialog`, once it has the lock and the ready update, sets `version` to that update's version and
`untilMono` to now plus 10 minutes, together with the stored `InstallRequested`, and publishes the state.
`expireDialog` already waits for a session, so the dialog cannot expire before it opened.

## Risks / Trade-offs

- [A client that relied on the 404 for a known path with a wrong method] → none in the web UI or Home Assistant; both
  use the methods of the contract.
- [Restarting the interval on every change] → a user who changes the interval several times in a row delays the next
  photo each time, at most by the new interval.
