import { describe, expect, it } from "vitest";
import { formatFrameTime, formatSunTime } from "./frameTime";

const captured = "2024-07-14T12:30:00Z";
const long: Intl.DateTimeFormatOptions = { dateStyle: "long", timeStyle: "short" };
const display: Intl.DateTimeFormatOptions = { weekday: "short", hour: "2-digit", minute: "2-digit" };

/** The short name a browser gives a zone in German, so the test does not depend on the ICU version's naming. */
function zoneName(zone: string, at = captured): string {
  return (
    new Intl.DateTimeFormat("de", { timeZone: zone, timeZoneName: "short" })
      .formatToParts(new Date(at))
      .find((part) => part.type === "timeZoneName")?.value ?? ""
  );
}

describe("formatFrameTime", () => {
  it("shows the frame's wall time and its zone name when the browser is in another zone", () => {
    const text = formatFrameTime(captured, "Asia/Tokyo", "de", long, "America/New_York");
    expect(text).toContain("21:30");
    expect(text.endsWith(` ${zoneName("Asia/Tokyo")}`)).toBe(true);
  });

  it("shows no zone name when the browser is in the frame's zone", () => {
    const text = formatFrameTime(captured, "Asia/Tokyo", "de", long, "Asia/Tokyo");
    expect(text).toContain("21:30");
    expect(text).toBe(new Date(captured).toLocaleString("de", { ...long, timeZone: "Asia/Tokyo" }));
  });

  it("compares the canonical IDs, so Etc/UTC and UTC count as the same zone", () => {
    const text = formatFrameTime(captured, "Etc/UTC", "de", long, "UTC");
    expect(text).toBe(new Date(captured).toLocaleString("de", { ...long, timeZone: "UTC" }));
  });

  it("falls back to the browser's zone with its name when the browser does not know the frame's zone", () => {
    const text = formatFrameTime(captured, "GMT+01:00", "de", long, "Europe/Berlin");
    expect(text).toContain("14:30");
    expect(text.endsWith(` ${zoneName("Europe/Berlin")}`)).toBe(true);
  });

  it("formats as before, in the browser's zone and without a name, until the frame's zone is known", () => {
    const text = formatFrameTime(captured, null, "de", long, "America/New_York");
    expect(text).toBe(new Date(captured).toLocaleString("de", { ...long, timeZone: "America/New_York" }));
  });

  it("takes the options of the display text without a TypeError", () => {
    const midnight = "2026-05-01T15:00:00Z";
    const text = formatFrameTime(midnight, "Asia/Tokyo", "de", display, "America/New_York");
    expect(text).toContain("00:00");
    expect(text.endsWith(` ${zoneName("Asia/Tokyo", midnight)}`)).toBe(true);
  });

  // Spec web-admin › Frame times in the interface › Sun times from another zone.
  it("shows the sunset of a frame in Tokyo at 16:30 with the zone's name, seen from New York", () => {
    const sunset = "2026-12-21T07:30:00Z";
    const text = formatSunTime(sunset, "Asia/Tokyo", "de", "America/New_York");
    expect(text).toBe(`16:30 ${zoneName("Asia/Tokyo", sunset)}`);
    expect(formatSunTime(sunset, "Asia/Tokyo", "de", "Asia/Tokyo")).toBe("16:30");
    expect(formatSunTime(null, "Asia/Tokyo", "de", "America/New_York")).toBeNull();
  });
});
