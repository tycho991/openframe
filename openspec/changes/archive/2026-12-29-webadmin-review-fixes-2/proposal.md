# Proposal

## Why

The review of 0.22.0 left thirteen findings in the web UI. All were checked against the code again; none of them loses
photos, but several lose input or a finished login, and the week grid is hard to use on a phone:

1. A comment changed on another device does not reach an open detail view, even if nothing was typed there. Saving then
   overwrites it.
2. One failed request ends a Nextcloud login that waits for approval, and so does leaving the section "Sources".
3. Pressing Escape repeatedly during an upload can close the upload dialog behind the app's back. "Upload" then does
   nothing until the page reloads.
4. The brightness slider jumps back during a drag when the previous request ends. Dragged away and back, it no longer
   follows the frame's brightness.
5. In the dim mode "By the sun", a dim time the grid hides can block saving.
6. Short blocks of the week grid cannot be resized at their ends, although the hint says so, and are hard to hit with a
   finger. Holding Delete removes more than the selected block, browser shortcuts with arrow keys change the schedule,
   and a screen reader does not hear which field is invalid.
7. The place field can show a typed text that is not the place in the form.
8. Photos selected while a batch action for others runs lose their selection.

## What Changes

- An open detail view takes over a comment changed elsewhere while nothing is typed.
- A login that waits for approval goes on after a network error and while another section is open.
- The upload dialog cannot be closed by the browser while files are sent, and closing it always closes it in the app.
- The brightness slider keeps the value of a drag that is still going on, and follows the frame again after every drag.
- In the dim mode "By the sun", a dim time that no longer lies in a block is removed when saving.
- Short blocks can be resized by mouse and touch and take a finger within 44 × 44 px. Delete removes one block per press,
  keys with Alt, Ctrl or Meta stay with the browser, and the fields name their error to a screen reader.
- The place field shows the chosen place again when it loses the focus.
- A batch action takes only its own photos out of the selection.
- No new setting and no change to the API or the contract.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `web-admin`: new requirements "Comment changed elsewhere", "Account login goes on", "Upload dialog and the browser's
  close", "Slider drag during a request", "Slider dragged back", "Hidden dim times", "Resizing short blocks", "Touching short blocks", "One
  block per Delete", "Browser shortcuts in the week grid", "Errors of the week fields for screen readers", "Place field
  without a choice" and "Selection during a batch action".

## Impact

- `webadmin/src/components/`: `PhotoDetail`, `SourcesView`, `SourceCard`, `UploadPanel`, `SettingsView`, `WeekGrid`,
  `PlaceSearch`, `PhotosView`.
- `webadmin/src/lib/`: `sources.ts`, `week.ts`, `session.svelte.ts`, a new `logins.svelte.ts`.
- The frame's own part of the login (an error while it asks the Nextcloud server) is not part of this change.
- The week plan on the dashboard card of ha-openframe is a port of the week grid; its fixes follow there.
