# display-schedule Specification

## Purpose
Switches the frame's display really off and on again: by a weekly schedule with up to four windows on each day, by a manual switch, and by waking it with the power button. It requires openframe to be an active device administrator.

## Requirements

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

### Requirement: Switching on time
The frame SHALL switch at a switching time within one minute, also while the display is off and nobody uses the frame. A change of the device's clock or time zone SHALL take effect within one minute, without a restart.

#### Scenario: Night without touch
- **WHEN** the schedule is active and nobody touches the frame from the evening to the morning
- **THEN** the display goes off within a minute of the off time and on within a minute of the on time

#### Scenario: Clock corrected after boot
- **WHEN** the device boots with a clock that is wrong but later than 1 January 2026 and corrects it later
- **THEN** within a minute of the correction the display follows the schedule for the corrected time

### Requirement: Real display off
When the schedule, the manual switch or the end of a waking period calls for the display to be off, the frame SHALL switch the display off as the power button does, with the backlight off, and SHALL NOT merely show a black picture. Switching it on again SHALL show the slideshow without a lock screen, provided no screen lock is set up.

#### Scenario: Off at night
- **WHEN** the display goes off by the schedule
- **THEN** the backlight is off and the system reports the screen as off

#### Scenario: On in the morning
- **WHEN** the display goes on by the schedule
- **THEN** the slideshow is in front, without a lock screen

### Requirement: Device administration as precondition
Switching the display off SHALL require openframe to be an active device administrator with no policy other than locking the screen. Without it, switching the schedule on SHALL be rejected with 400 naming that field, and the manual switch with 409. No root access SHALL be needed.

#### Scenario: Schedule without device administration
- **WHEN** openframe is not a device administrator and a client switches the schedule on
- **THEN** the API answers with 400, names the schedule's on/off field, and the schedule stays off

#### Scenario: Manual switch without device administration
- **WHEN** openframe is not a device administrator and a client switches the display off
- **THEN** the API answers with 409 and the display stays on

### Requirement: Losing device administration
If device administration ends while the schedule is on, the stored schedule SHALL be kept but SHALL NOT switch the display, and a display that is off SHALL be switched on within a minute. Once device administration is active again, the stored schedule SHALL apply again.

#### Scenario: Deactivated at night
- **WHEN** the display is off by the schedule and device administration is deactivated
- **THEN** the display goes on within a minute and stays on, and the settings still show the schedule as on

### Requirement: Device administration on the frame
The device menu on the frame SHALL offer an entry that activates device administration through the system's confirmation, and, while it is active, an entry that deactivates it. The entry SHALL say whether device administration is active.

#### Scenario: Activate
- **WHEN** the user chooses the entry in the device menu and confirms the system dialog
- **THEN** openframe is a device administrator and the schedule can be switched on

#### Scenario: Deactivate
- **WHEN** device administration is active and the user chooses to deactivate it in the device menu
- **THEN** openframe is no longer a device administrator and can be uninstalled

### Requirement: Waking during an off period
If the display is switched on while the schedule calls for it to be off, for example by the power button, it SHALL stay on until the configured minutes after waking have passed since the last touch, and then go off again, unless an on period has begun in the meantime.

#### Scenario: Power button at night
- **WHEN** the display is off by the schedule and someone presses the power button
- **THEN** the slideshow appears and the display goes off again 5 minutes after the last touch

#### Scenario: Touches extend the time
- **WHEN** the frame was woken at night and someone swipes through photos for 10 minutes
- **THEN** the display stays on and goes off 5 minutes after the last swipe

### Requirement: Grace at start and on changes
If the app starts, or the schedule is switched on or changed, while the display is on and the schedule calls for off, the display SHALL go off only after the minutes after waking, as after waking. If the schedule is switched off or changed so that it calls for on, a display that is off by the schedule SHALL go on within a minute.

#### Scenario: Schedule switched on in the evening
- **WHEN** a user switches the schedule on at 23:00 with the default windows
- **THEN** the display goes off 5 minutes after the last touch, not at once

