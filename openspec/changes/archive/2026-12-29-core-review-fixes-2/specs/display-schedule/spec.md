## ADDED Requirements

### Requirement: Manual on kept when the frame wakes
When the frame or a person wakes the display, a manual "on" SHALL stay in force until the schedule's next switching time. Only a manual "off" SHALL end by waking.

#### Scenario: Update dialog at night
- **WHEN** a client switched the display on at 23:30, and the installation dialog opens at 23:40 and is closed at 23:42
- **THEN** the display stays on until the off time of the following evening

### Requirement: Converted dim times that would hold longer
As an exception to keeping the dim times (see Schedule stored before the weekly plan), a stored dim time whose dim period in the week would end later than it did with the stored windows SHALL be dropped, and the frame SHALL log it. This happens when a window that reaches or crosses midnight touches or overlaps the next day's window.

#### Scenario: Friday night into a long Saturday
- **WHEN** a frame stored the weekday window 20:00 to 02:00 with the dim time 22:00 and the weekend window 01:00 to 23:00
- **THEN** Friday has no dim time, the log names Friday, and Monday to Thursday keep the dim time 22:00

#### Scenario: Next day on all day
- **WHEN** a frame stored the weekday window 07:00 to 00:00 with the dim time 22:00 and the weekend window 08:00 to 08:00
- **THEN** Friday keeps the dim time 22:00, and Saturday begins with the day brightness

### Requirement: Converted dim time at midnight
A stored dim time of 00:00 on a window that crosses midnight SHALL become the dim time 23:59 of the day on which that window starts.

#### Scenario: Dimmed from midnight
- **WHEN** a frame stored the weekday window 18:00 to 02:00 with the dim time 00:00
- **THEN** Monday to Friday have the dim time 23:59, and the display is dimmed until it goes off at 02:00

### Requirement: Window skipped by the clock change
If the clock change in spring leaves out the only window of the week, the frame SHALL still find the on periods before and after it, and SHALL report the next switching time.

#### Scenario: Only window in the skipped hour
- **WHEN** the week holds only Sunday `02:30-03:15` in the time zone Europe/Berlin and it is the Monday before the change to summer time
- **THEN** the display state names the Sunday after the clock change, 02:30, as the next change
