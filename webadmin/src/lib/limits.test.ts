import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import fixture from "../../../api/fixtures/limits.json";
import { LIMITS } from "./limits";

type Entry = { min?: number; max?: number; minLength?: number; maxLength?: number; length?: number };
const limits = fixture as Record<string, Entry>;

// Spec web-admin: "Limits shared with the frame".
describe("limits", () => {
  it("are the frame's, as in api/fixtures/limits.json", () => {
    const range = (key: string) => [limits[key]!.min, limits[key]!.max];
    expect(LIMITS.settingsName).toBe(limits["settings.name"]!.maxLength);
    for (const [field, value] of Object.entries(LIMITS.settingsRanges))
      expect(value, field).toEqual(range(`settings.${field}`));
    expect(Object.keys(LIMITS.settingsRanges).length).toBe(
      Object.keys(limits).filter((k) => k.startsWith("settings.") && limits[k]!.min !== undefined).length,
    );
    expect(LIMITS.sourceName).toBe(limits["source.name"]!.maxLength);
    expect(LIMITS.sourceFolder).toBe(limits["source.folder"]!.maxLength);
    for (const [field, value] of Object.entries(LIMITS.sourceRanges))
      expect(value, field).toEqual(range(`source.${field}`));
    expect(LIMITS.maxSources).toBe(limits["sources.count"]!.max);
    expect(LIMITS.comment).toBe(limits["photo.comment"]!.maxLength);
    expect(LIMITS.albumLevel).toBe(limits["album.level"]!.maxLength);
    expect(LIMITS.albumPath).toBe(limits["album.path"]!.maxLength);
    expect(LIMITS.deviceName).toBe(limits["device.name"]!.maxLength);
    expect(LIMITS.pairingCode).toBe(limits["pairing.code"]!.length);
    for (const field of ["name", "region", "country"])
      expect(LIMITS.placeName, field).toBe(limits[`settings.displaySchedule.place.${field}`]!.maxLength);
    expect(LIMITS.placeQuery).toEqual([limits["places.query"]!.minLength, limits["places.query"]!.maxLength]);
    expect(LIMITS.maxVideoBytes).toBe(limits["media.videoBytes"]!.max);
    expect(LIMITS.windowsPerDay).toBe(limits["settings.displaySchedule.week.windows"]!.max);
  });

  it("no component writes a length limit of its own", () => {
    const dir = path.resolve(import.meta.dirname, "../components");
    for (const file of readdirSync(dir).filter((f) => f.endsWith(".svelte"))) {
      const source = readFileSync(path.join(dir, file), "utf8");
      expect(source, file).not.toMatch(/maxlength="\d+"/);
    }
  });
});