#### Scenario: Schedule switched off at night
- **WHEN** the display is off by the schedule and a client switches the schedule off
- **THEN** the display goes on within a minute

#### Scenario: Reboot at night
- **WHEN** the device restarts during an off period
- **THEN** the slideshow appears, and the display goes off again 5 minutes after the last touch

### Requirement: Manual switch
A paired client SHALL be able to switch the display on or off. The choice SHALL hold until the schedule's next switching time. Without an active schedule, off SHALL hold until a client switches it on or someone wakes the frame, and waking SHALL end a manual off. The choice SHALL NOT survive a restart of the app.

#### Scenario: Off by day
- **WHEN** the schedule is active with the defaults and a client switches the display off on Wednesday at 15:00
- **THEN** the display stays off through the night and goes on on Thursday at 07:00

#### Scenario: On at night
- **WHEN** the display is off by the schedule and a client switches it on at 23:30
- **THEN** it stays on until the next switching time, the off time of the following evening

#### Scenario: Off without schedule, then the power button
- **WHEN** the schedule is off, a client switches the display off and someone later presses the power button
- **THEN** the display stays on

### Requirement: Display state in the API
A paired client SHALL be able to read whether display control is available, whether the display is on, why (schedule, manual switch, waking or no schedule), and when it changes next by itself, or that it does not. Reading and switching SHALL require a token.

#### Scenario: State at night
- **WHEN** a client reads the display state on Wednesday at 23:00 with the default schedule active
- **THEN** it learns that the display is off by the schedule and goes on on Thursday at 07:00

#### Scenario: Without token
- **WHEN** a client without a token reads or switches the display
- **THEN** the API answers with 401

### Requirement: Slideshow rests while the display is off
While the display is off, the slideshow SHALL NOT change photos, SHALL NOT play a video and SHALL NOT render display images for upcoming photos. When the display goes on, the photo that was on screen when it went off SHALL stay and the interval SHALL start over, and a video SHALL play from its start, whatever switched the display off and on. A paused slideshow SHALL stay paused with that photo.

#### Scenario: Morning
- **WHEN** the display goes on in the morning after a night off by the schedule
- **THEN** the photo from the evening is shown, and the next photo follows after one full interval

#### Scenario: Off and on by hand
- **WHEN** a client switches the display off with `PUT /display` and on again a minute later
- **THEN** the same photo is shown as before, and the next photo follows after one full interval

#### Scenario: Paused before the night
- **WHEN** the user paused the slideshow in the evening and the display goes on in the morning
- **THEN** the same photo is shown and the slideshow is still paused

#### Scenario: Renderings queued before the night
- **WHEN** the display goes off while display sizes of upcoming photos wait to be rendered
- **THEN** none of them is rendered and none of their originals is downloaded until the display goes on again

#### Scenario: Video in the evening
- **WHEN** the display goes off while a video plays and goes on in the morning
- **THEN** the same video is on screen and plays from its start, and the next item follows when it has ended and at least one full interval has passed

### Requirement: Reachable while the display is off
While the display is off, the admin interface SHALL stay reachable from the LAN, and the remote sources SHALL keep syncing on their schedule.

#### Scenario: Admin interface at night
- **WHEN** the display has been off for six hours
- **THEN** the admin interface answers from the LAN at once, and a photo uploaded then appears in the slideshow after the display goes on

### Requirement: Asking for the network while the display is off
When the network is lost while the display is off by the schedule or the manual switch, the frame SHALL ask the system once a minute to reconnect to the Wi-Fi, without switching the display on, until the network is back or the display goes on. Only a Wi-Fi or Ethernet connection SHALL count as the network, here and for the dark wake; mobile data, a VPN or any other kind of connection SHALL NOT.

#### Scenario: Router drops the frame at night
- **WHEN** the display is off by the schedule and the access point drops the frame's Wi-Fi
- **THEN** the frame asks for a reconnect within a minute and again every minute, and the display stays dark

