# Design

## Context

- `walkFolder` calls `File.list()` for each subfolder and skips it if the result is `null`. `FolderListing.unreadable`
  is a count, and only of entries whose `stat` failed; `LocalPhotoSource.scanFolder` logs it and still removes every
  known entry that is not in the listing.
- `TrashStore.walk` reads `listFiles().orEmpty()`. `read` counts the files with it and calls `deleteTree` for a count of
  0; `buildLocked` then drops the records of the entries it did not find.
- `SettingsView.submit` and `SourceCard.store` set `form = structuredClone(answer)`.
- `WeekGrid.svelte` moves a block on every `pointermove` through `moveBlock`, which snaps the absolute start. Blocks
  have `touch-action: none`. `setBlockTimes` returns the day unchanged for times that give no block.

## Goals / Non-Goals

**Goals:**

- A folder or file that cannot be read is never taken for one that is gone.
- Nothing the user typed disappears without a sign.

**Non-Goals:**

- The other findings of the review of 0.22.0.
- Telling the user in the web UI that a folder cannot be read; the log says it.

## Decisions

### 1. The listing names what it could not read

`FolderListing.unreadable` becomes the set of relative paths that could not be read, files and folders alike. For a
subfolder whose `list()` gives `null`, the walk asks `visit` once more: if the entry is still a folder or cannot be
read, its path goes into the set; if it is gone, it is left out as before, so a folder deleted during the scan does not
keep its photos.

The scan treats a known photo or skipped file as gone only if it is not in the listing and neither its path nor a folder
above it is in the set. The same test decides whether the scan needs its last edit, so an unreadable folder does not
cause an edit at every scan. Alternative: end the scan without changes as for the root. Rejected: one folder that is
broken for good would then stop every other change from being seen.

### 2. The trash keeps what it cannot read

`walk` returns whether it saw everything: `false` if a folder gives `null`, or a child is neither a link, a folder nor a
file. `read` then gives "unreadable" instead of an entry or `null`:

- `buildLocked` keeps the entry from the mirror and its record; without one (at the start) it lists the entry as damaged
  until the next check, which is at most an hour later.
- `fresh`, for a restore, reports it as damaged, so the restore fails and the entry stays.

Purge by age and under storage pressure stay as they are: they delete entries on purpose.

An entry without files is cleaned up with `deleteEmpty`, which calls `delete()` only on folders. A folder that holds
something after all cannot be deleted that way.

### 3. Keep newer input after a save

`keepInput(sent, now, answer, whole)` in `lib/keepInput.ts` merges field by field: a field of the form that still equals
what was sent takes the answer, any other keeps its value. It descends into objects, except those the frame takes as a
whole (`place` and the days of the week), the list `patch` already uses. The answer becomes the new base, so the newer
input is a draft like any other and Save stays offered.

For a source, "sent" is the form's base with the patch applied, because the patch can be older than the form when it is
saved after the confirmation login. Alternative: disable the form while a save runs. Rejected: it does not help with the
confirmation login, and a disabled field loses the focus.

### 4. The last block takes the dim time with it

`removeBlock` sets `dim` to `null` when no window is left. A day without windows cannot have a dim time.

### 5. A drag starts after 4 pixels

`pointerMove` does nothing until the pointer is 4 CSS pixels from where it went down. Back within them, or on
`pointercancel`, the block has its old times again. A block is 24 pixels wide per hour on a desktop, so 4 pixels are
10 minutes there, less than one step.

### 6. Vertical swipes belong to the page

Blocks get `touch-action: pan-y`. The browser scrolls for a vertical swipe and sends `pointercancel`, which undoes the
drag (decision 5); a horizontal one still reaches the block.

### 7. Typed times as a draft

The grid keeps what is typed in the start and end fields. If the two give a block, it is set and the typed text goes.
Otherwise the fields keep it, marked invalid, with the message that the end must be after the start, and the grid tells
the form through a bindable `pending`, which blocks saving. Typing the start first and then the end therefore works. The
typed text also goes when another block is selected, when the block changes in another way, and with "Discard changes".
