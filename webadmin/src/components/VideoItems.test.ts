import { render } from "svelte/server";
import { afterEach, describe, expect, it } from "vitest";
import type { Info, Photo, Settings } from "../lib/api/client";
import { i18n } from "../lib/i18n/i18n.svelte";
import { session } from "../lib/session.svelte";
import PhotoDetail from "./PhotoDetail.svelte";
import UploadPanel from "./UploadPanel.svelte";
import VirtualGrid from "./VirtualGrid.svelte";

/** Spec web-admin, "Videos in the overview", "Video in the detail view" and "Upload in the interface". */
describe("Videos in the interface", () => {
  const clip: Photo = {
    id: "local-2",
    mediaType: "video",
    durationMs: 75_000,
    source: "local",
    path: "holiday/clip.mp4",
    album: "holiday",
    hidden: false,
    visible: true,
    quarantined: false,
    width: 1920,
    height: 1080,
    takenAt: "2024-06-01T10:15:30Z",
    fileSize: 20_000_000,
    version: 1,
    crop: null,
    rotation: 0,
    presentation: { x: 0.05, y: 0, width: 0.9, height: 1, zoom: 1 },
    urls: { thumb: "/t", display: "/d", full: "/f", video: "/v" },
    comment: null,
    location: null,
  };
  const photo: Photo = {
    ...clip,
    id: "local-1",
    mediaType: "photo",
    durationMs: null,
    path: "holiday/beach.jpg",
    urls: { ...clip.urls, video: null },
  };

  const detailProps = {
    settings: null,
    onclose: () => {},
    ontogglehidden: () => {},
    ondelete: () => {},
    onsavecrop: async () => {},
    onsavecomment: async () => clip,
    onretry: () => {},
  };

  afterEach(() => {
    session.info = null;
  });

  function grid(items: Photo[]): string {
    return render(VirtualGrid, {
      props: {
        items,
        hasMore: false,
        loaded: true,
        reserve: items.length,
        paused: false,
        top: 0,
        measured: 0,
        width: 600,
        scrollY: 0,
        viewport: 800,
        selecting: false,
        selected: new Set<string>(),
        onloadmore: () => {},
        ontoggle: () => {},
        onopen: () => {},
        onimageerror: () => {},
      },
    }).body;
  }

  it("Clip in the grid: the tile shows the thumbnail with a play symbol and 1:15", () => {
    i18n.lang = "en";
    const body = grid([clip]);
    expect(body).toContain('src="/t"');
    expect(body).toContain('class="video');
    expect(body).toContain("1:15");
    expect(body).toContain(">Video<");
  });

  it("a photo's tile has no play symbol and no length", () => {
    i18n.lang = "en";
    const body = grid([photo]);
    expect(body).not.toContain('class="video');
    expect(body).not.toContain(">Video<");
  });

  it("Open a clip: a muted video with controls, the display image as poster, and its length", () => {
    i18n.lang = "en";
    const { body } = render(PhotoDetail, { props: { ...detailProps, photo: clip } });
    expect(body).toMatch(/<video[^>]*\bsrc="\/v"/);
    expect(body).toMatch(/<video[^>]*\bposter="\/d"/);
    expect(body).toMatch(/<video[^>]*\bmuted\b/);
    expect(body).toMatch(/<video[^>]*\bcontrols\b/);
    expect(body).toMatch(/<video[^>]*\bplaysinline\b/);
    expect(body).toMatch(/<video[^>]*\bpreload="metadata"/);
    expect(body).not.toContain("<img");
    expect(body).toContain("Length");
    expect(body).toContain("1:15");
  });

  it("the clip stands in the frame's box like the display image, with the frame's part", () => {
    i18n.lang = "en";
    session.info = { screen: { width: 1920, height: 1200 } } as Info;
    const settings = { orientation: "landscape", fillMode: "fill" } as Settings;
    const { body } = render(PhotoDetail, { props: { ...detailProps, settings, photo: clip } });
    const video = body.match(/<video[^>]*>/)?.[0] ?? "";
    expect(video).toContain('class="shown');
    expect(video).toContain("object-position: 50% 50%");
    expect(video).toContain("width: 100%");
    expect(body).toMatch(/class="frame[^"]*"[^>]*aspect-ratio: 1920 \/ 1200/);
  });

  /** Spec web-admin, "Turned video in the detail view" › Open a turned clip (openspec change rotate-photos, decision 11). */
  it("A turned video plays turned with its own upright controls", () => {
    i18n.lang = "en";
    session.info = { screen: { width: 1920, height: 1200 } } as Info;
    const settings = { orientation: "landscape", fillMode: "fill" } as Settings;
    // 1920×1080 turned a quarter: 1080×1920 as shown; `fill` shows its whole width and the middle 0.3164 of its height.
    const turned: Photo = {
      ...clip,
      width: 1080,
      height: 1920,
      rotation: 90,
      presentation: { x: 0, y: 0.341797, width: 1, height: 0.316406, zoom: 1 },
    };
    const { body } = render(PhotoDetail, { props: { ...detailProps, settings, photo: turned } });
    const video = body.match(/<video[^>]*>/)?.[0] ?? "";
    expect(video).toContain('src="/v"');
    expect(video).toContain("transform: rotate(90deg)");
    expect(video).toContain('data-rotation="90"');
    expect(video).not.toMatch(/\bcontrols\b/);
    expect(video).not.toMatch(/\bposter=/);
    // The part turned back into the unturned video: the middle of its width, its whole height.
    expect(video).toContain("object-position: 50% 50%");
    expect(body).toMatch(/<img class="poster[^"]*" src="\/d"/);
    expect(body).toMatch(/<button[^>]*aria-label="Play"/);
    expect(body).toMatch(/<button[^>]*aria-label="Sound on"/);
  });

  it("a turned video without the frame's screen shows its turned display image", () => {
    i18n.lang = "en";
    const { body } = render(PhotoDetail, { props: { ...detailProps, photo: { ...clip, rotation: 180 } } });
    expect(body).not.toContain("<video");
    expect(body).toContain('src="/d"');
  });

  it("a photo keeps its image and has no length", () => {
    i18n.lang = "en";
    const { body } = render(PhotoDetail, { props: { ...detailProps, photo } });
    expect(body).not.toContain("<video");
    expect(body).toContain('src="/d"');
    expect(body).not.toContain("Length");
  });

  it("the upload accepts photos and videos", () => {
    i18n.lang = "en";
    const { body } = render(UploadPanel, {
      props: { albums: [], onclose: () => {}, onuploaded: () => {} },
    });
    const accept = body.match(/accept="([^"]*)"/)?.[1]?.split(",") ?? [];
    for (const type of [
      "image/jpeg",
      "image/heic",
      "video/mp4",
      "video/quicktime",
      "video/3gpp",
      "video/webm",
    ])
      expect(accept).toContain(type);
    for (const ext of [".mov", ".m4v", ".3gp"]) expect(accept).toContain(ext);
    expect(body).toContain("Upload photos and videos");
  });
});
