<script lang="ts">
  import { LIMITS } from "../lib/limits";
  import {
    ApiError,
    isUnreachable,
    type DisplayState,
    type Settings,
    type UpdateState,
  } from "../lib/api/client";
  import { i18n, t, tOr, type Key } from "../lib/i18n/i18n.svelte";
  import { drafts } from "../lib/drafts.svelte";
  import { keepInput } from "../lib/keepInput";
  import { errorText } from "../lib/i18n/errors";
  import { formatFrameTime, formatSunTime } from "../lib/frameTime";
  import PlaceAttribution from "./PlaceAttribution.svelte";
  import PlaceSearch from "./PlaceSearch.svelte";
  import WeekGrid from "./WeekGrid.svelte";
  import { checkWeek, DAYS, dropUnfitDims } from "../lib/week";
  import { poll, Sequence } from "../lib/poll";
  import { api, refreshState, session } from "../lib/session.svelte";
  import { untrack } from "svelte";
  import { updatePollMs } from "../lib/update";
  import { ViewErrors } from "../lib/viewErrors.svelte";

  /** The settings as the frame has them, from the latest load or save. */
  let saved = $state<Settings | null>(null);
  /**
   * What the form started from: the frame's settings when the user began to edit them. Saving sends only what differs
   * from it, so fields changed elsewhere meanwhile keep the frame's value (spec web-admin, "Drafts until reload").
   */
  let base = $state<Settings | null>(drafts.settings?.base ?? null);
  let form = $state<Settings | null>(drafts.settings ? structuredClone(drafts.settings.form) : null);
  let errors = $state<Record<string, string>>({});
  let status = $state<"idle" | "saving" | "saved">("idle");
  const view = new ViewErrors();
  let display = $state<DisplayState | null>(null);
  let switching = $state(false);
  /** A save makes a load that started before it outdated (design decision 5 of webadmin-robustness). */
  const loads = new Sequence();

  const dirty = $derived(form !== null && base !== null && JSON.stringify(form) !== JSON.stringify(base));

  // Unsaved input is a draft: it stays when the user leaves the section, and a reload after a frame update asks first.
  $effect(() => {
    if (form && base) drafts.putSettings(base, form);
  });

  const ranges = LIMITS.settingsRanges;

  /** The four corners, for the clock and for the caption. */
  const corners = ["top-left", "top-right", "bottom-left", "bottom-right"] as const;

  /** How often the display state is read while the settings are open, so that changes on the frame show up. */
  const DISPLAY_POLL_MS = 30_000;

  // A failed poll only waits for the next one.
  const displayPoll = poll({
    load: (signal) => api.display(signal),
    apply: (next) => (display = next),
    intervalMs: DISPLAY_POLL_MS,
  });
  $effect(() => () => displayPoll.stop());

  async function switchDisplay() {
    // Busy, not disabled, while the request runs: a disabled button loses the keyboard focus (spec web-admin, "Focus on
    // the display controls").
    if (!display || switching) return;
    switching = true;
    const on = !display.on;
    await view.guard(async () => {
      try {
        const next = await api.setDisplay(on);
        // A poll that started before the switch must not show the old state again.
        displayPoll.invalidate();
        display = next;
      } catch (e) {
        displayPoll.refresh();
        throw e;
      }
    });
    switching = false;
  }

  // The brightness (spec web-admin, "Brightness in the settings", "Display state and manual switch").
  const brightnessAvailable = $derived(display?.brightness.available ?? false);
  const autoSupported = $derived(display?.brightness.autoSupported ?? false);
  /** The slider's value while it is dragged, `null` otherwise. */
  let dragged = $state<number | null>(null);
  let settingBrightness = $state(false);
  /** A level chosen while a request runs: sent after it, only the latest one. */
  let pendingLevel: number | null = null;

  /**
   * Sets the brightness when the slider is let go, so that a drag is one request. While a request runs the slider stays
   * usable (spec web-admin, "Focus on the display controls"), and its latest change is sent after the request.
   */
  async function setBrightness(level: number) {
    if (settingBrightness) {
      pendingLevel = level;
      return;
    }
    settingBrightness = true;
    let sent = level;
    for (let next: number | null = level; next !== null; next = pendingLevel) {
      pendingLevel = null;
      sent = next;
      await sendBrightness(next);
    }
    // A drag that began meanwhile goes on with its own value (spec web-admin, "Slider drag during a request").
    if (dragged === sent) dragged = null;
    settingBrightness = false;
  }

  /**
   * The slider was let go. Dragged back to where it began it reports no change, so nothing would end the drag (spec
   * web-admin, "Slider dragged back"). A change comes right after this event, therefore the wait for it.
   */
  function releaseSlider() {
    setTimeout(() => {
      if (!settingBrightness) dragged = null;
    });
  }

  async function sendBrightness(level: number) {
    await view.guard(async () => {
      try {
        const next = await api.setBrightness(level);
        displayPoll.invalidate();
        display = next;
        // Outside a dim period the frame stores the level as its fixed brightness.
        refreshState();
      } catch (e) {
        displayPoll.refresh();
        throw e;
      }
    });
  }

  /** The dim fields carry the brightness notice while the frame may not change its brightness. */
  const dimHint = $derived.by(() => {
    const hint =
      form?.displaySchedule.dimMode === "sun" ? t("settings.dimHint.sun") : t("settings.dimHint.fixed");
    return display && !brightnessAvailable ? `${hint} ${t("brightness.notAvailable")}` : hint;
  });

  /** Mode "By the sun" without a place cannot be saved, as the frame would refuse it. */
  const placeMissing = $derived(form?.displaySchedule.dimMode === "sun" && !form.displaySchedule.place);

  let weekGrid = $state<WeekGrid>();
  /** A typed time of the week grid gives no block yet. */
  let weekPending = $state(false);

  /** A week that breaks a rule of the schedule cannot be saved (spec web-admin, "Checking the week while editing"). */
  const weekInvalid = $derived.by(() => {
    if (!form) return false;
    if (weekPending) return true;
    const check = checkWeek(form.displaySchedule.week, form.displaySchedule.dimMode === "fixed");
    return check.empty || Object.keys(check.days).length > 0;
  });

  /**
   * Today's sun times at the saved place, in the frame's zone (spec web-admin, "Frame times in the interface"); only
   * while the form shows that place, so that a place being changed shows no stale times.
   */
  const sunTimes = $derived.by(() => {
    const sun = display?.brightness.sun;
    if (
      !sun ||
      !form ||
      !saved ||
      JSON.stringify(form.displaySchedule.place) !== JSON.stringify(saved.displaySchedule.place)
    )
      return null;
    const time = (iso: string | null) =>
      formatSunTime(iso, session.timeZone, i18n.lang) ?? t("settings.sunNever");
    return t("settings.sunTimes", { sunrise: time(sun.sunrise), sunset: time(sun.sunset) });
  });

  const displayText = $derived.by(() => {
    if (!display) return "";
    const key = (
      {
        schedule: display.on ? "display.onSchedule" : "display.offSchedule",
        manual: display.on ? "display.onManual" : "display.offManual",
        wake: "display.onWake",
        none: display.on ? "display.on" : "display.off",
      } as Record<string, Key>
    )[display.cause];
    // A cause from a newer frame shows as itself.
    const state = key ? t(key) : display.cause;
    if (!display.nextChange) return state;
    // In the frame's zone, like the schedule's times.
    const time = formatFrameTime(display.nextChange, session.timeZone, i18n.lang, {
      weekday: "short",
      hour: "2-digit",
      minute: "2-digit",
    });
    return t("display.until", { state, time });
  });

  // Software (spec web-admin, "Software update in the interface"; design decision 12 of app-auto-update).
  let update = $state<UpdateState | null>(null);
  let updateError = $state<string | null>(null);
  let installRequested = $state(false);
  let updateBusy = $state(false);
  /** The frame stopped answering while its installation dialog was open: it restarts with the new version. */
  let restarting = $state(false);

  function applyUpdate(next: UpdateState) {
    if (next.phase !== "installing") installRequested = false;
    update = next;
    restarting = false;
  }

  // Every attempt schedules the next one, also a failed one (design decision 9 of core-cleanup), at the interval of
  // the phase then.
  const updatePoll = poll({
    load: (signal) => api.update(signal),
    apply: applyUpdate,
    onError: (e) => {
      if (update?.phase === "installing" && isUnreachable(e)) restarting = true;
    },
    intervalMs: () => updatePollMs(update?.phase),
  });
  $effect(() => () => updatePoll.stop());

  /** The polling continues at the new interval when the phase changes, e.g. after "Check now". */
  const updatePhase = $derived(update?.phase);
  $effect(() => {
    void updatePhase;
    untrack(() => updatePoll.reschedule());
  });

  async function checkUpdate() {
    updateBusy = true;
    updateError = null;
    try {
      const next = await api.checkUpdate();
      updatePoll.invalidate();
      update = next;
    } catch (e) {
      updateError = errorText(e);
    } finally {
      updateBusy = false;
    }
  }

  async function installUpdate() {
    updateBusy = true;
    updateError = null;
    try {
      const next = await api.installUpdate();
      updatePoll.invalidate();
      update = next;
      installRequested = true;
    } catch (e) {
      updateError = errorText(e);
      updatePoll.refresh();
    } finally {
      updateBusy = false;
    }
  }

  function when(iso: string | null | undefined): string {
    if (!iso) return "";
    return new Date(iso).toLocaleString(i18n.lang, { dateStyle: "medium", timeStyle: "short" });
  }

  const phaseText = $derived.by(() => {
    if (!update) return "";
    if (restarting) return t("update.restarting");
    return tOr(`update.phase.${update.phase}`, update.phase, { version: update.latest?.version ?? "" });
  });

  /** The frame's settings; a draft keeps its input and only learns the frame's values for "Discard changes". */
  async function load() {
    const ticket = loads.begin();
    const s = await api.settings();
    if (!loads.current(ticket)) return;
    saved = s;
    if (drafts.settings === null) {
      base = s;
      form = structuredClone(s);
    }
  }

  // Changed elsewhere: load again; typed input stays (spec web-admin, "Edit settings").
  $effect(() => {
    void session.settingsVersion;
    untrack(() => void view.background("settings", load));
  });

  // The frame answers again: what failed to load is loaded now (spec web-admin, "Recovery after an outage").
  $effect(() => {
    void session.stateTick;
    untrack(() => void view.retryFailed());
  });

  /** Drops the draft and shows the frame's settings (spec web-admin, "Discard a draft"). */
  function discard() {
    if (!saved) return;
    errors = {};
    weekGrid?.dropTyped();
    base = saved;
    form = structuredClone($state.snapshot(saved));
  }

  /**
   * Fields the frame takes only as a whole: the place replaces the stored one, or `null` removes it, and a day of the
   * week replaces that day (spec `display-schedule` › Changing single days).
   */
  const WHOLE = new Set<string>(["place", ...DAYS]);

  /** Only the changed fields, `clock` and `displaySchedule` also partially. */
  function patch(from: object, to: object): Record<string, unknown> {
    const out: Record<string, unknown> = {};
    const before = from as Record<string, unknown>;
    for (const [key, value] of Object.entries(to)) {
      if (WHOLE.has(key)) {
        if (JSON.stringify(value) !== JSON.stringify(before[key])) out[key] = value;
      } else if (value !== null && typeof value === "object") {
        const inner = patch(before[key] as object, value as object);
        if (Object.keys(inner).length > 0) out[key] = inner;
      } else if (value !== before[key]) {
        out[key] = value;
      }
    }
    return out;
  }

  function fieldError(key: string): string | undefined {
    if (!errors[key]) return undefined;
    if (key === "displaySchedule.enabled") return t("display.notAvailable");
    if (key === "displaySchedule.dimMode" || key === "displaySchedule.place")
      return t("settings.placeNeeded");
    const range = ranges[key];
    return range ? t("settings.range", { min: range[0], max: range[1] }) : t("settings.invalid");
  }

  async function submit(event: SubmitEvent) {
    event.preventDefault();
    if (!form || !base) return;
    status = "saving";
    errors = {};
    view.clear();
    // The grid hides the dim times in this mode, and the frame refuses one outside the blocks (spec "Hidden dim times").
    if (form.displaySchedule.dimMode === "sun")
      form.displaySchedule.week = dropUnfitDims(form.displaySchedule.week);
    const sent = $state.snapshot(form) as Settings;
    try {
      const s = await api.patchSettings(patch(base, sent));
      loads.bump();
      saved = s;
      base = s;
      // What was typed meanwhile stays as a draft (spec web-admin, "Input during a save").
      form = structuredClone(keepInput(sent, $state.snapshot(form) as Settings, s, WHOLE));
      // The header shows the new name at once (spec web-admin, "Edit settings" › Rename the frame).
      if (session.info) session.info = { ...session.info, name: s.name };
      refreshState();
      displayPoll.refresh();
      status = "saved";
      setTimeout(() => {
        if (status === "saved") status = "idle";
      }, 3000);
    } catch (e) {
      status = "idle";
      if (e instanceof ApiError && Object.keys(e.fields).length > 0) errors = e.fields;
      else view.show(errorText(e));
    }
  }

  // The note is about the saved transition: while it is edited the frame will try again anyway.
  const showsInstantChange = $derived(
    session.transitionFallback &&
      !!form &&
      !!saved &&
      saved.transition !== "none" &&
      form.transition === saved.transition &&
      form.transitionDurationMs === saved.transitionDurationMs,
  );

  /** The text of an enum value; a value from a newer frame shows as itself. */
  function option(prefix: string, value: string) {
    return tOr(`${prefix}.${value}`, value);
  }
