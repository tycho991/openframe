## MODIFIED Requirements

### Requirement: Schedule settings
The settings SHALL include a display schedule: on/off (default off), a week with one entry for each day from Monday to Sunday, and the minutes after waking (1 to 120, default 5). Each day SHALL hold up to four on windows as `HH:MM-HH:MM` and an optional dim time. By default Monday to Friday SHALL hold `07:00-22:00` and Saturday and Sunday `08:00-23:00`, without dim times. Invalid values SHALL be rejected as in `frame-settings` › Validation.

#### Scenario: Defaults
- **WHEN** a paired client fetches the settings of a frame that never had a schedule
- **THEN** the schedule is off, Monday to Friday hold `07:00-22:00`, Saturday and Sunday `08:00-23:00`, no day has a dim time, and waking lasts 5 minutes

#### Scenario: Two windows on a day
- **WHEN** a client sets Tuesday to `06:30-07:15` and `16:00-22:30`
- **THEN** the settings hold both windows for Tuesday and every other day is unchanged

#### Scenario: Only the weekend window
- **WHEN** a client changes only Saturday and Sunday to `09:30-23:00`
- **THEN** Saturday and Sunday hold `09:30-23:00` and all other schedule settings are unchanged

#### Scenario: Invalid time
- **WHEN** a client sets a window of Monday to `07:00-24:30`
- **THEN** the API answers with 400, names Monday's windows, and the schedule stays unchanged

### Requirement: Periods of the schedule
While the schedule is active, the display SHALL be on during the windows of each day and off otherwise. Windows that touch, also from `24:00` of one day to `00:00` of the next, including Sunday to Monday, SHALL form one on period without a switching time between them. A day without windows SHALL keep the display off for that day. Times SHALL be the device's local time.

#### Scenario: Weekday evening
- **WHEN** the schedule is active with the defaults and it is Wednesday 22:00
- **THEN** the display goes off

#### Scenario: Two windows on a day
- **WHEN** Tuesday holds `06:30-07:15` and `16:00-22:30`
- **THEN** on Tuesday the display goes on at 06:30, off at 07:15, on at 16:00 and off at 22:30

#### Scenario: Friday night
- **WHEN** Friday holds `07:00-24:00` and Saturday `00:00-01:00` and `09:00-23:00`, and it is Saturday 00:30
- **THEN** the display is still on, it did not switch at midnight, and it goes off at 01:00

#### Scenario: Weekend morning
- **WHEN** the schedule is active with the defaults and it is Saturday 07:30
- **THEN** the display is off, and it goes on at 08:00

#### Scenario: Same on and off time
- **WHEN** Saturday and Sunday hold `00:00-24:00` and Monday to Friday the defaults
- **THEN** the display is on all Saturday and all Sunday, goes off on Monday at 00:00 and on at 07:00

#### Scenario: Day without windows
- **WHEN** Sunday holds no window and Monday holds `07:00-22:00`
- **THEN** the display stays off all Sunday and goes on on Monday at 07:00

#### Scenario: Whole week on
- **WHEN** every day holds `00:00-24:00`
- **THEN** the display stays on and the schedule has no switching time

### Requirement: Dim settings
The display schedule SHALL include an optional dim time per day (`HH:MM`, default none) and one dim level of 1 to 100 % (default 20 %). A day's dim time SHALL lie after the start and before the end of one of that day's windows; otherwise the change SHALL be rejected with 400 naming that day's dim field. A day without windows SHALL NOT have a dim time.

#### Scenario: Defaults
- **WHEN** a paired client fetches the settings of a frame that never had dimming
- **THEN** no day has a dim time and the dim level is 20

#### Scenario: Dim time outside the window
- **WHEN** Monday holds `07:00-22:00` and a client sets Monday's dim time to 23:00
- **THEN** the API answers with 400, names Monday's dim field, and the schedule stays unchanged

#### Scenario: Window moved past the dim time
- **WHEN** Monday's dim time is 21:00 and a client sets Monday's windows to `07:00-20:00`
- **THEN** the API answers with 400 and names Monday's dim field

