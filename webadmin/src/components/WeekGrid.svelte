<script lang="ts">
  /**
   * The week of the display schedule as a grid (spec web-admin, "Week grid of the schedule", "Editing blocks", "Copying
   * a day", "Checking the week while editing", "Today and the current time in the week grid"; design decision 8 of
   * `weekly-display-schedule`). It changes [week] like any other field of the settings form.
   */
  import { tick } from "svelte";
  import { formatFrameTime } from "../lib/frameTime";
  import { i18n, t } from "../lib/i18n/i18n.svelte";
  import { LIMITS } from "../lib/limits";
  import {
    DAY_MINUTES,
    DAYS,
    addBlock,
    applyKey,
    checkWeek,
    copyDay,
    formatTime,
    keyAction,
    localNow,
    moveBlock,
    parseTime,
    parseWindow,
    pressMode,
    removeBlock,
    resizeBlock,
    setBlockTimes,
    type Block,
    type DayKey,
    type DisplayWeek,
    type PressMode,
  } from "../lib/week";

  let {
    week = $bindable(),
    showDim,
    active,
    timeZone,
    errors = {},
    pending = $bindable(false),
    dimHintId,
  }: {
    week: DisplayWeek;
    showDim: boolean;
    active: boolean;
    timeZone: string | null;
    /** Field errors of the frame's last answer, by field path. */
    errors?: Record<string, string>;
    /** Set while a typed time gives no block, so that the form does not save another one than the fields show. */
    pending?: boolean;
    /** The element with the form's hint about dimming, which describes the dim field too. */
    dimHintId?: string;
  } = $props();

  /** The day names in the interface's language, from a Monday (2026-10-19) onwards. */
  const names = $derived(
    Object.fromEntries(
      DAYS.map((key, i) => {
        const date = new Date(Date.UTC(2026, 9, 19 + i, 12));
        const format = (weekday: "short" | "long") =>
          new Intl.DateTimeFormat(i18n.lang, { weekday, timeZone: "UTC" }).format(date);
        return [key, { short: format("short"), long: format("long") }];
      }),
    ) as Record<DayKey, { short: string; long: string }>,
  );

  // The current time, moved on a minute after each full minute and when the page is shown again.
  let now = $state(new Date());
  $effect(() => {
    let timer: ReturnType<typeof setTimeout>;
    // Reads only its own date: reading `now` here would make the effect depend on it and run again on each tick.
    const step = () => {
      const date = new Date();
      now = date;
      timer = setTimeout(step, 60_000 - (date.getTime() % 60_000) + 50);
    };
    step();
    const visible = () => {
      if (document.visibilityState === "visible") {
        clearTimeout(timer);
        step();
      }
    };
    document.addEventListener("visibilitychange", visible);
    return () => {
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", visible);
    };
  });
  const today = $derived(localNow(now, timeZone));
  const nowText = $derived(
    formatFrameTime(now.toISOString(), timeZone, i18n.lang, {
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    }),
  );

  const check = $derived(checkWeek(week, showDim));

  /** The messages of a day: the rules it breaks, then the frame's answer naming it. */
  function messages(key: DayKey): string[] {
    const own = (check.days[key] ?? []).map((p) => t(`week.problem.${p}`, { max: LIMITS.windowsPerDay }));
    const frame = [
      `displaySchedule.week.${key}.windows`,
      `displaySchedule.week.${key}.dim`,
      `displaySchedule.week.${key}`,
    ]
      .map((field) => errors[field])
      .filter((m): m is string => !!m);
    return [...own, ...frame];
  }

  const dayErrorId = (key: DayKey) => `w-error-${key}`;

  /** Whether the start and end fields of [key] show times that a message at the day is about. */
  const windowsInvalid = (key: DayKey) =>
    (check.days[key] ?? []).some((p) => p === "format" || p === "overlap") ||
    !!errors[`displaySchedule.week.${key}.windows`];

  const dimInvalid = (key: DayKey) =>
    (check.days[key] ?? []).includes("dim") || !!errors[`displaySchedule.week.${key}.dim`];

  let selected = $state<{ day: DayKey; index: number } | null>(null);
  const selectedBlock = $derived(
    selected ? parseWindow(week[selected.day].windows[selected.index] ?? "") : null,
  );
  let copyTo = $state<DayKey[]>([]);

  function select(day: DayKey, index: number) {
    if (selected?.day !== day) copyTo = [];
    selected = { day, index };
  }

  function setDay(day: DayKey, next: DisplayWeek[DayKey]) {
    week = { ...week, [day]: next };
  }

  /**
   * The start and end as typed while they give no block (design decision 7 of `unlisted-folders-and-week-grid-fixes`),
   * for the block whose window was [window]; any other change of the block or the selection makes it void.
   */
  let typed = $state<{ day: DayKey; index: number; window: string; start: string; end: string } | null>(null);
  const draft = $derived(
    typed &&
      selected?.day === typed.day &&
      selected.index === typed.index &&
      week[typed.day].windows[typed.index] === typed.window
      ? typed
      : null,
  );
  $effect(() => {
    pending = draft !== null;
  });
  $effect(() => () => (pending = false));

  /** Drops a typed time that gives no block, for "Discard changes". */
  export function dropTyped() {
    typed = null;
  }

  /** A time field changed: with the other one it gives a block, or both stay as typed with a message. */
  function typeTime(day: DayKey, index: number, block: Block, change: { start?: string; end?: string }) {
    const start = change.start ?? draft?.start ?? fieldTime(block.start);
    const end = change.end ?? draft?.end ?? fieldTime(block.end);
    const next = setBlockTimes(week[day], index, start, end);
    typed = next ? null : { day, index, window: week[day].windows[index]!, start, end };
    if (next) setDay(day, next);
  }

  const percent = (minutes: number) => `${(minutes / DAY_MINUTES) * 100}%`;

  // Dragging: the day and the block's place at the start, and where the pointer went down.
  let drag: {
    day: DayKey;
    index: number;
    before: DisplayWeek[DayKey];
    /** Whether the pointer was [DRAG_MIN] away once. */
    moved: boolean;
    origin: Block;
    x: number;
    width: number;
    mode: PressMode;
  } | null = null;
  /** Pixels to the side from which a press becomes a drag (spec web-admin, "Pressing and dragging a block"). */
  const DRAG_MIN = 4;

  /**
   * The block of [track] that a press belongs to, and what it does to it: the pressed one, or for a finger the nearest
   * one whose touch target it hits (spec web-admin, "Touching short blocks").
   */
  function pressedBlock(event: PointerEvent, day: DayKey, track: HTMLElement) {
    const row = track.getBoundingClientRect();
    const x = event.clientX - row.left;
    const touch = event.pointerType !== "mouse";
    const own = (event.target as Element).closest(".block");
    let best: { button: HTMLElement; index: number; mode: PressMode; distance: number } | null = null;
    for (const button of track.querySelectorAll<HTMLElement>(".block")) {
      if (own && button !== own) continue;
      const rect = button.getBoundingClientRect();
      const [left, right] = [rect.left - row.left, rect.right - row.left];
      const index = Number(button.dataset.index);
      const isSelected = selected?.day === day && selected.index === index;
      const how = { touch, selected: isSelected };
      // The grips of the selected block stick out of it a little; a press there is one on its end.
      const mode =
        pressMode(x, { left, right }, row.width, how) ??
        (own ? pressMode(Math.min(right, Math.max(left, x)), { left, right }, row.width, how) : null);
      const distance = Math.max(left - x, x - right, 0);
      if (mode && (!best || distance < best.distance)) best = { button, index, mode, distance };
    }
    return best && { ...best, width: row.width };
  }

  function pointerDown(event: PointerEvent, day: DayKey) {
    if (event.button !== 0) return;
    const pressed = pressedBlock(event, day, event.currentTarget as HTMLElement);
    const origin = pressed && parseWindow(week[day].windows[pressed.index] ?? "");
    if (!pressed || !origin) return;
    const { index, mode, width } = pressed;
    drag = { day, index, before: week[day], moved: false, origin, x: event.clientX, width, mode };
    select(day, index);
    // By the block, also for a press beside it: a double click on it is none on a free spot of the row.
    pressed.button.setPointerCapture(event.pointerId);
  }

  function pointerMove(event: PointerEvent) {
    if (!drag || drag.width === 0) return;
    if (Math.abs(event.clientX - drag.x) < DRAG_MIN) {
      // Back where it began: the times from before, which need not lie on a quarter hour.
      if (drag.moved) setDay(drag.day, drag.before);
      return;
    }
    drag.moved = true;
    const delta = ((event.clientX - drag.x) / drag.width) * DAY_MINUTES;
    const day = week[drag.day];
    setDay(
      drag.day,
      drag.mode === "move"
        ? moveBlock(day, drag.index, drag.origin, delta)
        : resizeBlock(day, drag.index, drag.origin, drag.mode, drag.origin[drag.mode] + delta),
    );
  }

  /** The browser ends the pointer capture by itself. */
  function pointerUp() {
    drag = null;
  }

  /** The browser took the pointer, for example to scroll the page: the drag did not happen. */
  function pointerCancel() {
    if (drag?.moved) setDay(drag.day, drag.before);
    drag = null;
  }

  function keyDown(event: KeyboardEvent, day: DayKey, index: number) {
    const action = keyAction(event);
    if (!action) return;
    event.preventDefault();
    if (action.kind === "delete") void remove(day, index);
    else setDay(day, applyKey(week[day], index, action));
  }

  function add(day: DayKey, minute?: number) {
    const added = addBlock(week[day], minute);
    setDay(day, added.day);
    select(day, added.index);
  }

  function addAt(event: MouseEvent, day: DayKey) {
    const track = event.currentTarget as HTMLElement;
    if (event.target !== track) return;
    const rect = track.getBoundingClientRect();
    add(day, ((event.clientX - rect.left) / rect.width) * DAY_MINUTES);
  }

  const addButtons: Partial<Record<DayKey, HTMLButtonElement>> = {};

  /** The focus goes to the day's "+": it would stay on the next block, or get lost with the panel's button. */
  async function remove(day: DayKey, index: number) {
    setDay(day, removeBlock(week[day], index));
    selected = null;
    await tick();
    addButtons[day]?.focus();
  }

  function copy() {
    if (!selected || copyTo.length === 0) return;
    week = copyDay(week, selected.day, copyTo);
    copyTo = [];
  }

  function blockLabel(day: DayKey, block: Block): string {
    const params = { day: names[day].long, start: formatTime(block.start), end: formatTime(block.end) };
    return t("week.block", params);
  }

  /** `24:00` cannot stand in a time field; there it is `00:00`, which the field reads back as the end of the day. */
  const fieldTime = (minutes: number) => formatTime(minutes % DAY_MINUTES);
