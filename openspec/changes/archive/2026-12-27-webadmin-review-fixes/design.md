# Design

## Context

The web UI keeps its session in `lib/session.svelte.ts`, calls the frame through `lib/api/client.ts` and asks again
and again through `poll()` in `lib/poll.ts`. A poll runs one attempt at a time; `refresh()` aborts the running attempt
and asks at once, `invalidate()` discards the running attempt's answer. The eight errors sit in these helpers and in
the components that use them. None of them needs the frame to change.

## Goals / Non-Goals

**Goals:**

- Fix the eight cases from the review with the smallest change each, and cover each with a test that fails before the
  fix.

**Non-Goals:**

- Naming the source in `GET /skipped-files`. The list shows path and reason only, and the source would need a contract
  change; it can come later with its own change if the list should show it.
- Other controls that become `disabled` during a request. Only the display switch and the brightness slider are named
  by the review; buttons that start a one-off action (save, delete) may still disable themselves.

## Decisions

### 1. Skipped files keyed by position

`SkippedFiles.svelte` keys the list by its index. The list is replaced as a whole on every load and has no state per
row, so a key by position loses nothing. Adding the source to the contract was weighed and left out (see Non-Goals).

### 2. A 401 clears only the token it was sent with

`call()` and the upload read the token once before sending. `toError` gets that token and clears the store and calls
`onUnauthorized` only when the store still holds it. A 401 for a token that has been replaced since is returned as an
error to its caller and changes nothing else. A request sent without a token, while the store is empty, still counts
as unauthorized, as today.

### 3. `nudge()` on the poll

`Poll` gets `nudge()`: ask now unless an attempt is running; a running attempt is left alone, and the next one comes at
the interval after it as usual. The session exports `nudgeState()`, and the safe mode banner calls it every 2 seconds
instead of `refreshState()`. `refreshState()` keeps its meaning (after an action the answer must be new) for every other
caller. The time limit of one attempt (10 s) still ends an attempt that hangs.

### 4. Comment error only for the photo it belongs to

The `catch` of `saveComment` checks `photo.id !== sentFor` as the success path does. If another photo is open, the
error is dropped; the draft of the saved photo stays, so the text is not lost and saving it again shows its own error.

### 5. `unpaired()` drops `pairedAs`

`unpaired()` sets `session.pairedAs = null` with the other session state. The notice belongs to one pairing.

### 6. `aria-disabled` on the display controls

As the album switch in the photos (design decision 9 of `album-groups-in-photos`): the display switch keeps `disabled` only
while the display is not available, and uses `aria-disabled` while its request runs; a click then does nothing. The
brightness slider keeps `disabled` only while the brightness is not available; during a request it carries
`aria-disabled`, and a change made meanwhile is remembered and sent when the request ends (only the latest one), so
that the slider does not jump back under the user's hand.

### 7. Invalidate the sources poll after adding

`addShare` calls `sourcesPoll.invalidate()` after the frame answered, before it puts the new source into the list. A
poll answer from before the add is discarded; the next poll comes at the interval and includes the new source.

### 8. Videos over the limit fail in the list

`Uploads.add` marks a video whose size is over `LIMITS.maxVideoBytes` as failed with the text for `video_too_large`,
not retryable, so `start()` never sends it. A file counts as a video when its MIME type starts with `video/` or its
extension is one the frame takes as video (`mp4`, `m4v`, `mov`, `3gp`, `webm`). The frame still checks the size itself.

## Risks / Trade-offs

- [A browser that reports no MIME type and an unknown extension] → the frame refuses the file after the upload, as
  today.
- [A 401 for a replaced token leaves a request failed without unpairing] → that is intended: the current token is
  valid, and the next request with it works.