</script>

<svelte:window onpointerup={releaseSlider} onpointercancel={releaseSlider} />

<h1>{t("nav.settings")}</h1>
{#if view.text}<p class="error" role="alert">{view.text}</p>{/if}

{#if form}
  <form onsubmit={submit} novalidate>
    <fieldset class="card">
      <legend>{t("settings.section.slideshow")}</legend>
      <div class="field">
        <label for="s-interval">{t("settings.interval")}</label>
        <input
          id="s-interval"
          type="number"
          inputmode="numeric"
          bind:value={form.intervalSeconds}
          aria-invalid={!!errors.intervalSeconds}
          aria-describedby="s-interval-hint"
        />
        <span class="hint" id="s-interval-hint">{t("settings.intervalHint")}</span>
        {#if fieldError("intervalSeconds")}<span class="error" role="alert">
            {fieldError("intervalSeconds")}
          </span>{/if}
      </div>
      <div class="field">
        <label for="s-order">{t("settings.order")}</label>
        <select id="s-order" bind:value={form.order}>
          {#each ["shuffle", "chronological"] as v (v)}<option value={v}>
              {option("settings.order", v)}
            </option>{/each}
        </select>
      </div>
      <div class="field">
        <label for="s-transition">{t("settings.transition")}</label>
        <select id="s-transition" bind:value={form.transition}>
          {#each ["fade", "slide", "none"] as v (v)}<option value={v}>
              {option("settings.transition", v)}
            </option>{/each}
        </select>
      </div>
      <div class="field">
        <label for="s-duration">{t("settings.transitionDuration")}</label>
        <input
          id="s-duration"
          type="number"
          bind:value={form.transitionDurationMs}
          aria-invalid={!!errors.transitionDurationMs}
        />
        {#if fieldError("transitionDurationMs")}<span class="error" role="alert">
            {fieldError("transitionDurationMs")}
          </span>{/if}
        {#if showsInstantChange}<span class="hint">{t("settings.transitionFallback")}</span>{/if}
      </div>
      <div class="field">
        <label for="s-fill">{t("settings.fillMode")}</label>
        <select id="s-fill" bind:value={form.fillMode}>
          {#each ["auto", "fill", "fit"] as v (v)}<option value={v}>
              {option("settings.fillMode", v)}
            </option>{/each}
        </select>
      </div>
      <div class="field">
        <label for="s-orientation">{t("settings.orientation")}</label>
        <select id="s-orientation" bind:value={form.orientation}>
          {#each ["landscape", "portrait"] as v (v)}<option value={v}>
              {option("settings.orientation", v)}
            </option>{/each}
        </select>
      </div>
      <label class="check">
        <input
          type="checkbox"
          bind:checked={form.videoSound}
          aria-invalid={!!errors.videoSound}
          aria-describedby="s-video-sound-hint"
        />
        <span>{t("settings.videoSound")}</span>
      </label>
      <span class="hint" id="s-video-sound-hint">{t("settings.videoSoundHint")}</span>
    </fieldset>

    <fieldset class="card">
      <legend>{t("settings.section.clock")}</legend>
      <label class="check">
        <input type="checkbox" bind:checked={form.clock.enabled} />
        <span>{t("settings.clockEnabled")}</span>
      </label>
      <div class="field">
        <label for="s-clock-pos">{t("settings.clockPosition")}</label>
        <select id="s-clock-pos" bind:value={form.clock.position} disabled={!form.clock.enabled}>
          {#each corners as v (v)}
            <option value={v}>{option("settings.corner", v)}</option>
          {/each}
        </select>
      </div>
      <div class="field">
        <label for="s-clock-size">{t("settings.clockSize")}</label>
        <input
          id="s-clock-size"
          type="number"
          bind:value={form.clock.sizePercent}
          disabled={!form.clock.enabled}
          aria-invalid={!!errors["clock.sizePercent"]}
        />
        {#if fieldError("clock.sizePercent")}<span class="error" role="alert">
            {fieldError("clock.sizePercent")}
          </span>{/if}
      </div>
      <div class="field">
        <label for="s-clock-format">{t("settings.clockFormat")}</label>
        <select id="s-clock-format" bind:value={form.clock.format} disabled={!form.clock.enabled}>
          {#each ["24h", "12h"] as v (v)}<option value={v}>{option("settings.clockFormat", v)}</option>{/each}
        </select>
      </div>
    </fieldset>

    <fieldset class="card">
      <legend>{t("settings.section.caption")}</legend>
      <p class="hint">{t("settings.captionHint")}</p>
      <label class="check">
        <input
          type="checkbox"
          bind:checked={form.caption.albumTitle}
          aria-invalid={!!errors["caption.albumTitle"]}
        />
        <span>{t("settings.captionAlbumTitle")}</span>
      </label>
      <div class="place">
        <label class="check">
          <input
            type="checkbox"
            bind:checked={form.caption.place}
            aria-invalid={!!errors["caption.place"]}
            aria-describedby="s-caption-attribution"
          />
          <span>{t("settings.captionPlace")}</span>
        </label>
        <PlaceAttribution id="s-caption-attribution" />
      </div>
      <div class="field">
        <label for="s-caption-pos">{t("settings.captionPosition")}</label>
        <select
          id="s-caption-pos"
          bind:value={form.caption.position}
          aria-invalid={!!errors["caption.position"]}
        >
          {#each corners as v (v)}
            <option value={v}>{option("settings.corner", v)}</option>
          {/each}
        </select>
        {#if fieldError("caption.position")}<span class="error" role="alert">
            {fieldError("caption.position")}
          </span>{/if}
      </div>
    </fieldset>

    <fieldset class="card">
      <legend>{t("settings.section.display")}</legend>
      {#if display}
        <div class="display-state">
          <span aria-live="polite">{displayText}</span>
          <button
            type="button"
            onclick={switchDisplay}
            disabled={!display.available}
            aria-disabled={switching}
          >
            {display.on ? t("display.turnOff") : t("display.turnOn")}
          </button>
        </div>
        {#if !display.available}<p class="hint">{t("display.notAvailable")}</p>{/if}
        <div class="field">
          <label for="s-brightness-now">{t("display.brightness")}</label>
          <div class="brightness-now">
            <input
              id="s-brightness-now"
              type="range"
              min="1"
              max="100"
              value={dragged ?? display.brightness.level}
              disabled={!display.brightness.available}
              aria-disabled={settingBrightness}
              aria-describedby="s-brightness-now-state"
              oninput={(e) => (dragged = e.currentTarget.valueAsNumber)}
              onchange={(e) => void setBrightness(e.currentTarget.valueAsNumber)}
            />
            <span id="s-brightness-now-state" aria-live="polite">
              {dragged ?? display.brightness.level} %{display.brightness.dimmed
                ? ` · ${t("display.dimmed")}`
                : ""}
            </span>
          </div>
        </div>
      {/if}
      <label class="check">
        <input
          type="checkbox"
          bind:checked={form.displaySchedule.enabled}
          disabled={!display?.available && !form.displaySchedule.enabled}
          aria-invalid={!!errors["displaySchedule.enabled"]}
        />
        <span>{t("settings.displaySchedule")}</span>
      </label>
      {#if fieldError("displaySchedule.enabled")}<span class="error" role="alert">
          {fieldError("displaySchedule.enabled")}
        </span>{/if}
      <div class="field">
        <span class="field-title" aria-hidden="true">{t("settings.week")}</span>
        <WeekGrid
          bind:this={weekGrid}
          bind:week={form.displaySchedule.week}
          bind:pending={weekPending}
          showDim={form.displaySchedule.dimMode === "fixed"}
          active={form.displaySchedule.enabled}
          timeZone={session.timeZone}
          {errors}
          dimHintId="s-dim-hint"
        />
      </div>
      <div class="field">
        <span id="s-dim-mode-label">{t("settings.dimMode")}</span>
        <div class="segmented" role="radiogroup" aria-labelledby="s-dim-mode-label">
          {#each ["fixed", "sun"] as const as mode (mode)}
            <label>
              <input type="radio" name="s-dim-mode" value={mode} bind:group={form.displaySchedule.dimMode} />
              <span>{option("settings.dimMode", mode)}</span>
            </label>
          {/each}
        </div>
        {#if fieldError("displaySchedule.dimMode")}<span class="error" role="alert">
            {fieldError("displaySchedule.dimMode")}
          </span>{/if}
      </div>
      {#if form.displaySchedule.dimMode === "sun"}
        {@const placeError = placeMissing
          ? t("settings.placeNeeded")
          : Object.keys(errors).some((k) => k.startsWith("displaySchedule.place"))
            ? fieldError("displaySchedule.place")
            : undefined}
        <div class="field">
          <label for="s-place">{t("settings.place")}</label>
          <PlaceSearch
            id="s-place"
            value={form.displaySchedule.place}
            onpick={(place) => (form!.displaySchedule.place = place)}
            invalid={!!placeError}
            describedby="s-place-hint s-place-attribution"
          />
          <span class="hint" id="s-place-hint">
            {t("settings.placeHint", { min: LIMITS.placeQuery[0] })}
          </span>
          {#if placeError}<span class="error" role="alert">{placeError}</span>{/if}
          {#if sunTimes}<span class="sun-times" aria-live="polite">{sunTimes}</span>{/if}
          <PlaceAttribution id="s-place-attribution" />
        </div>
      {/if}
      <div class="field">
        <label for="s-dim-level">{t("settings.dimLevel")}</label>
        <input
          id="s-dim-level"
          type="number"
          inputmode="numeric"
          bind:value={form.displaySchedule.dimLevel}
          aria-invalid={!!errors["displaySchedule.dimLevel"]}
          aria-describedby="s-dim-hint"
        />
        {#if fieldError("displaySchedule.dimLevel")}<span class="error" role="alert">
            {fieldError("displaySchedule.dimLevel")}
          </span>{/if}
      </div>
      <span class="hint" id="s-dim-hint">{dimHint}</span>
      <div class="field">
        <label for="s-wake">{t("settings.wakeMinutes")}</label>
        <input
          id="s-wake"
          type="number"
          inputmode="numeric"
          bind:value={form.displaySchedule.wakeMinutes}
          aria-invalid={!!errors["displaySchedule.wakeMinutes"]}
          aria-describedby="s-wake-hint"
        />
        <span class="hint" id="s-wake-hint">{t("settings.wakeMinutesHint")}</span>
        {#if fieldError("displaySchedule.wakeMinutes")}<span class="error" role="alert">
            {fieldError("displaySchedule.wakeMinutes")}
          </span>{/if}
      </div>
    </fieldset>

    <fieldset class="card">
      <legend>{t("settings.section.brightness")}</legend>
      <div class="field">
        <label for="s-brightness-mode">{t("settings.brightnessMode")}</label>
        <select
          id="s-brightness-mode"
          bind:value={form.brightness.mode}
          aria-invalid={!!errors["brightness.mode"]}
          aria-describedby="s-brightness-hint"
        >
          <option value="system">{option("settings.brightnessMode", "system")}</option>
          <option value="manual" disabled={!brightnessAvailable}>
            {option("settings.brightnessMode", "manual")}
          </option>
          {#if autoSupported || saved?.brightness.mode === "auto"}
            <option value="auto" disabled={!brightnessAvailable || !autoSupported}>
              {option("settings.brightnessMode", "auto")}
            </option>
          {/if}
        </select>
        {#if fieldError("brightness.mode")}<span class="error" role="alert">
            {fieldError("brightness.mode")}
          </span>{/if}
      </div>
      <div class="field">
        <label for="s-brightness-level">{t("settings.brightnessLevel")}</label>
        <input
          id="s-brightness-level"
          type="number"
          inputmode="numeric"
          bind:value={form.brightness.level}
          disabled={form.brightness.mode !== "manual"}
          aria-invalid={!!errors["brightness.level"]}
        />
        {#if fieldError("brightness.level")}<span class="error" role="alert">
            {fieldError("brightness.level")}
          </span>{/if}
      </div>
      <span class="hint" id="s-brightness-hint">{t("settings.brightnessHint")}</span>
      {#if display && !brightnessAvailable}<p class="hint">{t("brightness.notAvailable")}</p>{/if}
    </fieldset>

    <fieldset class="card">
      <legend>{t("settings.section.frame")}</legend>
      <div class="field">
        <label for="s-name">{t("settings.name")}</label>
        <input
          id="s-name"
          type="text"
          maxlength={LIMITS.settingsName}
          bind:value={form.name}
          aria-invalid={!!errors.name}
        />
        {#if fieldError("name")}<span class="error" role="alert">{fieldError("name")}</span>{/if}
      </div>
      <div class="field">
        <label for="s-language">{t("settings.language")}</label>
        <select id="s-language" bind:value={form.language}>
          {#each ["auto", "de", "en"] as v (v)}<option value={v}>
              {option("settings.language", v)}
            </option>{/each}
        </select>
      </div>
      <div class="field">
        <label for="s-cache">{t("settings.cacheBudget")}</label>
        <input
          id="s-cache"
          type="number"
          bind:value={form.cacheBudgetMb}
          aria-invalid={!!errors.cacheBudgetMb}
        />
        <span class="hint">{t("settings.cacheBudgetHint")}</span>
        {#if fieldError("cacheBudgetMb")}<span class="error" role="alert">
            {fieldError("cacheBudgetMb")}
          </span>{/if}
      </div>
      <p class="hint muted">{t("settings.localOnlyHint")}</p>
    </fieldset>

    <fieldset class="card">
      <legend>{t("settings.section.software")}</legend>
      {#if update}
        <dl class="versions">
          <dt>{t("update.installed")}</dt>
          <dd>{update.installedVersion}</dd>
          {#if update.latest}
            <dt>{t("update.latest")}</dt>
            <dd>
              {update.latest.publishedAt
                ? t("update.published", {
                    version: update.latest.version,
                    date: when(update.latest.publishedAt),
                  })
                : update.latest.version}
            </dd>
          {/if}
        </dl>
        <p class="phase" aria-live="polite">{phaseText}</p>
        {#if update.phase !== "unsupported"}
          <p class="hint">
            {update.lastCheck
              ? t("update.lastCheck", {
                  time: when(update.lastCheck.at),
                  result: tOr(`update.result.${update.lastCheck.result}`, update.lastCheck.result),
                })
              : t("update.neverChecked")}
          </p>
          {#if update.error && update.phase !== "installing" && !restarting}
            <p class="error">{tOr(`update.error.${update.error.code}`, update.error.code)}</p>
          {/if}
          {#if update.latest?.notes}
            <!-- Plain text, never HTML or Markdown (spec web-admin, "Release notes as plain text"). -->
            <div class="notes">
              <span class="notes-title">{t("update.notes")}</span>
              <p class="notes-text">{update.latest.notes}</p>
            </div>
          {/if}
          <div class="update-actions">
            <button
              type="button"
              onclick={checkUpdate}
              disabled={updateBusy || update.phase === "checking" || update.phase === "downloading"}
            >
              {t("update.check")}
            </button>
            {#if update.phase === "ready"}
              <button
                type="button"
                class="primary"
                onclick={installUpdate}
                disabled={updateBusy || !update.installAllowed}
                aria-describedby="s-install-hint"
              >
                {t("update.install")}
              </button>
            {/if}
          </div>
          {#if update.phase === "ready"}
            <p class="hint" id="s-install-hint">
              {update.installAllowed ? t("update.installHint") : t("update.notAllowed")}
            </p>
          {/if}
          {#if installRequested && update.phase === "installing"}<p role="status">
              {t("update.requested")}
            </p>{/if}
          {#if updateError}<p class="error" role="alert">{updateError}</p>{/if}
        {/if}
      {/if}
      <label class="check">
        <input
          type="checkbox"
          bind:checked={form.autoUpdateCheck}
          aria-invalid={!!errors.autoUpdateCheck}
          aria-describedby="s-auto-update-hint"
        />
        <span>{t("settings.autoUpdateCheck")}</span>
      </label>
      <span class="hint" id="s-auto-update-hint">{t("settings.autoUpdateCheckHint")}</span>
    </fieldset>

    <div class="actions">
      {#if status === "saved"}<span role="status" class="saved">{t("common.saved")}</span>{/if}
      {#if dirty || weekPending}
        <button type="button" onclick={discard} disabled={status === "saving"}>{t("common.discard")}</button>
      {/if}
      <button
        type="submit"
        class="primary"
        disabled={!dirty || placeMissing || weekInvalid || status === "saving"}
      >
        {t("common.save")}
      </button>
    </div>
  </form>
{:else if !view.text}
  <p class="muted">{t("common.loading")}</p>
{/if}

<style>
  form {
    display: grid;
    gap: 16px;
    max-width: 720px;
  }
  fieldset {
    display: grid;
    gap: 14px;
    margin: 0;
    min-width: 0;
  }
  legend {
    font-weight: 700;
    padding: 0 4px;
  }
  .actions {
    position: sticky;
    bottom: var(--content-bottom, 0px);
    display: flex;
    gap: 12px;
    justify-content: flex-end;
    align-items: center;
    padding: 12px 0;
    background: linear-gradient(transparent, var(--bg) 30%);
  }
  .saved {
    color: var(--accent);
    font-weight: 600;
  }
  .hint {
    margin: 0;
    font-size: var(--text-small);
  }
  .brightness-now {
    display: flex;
    align-items: center;
    gap: 12px;
  }

  .brightness-now input {
    flex: 1;
    min-width: 0;
    /* A touch target of 44 px (spec web-admin, "Touch targets"); the track stays centred. */
    height: 44px;
    margin: 0;
  }

  .display-state {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
    justify-content: space-between;
    align-items: center;
    font-weight: 600;
  }
  .place {
    display: grid;
    gap: 4px;
  }
  .versions {
    display: grid;
    grid-template-columns: max-content 1fr;
    gap: 4px 16px;
    margin: 0;
  }
  .versions dd {
    margin: 0;
    font-weight: 600;
  }
  .phase {
    margin: 0;
    font-weight: 600;
  }
  .notes {
    display: grid;
    gap: 4px;
  }
  .notes-title {
    font-size: var(--text-small);
    font-weight: 600;
  }
  .notes-text {
    margin: 0;
    white-space: pre-line;
    overflow-wrap: anywhere;
  }
  .update-actions {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
  }
  .segmented {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
  .segmented label {
    display: flex;
    align-items: center;
    gap: 8px;
    min-height: 44px;
    padding: 0 14px;
    border: 1px solid var(--outline);
    border-radius: var(--radius-s);
    cursor: pointer;
  }
  .segmented label:has(input:checked) {
    border-color: var(--accent);
    font-weight: 600;
  }
  .sun-times {
    font-weight: 600;
  }
  .field-title {
    font-weight: 600;
    font-size: var(--text-label);
  }
</style>
