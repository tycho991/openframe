# Tasks

One implementation pull request, titled `fix: …`. It touches only `webadmin/`: no contract, no `:core`, no `:android`.
Each test fails before its fix.

## 1. Photos

- [x] 1.1 `PhotoDetail.svelte` takes over a comment changed elsewhere (design decision 1). Verify: e2e for both scenarios
  of "Comment changed elsewhere".
- [x] 1.2 `PhotosView.svelte` takes only the sent photos out of the selection (design decision 10). Verify: e2e for
  "Photo selected while others are hidden".
- [x] 1.3 `UploadPanel.svelte` handles the dialog's `close` event (design decision 3). Verify: e2e for "Escape several
  times", and one that closes the dialog like the browser does, during and after an upload.

## 2. Sources

- [x] 2.1 `pollLogin` asks again after an unreachable frame (design decision 2). Verify: `sources.test.ts`.
- [x] 2.2 `lib/logins.svelte.ts` holds the running logins; `SourcesView` and `SourceCard` use it, `unpaired()` and the
  removal of a source end them (design decision 2). Verify: `logins.test.ts`, and e2e for every scenario of "Account
  login goes on".

## 3. Settings

- [x] 3.1 `SettingsView.svelte` keeps a newer slider value (design decision 4). Verify: e2e for "Next drag before the
  answer".
- [x] 3.2 `PlaceSearch.svelte` returns to the choice on blur (design decision 9). Verify: e2e for "Typed and left".
- [x] 3.3 Hidden dim times do not block saving and are dropped by it (design decision 5). Verify: `week.test.ts`, and e2e
  for both scenarios of "Hidden dim times".
- [x] 3.4 `SettingsView.svelte` ends a drag that led back to its start (design decision 4). Verify: e2e for "Changed
  elsewhere after a drag without a change".

## 4. Week grid

- [x] 4.1 `pressMode` and pointer handling on the track, grips at the selected block (design decision 6). Verify:
  `week.test.ts`; e2e for both scenarios of "Resizing short blocks" and for "Finger beside a block of 15 minutes".
- [x] 4.2 `keyAction` takes the event; the focus goes to "+" after a removal (design decision 7). Verify: `week.test.ts`;
  e2e for "Delete held down" and "Back in the history".
- [x] 4.3 `aria-invalid` and `aria-describedby` of the three fields (design decision 8). Verify: e2e for both scenarios of
  "Errors of the week fields for screen readers".

## 5. Checks

- [x] 5.1 `npm run lint`, `npm run typecheck`, `npm test` and `npm run e2e` are green, and `openspec validate
  webadmin-review-fixes-2` ends with exit 0 and without warnings.
