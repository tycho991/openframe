# Design

## Context

`DisplayScheduleSettings` holds `weekdays` and `weekend`, each a `DisplayWindow(on, off, dim)`. `DisplaySchedule`
turns them into on periods: one per calendar day, from that day's `on` to its `off`, on the next day when `off` is
not after `on`, the whole day for equal times; periods that touch are merged (`merge`). `dimAt` looks at the window
of today and yesterday and runs a dim period from the window's `dim` to the end of that day's period. `SettingsPatch`
validates the two windows field by field (`displaySchedule.weekdays.on`, …), `SettingsRepository.load` applies the
stored JSON as a patch over the defaults, so an unknown stored key falls back to the default. The web UI shows four
time fields and two dim fields in `SettingsView.svelte`.

The weekly plan of the owner's thermostat integration (`ha-fritz_thermostat`, capabilities `weekly-schedule` and
`thermostat-card`) stores seven days with lists of `"HH:MM-HH:MM"` windows and edits them in a week grid. This
change takes over that model and that grid, without the thermostat's box-specific limits (15-minute grid in the
data, at most four switches to each state).

## Goals / Non-Goals

**Goals:**

- Seven days, several windows a day, one dim time a day; the same switching times as today after the update.
- A week grid in the web UI that works with mouse, touch and keyboard, on a phone as well.
- A contract that `ha-openframe` can later read and write unchanged (`get`/`set` of the whole week).

**Non-Goals:**

- Exceptions for single dates (holidays, absences). The manual switch and Home Assistant cover those.
- Several dim times a day or a dim level per day.
- Editing the week on the frame itself; the device menu keeps only the device administration.
- Keeping `weekdays`/`weekend` in the API as an alias.

## Decisions

### 1. A day is `{ windows: ["HH:MM-HH:MM", …], dim: "HH:MM" | null }`

`DisplaySchedule.week` is an object with the keys `monday` to `sunday`, all required in the settings. A window is a
string as in the thermostat (`"06:30-07:15"`): compact, readable in a Home Assistant action's YAML, and the same
format the owner already writes there. Minutes stay exact as today; only the grid snaps to 15 minutes while
dragging. The end may be `24:00`, the start may not.

Alternative: objects `{start, end}`. More schema, no gain for the web UI, and two different formats between the two
schedules the owner edits.

### 2. Windows stay inside their day; midnight is crossed by touching windows

Unlike the thermostat's input, `22:00-01:00` is rejected. Across midnight a day holds `22:00-24:00` and the next day
`00:00-01:00`. That gives every week exactly one form, so reading and writing back is lossless without the
normalisation the thermostat needs, and the grid shows what is stored. Touching windows, within a day and across
midnight including Sunday to Monday, form one on period through the existing `merge`.

`periodAt` builds the periods from the days around the moment as today. A week whose windows leave no off moment
(every day `00:00-24:00`, or touching windows that cover it) is one endless period, as two whole-day windows are
today; it is detected before the search, not by it. Otherwise the longest on period is shorter than a week, so the
search of eight days on each side still suffices.

### 3. Rules

At most four windows a day (a fixture limit, `settings.displaySchedule.week.windows`), start before end, no overlap,
at least one window in the week, a dim time inside one of the day's windows (after its start, before its end) and
none on a day without windows. Errors name `displaySchedule.week.<day>.windows`, `displaySchedule.week.<day>.dim`, or
`displaySchedule.week` for an empty week. Four is enough for morning, midday, evening and a night tail, and keeps a
day's row readable on a phone.

An empty week is rejected also while the schedule is off: it can only be a mistake, and allowing it would need a rule
for switching such a schedule on.

### 4. One dim time a day, to the end of its on period, but not through a whole next day

