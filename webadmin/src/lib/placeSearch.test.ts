import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { PlaceResult } from "./api/client";
import {
  moveActive,
  placeLabel,
  PlaceSearch,
  searchable,
  SEARCH_PAUSE_MS,
  type SearchState,
} from "./placeSearch";

const kassel: PlaceResult = {
  name: "Kassel",
  region: "Hesse",
  country: "Germany",
  countryCode: "DE",
  latitude: 51.3127,
  longitude: 9.4797,
};

/** A search whose answers the test releases by hand, in any order. */
function controlledSearch() {
  const calls: { q: string; signal: AbortSignal; resolve: (p: PlaceResult[]) => void }[] = [];
  const search = (q: string, signal: AbortSignal) =>
    new Promise<PlaceResult[]>((resolve) => calls.push({ q, signal, resolve }));
  return { calls, search };
}

describe("placeSearch", () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it("asks the frame only after a pause in typing", async () => {
    const { calls, search } = controlledSearch();
    const shown: SearchState[] = [];
    const s = new PlaceSearch(search, (state) => shown.push(state));
    s.input("ka");
    vi.advanceTimersByTime(SEARCH_PAUSE_MS - 1);
    s.input("kas");
    vi.advanceTimersByTime(SEARCH_PAUSE_MS - 1);
    s.input("kass");
    expect(calls).toHaveLength(0);
    vi.advanceTimersByTime(SEARCH_PAUSE_MS);
    expect(calls.map((c) => c.q)).toEqual(["kass"]);
    calls[0]!.resolve([kassel]);
    await vi.runAllTimersAsync();
    expect(shown.at(-1)).toEqual({ kind: "results", places: [kassel] });
  });

  it("aborts a stale request, so its late answer never replaces the newer list", async () => {
    const { calls, search } = controlledSearch();
    const shown: SearchState[] = [];
    const s = new PlaceSearch(search, (state) => shown.push(state));
    s.input("ne");
    vi.advanceTimersByTime(SEARCH_PAUSE_MS);
    s.input("neustadt");
    vi.advanceTimersByTime(SEARCH_PAUSE_MS);
    expect(calls[0]!.signal.aborted).toBe(true);
    calls[1]!.resolve([kassel]);
    await vi.runAllTimersAsync();
    calls[0]!.resolve([]);
    await vi.runAllTimersAsync();
    expect(shown.filter((x) => x.kind === "results")).toEqual([{ kind: "results", places: [kassel] }]);
  });

  it("does not ask with fewer than the frame's shortest query", () => {
    const { calls, search } = controlledSearch();
    const shown: SearchState[] = [];
    const s = new PlaceSearch(search, (state) => shown.push(state));
    s.input(" k ");
    vi.advanceTimersByTime(SEARCH_PAUSE_MS * 2);
    expect(calls).toHaveLength(0);
    expect(shown).toEqual([{ kind: "idle" }]);
    expect(searchable(" ka ")).toBe("ka");
    expect(searchable("k".repeat(101))).toBeNull();
    expect(searchable("😀😀")).toBe("😀😀");
  });

  it("moves the active option with the arrow keys and wraps around", () => {
    expect(moveActive(-1, 3, "ArrowDown")).toBe(0);
    expect(moveActive(0, 3, "ArrowDown")).toBe(1);
    expect(moveActive(2, 3, "ArrowDown")).toBe(0);
    expect(moveActive(-1, 3, "ArrowUp")).toBe(2);
    expect(moveActive(0, 3, "ArrowUp")).toBe(2);
    expect(moveActive(-1, 0, "ArrowDown")).toBe(-1);
  });

  it("names a place with its region and country, leaving out what is missing", () => {
    expect(placeLabel(kassel)).toBe("Kassel, Hesse, Germany");
    expect(placeLabel({ name: "Atoll", region: null, country: null })).toBe("Atoll");
  });
});
