/**
 * Formats a time that is a wall-clock time of the frame (a photo's capture time, the display's next switching time) in
 * the frame's time zone from the state.
 *
 * - Until the frame's zone is known (`frameZone` is `null`) the time is formatted in the browser's zone, as before.
 * - When the browser is in another zone, the zone's short name follows the time ("21:30 GMT+9").
 * - A zone the browser does not know (`RangeError`) falls back to the browser's zone, always with that zone's name, so a
 *   time never appears unlabelled in the wrong zone.
 *
 * Times of events (pairing, deletion, synchronisation, update checks) stay in the browser's zone and do not use this.
 */
export function formatFrameTime(
  iso: string,
  frameZone: string | null,
  lang: string,
  options: Intl.DateTimeFormatOptions,
  browserZone: string = new Intl.DateTimeFormat().resolvedOptions().timeZone,
): string {
  const date = new Date(iso);
  if (frameZone === null)
    return new Intl.DateTimeFormat(lang, { ...options, timeZone: browserZone }).format(date);
  let formatter: Intl.DateTimeFormat;
  try {
    formatter = new Intl.DateTimeFormat(lang, { ...options, timeZone: frameZone });
  } catch (error) {
    if (!(error instanceof RangeError)) throw error;
    const own = new Intl.DateTimeFormat(lang, { ...options, timeZone: browserZone }).format(date);
    return `${own} ${zoneName(date, browserZone, lang)}`;
  }
  const text = formatter.format(date);
  const frame = formatter.resolvedOptions().timeZone;
  const browser = new Intl.DateTimeFormat(lang, { timeZone: browserZone }).resolvedOptions().timeZone;
  return frame === browser ? text : `${text} ${zoneName(date, frame, lang)}`;
}

/** The zone's short name at that date, from a formatter of its own: `dateStyle` and `timeZoneName` do not combine. */
function zoneName(date: Date, zone: string, lang: string): string {
  return (
    new Intl.DateTimeFormat(lang, { timeZone: zone, timeZoneName: "short" })
      .formatToParts(date)
      .find((part) => part.type === "timeZoneName")?.value ?? zone
  );
}

/** The time options of the sun times and the next switching time's clock part. */
const CLOCK: Intl.DateTimeFormatOptions = { hour: "2-digit", minute: "2-digit" };

/**
 * Today's sunrise or sunset at the frame's place (spec web-admin, "Frame times in the interface"), in the frame's zone
 * like the schedule's times; `null` stays `null` for a day on which the sun does not rise or set.
 */
export function formatSunTime(
  iso: string | null,
  frameZone: string | null,
  lang: string,
  browserZone?: string,
): string | null {
  return iso === null ? null : formatFrameTime(iso, frameZone, lang, CLOCK, browserZone);
}
