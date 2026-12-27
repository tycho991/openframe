/** Whether [value] is an object with fields of its own, not a list. */
const isObject = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === "object" && !Array.isArray(value);

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);

/**
 * The form after a save (spec web-admin, "Input during a save"; design decision 3 of
 * `unlisted-folders-and-week-grid-fixes`): a field that still holds what was [sent] takes the frame's [answer], one
 * changed meanwhile keeps its value from [now]. Fields named in [whole] are compared as one value.
 */
export function keepInput<T>(sent: T, now: T, answer: T, whole: ReadonlySet<string> = new Set()): T {
  if (same(sent, now)) return answer;
  if (!isObject(sent) || !isObject(now) || !isObject(answer)) return now;
  const out: Record<string, unknown> = { ...answer };
  for (const key of Object.keys(now)) {
    if (!whole.has(key)) out[key] = keepInput(sent[key], now[key], answer[key], whole);
    else if (!same(sent[key], now[key])) out[key] = now[key];
  }
  return out as T;
}
