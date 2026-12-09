import { describe, expect, it } from "vitest";
import { rotateDraft, sectionChange } from "./sectionEdit";

/** Spec web-admin, "Rotate in the section editor" (openspec change rotate-photos, decision 10). */
describe("Turning in the section editor", () => {
  it("turns the section with the picture: a face near the top comes to the right", () => {
    const turned = rotateDraft({ turn: 0, crop: { x: 0.5, y: 0.2, zoom: 1.5 } }, true);
    expect(turned.turn).toBe(90);
    expect(turned.crop!.x).toBeCloseTo(0.8, 12);
    expect(turned.crop!.y).toBeCloseTo(0.5, 12);
    expect(turned.crop!.zoom).toBe(1.5);
    const back = rotateDraft(turned, false);
    expect(back.turn).toBe(0);
    expect(back.crop!.x).toBeCloseTo(0.5, 12);
    expect(back.crop!.y).toBeCloseTo(0.2, 12);
  });

  it("keeps automatic as automatic and wraps around", () => {
    expect(rotateDraft({ turn: 270, crop: null }, true)).toEqual({ turn: 0, crop: null });
    expect(rotateDraft({ turn: 0, crop: null }, false)).toEqual({ turn: 270, crop: null });
  });

  it("saves rotation and section together after turning", () => {
    expect(sectionChange(0, { turn: 90, crop: { x: 0.8, y: 0.5, zoom: 1.5 } })).toEqual({
      rotation: 90,
      crop: { x: 0.8, y: 0.5, zoom: 1.5 },
    });
  });

  it("keeps the rotation when automatic is chosen after turning", () => {
    expect(sectionChange(0, { turn: 90, crop: null })).toEqual({ rotation: 90, crop: null });
  });

  it("sends only the section when the rotation did not change", () => {
    expect(sectionChange(180, { turn: 180, crop: { x: 0.1, y: 0.2, zoom: 1 } })).toEqual({
      crop: { x: 0.1, y: 0.2, zoom: 1 },
    });
    // Turned four times: back at the saved rotation, so nothing about the rotation is sent.
    let draft = { turn: 180 as const, crop: null } as Parameters<typeof rotateDraft>[0];
    for (let i = 0; i < 4; i++) draft = rotateDraft(draft, true);
    expect(sectionChange(180, draft)).toEqual({ crop: null });
  });
});
