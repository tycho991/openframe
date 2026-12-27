/**
 * The week of the display schedule as the week grid edits it (spec web-admin, "Week grid of the schedule", "Editing
 * blocks", "Copying a day", "Checking the week while editing"; design decision 8 of `weekly-display-schedule`). Pure
 * functions on the API's shape, so that the grid and its tests share them.
 */
import type { components } from "./api/schema";
import { LIMITS } from "./limits";

export type DisplayWeek = components["schemas"]["DisplayWeek"];
export type DisplayDay = components["schemas"]["DisplayDay"];

export const DAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"] as const;
export type DayKey = (typeof DAYS)[number];

export const DAY_MINUTES = 24 * 60;
/** Dragging and the arrow keys move by this many minutes. */
export const SNAP = 15;
/** A new block's length. */
export const NEW_BLOCK = 60;

export type Block = { start: number; end: number };

const TIME = /^([01]\d|2[0-3]):([0-5]\d)$/;
const WINDOW = /^(([01]\d|2[0-3]):[0-5]\d)-(([01]\d|2[0-3]):[0-5]\d|24:00)$/;

/** Minutes of the day of `HH:MM`; `24:00` only where [end] allows it. `null` if it is no such time. */
export function parseTime(value: string, end = false): number | null {
  if (end && value === "24:00") return DAY_MINUTES;
  const m = TIME.exec(value);
  return m ? Number(m[1]) * 60 + Number(m[2]) : null;
}