The dim period starts at the day's dim time and runs to the end of the merged on period it lies in, so an evening
that continues after midnight stays dimmed until the display goes off, as today with a window across midnight. If the
on period goes on through a whole next day (`00:00-24:00`), the dim period ends at the midnight before it. That keeps
today's behaviour for windows with equal on and off times (dimmed to the end of that day) and never dims a whole day
because the evening before was dimmed. A dim time on the `00:00-01:00` tail of a day is allowed and dims that tail.

`dimAt` looks at the dim times of today and yesterday, as today; `nightAfterDim` and the fade need no change beyond
reading days instead of windows.

### 5. Partial changes replace whole days

A patch may carry `week` with any subset of days. Each day sent replaces that day's windows and dim time; there is no
patch inside a day. Validation runs on the resulting week, so removing Monday's last window is refused when no other
day has one, and moving a window and its dim time together is one change. `ha-openframe` will send all seven days.

### 6. Stored settings are converted in memory on load

`SettingsRepository.load` rewrites a stored `displaySchedule` that has `weekdays`/`weekend` and no `week` into a
`week` before applying it, with the rules in the spec: each window to its days; equal times to `00:00-24:00`; across
midnight to `on-24:00` on the day and `00:00-off` on the next day (Friday's tail lands on Saturday, Sunday's on
Monday); a dim time to the day on which it lies. If a day gets two dim times (a weekday window's dim time after
midnight on Saturday and the weekend's own dim time), it keeps the one of the window that starts on that day and the
conversion logs a warning; the old model could express this, the new one cannot.

The conversion is not written back at load. The file changes with the next change of the settings, as for every new
setting; until then a downgrade still finds the old windows. After a write, a downgrade falls back to the default
windows, which the release notes mention.

### 7. The API drops `weekdays` and `weekend`

`DisplaySchedule` and `DisplaySchedulePatch` get `week`; `DisplayWindow`, `DisplayWindowPatch` and `DisplayTime`'s
use there go. Keeping the old fields as an alias would make two writers of the same data and an ambiguous patch.
Known clients: the web UI ships with the frame; `ha-openframe` reads only `enabled` and `dimLevel` and pins the
contract to a release tag. The implementation is titled `feat!:`; with `bump-minor-pre-major` the release is the next
minor version.

### 8. The grid is a Svelte component on a pure model

`webadmin/src/lib/week.ts` holds parsing, formatting, the rules (with the fixture's limit), snapping, moving and
resizing within a day, adding, deleting and copying days, as pure functions with unit tests. `WeekGrid.svelte` draws
the rows and blocks and handles pointer events (with pointer capture, for mouse and touch alike) and keys; it changes
the settings form like every other field, so the existing save, discard and conflict handling apply.

The interaction follows the thermostat card (15-minute snapping, double click or "+" for a one-hour block, Delete,
arrow keys with Shift for the end, copy to chosen days, today's row and a time line that take no input); the code is
written anew, since the card is plain JavaScript inside Home Assistant. Time fields for the selected block cover
exact minutes and screen readers.

Today and the time line use the frame's zone from the state, as "Frame times in the interface" does for the next
switching time, and move on with a timer aligned to the minute.

## Risks / Trade-offs

- [A third-party client writes `weekdays`] → 400 for an unknown field instead of a silent change; release notes name
  the new field.
- [Conversion differs from the old periods in an edge case] → a test runs the old `DisplaySchedule` (kept in the test
  sources) and the new one over a year of minutes in two time zones with DST for a set of stored windows, and compares
  periods and dim periods. The known exception is a day with two dim times (decision 6).
- [The grid is hard to use on a small phone] → blocks keep a minimum touch size, the time fields work without
  dragging, and an e2e test runs the grid at 360 pixels.
- [Spring DST gap inside a window] → resolved as today with `ZonedDateTime.of`; existing DST tests move to days.

## Migration Plan

One implementation pull request for core, contract and web UI. After the release, the frames are updated with the
owner's consent; the conversion runs on start. The owner's Home Assistant automation that switches the display off
in the morning can then be replaced by a second window, by the owner.

## Open Questions

None.