#### Scenario: Window across midnight
- **WHEN** Monday holds `07:00-24:00`, Tuesday `00:00-01:00` and `07:00-22:00`, and a client sets Tuesday's dim time to 00:30
- **THEN** the change is accepted

#### Scenario: Dim time in the second window
- **WHEN** Tuesday holds `06:30-07:15` and `16:00-22:30` and a client sets Tuesday's dim time to 21:00
- **THEN** the change is accepted

### Requirement: Dim periods
While the schedule is active in dim mode `fixed` and the brightness can be changed (see `display-brightness`), a dim period SHALL run from a day's dim time to the end of the on period it lies in, also across midnight. If that on period goes on through a whole next day (`00:00-24:00`), the dim period SHALL end at the midnight before that day. The frame SHALL fade to the dim level from the dim time (see Fade at the dim time) and keep it to the end of the period.

#### Scenario: Weekday evening
- **WHEN** the schedule is active with the default windows, Wednesday's dim time 20:30 and the dim level 20, and it is Wednesday 20:30
- **THEN** the display begins to fade within a minute, is at 20 % at 21:00, and goes off at 22:00

#### Scenario: Dimmed across midnight
- **WHEN** Friday holds `07:00-24:00` with the dim time 22:00 and Saturday `00:00-01:00` and `09:00-23:00`
- **THEN** the display stays dimmed until it goes off at 01:00, and on Saturday at 09:00 it has the day brightness

#### Scenario: Whole days on
- **WHEN** every day holds `00:00-24:00` and Monday's dim time is 21:00
- **THEN** the display is dimmed from Monday 21:00 to midnight and has the day brightness on Tuesday

#### Scenario: Schedule off
- **WHEN** a day has a dim time but the schedule is off
- **THEN** the frame does not dim

#### Scenario: Without permission
- **WHEN** the schedule is active with a dim time and the permission to modify system settings is not granted
- **THEN** the display keeps its brightness and only switches on and off by the schedule

#### Scenario: Dim time ignored in mode sun
- **WHEN** Monday's dim time is 20:30, the dim mode is `sun` and it is a Monday in June at 20:30, before sunset
- **THEN** the display keeps the day brightness

### Requirement: Dimming changed during a dim period
If the schedule is switched off, or a dim time, a day's windows, the dim level, the dim mode or the place is changed so that the current moment is no longer in a dim period, the frame SHALL apply the stored brightness within a minute; a change that starts a dim period, or changes the dim level during one, SHALL set the brightness the dim period calls for at that moment within a minute.

#### Scenario: Dim time removed in the evening
- **WHEN** the display is dimmed on Wednesday at 21:00 and a client removes Wednesday's dim time
- **THEN** within a minute the stored brightness applies

#### Scenario: Mode sun chosen at night
- **WHEN** the dim mode is `fixed` without dim times, the sun set two hours ago at the frame's place, and a client sets the dim mode to `sun`
- **THEN** within a minute the display is at the dim level

#### Scenario: Back to fixed at night
- **WHEN** the dim mode is `sun`, the display is at the dim level at night, no day has a dim time, and a client sets the dim mode to `fixed`
- **THEN** within a minute the stored brightness applies

### Requirement: Dim mode
The display schedule SHALL include a dim mode, `fixed` (default) or `sun`. In mode `fixed` the days' dim times apply; in mode `sun` the sun's elevation at the frame's place does, and the dim times SHALL stay stored but SHALL NOT apply. The dim level SHALL apply in both modes. Settings stored before the dim mode existed SHALL load as mode `fixed`.

#### Scenario: Defaults
- **WHEN** a paired client fetches the settings of a frame that never had a dim mode
- **THEN** the dim mode is `fixed` and the frame has no place

#### Scenario: Dim times kept
- **WHEN** Monday's dim time is 20:30, a client sets the dim mode to `sun` and later back to `fixed`
- **THEN** Monday's dim time is still 20:30