#### Scenario: Network back
- **WHEN** the network comes back after a reconnect request
- **THEN** the frame asks for nothing more and the admin interface answers again

#### Scenario: Mobile data stays on
- **WHEN** the display is off by the schedule and the frame's Wi-Fi drops while its mobile data stays connected
- **THEN** the frame asks for a reconnect within a minute, and ten minutes after the loss it starts a dark wake

#### Scenario: Mobile data only
- **WHEN** the device has mobile data but no Wi-Fi or Ethernet connection and the display is off by the schedule
- **THEN** the frame treats the network as missing, as on a device without any network: it asks for a reconnect every minute and starts a dark wake every ten minutes

### Requirement: Dark wake for the network
If the network is still missing ten minutes after it was lost while the display was off by the schedule or the manual switch, the frame SHALL switch the display on with a black picture at the lowest brightness it can set, and off again once the network is back or after one minute; then it SHALL try again ten minutes later. The display state SHALL report the display as off meanwhile; a touch SHALL count as waking it.

#### Scenario: Still no network after ten minutes
- **WHEN** the display is off by the schedule and the network has been missing for ten minutes
- **THEN** the display goes on with a black picture and no slideshow, and `GET /display` still reports it off by the schedule

#### Scenario: Network back during the dark wake
- **WHEN** the network comes back 15 seconds into a dark wake
- **THEN** the display goes off again at once

#### Scenario: Network missing for long
- **WHEN** the network stays missing for 25 minutes while the display is off by the schedule
- **THEN** the display was on with a black picture twice, for one minute each, and is off in between

#### Scenario: Touch during the dark wake
- **WHEN** someone touches the black display during a dark wake
- **THEN** the slideshow appears, and the display goes off again the minutes after waking after the last touch

### Requirement: Schedule only with a set clock
While the device's clock shows a time before 1 January 2026, the frame SHALL treat the clock as not set and SHALL NOT switch the display by the schedule: the display stays on and the slideshow runs, and the display state reports no schedule. Once the clock shows a later time, the schedule SHALL apply as after a change of the schedule.

#### Scenario: Boot without network at night
- **WHEN** the frame boots without network and its clock shows 15 May 2021 00:00
- **THEN** the display stays on with the slideshow and `GET /display` reports `cause: none`

#### Scenario: Clock set at night
- **WHEN** the clock is set by the network to 23:00 on a weekday with the default windows
- **THEN** the display goes off 5 minutes after the last touch, not at once

#### Scenario: Clock set by day
- **WHEN** the clock is set by the network to 10:00 on a weekday with the default windows
- **THEN** the display stays on and `GET /display` reports it on by the schedule until 22:00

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

### Requirement: Dimmed during the night
While the display is on during an off period that follows a dim period, because it was woken or switched on by hand, the frame SHALL use the dim level, unless a client set a brightness during that time.

#### Scenario: Power button at night
- **WHEN** the display went off at 22:00 after dimming and someone presses the power button at 23:00
- **THEN** the slideshow appears at the dim level

### Requirement: Brightness after a dim period
When a dim period ends, at the next on period in dim mode `fixed` and at sunrise in dim mode `sun`, the frame SHALL apply the stored brightness: the level in mode `manual`, the automatic brightness in mode `auto`, and in mode `system` the brightness and automatic setting that Android had when dimming began, also after a restart of the app or the device in between.

#### Scenario: Morning in mode manual
- **WHEN** the mode is `manual` at 80 % and the display goes on at 07:00 after a dimmed evening in dim mode `fixed`
- **THEN** it is at 80 %

#### Scenario: Morning in mode system
- **WHEN** the mode is `system`, Android's automatic brightness was on when dimming began, and the device restarted during the night
- **THEN** at the end of the dim period the automatic brightness is on again

