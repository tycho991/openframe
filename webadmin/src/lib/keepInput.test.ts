import { describe, expect, it } from "vitest";
import { keepInput } from "./keepInput";

// Spec web-admin: "Input during a save".
describe("Input during a save", () => {
  const sent = { name: "Frame", interval: 30, clock: { enabled: true, size: 2 }, place: null as unknown };

  it("takes the answer when nothing was typed meanwhile", () => {
    const answer = { ...sent, name: "Frame (trimmed)" };
    expect(keepInput(sent, structuredClone(sent), answer)).toEqual(answer);
  });

  it("keeps the fields typed meanwhile and takes the others", () => {
    const now = { ...sent, name: "Hall", clock: { enabled: true, size: 3 } };
    const answer = { ...sent, interval: 60, clock: { enabled: false, size: 2 } };
    expect(keepInput(sent, now, answer)).toEqual({
      name: "Hall",
      interval: 60,
      clock: { enabled: false, size: 3 },
      place: null,
    });
  });

  it("keeps a value that was or became null", () => {
    const place = { name: "Kassel", latitude: 51.3 };
    expect(keepInput(sent, { ...sent, place }, sent).place).toEqual(place);
    expect(keepInput({ ...sent, place }, { ...sent, place: null }, { ...sent, place }).place).toBeNull();
  });

  it("does not mix the fields of what the frame takes as a whole", () => {
    const day = (windows: string[], dim: string | null) => ({ monday: { windows, dim } });
    const merged = keepInput(
      day(["07:00-22:00"], null),
      day(["08:00-22:00"], null),
      day(["07:00-22:00"], "21:00"),
      new Set(["monday"]),
    );
    expect(merged).toEqual(day(["08:00-22:00"], null));
  });
});
