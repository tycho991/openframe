import { describe, expect, it } from "vitest";
import {
  addBlock,
  applyKey,
  checkWeek,
  copyDay,
  keyAction,
  localNow,
  moveBlock,
  parseWindow,
  removeBlock,
  resizeBlock,
  setBlockTimes,
  type DisplayDay,
  type DisplayWeek,
} from "./week";

const day = (windows: string[], dim: string | null = null): DisplayDay => ({ windows, dim });
const empty = day([]);
const week = (days: Partial<DisplayWeek> = {}): DisplayWeek => ({
  monday: day(["07:00-22:00"]),
  tuesday: day(["07:00-22:00"]),
  wednesday: day(["07:00-22:00"]),
  thursday: day(["07:00-22:00"]),
  friday: day(["07:00-22:00"]),
  saturday: day(["08:00-23:00"]),
  sunday: day(["08:00-23:00"]),
  ...days,
});

describe("windows", () => {
  it("parse within the day, up to 24:00", () => {
    expect(parseWindow("06:30-07:15")).toEqual({ start: 390, end: 435 });
    expect(parseWindow("22:00-24:00")).toEqual({ start: 1320, end: 1440 });
    expect(parseWindow("22:00-01:00")).toBeNull();
    expect(parseWindow("24:00-24:00")).toBeNull();
    expect(parseWindow("7:00-08:00")).toBeNull();
  });
});

// Spec web-admin: "Editing blocks".
describe("Editing blocks", () => {
  it("Move", () => {
    const d = day(["06:00-08:00"]);
    expect(moveBlock(d, 0, { start: 360, end: 480 }, 37).windows).toEqual(["06:30-08:30"]);
  });

  it("Edge of the day", () => {
    const d = day(["22:00-23:30"]);
    expect(moveBlock(d, 0, { start: 1320, end: 1410 }, 120).windows).toEqual(["22:30-24:00"]);
    expect(moveBlock(d, 0, { start: 1320, end: 1410 }, -2000).windows).toEqual(["00:00-01:30"]);
  });

  it("Resize snaps and keeps a quarter hour", () => {
    const d = day(["06:00-08:00"]);
    expect(resizeBlock(d, 0, { start: 360, end: 480 }, "end", 548).windows).toEqual(["06:00-09:15"]);
    expect(resizeBlock(d, 0, { start: 360, end: 480 }, "start", 500).windows).toEqual(["07:45-08:00"]);
    expect(resizeBlock(d, 0, { start: 360, end: 480 }, "end", 2000).windows).toEqual(["06:00-24:00"]);
  });

  it("Exact time", () => {
    const d = day(["06:00-08:00", "17:00-22:00"]);
    expect(setBlockTimes(d, 0, "06:40", "08:00")?.windows).toEqual(["06:40-08:00", "17:00-22:00"]);
    expect(setBlockTimes(d, 1, "22:00", "00:00")?.windows).toEqual(["06:00-08:00", "22:00-24:00"]);
    expect(setBlockTimes(d, 0, "09:00", "08:00")).toBeNull();
    expect(setBlockTimes(d, 0, "", "08:00")).toBeNull();
  });

  it("New block", () => {
    const added = addBlock(empty, 13 * 60 + 20);
    expect(added.day.windows).toEqual(["13:15-14:15"]);
    expect(added.index).toBe(0);
  });

  it("New block by +", () => {
    expect(addBlock(empty).day.windows).toEqual(["08:00-09:00"]);
    expect(addBlock(day(["07:00-22:00"])).day.windows).toEqual(["07:00-22:00", "22:00-23:00"]);
    expect(addBlock(day(["00:00-24:00"])).day.windows).toEqual(["00:00-24:00", "12:00-13:00"]);
  });

  it("Delete", () => {
    expect(removeBlock(day(["06:00-08:00", "17:00-22:00"]), 0).windows).toEqual(["17:00-22:00"]);
  });

  // "Dim time of a day without blocks" › Day switched off.
  it("Delete of the last block takes the dim time with it", () => {
    expect(removeBlock(day(["08:00-23:00"], "21:00"), 0)).toEqual(day([]));
    expect(removeBlock(day(["06:00-08:00", "17:00-22:00"], "21:00"), 0).dim).toBe("21:00");
  });

  it("Keyboard", () => {
    const d = day(["06:00-08:00"]);
    expect(applyKey(d, 0, keyAction("ArrowRight", false) as { kind: "move"; delta: number }).windows).toEqual(
      ["06:15-08:15"],
    );
    expect(applyKey(d, 0, keyAction("ArrowLeft", true) as { kind: "end"; delta: number }).windows).toEqual([
      "06:00-07:45",
    ]);
    expect(keyAction("Delete", false)).toEqual({ kind: "delete" });
    expect(keyAction("a", false)).toBeNull();
  });
});