</script>

<div class="week" class:inactive={!active}>
  <div class="head">
    <span class="now" aria-live="off">{t("week.now", { time: nowText })}</span>
    {#if !active}<span class="hint">{t("week.inactive")}</span>{/if}
  </div>
  <div class="grid" role="group" aria-label={t("settings.week")}>
    <div class="axis" aria-hidden="true">
      {#each [0, 6, 12, 18, 24] as hour (hour)}
        <span style:left={percent(hour * 60)}>{String(hour).padStart(2, "0")}</span>
      {/each}
    </div>
    {#each DAYS as key (key)}
      {@const isToday = today.day === key}
      {@const dayMessages = messages(key)}
      {@const dim = parseTime(week[key].dim ?? "")}
      <div class="row" class:today={isToday} class:invalid={dayMessages.length > 0}>
        <span class="label" aria-current={isToday ? "date" : undefined}>
          <abbr title={names[key].long}>{names[key].short}</abbr>
        </span>
        <!-- svelte-ignore a11y_no_static_element_interactions -->
        <div
          class="track"
          ondblclick={(e) => addAt(e, key)}
          onpointerdown={(e) => pointerDown(e, key)}
          onpointermove={pointerMove}
          onpointerup={pointerUp}
          onpointercancel={pointerCancel}
        >
          {#each week[key].windows as window, index (index)}
            {@const block = parseWindow(window)}
            {#if block}
              <button
                type="button"
                class="block"
                data-index={index}
                class:selected={selected?.day === key && selected.index === index}
                style:left={percent(block.start)}
                style:width={percent(block.end - block.start)}
                aria-label={blockLabel(key, block)}
                aria-pressed={selected?.day === key && selected.index === index}
                onfocus={() => select(key, index)}
                onkeydown={(e) => keyDown(e, key, index)}
              >
                {#if showDim && dim !== null && dim > block.start && dim < block.end}
                  <span
                    class="dim"
                    style:left={`${((dim - block.start) / (block.end - block.start)) * 100}%`}
                    title={t("week.dimMark", { time: formatTime(dim) })}
                  ></span>
                {/if}
              </button>
            {/if}
          {/each}
          <span class="line" class:strong={isToday} style:left={percent(today.minute)} aria-hidden="true"
          ></span>
        </div>
        <button
          type="button"
          class="add"
          bind:this={addButtons[key]}
          aria-label={t("week.add", { day: names[key].long })}
          onclick={() => add(key)}
        >
          +
        </button>
      </div>
      {#if dayMessages.length > 0}
        <p class="error day-error" id={dayErrorId(key)} role="alert">
          {names[key].long}: {dayMessages.join(" ")}
        </p>
      {/if}
    {/each}
  </div>
  {#if check.empty || errors["displaySchedule.week"]}
    <p class="error" role="alert">{t("week.empty")}</p>
  {/if}
  <p class="hint">{t("week.hint")}</p>

  {#if selected && selectedBlock}
    {@const day = selected.day}
    {@const index = selected.index}
    {@const timesInvalid = draft !== null || windowsInvalid(day)}
    {@const timesError = draft ? "w-times-error" : timesInvalid ? dayErrorId(day) : undefined}
    <div class="selected-panel">
      <span class="panel-title">{blockLabel(day, selectedBlock)}</span>
      <div class="fields">
        <div class="field">
          <label for="w-start">{t("week.start")}</label>
          <input
            id="w-start"
            type="time"
            value={draft?.start ?? fieldTime(selectedBlock.start)}
            aria-invalid={timesInvalid}
            aria-describedby={timesError}
            onchange={(e) => typeTime(day, index, selectedBlock, { start: e.currentTarget.value })}
          />
        </div>
        <div class="field">
          <label for="w-end">{t("week.end")}</label>
          <input
            id="w-end"
            type="time"
            value={draft?.end ?? fieldTime(selectedBlock.end)}
            aria-invalid={timesInvalid}
            aria-describedby={timesError}
            onchange={(e) => typeTime(day, index, selectedBlock, { end: e.currentTarget.value })}
          />
        </div>
        {#if showDim}
          <div class="field">
            <label for="w-dim">{t("week.dim", { day: names[day].long })}</label>
            <!-- Empty for no dimming: the frame stores `null`. -->
            <input
              id="w-dim"
              type="time"
              value={week[day].dim ?? ""}
              aria-invalid={dimInvalid(day)}
              aria-describedby={[dimInvalid(day) && dayErrorId(day), dimHintId].filter(Boolean).join(" ") ||
                undefined}
              onchange={(e) => setDay(day, { ...week[day], dim: e.currentTarget.value || null })}
            />
          </div>
        {/if}
      </div>
      {#if draft}<p class="error" id="w-times-error" role="alert">{t("week.problem.times")}</p>{/if}
      <button type="button" onclick={() => void remove(day, index)}>{t("week.delete")}</button>
      <fieldset class="copy">
        <legend>{t("week.copy", { day: names[day].long })}</legend>
        <div class="copy-days">
          {#each DAYS.filter((d) => d !== day) as target (target)}
            <label class="check">
              <input type="checkbox" value={target} bind:group={copyTo} />
              <span>{names[target].short}</span>
            </label>
          {/each}
        </div>
        <button type="button" onclick={copy} disabled={copyTo.length === 0}>{t("week.copyButton")}</button>
      </fieldset>
    </div>
  {:else}
    <p class="hint">{t("week.selectHint")}</p>
  {/if}
</div>

<style>
  .week {
    display: grid;
    gap: 8px;
    min-width: 0;
  }
  .head {
    display: flex;
    flex-wrap: wrap;
    gap: 8px 16px;
    align-items: baseline;
  }
  .now {
    font-weight: 600;
  }
  .grid {
    display: grid;
    gap: 4px;
  }
  .axis {
    position: relative;
    height: 18px;
    margin: 0 48px 0 44px;
    font-size: var(--text-small);
    color: var(--muted);
  }
  .axis span {
    position: absolute;
    transform: translateX(-50%);
  }
  .axis span:first-child {
    transform: none;
  }
  .axis span:last-child {
    transform: translateX(-100%);
  }
  .row {
    display: grid;
    grid-template-columns: 40px 1fr 44px;
    gap: 4px;
    align-items: center;
    border-radius: var(--radius-s);
  }
  .row.today {
    background: color-mix(in srgb, var(--accent) 14%, transparent);
  }
  .row.today .label {
    font-weight: 700;
  }
  .label abbr {
    text-decoration: none;
  }
  .track {
    position: relative;
    height: 44px;
    border: 1px solid var(--outline);
    border-radius: var(--radius-s);
    background: repeating-linear-gradient(
      to right,
      transparent 0,
      transparent calc(25% - 1px),
      var(--outline) calc(25% - 1px),
      var(--outline) 25%
    );
    min-width: 0;
    /* As for the blocks: a finger beside a short one drags it, a vertical swipe scrolls. */
    touch-action: pan-y;
  }
  .inactive .block {
    opacity: 0.55;
  }
  .block {
    position: absolute;
    top: 4px;
    bottom: 4px;
    min-width: 12px;
    padding: 0;
    border: 1px solid var(--accent);
    border-radius: 6px;
    background: color-mix(in srgb, var(--accent) 45%, transparent);
    cursor: grab;
    /* A vertical swipe scrolls the page; only sideways movement reaches the block. */
    touch-action: pan-y;
  }
  .block.selected {
    background: var(--accent);
    outline: 2px solid var(--text);
    outline-offset: 1px;
  }
  /* The ends that can be dragged. */
  .block.selected::before,
  .block.selected::after {
    content: "";
    position: absolute;
    top: 50%;
    left: -4px;
    width: 6px;
    height: 16px;
    transform: translateY(-50%);
    border-radius: 3px;
    background: var(--text);
  }
  .block.selected::after {
    right: -4px;
    left: auto;
  }
  .dim {
    position: absolute;
    top: 0;
    bottom: 0;
    width: 3px;
    transform: translateX(-50%);
    background: var(--text);
    pointer-events: none;
  }
  .line {
    position: absolute;
    top: -2px;
    bottom: -2px;
    width: 1px;
    background: var(--text);
    opacity: 0.35;
    pointer-events: none;
  }
  .line.strong {
    width: 2px;
    opacity: 1;
  }
  .add {
    width: 44px;
    height: 44px;
    padding: 0;
    font-size: 1.25rem;
  }
  .row.invalid .track {
    border-color: var(--danger);
  }
  .day-error {
    margin: 0 0 4px 44px;
  }
  .hint,
  .error {
    margin: 0;
    font-size: var(--text-small);
  }
  .selected-panel {
    display: grid;
    gap: 10px;
    justify-items: start;
  }
  .panel-title {
    font-weight: 600;
  }
  .fields {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(130px, 1fr));
    gap: 12px;
    width: 100%;
  }
  .copy {
    display: grid;
    gap: 8px;
    margin: 0;
    padding: 8px 12px;
    min-width: 0;
    border: 1px solid var(--outline);
    border-radius: var(--radius-s);
  }
  .copy-days {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 12px;
  }
</style>
