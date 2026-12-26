import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { poll, Sequence } from "./poll";

/** A document whose visibility the test sets; `visibilitychange` fires on every change. */
class FakeDocument extends EventTarget {
  visibilityState: DocumentVisibilityState = "visible";

  show(state: DocumentVisibilityState) {
    this.visibilityState = state;
    this.dispatchEvent(new Event("visibilitychange"));
  }
}

let doc: FakeDocument;

beforeEach(() => {
  vi.useFakeTimers();
  doc = new FakeDocument();
  vi.stubGlobal("document", doc);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

/** A load whose answers the test sends; every call is counted. */
function heldLoad() {
  const calls: { signal: AbortSignal; resolve: (v: number) => void; reject: (e: unknown) => void }[] = [];
  const load = vi.fn(
    (signal: AbortSignal) =>
      new Promise<number>((resolve, reject) => {
        calls.push({ signal, resolve, reject });
      }),
  );
  return { load, calls };
}

// Spec web-admin: "Polling while visible".
describe("poll", () => {
  it("asks at once, then the interval after each attempt", async () => {
    const load = vi.fn(async () => 1);
    const apply = vi.fn();
    const p = poll({ load, apply, intervalMs: 5_000 });
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(1);
    expect(apply).toHaveBeenCalledWith(1);
    await vi.advanceTimersByTimeAsync(4_999);
    expect(load).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(load).toHaveBeenCalledTimes(2);
    p.stop();
    await vi.advanceTimersByTimeAsync(60_000);
    expect(load).toHaveBeenCalledTimes(2);
  });

  it("Hidden tab: no attempt while hidden, one at once on return", async () => {
    doc.visibilityState = "hidden";
    const load = vi.fn(async () => 1);
    const p = poll({ load, apply: () => {}, intervalMs: 3_000 });
    await vi.advanceTimersByTimeAsync(5 * 60_000);
    expect(load).not.toHaveBeenCalled();
    doc.show("visible");
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(1);
    // Hidden again after that: nothing more.
    doc.show("hidden");
    await vi.advanceTimersByTimeAsync(60_000);
    expect(load).toHaveBeenCalledTimes(1);
    p.stop();
  });

  it("Request that hangs: no overlap, aborted at the deadline, then the next attempt", async () => {
    const { load, calls } = heldLoad();
    const onError = vi.fn();
    const p = poll({ load, apply: () => {}, onError, intervalMs: 1_000, timeoutMs: 10_000 });
    await vi.advanceTimersByTimeAsync(9_999);
    expect(load).toHaveBeenCalledTimes(1);
    expect(calls[0]!.signal.aborted).toBe(false);
    // The return to the tab does not start a second one either.
    doc.show("visible");
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(calls[0]!.signal.aborted).toBe(true);
    expect(onError).toHaveBeenCalledOnce();
    await vi.advanceTimersByTimeAsync(1_000);
    expect(load).toHaveBeenCalledTimes(2);
    p.stop();
  });

  it("invalidate() drops the answer on its way, and the next attempt comes at the interval", async () => {
    const { load, calls } = heldLoad();
    const apply = vi.fn();
    const p = poll({ load, apply, intervalMs: 30_000 });
    await vi.advanceTimersByTimeAsync(0);
    p.invalidate();
    calls[0]!.resolve(1);
    await vi.advanceTimersByTimeAsync(0);
    expect(apply).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(29_999);
    expect(load).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(load).toHaveBeenCalledTimes(2);
    calls[1]!.resolve(2);
    await vi.advanceTimersByTimeAsync(0);
    expect(apply).toHaveBeenCalledExactlyOnceWith(2);
    p.stop();
  });

  it("refresh() asks at once and drops the answer of the attempt it replaced", async () => {
    const { load, calls } = heldLoad();
    const apply = vi.fn();
    const p = poll({ load, apply, intervalMs: 30_000 });
    await vi.advanceTimersByTimeAsync(0);
    p.refresh();
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(2);
    calls[0]!.resolve(1);
    calls[1]!.resolve(2);
    await vi.advanceTimersByTimeAsync(0);
    expect(apply).toHaveBeenCalledExactlyOnceWith(2);
    p.stop();
  });

  // Spec web-admin: "Restart notice with a slow frame".
  it("nudge() asks at once when idle and leaves a running attempt alone", async () => {
    const { load, calls } = heldLoad();
    const apply = vi.fn();
    const p = poll({ load, apply, intervalMs: 30_000 });
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(1);
    p.nudge();
    await vi.advanceTimersByTimeAsync(2_000);
    p.nudge();
    await vi.advanceTimersByTimeAsync(2_000);
    expect(load).toHaveBeenCalledTimes(1);
    expect(calls[0]!.signal.aborted).toBe(false);
    calls[0]!.resolve(1);
    await vi.advanceTimersByTimeAsync(0);
    expect(apply).toHaveBeenCalledExactlyOnceWith(1);
    p.nudge();
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(2);
    p.stop();
  });

  it("sends nothing while not enabled", async () => {
    let paired = false;
    const load = vi.fn(async () => 1);
    const p = poll({ load, apply: () => {}, intervalMs: 10_000, enabled: () => paired });
    await vi.advanceTimersByTimeAsync(60_000);
    expect(load).not.toHaveBeenCalled();
    paired = true;
    await vi.advanceTimersByTimeAsync(10_000);
    expect(load).toHaveBeenCalledTimes(1);
    p.stop();
  });

  it("the interval follows the function, read after each attempt", async () => {
    let phase = "ready";
    const load = vi.fn(async () => {
      phase = "downloading";
    });
    const p = poll({ load, apply: () => {}, intervalMs: () => (phase === "downloading" ? 2_000 : 30_000) });
    await vi.advanceTimersByTimeAsync(0);
    expect(load).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(2_000);
    expect(load).toHaveBeenCalledTimes(2);
    p.stop();
  });

  it("a failed attempt schedules the next one", async () => {
    const load = vi.fn().mockRejectedValueOnce(new TypeError("Failed to fetch")).mockResolvedValue(1);
    const apply = vi.fn();
    const onError = vi.fn();
    const p = poll({ load, apply, onError, intervalMs: 30_000 });
    await vi.advanceTimersByTimeAsync(0);
    expect(onError).toHaveBeenCalledOnce();
    await vi.advanceTimersByTimeAsync(30_000);
    expect(apply).toHaveBeenCalledWith(1);
    p.stop();
  });
});

describe("Sequence", () => {
  it("a ticket taken before bump() is not current", () => {
    const seq = new Sequence();
    const ticket = seq.begin();
    expect(seq.current(ticket)).toBe(true);
    seq.bump();
    expect(seq.current(ticket)).toBe(false);
    expect(seq.current(seq.begin())).toBe(true);
  });
});