// Spec web-admin: "Copying a day".
describe("Copying a day", () => {
  it("Monday to the workdays", () => {
    const monday = day(["06:30-07:15", "16:00-22:30"], "21:30");
    const copied = copyDay(week({ monday }), "monday", ["tuesday", "wednesday", "thursday", "friday"]);
    for (const d of ["tuesday", "wednesday", "thursday", "friday"] as const)
      expect(copied[d]).toEqual(monday);
    expect(copied.saturday).toEqual(day(["08:00-23:00"]));
  });
});

// Spec web-admin: "Checking the week while editing"; the rules of spec display-schedule.
describe("Checking the week while editing", () => {
  it("Overlapping blocks", () => {
    expect(checkWeek(week({ monday: day(["06:00-08:00", "07:00-09:00"]) })).days).toEqual({
      monday: ["overlap"],
    });
  });

  it("Touching blocks", () => {
    expect(checkWeek(week({ monday: day(["06:00-08:00", "08:00-10:00"]) })).days).toEqual({});
  });

  it("Fifth block", () => {
    const thursday = day(["01:00-02:00", "03:00-04:00", "05:00-06:00", "07:00-08:00", "09:00-10:00"]);
    expect(checkWeek(week({ thursday })).days).toEqual({ thursday: ["tooMany"] });
  });

  it("Empty week", () => {
    const none = { monday: empty, tuesday: empty, wednesday: empty, thursday: empty, friday: empty };
    expect(checkWeek(week({ ...none, saturday: empty, sunday: empty })).empty).toBe(true);
    expect(checkWeek(week(none)).empty).toBe(false);
  });

  it("Dim time left outside", () => {
    expect(checkWeek(week({ wednesday: day(["07:00-20:00"], "21:00") })).days).toEqual({
      wednesday: ["dim"],
    });
    expect(checkWeek(week({ wednesday: day(["07:00-22:00"], "07:00") })).days).toEqual({
      wednesday: ["dim"],
    });
    expect(checkWeek(week({ tuesday: day(["06:30-07:15", "16:00-22:30"], "21:00") })).days).toEqual({});
    expect(checkWeek(week({ sunday: day([], "21:00") })).days).toEqual({ sunday: ["dim"] });
  });
});

// Spec web-admin: "Today and the current time in the week grid".
describe("today in the frame's zone", () => {
  it("Frame in another zone", () => {
    // Tuesday 01:00 in Tokyo is Monday 12:00 in New York.
    const date = new Date("2026-10-19T16:00:00Z");
    expect(localNow(date, "Asia/Tokyo")).toEqual({ day: "tuesday", minute: 60 });
    expect(localNow(date, "America/New_York")).toEqual({ day: "monday", minute: 12 * 60 });
  });

  it("midnight is minute 0", () => {
    expect(localNow(new Date("2026-10-18T22:00:00Z"), "Europe/Berlin")).toEqual({ day: "monday", minute: 0 });
  });
});
