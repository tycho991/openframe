import { drafts } from "./drafts.svelte";
import type { UpdateState } from "./api/client";

/** How often the software section asks for the update state: often while something runs, as the display otherwise. */
export function updatePollMs(phase: UpdateState["phase"] | undefined): number {
  return phase === "checking" || phase === "downloading" || phase === "installing" ? 2_000 : 30_000;
}

const VERSION = /^\d+\.\d+\.\d+$/;

/**
 * What the interface does when the frame reports [reported] while it was built as [embedded] (spec web-admin, "Reload
 * after a frame update"): nothing unless both are versions and differ, or in Vite's dev mode; a notice while input is
 * unsaved, or when a reload for this version already happened and did not bring a matching interface.
 */
export function reloadAction(
  embedded: string,
  reported: string,
  options: { dev: boolean; unsaved: boolean; reloadedFor: string | null },
): "none" | "reload" | "notice" {
  if (options.dev || !VERSION.test(embedded) || !VERSION.test(reported) || embedded === reported)
    return "none";
  if (options.unsaved || options.reloadedFor === reported) return "notice";
  return "reload";
}

/** Whether a reload would lose input: any draft, also of a view that is not shown (spec web-admin, "Drafts until reload"). */
export function hasUnsavedInput(): boolean {
  return drafts.any;
}
