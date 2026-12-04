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
