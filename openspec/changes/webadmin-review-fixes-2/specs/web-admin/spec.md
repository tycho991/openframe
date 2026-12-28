## ADDED Requirements

### Requirement: Comment changed elsewhere
While the comment field of an open detail view holds no unsaved input, it SHALL show a comment changed on another device as soon as the interface has it. Unsaved input SHALL stay.

#### Scenario: Comment from another phone
- **WHEN** a photo's detail view is open without typed input and another device saves the comment "Summer"
- **THEN** the field shows "Summer" without reopening the detail

#### Scenario: Comment from another phone while typing
- **WHEN** the user has typed a comment without saving and another device saves the comment "Summer"
- **THEN** the field keeps the typed text

### Requirement: Account login goes on
A login that waits for the user's approval SHALL go on while another section is shown and after a request that did not reach the frame, until it is approved, fails, expires or is cancelled. This SHALL hold for a new account and for the confirmation of a wider folder. When the user comes back, the section SHALL show the login as waiting or its result.

#### Scenario: Other section during the login
- **WHEN** the user starts a login for an account, opens the photos, approves the login and returns to the sources
- **THEN** the account is among the sources

#### Scenario: Other section during the confirmation
- **WHEN** a wider folder waits for its confirmation, and the user opens the photos, approves the login and returns to the sources
- **THEN** the frame stores the wider folder

#### Scenario: Short network problem
- **WHEN** the frame is unreachable for a few seconds while a login waits, and the user approves it afterwards
- **THEN** the login ends successfully, without an error in between

### Requirement: Upload dialog and the browser's close
While files are sent, the upload dialog SHALL stay open also when the browser closes it by itself, and SHALL treat this like Cancel. When it closes at any other time, "Upload" SHALL open it again.

#### Scenario: Escape several times
- **WHEN** the user presses Escape three times while a photo is being sent
- **THEN** the dialog is either open with the outcome of each file, or closed, and "Upload" opens it again

### Requirement: Slider drag during a request
The brightness slider SHALL keep the value of a drag that began while an earlier change was being sent, also when that request ends.

#### Scenario: Next drag before the answer
- **WHEN** the user sets 60 %, and drags on to 80 % without letting go while the frame answers
- **THEN** the slider stays at 80 %

### Requirement: Slider dragged back
When the brightness slider is dragged away and back to where it began before it is let go, it SHALL show the frame's brightness again from then on.

#### Scenario: Changed elsewhere after a drag without a change
- **WHEN** the user drags the slider from 50 % to 80 % and back to 50 %, lets go, and the brightness is then set to 70 % on another device
- **THEN** the slider shows 70 %

### Requirement: Hidden dim times
In the dim mode `sun` a dim time that the grid hides SHALL NOT block saving. Saving SHALL remove the dim times that lie in no block of their day and keep the others.

#### Scenario: Block shortened past a hidden dim time
- **WHEN** Monday has the dim time 21:00, the dim mode is "By the sun", and the user shortens Monday's block to end at 20:00 and saves
- **THEN** no message appears, and the frame stores the block and no dim time for Monday

#### Scenario: Back to a fixed time before saving
- **WHEN** the user does the same and chooses "At a fixed time" before saving
- **THEN** Monday is marked with the message about the dim time and its field is shown

### Requirement: Resizing short blocks
Every block SHALL be resizable by dragging its ends, down to 15 minutes, with the mouse and, once the block is selected, with a finger. The selected block SHALL show where its ends can be dragged.

#### Scenario: One hour with the mouse
- **WHEN** a new block lies at 08:00–09:00 and the user drags its right end one hour to the right
- **THEN** the block lies at 08:00–10:00

#### Scenario: One hour with a finger
- **WHEN** the selected block 08:00–09:00 is shown 360 px wide and the user drags from just right of it by three hours to the right
- **THEN** the block starts at 08:00 and ends at 12:00

### Requirement: Touching short blocks
A block narrower than 44 px SHALL take a touch in an area of 44 × 44 px around it that lies within its day. A touch on a block SHALL belong to that block; between two blocks the nearer one SHALL take it.

#### Scenario: Finger beside a block of 15 minutes
- **WHEN** the grid is 360 px wide and the user taps 15 px beside the middle of the block 12:00–12:15
- **THEN** the block is selected

### Requirement: One block per Delete
One press of the Delete key SHALL remove one block, also while the key is held. Afterwards the focus SHALL be on the "+" of the same day.

#### Scenario: Delete held down
- **WHEN** Monday has three blocks and the user holds Delete on the first one
- **THEN** two blocks remain and the focus is on Monday's "+"

### Requirement: Browser shortcuts in the week grid
A key pressed together with Alt, Ctrl or Meta SHALL NOT change the schedule and SHALL keep its meaning in the browser.

#### Scenario: Back in the history
- **WHEN** a block has the focus and the user presses Alt and the left arrow
- **THEN** the block keeps its times

### Requirement: Errors of the week fields for screen readers
The start, end and dim fields of the week grid SHALL be marked as invalid while the day breaks a rule about them or the frame refused them, and SHALL refer to that message. The dim field SHALL also refer to the hint about dimming.

#### Scenario: Dim time outside the block
- **WHEN** the user sets Wednesday's dim time to 23:00 with a block until 22:00
- **THEN** the dim field is marked as invalid, and its description contains the message at Wednesday

#### Scenario: Brightness not allowed
- **WHEN** the frame may not change its brightness
- **THEN** the description of the dim field says so

### Requirement: Place field without a choice
When the place field loses the focus without a choice from the list, it SHALL show the place of the form again, or nothing if there is none.

#### Scenario: Typed and left
- **WHEN** the frame's place is Kassel and the user types "Berl" and goes to the next field
- **THEN** the field shows Kassel again

### Requirement: Selection during a batch action
A batch action SHALL remove only its own photos from the selection. The selection mode SHALL end only if nothing else is selected.

#### Scenario: Photo selected while others are hidden
- **WHEN** the user hides two selected photos and selects a third before the frame has answered
- **THEN** the third stays selected and the selection bar says one photo is selected
