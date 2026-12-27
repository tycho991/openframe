# Proposal

## Why

A review of 0.22.0 found seven errors that should be fixed before the others: two can lose photos or what the user
stored about them, one loses typed input, and four are in the new week grid. All were found by reading the code; the
tests do not cover these cases.

1. A subfolder of the photo folder that cannot be listed for a moment is left out of the scan without a word. The scan
   takes every photo in it for deleted; the next one adds them as new photos, without their hidden state, comments,
   sections and rotation.
2. The hourly check of the trash takes a folder it cannot list for an empty one and deletes the entry. If listing works
   again at that moment, the photo is deleted for good before its 7 days are over; otherwise its record is lost.
3. The settings form and a source's settings stay editable while a save runs, but the answer replaces the whole form.
   What was typed meanwhile is lost without notice. For a source this also happens after the confirmation login,
   possibly minutes later.
4. Deleting the only block of a day in the week grid keeps the day's dim time. The day then breaks a rule, saving is
   blocked, and the field for the dim time is not shown any more.
5. Pressing a block with the slightest movement rounds its times to 15 minutes, without a real drag.
6. A finger that scrolls the page and starts on a block moves the block instead.
7. A typed start or end that gives no valid block is ignored while the field goes on showing it, so the user saves
   other times than the ones on the screen.

## What Changes

- A scan keeps the entries at and below a folder or file it could not read, and logs how many there were.
- The trash keeps an entry whose folder cannot be listed, with its record, until it can. Cleaning up an entry without
  files deletes only empty folders, never a file.
- After a save, only fields that still hold what was sent take the frame's answer; newer input stays as a draft.
- Deleting the last block of a day clears its dim time.
- A block moves only after the pointer has moved a few pixels, and a vertical swipe that starts on it scrolls the page.
- A typed time that gives no valid block stays in its field with a message, and saving is blocked until it is valid.
- No new setting and no change to the API or the contract.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `photo-library`: new requirements "Unreadable folders during a scan" and "Unreadable folders in the trash".
- `web-admin`: new requirements "Input during a save", "Dim time of a day without blocks", "Pressing and dragging a
  block", "Scrolling over the week grid" and "Typed times that give no block".

## Impact

- `core/.../platform/FolderLister.kt`, `core/.../library/LocalPhotoSource.kt`: the listing names the paths it could not
  read; the scan keeps the entries there. `AndroidFolderLister` uses the same walk and needs no change.
- `core/.../library/TrashStore.kt`: the walk reports what it could not list.
- `webadmin/src/components/SettingsView.svelte`, `SourceCard.svelte`, a new `lib/keepInput.ts`.
- `webadmin/src/components/WeekGrid.svelte`, `lib/week.ts`, both language files.
- The week plan on the dashboard card of ha-openframe is a port of the week grid; it gets the same four fixes there.
