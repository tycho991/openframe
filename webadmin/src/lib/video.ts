import type { Presentation } from "./api/client";

/**
 * The length of a video as the overview and the detail view show it: minutes and seconds (`0:04`, `1:15`), with hours
 * from one hour on (`1:02:03`). Rounded to whole seconds; a clip shorter than half a second still shows `0:01`.
 */
export function formatDuration(ms: number): string {
  const total = Math.max(1, Math.round(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  const ss = String(seconds).padStart(2, "0");
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, "0")}:${ss}` : `${minutes}:${ss}`;
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

/**
 * The CSS `object-position` that shows the [presentation]'s part of a video in an element placed like the display
 * image (the shown area of `shownArea`), with `object-fit: cover`. The element keeps the browser's controls inside the
 * visible box. Where the frame shows the video's whole width or height (zoom up to 1) this is exactly the frame's
 * part; a section zoomed in beyond that shows the largest part `cover` allows, centred on the frame's part.
 */
export function videoObjectPosition(presentation: Presentation): string {
  const { x, y, width: w, height: h } = presentation;
  // The element has the part's aspect ratio, so `cover` shows these shares of the video.
  const largest = Math.max(w, h);
  const shownWidth = w / largest;
  const shownHeight = h / largest;
  const axis = (start: number, share: number, shown: number) =>
    shown < 1 - 1e-9 ? clamp((start + share / 2 - shown / 2) / (1 - shown), 0, 1) : 0.5;
  const px = axis(x, w, shownWidth) * 100;
  const py = axis(y, h, shownHeight) * 100;
  return `${Number(px.toFixed(3))}% ${Number(py.toFixed(3))}%`;
}
