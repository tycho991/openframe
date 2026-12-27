# Proposal

## Why

A code review of `main` found eight errors in the web UI. All were found by reading the code; the tests do not cover
these cases.

1. The list of skipped files is keyed by the path. Skipped files are kept per source, and `GET /skipped-files` does not
   name the source, so the same relative path skipped in two sources gives two equal keys. Svelte then throws
   `each_key_duplicate` and the photo view breaks.
2. Any 401 clears the token that is stored now, not the token the request was sent with. A slow request with an old
   token that answers after the browser paired again through a link deletes the new token; the one-time link is then
   used up.
3. While the frame restarts from safe mode, the banner asks the frame every 2 seconds, and each ask aborts the
   attempt still in flight. If `/state` takes longer than 2 seconds, no answer is ever applied and the banner stays on
   "restarting".
4. When saving a comment fails after the user opened another photo, the error shows under the other photo.
5. After the pairing is lost, the "Paired as …" notice of the earlier link pairing is kept. After pairing again with a
   code it names the old, deleted device, and its Rename gets 404.
6. The display switch and the brightness slider become `disabled` while their request runs, so they lose the keyboard
   focus.
7. Adding a share does not discard a sources poll that is running; its older answer hides the new source again for up
   to 3 seconds.
8. The upload sends a video over the 1 GiB limit in full before the frame refuses it.

## What Changes

- The skipped files list no longer depends on unique paths.
- A 401 clears the stored token only if it is still the token the request carried; otherwise the session stays paired.
- The restart banner asks again only when no ask is running, so a slow answer is applied.
- A failed comment save shows its error only while the same photo is open.
- Losing the pairing also drops the "Paired as …" notice.
- The display switch and the brightness slider stay focusable while their request runs and ignore or queue input
  instead of being disabled.
- Adding a share discards the answer of a sources poll that started before it.
- A video file over the limit is refused in the upload list before anything is sent.
- No change to the API, the contract, `:core` or `:android`.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `web-admin`: new requirements "Skipped files with the same path", "Stale unauthorized answer", "Restart notice with
  a slow frame", "Comment error stays with its photo", "Paired-as notice after the pairing is lost", "Focus on the
  display controls", "New share stays visible" and "Oversized video refused before the upload".

## Impact

- `webadmin/src/components/SkippedFiles.svelte`, `lib/api/client.ts`, `lib/poll.ts`, `components/SafeModeBanner.svelte`,
  `lib/session.svelte.ts`, `components/PhotoDetail.svelte`, `components/SettingsView.svelte`,
  `components/SourcesView.svelte`, `lib/uploads.svelte.ts` and `components/UploadPanel.svelte`.
- Unit and component tests for each case (Vitest), e2e only where a component test cannot show it.
