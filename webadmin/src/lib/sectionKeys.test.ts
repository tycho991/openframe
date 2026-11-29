import { describe, expect, it } from "vitest";
import { sectionKey, sharpZoom, zoomRange, zoomStep } from "./presentation";

// Spec web-admin: "Choose a section" › Move with the keyboard, "Zoom buttons stop at the sharp limit" › Stop with the
// plus key.
describe("section editor keys", () => {
  it("arrow keys move like a drag of 2 % of the viewport, 10 % with Shift", () => {
    expect(sectionKey("ArrowUp", false, 500)).toEqual({ dx: 0, dy: -10, factor: 1, stopAtSharp: false });
    expect(sectionKey("ArrowDown", false, 500)).toEqual({ dx: 0, dy: 10, factor: 1, stopAtSharp: false });
    expect(sectionKey("ArrowLeft", true, 500)).toEqual({ dx: -50, dy: 0, factor: 1, stopAtSharp: false });
    expect(sectionKey("ArrowRight", false, 500)?.dx).toBe(10);
    expect(sectionKey("a", false, 500)).toBeNull();
  });

  it("+ from zoom 1.8 on 4000×3000 at 1920×1200 stops at about 2.08, like the button", () => {
    const photo = { width: 4000, height: 3000 };
    const screen = { width: 1920, height: 1200 };
    const plus = sectionKey("+", false, 500)!;
    expect(sectionKey("=", false, 500)).toEqual(plus);
    const zoom = zoomStep(
      1.8,
      plus.factor,
      zoomRange(photo, screen),
      sharpZoom(photo, screen),
      plus.stopAtSharp,
    );
    expect(zoom).toBeCloseTo(2.083, 2);
    const minus = sectionKey("-", false, 500)!;
    expect(minus.factor).toBeCloseTo(1 / plus.factor);
  });
});
