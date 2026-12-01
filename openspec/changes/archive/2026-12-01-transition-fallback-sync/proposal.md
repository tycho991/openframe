# Proposal

## Why

When a frame changes photos instantly because its display could not keep up with the transition, the settings show
a note. Changing the transition or its duration tries the transition again. After such a change is saved, the note
can come back for up to 10 seconds. `PATCH /settings` answers before the transition governor has seen the new
settings, because a coroutine that collects the settings flow passes them on. The web UI reads `GET /state` right
after saving, and that read can still report `transitionFallback: true` for the previous setting. The e2e test "Note
on instant changes" failed this way once in Firefox on CI. The race was there before `webadmin-robustness` as well.

## What Changes

- `GET /state` reports `transitionFallback` for the settings as stored. As soon as `PATCH /settings` has answered
  with a changed transition or duration, it is `false`, whether or not the collector has run.
- The transition governor answers for a given setting: photos change instantly only if its verdict was about
  exactly that transition and duration. The display keeps reading the governor's flow as before.
- The contract's description of `transitionFallback` says that it refers to the stored settings.
- A `:core` test reads `/state` right after a `PATCH` that changed the duration, without waiting for the collector.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `web-admin`: the requirement "Note on instant changes" gets a scenario: after the user saves another transition
  or duration, the note does not come back.

## Impact

- `core/.../slideshow/TransitionGovernor.kt`: a read for a given setting.
- `core/.../api/LibraryRoutes.kt`: the `/state` route uses that read with the current settings.
- `api/openapi.yaml`: the description of `State.transitionFallback`, with no change to its shape.
- Tests: `TransitionGovernorTest` and `LibraryApiTest`.
- No change to the web UI, the display or stored data. The web UI's types stay as they are.
