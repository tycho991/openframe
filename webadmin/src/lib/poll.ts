import { ApiError } from "./api/client";

/** How long one attempt of a poll may take before it counts as failed and is aborted. */
export const POLL_TIMEOUT_MS = 10_000;

export interface Poll {
  /** Discards the running attempt and asks now; the interval starts again after it. */
  refresh(): void;
  /**
   * Asks now unless an attempt is running; a running attempt is left to finish, so that a slow answer is still applied
   * (spec web-admin, "Restart notice with a slow frame").
   */
  nudge(): void;
  /** Discards the answer of the running attempt, for a change the user just made; the next attempt comes at the interval. */
  invalidate(): void;
  /** The interval changed, for example with the update's phase: the waiting attempt is scheduled again with it. */
  reschedule(): void;
  stop(): void;
}

export interface PollOptions<T> {
  load: (signal: AbortSignal) => Promise<T>;
  /** Called only with an answer whose attempt was not invalidated, refreshed or stopped meanwhile. */
  apply: (value: T) => void;
  /** Called for a failed attempt of the current generation, also for one that timed out. */
  onError?: (e: unknown) => void;
  /** The pause after an attempt, read when the attempt ends, so that it may follow the state. */
  intervalMs: number | (() => number);
  timeoutMs?: number;
  /** Asks only while this is true, for example while paired. */
  enabled?: () => boolean;
}

/**
 * Asks the frame again and again (spec web-admin, "Polling while visible"): one attempt at a time, the next one the
 * interval after it ended, failed or not; none while the tab is hidden, and one at once when it becomes visible again;
 * an attempt that takes longer than the time limit is aborted and counts as failed. The first attempt starts in a
 * microtask, so that a poll created in an effect reads no state the effect would track.
 */
export function poll<T>(options: PollOptions<T>): Poll {
  const timeoutMs = options.timeoutMs ?? POLL_TIMEOUT_MS;
  let generation = 0;
  let stopped = false;
  let timer: ReturnType<typeof setTimeout> | undefined;
  let running: AbortController | null = null;

  const interval = () =>
    typeof options.intervalMs === "function" ? options.intervalMs() : options.intervalMs;
  const hidden = () => typeof document !== "undefined" && document.visibilityState === "hidden";

  function schedule(): void {
    clearTimeout(timer);
    if (!stopped) timer = setTimeout(() => void attempt(), interval());
  }

  function abortRunning(): void {
    running?.abort();
    running = null;
  }

  async function attempt(): Promise<void> {
    if (stopped || running) return;
    // While hidden nothing is sent; the return to the tab asks at once.
    if (hidden()) return;
    if (options.enabled && !options.enabled()) {
      schedule();
      return;
    }
    const gen = generation;
    const controller = new AbortController();
    running = controller;
    // A timer and abort() rather than AbortSignal.timeout(), which older phone browsers lack.
    const guard = setTimeout(() => controller.abort(), timeoutMs);
    const aborted = new Promise<never>((_, reject) =>
      controller.signal.addEventListener("abort", () =>
        reject(new ApiError(0, "network", "The frame did not answer in time")),
      ),
    );
    aborted.catch(() => {});
    try {
      const value = await Promise.race([options.load(controller.signal), aborted]);
      if (gen === generation && !stopped) options.apply(value);
    } catch (e) {
      if (gen === generation && !stopped) options.onError?.(e);
    } finally {
      clearTimeout(guard);
      // An attempt that was invalidated or refreshed is no longer the running one; its successor schedules.
      if (running === controller) {
        running = null;
        schedule();
      }
    }
  }

  function now(): void {
    clearTimeout(timer);
    queueMicrotask(() => void attempt());
  }

  const onVisibility = () => {
    if (!hidden() && !running) now();
  };
  if (typeof document !== "undefined") document.addEventListener("visibilitychange", onVisibility);
  now();

  return {
    refresh() {
      generation++;
      abortRunning();
      now();
    },
    nudge() {
      if (!running && !stopped) now();
    },
    invalidate() {
      generation++;
      if (running) {
        abortRunning();
        schedule();
      }
    },
    reschedule() {
      if (!running) schedule();
    },
    stop() {
      stopped = true;
      generation++;
      clearTimeout(timer);
      abortRunning();
      if (typeof document !== "undefined") document.removeEventListener("visibilitychange", onVisibility);
    },
  };
}

/**
 * Tickets for one-off loads (design decision 5 of `webadmin-robustness`): a load takes a ticket with [begin], a local
 * write calls [bump], and the load applies its answer only while [current] says its ticket is still the latest.
 */
export class Sequence {
  private latest = 0;

  begin(): number {
    return ++this.latest;
  }

  bump(): void {
    this.latest++;
  }

  current(ticket: number): boolean {
    return ticket === this.latest;
  }
}
