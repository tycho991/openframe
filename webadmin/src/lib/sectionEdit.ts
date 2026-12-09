import type { Crop, PhotoPatch } from "./api/client";
import { rotationStep, turnCrop, type Rotation } from "./presentation";

/** What the section editor saves: the section, and the rotation when it changed (openspec change rotate-photos). */
export type SectionChange = Pick<PhotoPatch, "crop" | "rotation">;

/** The editor's unsaved state: the section (`null` for automatic) in the picture turned by [turn]. */
export interface SectionDraft {
  crop: Crop | null;
  turn: Rotation;
}

/** [draft] turned by a quarter: the section turns with the picture, so its focus point stays on the same spot. */
export function rotateDraft(draft: SectionDraft, clockwise: boolean): SectionDraft {
  const turn = rotationStep(draft.turn, clockwise);
  return { turn, crop: draft.crop && turnCrop(draft.crop, draft.turn, turn) };
}

/**
 * The patch of "Save": only the section while the rotation is the saved one, as before; rotation and section together
 * when it changed, so the frame takes the section as given instead of turning it again (design decision 5).
 */
export function sectionChange(saved: Rotation, draft: SectionDraft): SectionChange {
  return draft.turn === saved ? { crop: draft.crop } : { rotation: draft.turn, crop: draft.crop };
}
