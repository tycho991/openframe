# Design

## Context

`TransitionGovernor` keeps its verdict with the key of the setting it is about (`"<transition>/<durationMs>"`). Its
`onSettings` starts over when the key changes, which sets `cut` to `false`. `FrameCore` calls it from
`scope.launch { settings.settings.collect(transitions::onSettings) }` on `Dispatchers.IO`. `SettingsRepository.patch`
sets the settings flow and returns. The `/state` route in `LibraryRoutes.kt` reads `transitions.cut.value`. Nothing
orders the collector before the next request, so a `GET /state` right after the `PATCH` can see the previous verdict
(see proposal.md, Why).

## Goals / Non-Goals

**Goals:**

- `GET /state` never reports a verdict about a setting other than the stored one, without any wait or retry.
- A test that shows this deterministically, without depending on how fast the collector runs.

**Non-Goals:**

- When the display picks up the change. It reads the `cut` flow, and a few milliseconds there make no difference.
- The web UI. Its `refreshState()` after saving stays as it is.
- Any other flow-collector ordering in `FrameCore`.

## Decisions

### 1. The governor answers for a given setting

`TransitionGovernor` gets `@Synchronized fun cutFor(settings: Settings): Boolean`. It is true only if the stored
verdict says `cut` and its key is the key of `settings`, computed the same way as in `onSettings` (one private
`keyOf(settings)` used by both). The `/state` route passes `settings.settings.value`. The read has no side effect,
and the answer depends only on what is stored when the request runs.

Alternatives considered:

- **Call `transitions.onSettings` synchronously from `SettingsRepository.patch`**, through a listener, or from the
  settings route. That would couple the settings store or the route to the governor, and would still need the
  collector for loading and for changes made in other ways. A second call path for the same update is easy to miss
  when settings get another way in.
- **Call `onSettings` from the `/state` route before reading.** It is idempotent, but a `GET` that writes the
  governor's file is surprising and would save it on every poll whose key differs.
- **Wait for the collector in the route** (for example with `settings.version` and a flow on the governor's side).
  That adds a wait to a polled route, and the wait still needs a timeout.

### 2. The test does not race

`TransitionGovernorTest` gets a test without the collector. Judge a cut for fade/1000, then `cutFor` with fade/1200
is `false`, with fade/1000 it is `true`, and with no transition it is `false`, all without calling `onSettings`.
Without the key check in `cutFor` this test fails every time. `LibraryApiTest` gets an API test in the style of "State
tells that the frame changes photos instantly": judge a cut, `PATCH /settings` with another
`transitionDurationMs`, then `GET /state` at once reads `false`. With the fix it passes whenever the collector runs.
Before the fix it failed only now and then, so the governor test is the one that proves the fix.

### 3. The contract only gets clearer

`State.transitionFallback` keeps its type and name. Its description adds: "It refers to the settings as stored:
right after a `PATCH /settings` that changed the transition or its duration it is `false`." The web UI's generated
types do not change. `npm run gen:api` may still be run to confirm that.

## Risks / Trade-offs

- [The key format is computed in two places] → One private `keyOf(settings)` in the governor, used by `onSettings`
  and `cutFor`.
- [The display's `cut` flow can lag the stored settings for a moment] → Not visible: the next photo change reads it,
  and the collector runs within milliseconds.
- [A stored verdict from an old key format after an update] → The format is unchanged, so a stored verdict keeps
  matching its setting.

## Migration Plan

None. Nothing stored changes. The fix ships with the next release.

## After implementation

No deviation from the decisions. `TransitionGovernor.cutFor(settings)` and a private `keyOf(settings)` shared with
`onSettings` were added, and the `/state` route passes the stored settings. With a stub `cutFor` that returned
`cut.value`, the new governor test failed on the fade/1200 check, as decision 2 expects; with the key check it passes.
The API test "State right after saving another transition" passes against the contract. `npm run gen:api` left the
generated types unchanged.
