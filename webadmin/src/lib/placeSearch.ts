import type { PlaceResult } from "./api/client";
import { LIMITS } from "./limits";

/** The pause in typing before the frame is asked (design decision 8 of sun-dimming). */
export const SEARCH_PAUSE_MS = 250;

/** What the place field shows below itself. */
export type SearchState =
  { kind: "idle" } | { kind: "results"; places: PlaceResult[] } | { kind: "error"; error: unknown };

/** "Name, region, country", leaving out what the place does not have; equal names are told apart by the rest. */
export function placeLabel(place: { name: string; region: string | null; country: string | null }): string {
  return [place.name, place.region, place.country].filter((part) => part).join(", ");
}

/**
 * The query the frame accepts, trimmed, or `null` while it is too short or too long. Characters are counted as the
 * frame counts them, by code point.
 */
export function searchable(text: string): string | null {
  const q = text.trim();
  const length = [...q].length;
  const [min, max] = LIMITS.placeQuery;
  return length >= min && length <= max ? q : null;
}

/** The option the arrow keys move to: down from none is the first, up from none the last, and both wrap around. */
export function moveActive(active: number, count: number, key: "ArrowDown" | "ArrowUp"): number {
  if (count === 0) return -1;
  if (key === "ArrowDown") return active < 0 || active >= count - 1 ? 0 : active + 1;
  return active <= 0 ? count - 1 : active - 1;
}

/**
 * Asks the frame's place search after a pause in typing. Each new input cancels the waiting one and aborts the request
 * of the previous query, so a late answer can never replace the list of a newer one (spec web-admin, "Late answers").
 */
export class PlaceSearch {
  private timer: ReturnType<typeof setTimeout> | null = null;
  private controller: AbortController | null = null;

  constructor(
    private readonly search: (q: string, signal: AbortSignal) => Promise<PlaceResult[]>,
    private readonly show: (state: SearchState) => void,
    private readonly pauseMs: number = SEARCH_PAUSE_MS,
  ) {}

  input(text: string): void {
    this.cancel();
    const q = searchable(text);
    if (q === null) {
      this.show({ kind: "idle" });
      return;
    }
    this.timer = setTimeout(() => void this.run(q), this.pauseMs);
  }

  /** Stops what waits or runs, e.g. when a place was picked or the field is gone. */
  cancel(): void {
    if (this.timer !== null) clearTimeout(this.timer);
    this.timer = null;
    this.controller?.abort();
    this.controller = null;
  }

  private async run(q: string): Promise<void> {
    this.timer = null;
    const controller = new AbortController();
    this.controller = controller;
    try {
      const places = await this.search(q, controller.signal);
      if (!controller.signal.aborted) this.show({ kind: "results", places });
    } catch (error) {
      if (!controller.signal.aborted) this.show({ kind: "error", error });
    } finally {
      if (this.controller === controller) this.controller = null;
    }
  }
}