export function formatTime(minutes: number): string {
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}`;
}

/** A window `HH:MM-HH:MM` as minutes; `null` if it is not one within its day with the start before the end. */
export function parseWindow(window: string): Block | null {
  const m = WINDOW.exec(window);
  if (!m) return null;
  const start = parseTime(m[1]!)!;
  const end = parseTime(m[3]!, true)!;
  return start < end ? { start, end } : null;
}

export function formatWindow(block: Block): string {
  return `${formatTime(block.start)}-${formatTime(block.end)}`;
}

/** The blocks of a day in the order the day holds them; a window that does not parse is left out. */
export function blocks(day: DisplayDay): Block[] {
  return day.windows.map(parseWindow).filter((b): b is Block => b !== null);
}

const snapNearest = (minutes: number) => Math.round(minutes / SNAP) * SNAP;
const clamp = (v: number, min: number, max: number) => Math.min(max, Math.max(min, v));

function withBlock(day: DisplayDay, index: number, block: Block): DisplayDay {
  const windows = [...day.windows];
  windows[index] = formatWindow(block);
  return { ...day, windows };
}

/** The block moved by [delta] minutes, its start snapped to 15 minutes, its length kept, within the day. */
export function moveBlock(day: DisplayDay, index: number, origin: Block, delta: number): DisplayDay {
  const length = origin.end - origin.start;
  const start = clamp(snapNearest(origin.start + delta), 0, DAY_MINUTES - length);
  return withBlock(day, index, { start, end: start + length });
}

/** The block's start or end set to [minute], snapped to 15 minutes, at least 15 minutes long, within the day. */
export function resizeBlock(
  day: DisplayDay,
  index: number,
  origin: Block,
  edge: "start" | "end",
  minute: number,
): DisplayDay {
  const m = snapNearest(minute);
  const block =
    edge === "start"
      ? { start: clamp(m, 0, origin.end - SNAP), end: origin.end }
      : { start: origin.start, end: clamp(m, origin.start + SNAP, DAY_MINUTES) };
  return withBlock(day, index, block);
}

/** The day with the block at the exact times of the time fields; `null` if they do not give a block. */
export function setBlockTimes(day: DisplayDay, index: number, start: string, end: string): DisplayDay | null {
  const s = parseTime(start);
  const e = end === "00:00" ? DAY_MINUTES : parseTime(end, true);
  if (s === null || e === null || s >= e) return null;
  return withBlock(day, index, { start: s, end: e });
}

/**
 * A block of one hour: at [minute], snapped down to 15 minutes, for a double click; otherwise in the first free hour
 * from 08:00, then from 00:00, and at 12:00 if the day has no free hour. The new block is the last of the day.
 */
export function addBlock(day: DisplayDay, minute?: number): { day: DisplayDay; index: number } {
  let start: number;
  if (minute !== undefined) {
    start = clamp(Math.floor(minute / SNAP) * SNAP, 0, DAY_MINUTES - NEW_BLOCK);
  } else {
    const taken = blocks(day);
    const free = (s: number) => taken.every((b) => s + NEW_BLOCK <= b.start || s >= b.end);
    const from = (first: number) => {
      for (let s = first; s + NEW_BLOCK <= DAY_MINUTES; s += SNAP) if (free(s)) return s;
      return null;
    };
    start = from(8 * 60) ?? from(0) ?? 12 * 60;
  }
  const windows = [...day.windows, formatWindow({ start, end: start + NEW_BLOCK })];
  return { day: { ...day, windows }, index: windows.length - 1 };
}

/** The day without the block; without any block it has no dim time either, which could not lie in one. */
export function removeBlock(day: DisplayDay, index: number): DisplayDay {
  const windows = day.windows.filter((_, i) => i !== index);
  return { windows, dim: windows.length > 0 ? day.dim : null };
}

/** [from]'s blocks and dim time on each day of [to], replacing what they held. */
export function copyDay(week: DisplayWeek, from: DayKey, to: readonly DayKey[]): DisplayWeek {
  const next = { ...week };
  for (const day of to) next[day] = { windows: [...week[from].windows], dim: week[from].dim };
  return next;
}

/** A rule a day breaks, as the key of its message. */
export type DayProblem = "format" | "tooMany" | "overlap" | "dim";

/**
 * The rules of the display schedule (spec `display-schedule` › Rules of the week, Dim settings), as the frame checks
 * them: per day the problems found, and whether the week has no window at all.
 */
export function checkWeek(week: DisplayWeek): {
  days: Partial<Record<DayKey, DayProblem[]>>;
  empty: boolean;
} {
  const days: Partial<Record<DayKey, DayProblem[]>> = {};
  for (const key of DAYS) {
    const day = week[key];
    const problems: DayProblem[] = [];
    const parsed = day.windows.map(parseWindow);
    if (parsed.some((b) => b === null)) problems.push("format");
    if (day.windows.length > LIMITS.windowsPerDay) problems.push("tooMany");
    const sorted = parsed.filter((b): b is Block => b !== null).sort((a, b) => a.start - b.start);
    if (sorted.some((b, i) => i > 0 && b.start < sorted[i - 1]!.end)) problems.push("overlap");
    if (day.dim !== null) {
      const dim = parseTime(day.dim);
      if (dim === null || !sorted.some((b) => dim > b.start && dim < b.end)) problems.push("dim");
    }
    if (problems.length > 0) days[key] = problems;
  }
  return { days, empty: DAYS.every((d) => week[d].windows.length === 0) };
}

/** The weekday and the minute of the day of [date] in [zone]; the browser's zone if it is `null` or unknown. */
export function localNow(date: Date, zone: string | null): { day: DayKey; minute: number } {
  let parts: Intl.DateTimeFormatPart[];
  const options: Intl.DateTimeFormatOptions = {
    weekday: "long",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  };
  try {
    parts = new Intl.DateTimeFormat("en-US", { ...options, timeZone: zone ?? undefined }).formatToParts(date);
  } catch (error) {
    if (!(error instanceof RangeError)) throw error;
    parts = new Intl.DateTimeFormat("en-US", options).formatToParts(date);
  }
  const part = (type: string) => parts.find((p) => p.type === type)?.value ?? "0";
  const day = part("weekday").toLowerCase() as DayKey;
  return { day, minute: (Number(part("hour")) % 24) * 60 + Number(part("minute")) };
}

/** What a key does to the focused block (spec web-admin, "Editing blocks" › Keyboard); `null` for other keys. */
export function keyAction(
  key: string,
  shift: boolean,
): { kind: "move"; delta: number } | { kind: "end"; delta: number } | { kind: "delete" } | null {
  if (key === "Delete" || key === "Backspace") return { kind: "delete" };
  const delta = key === "ArrowRight" ? SNAP : key === "ArrowLeft" ? -SNAP : 0;
  if (delta === 0) return null;
  return shift ? { kind: "end", delta } : { kind: "move", delta };
}

/** The block after a key's move or change of its end, within the day. */
export function applyKey(
  day: DisplayDay,
  index: number,
  action: { kind: "move" | "end"; delta: number },
): DisplayDay {
  const block = parseWindow(day.windows[index] ?? "");
  if (!block) return day;
  return action.kind === "move"
    ? moveBlock(day, index, block, action.delta)
    : resizeBlock(day, index, block, "end", block.end + action.delta);
}
