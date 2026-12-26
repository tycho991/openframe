import { afterEach, describe, expect, it, vi } from "vitest";
import { session, startStatePolling, unpaired } from "./session.svelte";

const state = {
  libraryVersion: 3,
  settingsVersion: 4,
  transitionFallback: false,
  safeMode: false,
  appVersion: __APP_VERSION__,
  timeZone: "Europe/Berlin",
};

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

// Spec web-admin: "Recovery after an outage", "Polling while visible".
describe("state poll", () => {
  it("raises the tick on a successful answer only", async () => {
    vi.useFakeTimers();
    const fetch = vi
      .fn()
      .mockRejectedValueOnce(new TypeError("Failed to fetch"))
      .mockResolvedValue(new Response(JSON.stringify(state), { status: 200 }));
    vi.stubGlobal("fetch", fetch);
    session.paired = true;
    const before = session.stateTick;
    const stop = startStatePolling();
    await vi.advanceTimersByTimeAsync(0);
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(session.stateTick).toBe(before);
    await vi.advanceTimersByTimeAsync(10_000);
    expect(fetch).toHaveBeenCalledTimes(2);
    expect(session.stateTick).toBe(before + 1);
    expect(session.libraryVersion).toBe(3);
    stop();
  });
});

// Spec web-admin: "Paired-as notice after the pairing is lost".
describe("unpaired", () => {
  it("drops the paired-as notice with the pairing", () => {
    session.paired = true;
    session.pairedAs = {
      id: "c1",
      name: "Phone",
      pairedAt: "",
      lastSeenAt: "",
      current: true,
      pairedVia: "qr",
      invitedBy: null,
    };
    unpaired();
    expect(session.paired).toBe(false);
    expect(session.pairedAs).toBeNull();
  });
});
