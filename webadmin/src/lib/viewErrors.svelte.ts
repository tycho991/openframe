import { errorText } from "./i18n/errors";

/**
 * The one error line of a view (design decision 4 of `webadmin-robustness`). An action of the user shows its failure
 * until the next action; a load shows its failure only while no action error is on screen, clears only its own error
 * once it succeeds, and is kept to run again with [retryFailed] when the frame answers again (spec web-admin,
 * "Recovery after an outage").
 */
export class ViewErrors {
  text = $state<string | null>(null);
  /** `null` for an action of the user; otherwise the load the error came from. */
  private source: unknown = null;
  /** The loads that failed; not shown, so a plain map, not reactive state. */
  // eslint-disable-next-line svelte/prefer-svelte-reactivity
  private readonly failed = new Map<unknown, () => Promise<unknown>>();

  /** Shows [text]; for a load ([source] not `null`) only if no action error is on screen. */
  show(text: string, source: unknown = null): void {
    if (source !== null && this.text !== null && this.source === null) return;
    this.text = text;
    this.source = source;
  }

  clear(): void {
    this.text = null;
    this.source = null;
  }

  /** An action of the user: clears the error, and shows its own if it fails. */
  async guard(fn: () => Promise<unknown>): Promise<void> {
    try {
      this.clear();
      await fn();
    } catch (e) {
      this.show(errorText(e), null);
    }
  }

  /** A load for [source]: its failure is shown and kept for [retryFailed], its success clears only its own error. */
  async background(source: unknown, fn: () => Promise<unknown>): Promise<boolean> {
    try {
      await fn();
      this.failed.delete(source);
      if (this.text !== null && this.source === source) this.clear();
      return true;
    } catch (e) {
      this.failed.set(source, fn);
      this.show(errorText(e), source);
      return false;
    }
  }

  /** Whether a load of [source] failed and waits for [retryFailed]. */
  hasFailed(source: unknown): boolean {
    return this.failed.has(source);
  }

  /** Forgets a failed load that no longer matters, for example of a grid that was folded. */
  forget(source: unknown): void {
    this.failed.delete(source);
    if (this.source === source) this.clear();
  }

  /** Runs each failed load once more; those that succeed are forgotten. */
  async retryFailed(): Promise<void> {
    await Promise.all([...this.failed].map(([source, fn]) => this.background(source, fn)));
  }
}
