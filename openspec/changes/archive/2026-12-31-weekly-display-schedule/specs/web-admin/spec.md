## MODIFIED Requirements

### Requirement: Display schedule in the interface
The settings SHALL show the display schedule with its on/off switch, the week grid (see Week grid of the schedule), the minutes after waking, the dim mode, the dim level, and for mode `sun` the frame's place. In mode `fixed` the grid SHALL show each day's dim time and let the user set it; in mode `sun` it SHALL hide the dim times. Changes in the grid SHALL be saved with the other settings.

#### Scenario: Set the schedule
- **WHEN** the user switches the schedule on, moves Saturday's block to start at 09:00 and saves
- **THEN** the change is confirmed without reloading and the frame follows the new times

#### Scenario: Dim in the evening
- **WHEN** the user sets Wednesday's dim time to 20:30 and the dim level to 25 % and saves
- **THEN** the change is confirmed without reloading, and an invalid dim time shows its error at Wednesday

#### Scenario: Dim by the sun
- **WHEN** the user chooses the dim mode "By the sun", picks a place and saves
- **THEN** the change is confirmed without reloading, the grid shows no dim times, and today's sunrise and sunset at that place are shown

## ADDED Requirements

### Requirement: Week grid of the schedule
The interface SHALL show the week as a grid: a row for each day from Monday to Sunday, a time axis from 00:00 to 24:00, and each window as a block from its start to its end, also when the schedule is off. A day's dim time SHALL appear as a mark inside its block. Windows across midnight SHALL appear as a block at the end of one day and one at the start of the next.

#### Scenario: Two windows
- **WHEN** Tuesday holds `06:30-07:15` and `16:00-22:30`
- **THEN** the grid shows two blocks on Tuesday, 06:30–07:15 and 16:00–22:30

#### Scenario: Schedule off
- **WHEN** the schedule is off
- **THEN** the grid still shows the week, marked as not active

#### Scenario: Narrow screen
- **WHEN** the interface is 360 pixels wide
- **THEN** the grid fits the width without horizontal scrolling of the page, and every block can be selected

### Requirement: Editing blocks
A block SHALL be movable and resizable at its start or end by mouse, touch and keyboard, snapping to 15 minutes and staying within its day. The selected block SHALL show its start and end in time fields for exact minutes. A double click on a free spot or the day's "+" SHALL add a block of one hour; "Delete" or the Delete key SHALL remove the selected block. The selected day SHALL offer a field for its dim time.

#### Scenario: Move
- **WHEN** the block Monday 06:00–08:00 is dragged 37 minutes to the right
- **THEN** it lies at 06:30–08:30

#### Scenario: Edge of the day
- **WHEN** the block Monday 22:00–23:30 is moved past the end of the day
- **THEN** it lies at 22:30–24:00 and keeps its length

#### Scenario: Exact time
- **WHEN** the user selects a block and types 06:40 as its start
- **THEN** the block starts at 06:40

#### Scenario: New block
- **WHEN** the user double-clicks Tuesday at 13:20 on a free spot
- **THEN** a block 13:15–14:15 appears and is selected

#### Scenario: Keyboard
- **WHEN** a block has the focus and the arrow keys are pressed
- **THEN** it moves by 15 minutes per press, and with the Shift key its end changes instead

### Requirement: Copying a day
The interface SHALL copy a day's blocks and dim time to chosen other days, replacing what those days held.

#### Scenario: Monday to the workdays
- **WHEN** Monday holds `06:30-07:15` and `16:00-22:30` with the dim time 21:30 and is copied to Tuesday to Friday
- **THEN** Tuesday to Friday hold exactly these blocks and this dim time

### Requirement: Checking the week while editing
After each change the interface SHALL check the week by the rules of the display schedule. A day that breaks one SHALL be marked with a message naming the rule, and saving SHALL be blocked until it is fixed. A 400 from the frame SHALL show its message at the day it names.

#### Scenario: Overlapping blocks
- **WHEN** Monday has a block 07:00–09:00 next to 06:00–08:00
- **THEN** Monday is marked with a message about overlapping windows and saving is blocked

#### Scenario: Fifth block
- **WHEN** Thursday holds four blocks and the user adds another
- **THEN** Thursday is marked with a message about at most four windows and saving is blocked

#### Scenario: Empty week
- **WHEN** the user deletes every block
- **THEN** the grid says that the week needs at least one window and saving is blocked

#### Scenario: Dim time left outside
- **WHEN** Wednesday's dim time is 21:00 and the user shortens the block to end at 20:00
- **THEN** Wednesday is marked with a message about the dim time and saving is blocked

### Requirement: Today and the current time in the week grid
The week grid SHALL highlight today's row and show the current time as a line, both in the frame's time zone as in Frame times in the interface, with the zone's name when the browser is in another zone. Highlight and line SHALL move on without reloading, at the latest a minute after each full minute, and SHALL NOT take input or end a selection, focus or drag.

#### Scenario: Frame in another zone
- **WHEN** the frame is in `Asia/Tokyo`, the browser in `America/New_York`, and it is Tuesday 01:00 in Tokyo
- **THEN** the row of Tuesday is highlighted, and the line stands at 01:00 with the name of the frame's zone

#### Scenario: Midnight
- **WHEN** the settings are open over midnight from Sunday to Monday
- **THEN** within a minute the highlight moves from Sunday to Monday

#### Scenario: Drag over a minute change
- **WHEN** a block is dragged while a full minute passes
- **THEN** the drag goes on and the block stays selected