#### Scenario: On before sunrise in mode sun
- **WHEN** the dim mode is `sun` and the display goes on at 07:00 in December, before sunrise
- **THEN** it is at the dim level, and the stored brightness applies at sunrise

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

### Requirement: Photo gone while the display is off
If the photo that was on screen was deleted or hidden while the display was off, the next visible photo SHALL appear at once when the display goes on, also while the slideshow is paused. If no visible photo is left, the frame SHALL show its empty state.

#### Scenario: Photo deleted at night
- **WHEN** the photo on screen is deleted while the display is off and the display goes on
- **THEN** the next visible photo appears at once and the interval starts over

#### Scenario: Photo hidden at night
- **WHEN** the photo on screen is hidden while the display is off and the display goes on
- **THEN** the next visible photo appears at once

#### Scenario: All photos gone at night
- **WHEN** every photo is deleted while the display is off and the display goes on
- **THEN** the frame shows its empty state

### Requirement: Presentation changed while the display is off
If the fill mode or the orientation changed while the display was off, the photo that stays SHALL appear in the new fill mode and orientation when the display goes on, not in the presentation it had before.

#### Scenario: Orientation changed at night
- **WHEN** a client sets the orientation to portrait while the display is off and the display goes on
- **THEN** the same photo is shown, laid out for portrait

### Requirement: Dim mode
The display schedule SHALL include a dim mode, `fixed` (default) or `sun`. In mode `fixed` the days' dim times apply; in mode `sun` the sun's elevation at the frame's place does, and the dim times SHALL stay stored but SHALL NOT apply. The dim level SHALL apply in both modes. Settings stored before the dim mode existed SHALL load as mode `fixed`.

#### Scenario: Defaults
- **WHEN** a paired client fetches the settings of a frame that never had a dim mode
- **THEN** the dim mode is `fixed` and the frame has no place

#### Scenario: Dim times kept
- **WHEN** Monday's dim time is 20:30, a client sets the dim mode to `sun` and later back to `fixed`
- **THEN** Monday's dim time is still 20:30

### Requirement: Place of the frame
The display schedule SHALL include an optional place of the frame (default none): a name of 1 to 200 characters, the region and country names of at most 200 characters each or `null`, the two-letter country code or `null`, a latitude of −90 to 90 and a longitude of −180 to 180 degrees. Invalid values SHALL be rejected as in `frame-settings` › Validation, naming the place field.

#### Scenario: Place chosen
- **WHEN** a client sets the place to Kassel, Hesse, Germany at 51.3127, 9.4797
- **THEN** the settings show this place with these coordinates

#### Scenario: Invalid latitude
- **WHEN** a client sets a place with the latitude 91
- **THEN** the API answers with 400, names the place field, and the schedule stays unchanged

### Requirement: Mode sun needs a place
Setting the dim mode to `sun` while the frame has no place, or removing the place while the dim mode is `sun`, SHALL be rejected with 400. A change that sets the dim mode `sun` and a place together SHALL be accepted.

#### Scenario: Sun without place
- **WHEN** the frame has no place and a client sets the dim mode to `sun`
- **THEN** the API answers with 400, names the dim mode field, and the dim mode stays `fixed`

#### Scenario: Place removed in mode sun
- **WHEN** the dim mode is `sun` and a client sets the place to `null`
- **THEN** the API answers with 400, names the place field, and the place is unchanged

#### Scenario: Both at once
- **WHEN** the frame has no place and a client sets the dim mode `sun` together with a place in one change
- **THEN** the change is accepted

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

### Requirement: Brightness by the sun
While the schedule is active in dim mode `sun` and the brightness can be changed, the frame SHALL set the day brightness while the sun at the frame's place is at −0.833° or higher, the dim level while it is at −6° or lower, and in between fade between the two by the sun's elevation, falling in the evening and rising in the morning. This SHALL apply whenever the display is on.

