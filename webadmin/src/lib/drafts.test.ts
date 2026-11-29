import { afterEach, describe, expect, it } from "vitest";
import type { Settings } from "./api/client";
import { drafts } from "./drafts.svelte";
import { unpaired } from "./session.svelte";
import { hasUnsavedInput } from "./update";

const settings = { intervalSeconds: 30, language: "de", name: "Frame" } as unknown as Settings;

afterEach(() => drafts.clear());

// Spec web-admin: "Drafts until reload".
describe("drafts", () => {
  it("a draft appears on a change and goes when edited back", () => {
    drafts.putSettings(settings, { ...settings, intervalSeconds: 60 });
    expect(drafts.settings?.form.intervalSeconds).toBe(60);
    expect(drafts.settings?.base.intervalSeconds).toBe(30);
    drafts.putSettings(settings, { ...settings });
    expect(drafts.settings).toBeNull();
    drafts.putComment("p1", "", "Beach");
    expect(drafts.comments.get("p1")?.text).toBe("Beach");
    drafts.putComment("p1", "", "");
    expect(drafts.comments.has("p1")).toBe(false);
  });

  it("counts as unsaved input with no view mounted", () => {
    expect(hasUnsavedInput()).toBe(false);
    drafts.putComment("p1", "old", "new");
    expect(hasUnsavedInput()).toBe(true);
  });

  it("all drafts go when the pairing is lost", () => {
    drafts.putSettings(settings, { ...settings, intervalSeconds: 60 });
    drafts.putComment("p1", "", "x");
    unpaired();
    expect(drafts.any).toBe(false);
    expect(hasUnsavedInput()).toBe(false);
  });
});
