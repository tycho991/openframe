import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { SourceLoginState } from "./api/client";
import { logins } from "./logins.svelte";
import { session, unpaired } from "./session.svelte";

const state = (over: Partial<SourceLoginState> = {}): SourceLoginState => ({
  state: "pending",
  user: null,
  sourceId: null,
  error: null,
  errorCode: null,
  ...over,
});
const started = { flowId: "flow-1", loginUrl: "https://cloud.example.org/login" };

// Spec web-admin: "Account login goes on".
describe("running logins", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    logins.clear();
    vi.useRealTimers();
  });

  it("keep the result until a component takes it", async () => {
    const ask = vi
      .fn()
      .mockResolvedValueOnce(state())
      .mockResolvedValue(state({ state: "done", sourceId: "s1" }));
    logins.startAccount(ask, started, "cloud.example.org");
    expect(logins.account).toMatchObject({ serverUrl: "cloud.example.org", end: null });
    await vi.advanceTimersByTimeAsync(10_000);
    expect(ask).toHaveBeenCalledTimes(2);
    expect(logins.account?.end).toEqual({ state: "done", sourceId: "s1" });
    logins.endAccount();
    expect(logins.account).toBeNull();
  });

  it("keep the change a confirmation is for, by source", async () => {
    const refused = { fields: ["folder"], patch: { folder: "/" } };
    const ask = vi.fn().mockRejectedValue(new Error("broken"));
    logins.startConfirmation("s1", ask, started, refused);
    logins.startConfirmation("s2", async () => state(), started, null);
    await vi.advanceTimersByTimeAsync(2000);
    expect(logins.confirmations.get("s1")).toMatchObject({ refused, end: { state: "error" } });
    expect(logins.confirmations.get("s2")?.end).toBeNull();
  });

  it("stop with the pairing", async () => {
    const ask = vi.fn().mockResolvedValue(state());
    logins.startAccount(ask, started, "");
    logins.startConfirmation("s1", ask, started, null);
    session.paired = true;
    unpaired();
    expect(logins.account).toBeNull();
    expect(logins.confirmations.size).toBe(0);
    await vi.advanceTimersByTimeAsync(10_000);
    expect(ask).not.toHaveBeenCalled();
  });
});
