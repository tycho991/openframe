import { SvelteMap } from "svelte/reactivity";
import type { Settings, SourceSettings } from "./api/client";

/** Input the user has not saved: what the form showed when the draft started ([base]) and what it shows now. */
export interface Draft<T> {
  base: T;
  form: T;
}

export interface CommentDraft {
  base: string;
  text: string;
}

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
const copy = <T>(value: T): T => structuredClone($state.snapshot(value) as T);

/**
 * Unsaved input of the settings form, of each source's settings and of each photo's comment (spec web-admin, "Drafts
 * until reload"; design decision 7 of `webadmin-robustness`). It lives in memory while the user moves around the
 * interface and goes with the page. A draft exists only while its form differs from its base.
 */
class Drafts {
  settings = $state.raw<Draft<Settings> | null>(null);
  readonly sources = new SvelteMap<string, Draft<SourceSettings>>();
  readonly comments = new SvelteMap<string, CommentDraft>();

  putSettings(base: Settings, form: Settings): void {
    this.settings = same(base, form) ? null : { base: copy(base), form: copy(form) };
  }

  putSource(id: string, base: SourceSettings, form: SourceSettings): void {
    if (same(base, form)) this.sources.delete(id);
    else this.sources.set(id, { base: copy(base), form: copy(form) });
  }

  putComment(photoId: string, base: string, text: string): void {
    if (base === text) this.comments.delete(photoId);
    else this.comments.set(photoId, { base, text });
  }

  /** Whether any draft exists, whatever view is shown. */
  get any(): boolean {
    return this.settings !== null || this.sources.size > 0 || this.comments.size > 0;
  }

  /** All drafts go, for example when the pairing is lost. */
  clear(): void {
    this.settings = null;
    this.sources.clear();
    this.comments.clear();
  }
}

export const drafts = new Drafts();
