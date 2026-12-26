# Tasks

The whole change goes into one implementation pull request, titled `fix: …`. It touches only `webadmin/`: no
contract, no `:core`, no `:android`. Check the places named here against `main` before editing. Each test fails before
its fix.

## 1. Lists and session

- [ ] 1.1 Key the list in `components/SkippedFiles.svelte` by position (design decision 1). Verify: a component test
  renders two skipped files with the same path, opens the list and finds both entries.
- [ ] 1.2 In `lib/api/client.ts`, pass the token a request was sent with to `toError`, for `call()` and the upload, and
  clear the store and call `onUnauthorized` only while the store still holds it (design decision 2). Verify: a client
  test where the store gets a new token while a request with the old one is pending, the request answers 401, and the
  new token stays stored without `onUnauthorized`; and the existing test that a 401 for the current token clears it.
- [ ] 1.3 In `lib/session.svelte.ts`, let `unpaired()` set `session.pairedAs` to `null` (design decision 5). Verify: a
  session test.

## 2. Polls

- [ ] 2.1 Add `nudge()` to `Poll` in `lib/poll.ts` and `nudgeState()` to the session; the safe mode banner calls
  `nudgeState()` while it says the frame restarts (design decision 3). Verify: a poll test where an attempt takes three
  intervals and `nudge()` is called meanwhile, and the answer is applied; and a `SafeModeBanner` test with a slow
  `/state` that ends with the banner hidden.
- [ ] 2.2 In `components/SourcesView.svelte`, invalidate the sources poll after a share was added (design decision 7).
  Verify: a component test where a poll answer without the new source arrives after the add, and the source stays
  listed.

## 3. Components

- [ ] 3.1 In `components/PhotoDetail.svelte`, show a save error only while the photo it was saved for is open (design
  decision 4). Verify: a component test that saves, switches to another photo, lets the save fail, and finds no error
  under the other photo.
- [ ] 3.2 In `components/SettingsView.svelte`, mark the display switch and the brightness slider busy with
  `aria-disabled` instead of `disabled` during their request; ignore a click on the switch, and send the latest slider
  change after the running request (design decision 6). Verify: component tests that the focused switch and slider stay
  focused and not disabled during their request, and that a second slider change is sent after the first.
- [ ] 3.3 In `lib/uploads.svelte.ts`, mark a video over `LIMITS.maxVideoBytes` failed and not retryable when it is
  added, with the text for `video_too_large` (design decision 8). Verify: an `Uploads` test with a video over the limit
  that is never passed to the upload function, and one with an image of the same size that is.

## 4. Checks

- [ ] 4.1 In `webadmin/`, `npm run lint`, `npm run typecheck`, `npm test` and `npm run e2e` are green, and
  `openspec validate webadmin-review-fixes` ends with exit 0 and without warnings.
