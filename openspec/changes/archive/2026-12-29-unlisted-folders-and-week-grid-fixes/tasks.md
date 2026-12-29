# Tasks

One implementation pull request, titled `fix: …`. No change to the contract or the API.

## 1. Scan

- [x] 1.1 `FolderListing.unreadable` as the set of paths that could not be read, filled by `walkFolder` also for a folder
  whose `list()` gives `null` and that is still there (design decision 1). Verify: `FolderListerTest` "A subfolder that
  cannot be listed is named" and "A subfolder deleted during the walk is left out".
- [x] 1.2 `LocalPhotoSource` keeps the known photos and skipped files at and below those paths. Verify:
  `ScanEfficiencyTest` or `LocalPhotoSourceTest` for every scenario of "Unreadable folders during a scan", and no edit
  for an unchanged scan with an unreadable folder.

## 2. Trash

- [x] 2.1 `TrashStore`: `walk` reports what it could not list, `read` tells an unreadable entry from an empty one, and
  `deleteEmpty` for the clean-up (design decision 2). Verify: `TrashStoreTest` for both scenarios of "Unreadable folders
  in the trash", for a start with an unreadable entry, and for `deleteEmpty` on a folder that holds a file.

## 3. Forms

- [x] 3.1 `lib/keepInput.ts` with unit tests (nested objects, place and days as a whole, `null`), used in `SettingsView`
  and `SourceCard` (design decision 3). Verify: e2e for both scenarios of "Input during a save".

## 4. Week grid

- [x] 4.1 `removeBlock` clears the dim time with the last window. Verify: `week.test.ts` and e2e "Day switched off".
- [x] 4.2 Drag threshold, undo on `pointercancel`, `touch-action: pan-y` (design decisions 5 and 6). Verify: e2e "Press
  with a slight movement"; e2e in Chromium with a synthesized touch swipe for "Swipe over the blocks on a phone"; the
  existing drag test.
- [x] 4.3 Typed times as a draft with the message in both languages, `pending` blocks saving, "Discard changes" drops the
  text (design decision 7). Verify: e2e for both scenarios of "Typed times that give no block".

## 5. Checks

- [x] 5.1 `./gradlew check`, `npm run lint`, `npm run typecheck`, `npm test` and `npm run e2e` are green, and `openspec
  validate unlisted-folders-and-week-grid-fixes` ends with exit 0 and without warnings.
