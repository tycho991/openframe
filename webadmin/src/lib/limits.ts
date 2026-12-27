/**
 * The frame's limits, as the interface checks and states them (spec web-admin, "Limits shared with the frame").
 * `limits.test.ts` binds these to `api/fixtures/limits.json`, which `:core` checks against its constants and the
 * contract; the fixture is not imported here, so that the bundle does not depend on a file outside `webadmin/`.
 */
export const LIMITS = {
  settingsName: 64,
  /** The allowed range of each number field of the settings, by the path of its error field. */
  settingsRanges: {
    intervalSeconds: [5, 86400],
    transitionDurationMs: [0, 5000],
    "clock.sizePercent": [50, 300],
    cacheBudgetMb: [100, 10000],
    "displaySchedule.wakeMinutes": [1, 120],
    "displaySchedule.dimLevel": [1, 100],
    "brightness.level": [1, 100],
    "displaySchedule.place.latitude": [-90, 90],
    "displaySchedule.place.longitude": [-180, 180],
  } as Record<string, readonly [number, number]>,
  /** On windows of a day of the display schedule. */
  windowsPerDay: 4,
  /** Characters of the frame's place name, region and country. */
  placeName: 200,
  /** The length of a place search, shortest and longest, in characters after trimming. */
  placeQuery: [2, 100] as const,
  sourceName: 64,
  sourceFolder: 1024,
  sourceRanges: {
    intervalMinutes: [5, 1440],
    originalsBudgetMb: [100, 50000],
  } as Record<string, readonly [number, number]>,
  maxSources: 8,
  /** In characters as the frame counts them, Unicode code points. */
  comment: 500,
  albumLevel: 64,
  albumPath: 255,
  deviceName: 64,
  pairingCode: 6,
  /** The largest video file an upload may send, in bytes (1 GiB). */
  maxVideoBytes: 1073741824,
} as const;
