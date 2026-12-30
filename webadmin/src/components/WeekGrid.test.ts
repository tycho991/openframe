import { render } from "svelte/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { i18n } from "../lib/i18n/i18n.svelte";
import type { DisplayWeek } from "../lib/week";
import WeekGrid from "./WeekGrid.svelte";

const workday = { windows: ["07:00-22:00"], dim: null };
const week: DisplayWeek = {
  monday: { windows: ["06:00-08:30", "17:00-23:00"], dim: "21:00" },
  tuesday: workday,
  wednesday: workday,
  thursday: workday,
  friday: workday,
  saturday: { windows: [], dim: null },
  sunday: { windows: ["08:00-23:00"], dim: null },
};

function grid(props: Partial<{ week: DisplayWeek; showDim: boolean; errors: Record<string, string> }> = {}) {
  i18n.lang = "en";
  return render(WeekGrid, {
    props: { week, showDim: true, active: true, timeZone: "Europe/Berlin", errors: {}, ...props },
  }).body;
}

/** Spec web-admin, "Week grid of the schedule" and "Today and the current time in the week grid". */
describe("Week grid", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    // Sunday 23:30 in UTC, already Monday 00:30 on a frame in Berlin.
    vi.setSystemTime(new Date("2026-12-27T23:30:00Z"));
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it("shows every window of a day as a block", () => {
    const body = grid();
    expect(body).toContain('aria-label="Monday, 06:00 to 08:30"');
    expect(body).toContain('aria-label="Monday, 17:00 to 23:00"');
    expect(body).toContain('aria-label="Sunday, 08:00 to 23:00"');
    expect(body.match(/class="block/g)).toHaveLength(7);
  });

  it("marks today and the time in the frame's time zone", () => {
    const body = grid();
    expect(body).toMatch(/aria-current="date"><abbr title="Monday"/);
    expect(body).toContain("Now on the frame: 00:30");
  });

  it("marks the dim time only while dimming at a fixed time", () => {
    expect(grid()).toContain('title="Dim from 21:00"');
    expect(grid({ showDim: false })).not.toContain("Dim from");
  });

  it("names the broken rule and the frame's answer at the day", () => {
    const body = grid({
      week: { ...week, tuesday: { windows: ["07:00-12:00", "11:00-14:00"], dim: null } },
      errors: { "displaySchedule.week.friday.dim": "Must lie in a window" },
    });
    expect(body).toContain("Tuesday: Blocks must not overlap.");
    expect(body).toContain("Friday: Must lie in a window");
  });

  it("asks for a block when the week is empty", () => {
    const empty = Object.fromEntries(
      Object.keys(week).map((day) => [day, { windows: [], dim: null }]),
    ) as unknown as DisplayWeek;
    expect(grid({ week: empty })).toContain("The week needs at least one block.");
  });
});
