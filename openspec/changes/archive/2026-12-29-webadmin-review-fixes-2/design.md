# Design

## Context

- `PhotoDetail.svelte` fills the comment field in an effect that depends on the photo's ID alone.
- `pollLogin` in `lib/sources.ts` ends at the first failed question. The flow it asks for is state of `SourcesView` or
  `SourceCard`, and both stop it when they are unmounted. The frame gave the result of a login only once; since
  `core-review-fixes-2` it repeats it for a while.
- `UploadPanel.svelte` prevents the dialog's `cancel` event. Chromium closes the dialog without a cancelable event when
  it gets close requests without a user action in between.
- `WeekGrid.svelte` offers the ends of a block only when it is wider than 30 px. In the settings form, at most 720 px
  wide, an hour is about 24 px; on a phone about 10 px. Blocks have a minimum width of 12 px.
- The frame checks a day's dim time in every dim mode, so a hidden one that does not fit cannot be sent.

## Goals / Non-Goals

**Goals:**

- What the interface shows is what it saves.
- Every edit of the week grid works by mouse, finger and keyboard, also for a block of 15 minutes.

**Non-Goals:**

- Telling the user that a comment was changed elsewhere while they type one; the draft stays as before.
- A login that survives a reload of the page.

## Decisions

### 1. A comment without a draft follows the photo

A second effect depends on the photo's comment. While the field equals the comment it started from, it takes over the
new one as text and base. This is how `SourceCard` treats a form without changes.

### 2. Logins live outside the components

`lib/logins.svelte.ts` holds the login of a new account and one confirmation login per source, and asks the frame until
each ends, whatever section is shown. A component starts a login there, shows it while it runs, and takes its result
when it is there, also when it came while the component was not mounted. A confirmation login keeps the refused change,
which the source card saves when it takes the result. Only asking while the section is open, as the finding suggests, is
not enough: the answer to a question that is under way when the user leaves would be lost, and the frame gave it once.

Cancelling, discarding the refused change, removing the source and losing the pairing end the login. The address typed for a new account is kept with
the login, so the form looks the same when the user comes back.

A question that fails because the frame is unreachable is asked again at the usual interval. Any other error ends the
login. There is no limit of its own: the frame reports an expired login as soon as it answers.

### 3. The dialog's `close` event is handled

If the dialog closes while files are sent, it opens again and the uploads are cancelled, as for Escape. Otherwise the
closing reaches the app like the button.

### 4. The slider keeps a newer value

After the last request `dragged` is cleared only while it still holds the level that was sent. A slider dragged back to
where it began sends no `change`, so `dragged` is also cleared after the pointer is released, unless a request runs. The
`change` event comes after `pointerup`, hence in a task of its own.

### 5. Hidden dim times are dropped on saving

In mode `sun` the grid does not check the dim times, and the form sets those that do not lie in a block to `null` right
before it saves. Until then they stay, so changing back to "At a fixed time" or restoring the block brings them back.
Alternative: clear the dim time while the block is moved. Rejected: a drag across it would lose it without a sign.

### 6. What a press on a block does

`pressMode` in `lib/week.ts` decides from the position, the block's width and the kind of pointer:

- Mouse: the ends are 10 px each, at most a third of the block, so that also a block of 12 px has two ends and a middle.
- Touch and pen: inside the block as before, ends only from 30 px on. A block narrower than 44 px also takes a press
  beside it, up to 22 px from its middle, moved inwards at the edge of the day. If the block is already selected, a
  press beside it takes the end on that side.

The track gets the pointer events, because a press beside a block does not hit the block. A press on a block always
belongs to that block; beside them the nearest one gets it. Two short blocks close together therefore share the space
between them. The pointer is captured by the block, so that a double click on it does not count as one on a free spot.
The selected block shows a grip at each end; a press on the part outside the block counts as one on that end. Alternative: a list of the day's blocks to choose from. Rejected: a second
display of the same thing, and the ends still could not be dragged.

The touch target audit cannot see such a target in the block's box, so a test presses beside a short block instead.

### 7. Delete, shortcuts and the focus

`keyAction` takes the event: nothing with Alt, Ctrl or Meta, and no Delete for a repeated key. After a removal the focus
goes to the day's "+" button. The blocks are keyed by their index, so without that the next block would take the focus.

### 8. Errors of the fields

The start and end fields are invalid for a typed time that gives no block, for overlapping or malformed windows and for
an answer of the frame about them; the dim field for its own rule and answer. `aria-describedby` names the day's message
and, for the dim field, the hint about dimming, which also says when the frame may not change its brightness.

### 9. The place field returns to the choice

On blur the field shows the place of the form again and a search that runs is dropped. If only the window loses the
focus, the field stays the active element and keeps the text.

### 10. The selection loses only what was sent

After a batch action its IDs leave the selection. The selection mode ends when nothing is left.
