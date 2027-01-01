# Tasks

The whole change goes into one implementation pull request, titled `feat!: …`. It touches the contract, `:core` and
the web UI; `:android` only through `FrameCore`. Check the places named here against `main` before editing.

## 1. Contract

- [x] 1.1 In `api/openapi.yaml`, replace `weekdays`/`weekend` in `DisplaySchedule` and its patch with `week`
  (`DisplayWeek` with the seven days required, `DisplayWeekPatch` with optional days, `DisplayDay` with `windows`
  `maxItems` 4 and the window pattern, and `dim`), drop `DisplayWindow` and `DisplayWindowPatch`, and describe the
  rules (design decisions 1–3, 5). Add `settings.displaySchedule.week.windows` with `max` 4 to
  `api/fixtures/limits.json`. Verify: `npm run lint` in `webadmin/` (Redocly), `LimitsFixtureTest`.

## 2. Settings in the core

- [x] 2.1 Replace `DisplayWindow` and `weekdays`/`weekend` in `DisplayScheduleSettings` with a `week` of seven
  `DisplayDay`s and the defaults from the spec. Verify: `DisplayScheduleSettingsTest` "Defaults".
- [x] 2.2 In `SettingsPatch`, apply `week` per day (a day sent replaces the day) and check the rules on the resulting
  week, with errors at `displaySchedule.week.<day>.windows`, `.dim` and `displaySchedule.week` (design decisions 3,
  5). Verify: `DisplayScheduleSettingsTest` "Two windows on a day", "Invalid time", "Overlapping windows", "Touching
  windows", "Five windows", "Empty week", "Window ends before it starts", "Only Saturday", "Last window removed", "Dim
  time outside the window", "Window moved past the dim time", "Dim time in the second window", "Dim time on a day
  without windows"; `DisplayApiTest` with the contract check.
- [x] 2.3 In `SettingsRepository.load`, convert a stored `displaySchedule` with `weekdays`/`weekend` and no `week`
  (design decision 6), without writing it back. Verify: `ScheduleConversionTest` "Default windows", "Weekday window
  across midnight", "Equal times", "Sunday's tail on Monday", "Two dim times on Saturday keep the evening's", "Not
  written back at load", and "Same periods as before" (old model kept in the test sources, a year of minutes in
  `Europe/Berlin` and `America/New_York`).

## 3. Periods and dimming

- [x] 3.1 In `DisplaySchedule`, build on periods from the days' windows, merge touching windows also across midnight,
  and detect a week without an off moment (design decision 2). Verify: `DisplayScheduleTest` "Two windows on a day",
  "Friday night", "Day without windows", "Whole week on", "Touching windows switch once", "Sunday into Monday", and the
  existing DST cases moved to days.
- [x] 3.2 In `dimAt` and its callers, use each day's dim time and end a dim period at the midnight before a whole day
  (design decision 4). Verify: `DimScheduleTest` "Weekday evening", "Dimmed across midnight", "Whole days on", "Dim
  time on the night tail"; `FadePolicyTest`, `BrightnessPolicyTest`, `BrightnessControllerTest`,
  `FadeControllerTest`, `DisplayControllerTest` moved to days and green.

## 4. Web UI

- [x] 4.1 Run `npm run gen:api`. Add `webadmin/src/lib/week.ts` (design decision 8): parse and format windows, rules
  with the fixture's limit, snap to 15 minutes, move and resize within the day, add a one-hour block, delete, copy a
  day. Verify: `week.test.ts` with the cases of "Editing blocks", "Copying a day" and "Checking the week while
  editing".
- [x] 4.2 Add `WeekGrid.svelte`: rows Monday to Sunday, axis 00–24, blocks, dim mark, selection with time fields, "+"
  and Delete, pointer and keyboard handling, copy dialog, day messages, today's row and the time line in the frame's
  zone with a minute timer that takes no input. Wire it into `SettingsView.svelte` in place of the time and dim
  fields; strings in `de.json` and `en.json`. Verify: component tests for the selection and the keys; `npm run lint`,
  `npm run typecheck`, `npm test`.
- [x] 4.3 e2e: set two windows on a day and save; drag a block and check the snapped times; copy Monday to the
  workdays; overlapping blocks block saving; a 400 from the frame shows at its day; today's row and the time line in
  the frame's zone from another browser zone; the grid at 360 pixels. Verify: `npm run e2e` (own
  `OPENFRAME_E2E_PORT`).

## 5. Documentation and checks

- [x] 5.1 README: the display schedule section describes the week, several windows a day and the dim time per day,
  and notes the conversion and that `weekdays`/`weekend` left the API.
- [x] 5.2 `./gradlew check` is green, the web UI checks are green, and `openspec validate weekly-display-schedule`
  ends with exit 0 and without warnings.
- [x] 5.3 Device row in the private device checklist: after the update a frame keeps switching and dimming at its
  former times, and a day with two windows switches the display on and off twice.
- [x] 5.4 When archiving, update the Purpose of the main spec `display-schedule` (it still names one window for
  weekdays and one for the weekend).
