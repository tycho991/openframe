import { describe, expect, it, vi } from "vitest";
import { ApiError } from "./api/client";
import { i18n } from "./i18n/i18n.svelte";
import { ViewErrors } from "./viewErrors.svelte";

const offline = new ApiError(0, "network", "x");

// Spec web-admin: "Recovery after an outage".
describe("ViewErrors", () => {
  it("a failed load does not replace an action error, and the action error stays after loads succeed", async () => {
    i18n.lang = "en";
    const errors = new ViewErrors();
    await errors.guard(async () => {
      throw new ApiError(500, "internal", "boom");
    });
    const action = errors.text;
    expect(action).not.toBeNull();
    await errors.background("list", async () => {
      throw offline;
    });
    expect(errors.text).toBe(action);
    await errors.background("list", async () => {});
    expect(errors.text).toBe(action);
  });

  it("a successful load clears only its own error", async () => {
    const errors = new ViewErrors();
    await errors.background("albums", async () => {
      throw offline;
    });
    expect(errors.text).not.toBeNull();
    await errors.background("settings", async () => {});
    expect(errors.text).not.toBeNull();
    await errors.background("albums", async () => {});
    expect(errors.text).toBeNull();
  });

  it("retryFailed() runs each failed load once and forgets those that succeed", async () => {
    const errors = new ViewErrors();
    const albums = vi.fn().mockRejectedValueOnce(offline).mockResolvedValue(undefined);
    const trash = vi.fn().mockRejectedValue(offline);
    await errors.background("albums", albums);
    await errors.background("trash", trash);
    await errors.retryFailed();
    expect(albums).toHaveBeenCalledTimes(2);
    expect(trash).toHaveBeenCalledTimes(2);
    expect(errors.hasFailed("albums")).toBe(false);
    expect(errors.hasFailed("trash")).toBe(true);
    await errors.retryFailed();
    expect(albums).toHaveBeenCalledTimes(2);
    expect(trash).toHaveBeenCalledTimes(3);
  });
});
