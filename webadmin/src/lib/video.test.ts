import { describe, expect, it } from "vitest";
import { presentationOf } from "./presentation";
import { formatDuration, videoObjectPosition } from "./video";

/** Spec web-admin, "Videos in the overview" and "Video in the detail view". */
describe("Length of a video", () => {
  it("shows minutes and seconds, with hours from one hour on", () => {
    expect(formatDuration(4_000)).toBe("0:04");
    expect(formatDuration(75_000)).toBe("1:15");
    expect(formatDuration(3_723_000)).toBe("1:02:03");
  });

  it("rounds to whole seconds and never shows 0:00", () => {
    expect(formatDuration(2_040)).toBe("0:02");
    expect(formatDuration(59_600)).toBe("1:00");
    expect(formatDuration(3_599_400)).toBe("59:59");
    expect(formatDuration(3_600_000)).toBe("1:00:00");
    expect(formatDuration(300)).toBe("0:01");
  });
});

describe("Part of a video in the detail view", () => {
  const screen = { width: 1920, height: 1200 };

  it("shows the whole video in the middle when nothing is cropped", () => {
    const video = { width: 1920, height: 1200 };
    expect(videoObjectPosition(presentationOf(video, screen, null, "fill"))).toBe("50% 50%");
  });

  it("follows the frame's part where the frame shows the video's whole width", () => {
    // 4:3 on 16:10 with "fill": the full width, cut at the top and bottom.
    const video = { width: 1440, height: 1080 };
    expect(videoObjectPosition(presentationOf(video, screen, null, "fill"))).toBe("50% 50%");
    expect(videoObjectPosition(presentationOf(video, screen, { x: 0.5, y: 0, zoom: 1 }, "fill"))).toBe(
      "50% 0%",
    );
    expect(videoObjectPosition(presentationOf(video, screen, { x: 0.5, y: 1, zoom: 1 }, "fill"))).toBe(
      "50% 100%",
    );
  });

  it("follows the frame's part where the frame shows the video's whole height", () => {
    // A 2.4:1 clip on 16:10 with "fill": the full height, cut left and right.
    const video = { width: 2400, height: 1000 };
    const presentation = presentationOf(video, screen, { x: 0.45, y: 0.5, zoom: 1 }, "fill");
    expect(presentation.height).toBe(1);
    expect(presentation.x).toBeGreaterThan(0);
    const [px, py] = videoObjectPosition(presentation)
      .split(" ")
      .map((v) => parseFloat(v));
    expect(py).toBe(50);
    // The part starts at presentation.x; object-position puts that start at the element's left edge.
    expect(px).toBeCloseTo((presentation.x / (1 - presentation.width)) * 100, 2);
  });

  it("shows a larger part around the frame's part when the section zooms in further", () => {
    // Spec video-playback, "Video with a section": zoom 1.5 of a 16:9 clip on 16:10 crops both directions.
    const video = { width: 1920, height: 1080 };
    for (const crop of [
      { x: 0.5, y: 0.3, zoom: 1.5 },
      { x: 0.52, y: 0.5, zoom: 1.5 },
      { x: 0.1, y: 0.9, zoom: 4 },
    ]) {
      const p = presentationOf(video, screen, crop, "fill");
      expect(p.width).toBeLessThan(1);
      expect(p.height).toBeLessThan(1);
      const [px = NaN, py = NaN] = videoObjectPosition(p)
        .split(" ")
        .map((v) => parseFloat(v) / 100);
      // What `cover` shows of the video, as shares of it, contains the frame's part.
      const largest = Math.max(p.width, p.height);
      const shown = { width: p.width / largest, height: p.height / largest };
      const left = px * (1 - shown.width);
      const top = py * (1 - shown.height);
      expect(left).toBeLessThanOrEqual(p.x + 1e-4);
      expect(left + shown.width).toBeGreaterThanOrEqual(p.x + p.width - 1e-4);
      expect(top).toBeLessThanOrEqual(p.y + 1e-4);
      expect(top + shown.height).toBeGreaterThanOrEqual(p.y + p.height - 1e-4);
    }
  });
});
