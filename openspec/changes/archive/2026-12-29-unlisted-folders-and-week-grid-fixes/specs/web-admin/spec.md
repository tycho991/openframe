## ADDED Requirements

### Requirement: Input during a save
Input typed into the settings form or a source's settings while a save runs SHALL stay in the form as a draft, and Save SHALL be offered for it. Fields the user did not change meanwhile SHALL show the frame's answer. The same SHALL hold for a source's settings that are saved after the confirmation login.

#### Scenario: Settings typed during a slow save
- **WHEN** the user saves a changed interval and types a new name for the frame before the answer arrives
- **THEN** the name field keeps the typed name, the interval is saved, and Save is offered

#### Scenario: Source changed during the confirmation login
- **WHEN** a wider folder waits for the confirmation login and the user changes the source's name in the form before the login succeeds
- **THEN** the frame stores the folder, the form keeps the typed name, and Save is offered

### Requirement: Dim time of a day without blocks
Deleting the last block of a day SHALL also remove the day's dim time.

#### Scenario: Day switched off
- **WHEN** Sunday holds one block and the dim time 21:00 and the user deletes the block
- **THEN** no message appears at Sunday, and saving stores Sunday without windows and without a dim time

### Requirement: Pressing and dragging a block
Pressing a block SHALL select it without changing its times. The times SHALL change only once the pointer has moved at least 4 pixels to the side. A drag that ends where it began or that the browser cancels SHALL leave the block as it was.

#### Scenario: Press with a slight movement
- **WHEN** the user presses the block Monday 06:40–08:00, the pointer moves by one pixel and is released
- **THEN** the block is selected and still lies at 06:40–08:00

### Requirement: Scrolling over the week grid
A vertical swipe that starts on a block SHALL scroll the page and SHALL NOT change the block.

#### Scenario: Swipe over the blocks on a phone
- **WHEN** the user swipes up on a phone with the finger on Wednesday's block
- **THEN** the page scrolls, and Wednesday's block keeps its times

### Requirement: Typed times that give no block
A typed start or end that does not give a valid block SHALL stay in its field with a message saying that the end must be after the start, and saving SHALL be blocked until both fields give a block. Selecting another block or discarding the changes SHALL drop the typed text.

#### Scenario: Start typed first
- **WHEN** a block lies at 08:00–09:00 and the user types 16:00 as its start and then 22:30 as its end
- **THEN** after the start the message shows and saving is blocked, and after the end the block lies at 16:00–22:30 without a message

#### Scenario: Left invalid
- **WHEN** the user types 16:00 as the start of the block 08:00–09:00 and discards the changes
- **THEN** the fields show 08:00 and 09:00 without a message
