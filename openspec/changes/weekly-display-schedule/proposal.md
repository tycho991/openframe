# Proposal

## Why

The display schedule has one on/off window for Monday to Friday and one for the weekend. Real days differ more: the
display is wanted in the morning before work, off during the day while nobody is home, and on again in the evening,
and Friday evening is not Monday evening. Today a Home Assistant automation has to switch the display off each morning
after the schedule switched it on, because the schedule cannot express a second window.

The weekly plan of a radiator thermostat solves the same problem: seven days, several windows per day, edited in a
week grid by dragging blocks. The display schedule should work the same way, on the frame's web UI and later from
Home Assistant (a separate change in `ha-openframe`).

## What Changes

- **BREAKING** The display schedule holds a week instead of two windows: for each day from Monday to Sunday up to
  four on windows (`"HH:MM-HH:MM"`, within the day, end up to `24:00`) and an optional dim time. `weekdays` and
  `weekend` leave the settings and the API; `week` replaces them. A day without windows keeps the display off; the
  week needs at least one window.
- Windows that touch, also across midnight (`22:00-24:00` on Friday and `00:00-01:00` on Saturday), are one on
  period: the display does not switch between them.
- In dim mode `fixed` each day has one optional dim time, which has to lie inside one of that day's windows. The dim
  period runs to the end of the on period it lies in, as today; dim mode `sun` is unchanged.
- Settings stored with the two windows are converted on the first start of the new version, so the frame keeps
  switching and dimming at the same times. A window across midnight becomes a window to `24:00` and one from `00:00`
  on the next day.
- The web UI replaces the four time fields with a week grid like the thermostat's: a row per day, the windows as
  blocks that can be moved and resized with mouse, touch and keyboard (snapping to 15 minutes), exact times in fields
  for the selected block, a block added by double click or "+", deleted with "Delete", a day copied to other days,
  today's row and the current time marked in the frame's time zone, the dim time as a mark in its block. Problems are
  shown at the day and block saving until fixed.
- The limits fixture gets the maximum number of windows per day.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `display-schedule`: "Schedule settings", "Periods of the schedule", "Dim settings", "Dim periods", "Dim mode",
  "Fade at the dim time" and "Dimming changed during a dim period" move from two windows to a week with days; new
  requirements "Rules of the week", "Changing single days" and "Schedule stored before the weekly plan".
- `web-admin`: "Display schedule in the interface" shows the week grid; new requirements "Week grid of the schedule",
  "Editing blocks", "Copying a day", "Checking the week while editing", and "Today and the current time in the week
  grid".

## Impact

- `api/openapi.yaml`: `DisplaySchedule` and its patch lose `weekdays`/`weekend` and the `DisplayWindow` schemas and
  gain `week` with `DisplayDay`; `api/fixtures/limits.json` gains `settings.displaySchedule.week.windows`. The web
  UI's types are regenerated.
- `:core`: `DisplayScheduleSettings`, `SettingsPatch` (validation and partial changes per day), `SettingsRepository`
  (conversion of stored settings), `DisplaySchedule` (periods and dim periods from days), and every caller of
  `windowOf`.
- `webadmin/`: a new week grid component and its model (pure, unit-tested), `SettingsView` wiring, `de.json` and
  `en.json`, e2e tests for editing, copying, saving and the frame's time zone.
- Clients of the API that write `weekdays`/`weekend` break; the web UI ships with the frame, and `ha-openframe` reads
  only `enabled` and `dimLevel`. The implementation pull request is titled `feat!: …`.
- `ha-openframe`: a later change adds actions to read and write the week and a week grid on the dashboard card,
  after a release of openframe carries the new contract.
- Device rows in the private device checklist: a day with two windows switches twice, and the conversion keeps a
  frame's schedule after the update.