#### Scenario: Winter evening
- **WHEN** the dim mode is `sun` with a place at 51° N, 10° E, the mode is `manual` at 80 %, the dim level is 20, and it is 21 December
- **THEN** the display is at 80 % until about 16:16, fades until about 16:56, and is at 20 % from then on

#### Scenario: Winter morning
- **WHEN** the same frame goes on by the schedule at 07:00 on 22 December
- **THEN** it is at 20 %, begins to brighten at about 07:42, and is at 80 % from about 08:22

#### Scenario: Summer evening
- **WHEN** the same frame is on until 22:00 on 21 June
- **THEN** it begins to fade at about 21:39 and goes off at 22:00 before it reaches the dim level

#### Scenario: Sun does not set
- **WHEN** the frame's place is north of the polar circle and the sun stays above −0.833° all day
- **THEN** the display keeps the day brightness all day

### Requirement: Dim period by the sun
In dim mode `sun` the dim period SHALL run from the moment the sun sinks below −0.833° to the moment it rises to −0.833° again, across the night, including off periods. A display woken or switched on by hand in it SHALL use the brightness the sun calls for. A brightness a client sets in it SHALL hold until it ends, and SHALL end a running fade.

#### Scenario: Power button at night
- **WHEN** the dim mode is `sun`, the display went off at 22:00 and someone presses the power button at 23:00 in December
- **THEN** the slideshow appears at the dim level

#### Scenario: Home Assistant during the evening fade
- **WHEN** the display fades by the sun at 16:30 in December and a client sets the brightness 35
- **THEN** the display is at 35 % at once, does not fade on, stays at 35 % through the night, and in the morning the day brightness applies from sunrise

#### Scenario: Light-sensor automation by day
- **WHEN** the dim mode is `sun` and a client sets the brightness 60 at noon
- **THEN** the display is at 60 %, the stored brightness becomes mode `manual` with level 60, and the evening fade starts from 60 %

### Requirement: Day brightness
The day brightness, from which a fade falls and to which the morning fade rises, SHALL be the stored level in mode `manual`, and in modes `auto` and `system` Android's brightness when the dim period began, kept across restarts. When the morning fade ends, the frame SHALL apply the stored brightness as after a dim period (see Brightness after a dim period).

#### Scenario: Automatic by day
- **WHEN** the mode is `auto`, Android's automatic brightness is at 55 % at sunset, and the dim mode is `sun`
- **THEN** the display fades from 55 % to the dim level, and at sunrise the next morning Android's automatic brightness is on again

#### Scenario: Restart at night
- **WHEN** the mode is `system`, Android's brightness was 70 % at sunset, and the device restarts at 02:00
- **THEN** the morning fade rises towards 70 %, and Android's setting from before the evening is back at sunrise

### Requirement: Smooth fades
During a fade the frame SHALL change the brightness at least every 5 seconds whenever the value the fade calls for has changed, so that no step is seen as a jump. The fade SHALL change the brightness by equal ratios in equal times, not by equal percentage points, so that it does not seem to drop near its low end.

#### Scenario: Fade near the low end
- **WHEN** the display fades from 80 % to 5 %
- **THEN** half way through the fade it is at 20 %, and no step between two writes exceeds the step the fade calls for in 5 seconds

#### Scenario: Restart during a fade
- **WHEN** the app restarts half way through a fade
- **THEN** within a minute the display is at the value the fade calls for at that moment, and the fade goes on from there

### Requirement: Sun times in the display state
In dim mode `sun`, `GET /display` SHALL report the times of sunrise and sunset at the frame's place on the current day in the frame's time zone, or `null` for each that does not occur that day. In mode `fixed` it SHALL report no sun times.

#### Scenario: Sun times in December
- **WHEN** a client reads the display state on 21 December with the dim mode `sun` and a place at 51° N, 10° E
- **THEN** it learns that the sun rises at about 08:21 and sets at about 16:16 local time

#### Scenario: Mode fixed
- **WHEN** a client reads the display state with the dim mode `fixed`
- **THEN** the sun times are `null`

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
