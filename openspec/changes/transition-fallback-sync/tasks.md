# Tasks

One implementation pull request for the whole change, titled `fix: …`. Line references are to `main` at fb335b4;
check them again before editing. No web UI change and no device rows. The race only shows on a slow machine, and
the governor test covers it deterministically.

## 1. Failing test first

- [ ] 1.1 In `TransitionGovernorTest`, write the tests of design decision 2 against today's governor, calling a
  `cutFor(settings)` that 2.1 adds:
  - after `judge(frameMs = 14f, refreshMs = 17.65f)` for fade/1000, without `onSettings`: `cutFor` fade/1200 is
    `false`, `cutFor` fade/1000 is `true`, and `cutFor` with duration 0 is `false`;
  - after `onSettings` with fade/1200, `cutFor` fade/1200 is `false` and `cut.value` is `false`, as before.

  Verify: with a stub `cutFor` that returns `cut.value`, the first test fails (`true` for fade/1200). Note this in
  the pull request.

## 2. The governor and the state route

- [ ] 2.1 In `core/.../slideshow/TransitionGovernor.kt`, add a private `keyOf(settings)` and use it in `onSettings`
  (line 53). Add `@Synchronized fun cutFor(settings: Settings): Boolean = state.cut && state.key == keyOf(settings)`
  with KDoc saying that it answers for the stored settings, independent of when `onSettings` ran (design decision 1).
  Verify: the tests of 1.1 and the existing `TransitionGovernorTest` are green.
- [ ] 2.2 In `core/.../api/LibraryRoutes.kt`, have the `/state` route (line 418) pass
  `transitions.cutFor(settings.settings.value)` instead of `transitions.cut.value`. Verify: `LibraryApiTest` ›
  "State tells that the frame changes photos instantly" is still green.
- [ ] 2.3 In `LibraryApiTest`, next to that test, add "State right after saving another transition"
  (`web-admin` › Note on instant changes › After saving another transition). Judge a cut,
  `frame.send("PATCH", "/api/v1/settings", """{"transitionDurationMs":1200}""")` answers 200, then the next `GET
  /api/v1/state` reports `transitionFallback` `false`, with no wait in between. Verify: the test is green and runs
  against the contract like the other `TestFrame` tests.

## 3. Contract

- [ ] 3.1 In `api/openapi.yaml`, extend the description of `State.transitionFallback` (line 2057) with the sentence
  of design decision 3. Verify: `npm run lint` in `webadmin/` (Redocly) is green, and `npm run gen:api` leaves
  `webadmin/src/lib/api/` unchanged apart from that description, or unchanged entirely.

## 4. Checks

- [ ] 4.1 Run `./gradlew check` and, in `webadmin/`, `npm run lint`, `npm run typecheck` and `npm test`. Verify: all
  green. `npm run e2e` is not needed (no web UI change); CI runs it.
- [ ] 4.2 `openspec validate transition-fallback-sync` ends with exit 0 and no warnings. Write a short "After
  implementation" section in `design.md` with any deviation. Verify: the section is there.

## Workflow follow-up

- Close finding 107 in the private findings list after the merge, with the pull request number.
- Archive the change after the release that contains it. No device rows are needed.