### Requirement: Fade at the dim time
In dim mode `fixed`, from a day's dim time the frame SHALL fade from the day brightness (see Day brightness) to the dim level over 30 minutes, and SHALL keep the dim level from then on. If the dim period ends earlier, the fade SHALL end with it.

#### Scenario: Half way
- **WHEN** the mode is `manual` at 80 %, the dim time is 20:30 and the dim level 20
- **THEN** at 20:45 the display is between 80 % and 20 %, and at 21:00 it is at 20 %

#### Scenario: Off time inside the fade
- **WHEN** the dim time is 21:50 and the window ends at 22:00
- **THEN** the display fades from 21:50 and goes off at 22:00 before it reaches the dim level

#### Scenario: Woken later that night
- **WHEN** the fade was cut off by the end of the window at 22:00 and someone presses the power button at 23:00
- **THEN** the slideshow appears at the dim level

## ADDED Requirements

### Requirement: Rules of the week
A window SHALL start before it ends, both as `HH:MM` from `00:00`; the end MAY be `24:00`. Windows of a day SHALL NOT overlap; windows that touch are allowed. A day SHALL hold at most four windows, and the week SHALL hold at least one window. A change that breaks a rule SHALL be rejected with 400 naming the field of that day's windows, or the week for an empty week, and the schedule SHALL stay unchanged.

#### Scenario: Overlapping windows
- **WHEN** a client sets Monday to `06:00-09:00` and `08:00-10:00`
- **THEN** the API answers with 400 and names Monday's windows

#### Scenario: Touching windows
- **WHEN** a client sets Monday to `06:00-08:00` and `08:00-10:00`
- **THEN** the change is accepted, and the display stays on from 06:00 to 10:00 without switching at 08:00

#### Scenario: Five windows
- **WHEN** a client sets Thursday to five separate windows
- **THEN** the API answers with 400 and names Thursday's windows

#### Scenario: Empty week
- **WHEN** a client removes every window of the week
- **THEN** the API answers with 400 and names the week

#### Scenario: Window ends before it starts
- **WHEN** a client sets Friday to `22:00-01:00`
- **THEN** the API answers with 400 and names Friday's windows

### Requirement: Changing single days
A change of the settings MAY carry single days of the week; each day sent SHALL replace that day's windows and dim time as a whole, and days not sent SHALL stay unchanged. The rules of the week SHALL apply to the week that results.

#### Scenario: Only Saturday
- **WHEN** a client sends only Saturday with `09:00-23:30`
- **THEN** Saturday holds `09:00-23:30` without a dim time, and the other days are unchanged

#### Scenario: Last window removed
- **WHEN** only Monday holds a window and a client sends Monday without windows
- **THEN** the API answers with 400, names the week, and Monday keeps its window

### Requirement: Schedule stored before the weekly plan
Settings stored with a window for weekdays and one for the weekend SHALL load as the week with the same switching and dim times: a window becomes a window on each of its days, equal on and off times become `00:00-24:00`, and a window whose off time lies before its on time becomes a window to `24:00` and a window from `00:00` on the next day. A dim time SHALL go to the day on which it lies.

#### Scenario: Default windows
- **WHEN** a frame stored the weekday window 07:00 to 22:00 and the weekend window 08:00 to 23:00 and starts the new version
- **THEN** Monday to Friday hold `07:00-22:00` and Saturday and Sunday `08:00-23:00`

#### Scenario: Weekday window across midnight
- **WHEN** a frame stored the weekday window 07:00 to 01:00 with the dim time 23:30 and the weekend window 08:00 to 23:00
- **THEN** Monday to Friday hold `07:00-24:00` with the dim time 23:30, Tuesday to Friday also `00:00-01:00`, Saturday `00:00-01:00` and `08:00-23:00`, Sunday `08:00-23:00`

#### Scenario: Same switching times as before
- **WHEN** a frame converted its stored windows
- **THEN** the display goes on and off and dims at the same times as with the version before
