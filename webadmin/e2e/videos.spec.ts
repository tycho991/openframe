import { expect, type Page } from "@playwright/test";
import path from "node:path";
import {
  albumTiles,
  apiAsBrowser,
  FIXTURES,
  openAlbum,
  pairInUi,
  photoDetail,
  reset,
  sampleVideos,
  test,
  VIDEOS,
} from "./helpers";

// Spec `web-admin`: Upload in the interface › Video the frame cannot play, Videos in the overview › Clip in the grid,
// Video in the detail view › Open a clip, Sound of videos in the interface › Switch on the sound.
// The test server's "device" plays every codec but HEVC, so `clip-hevc.mov` stands for a video the frame cannot play.

interface PhotoList {
  items: { path: string; mediaType: string; durationMs: number | null }[];
}

test.beforeEach(async () => {
  await reset();
});

/** The tile of the item [itemPath] in album [album] of the overview. */
const tileOf = (page: Page, album: string, itemPath: string) =>
  albumTiles(page, album).filter({ has: page.getByRole("img", { name: itemPath, exact: true }) });

test("Video the frame cannot play", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("button", { name: "Hochladen", exact: true }).click();
  await page
    .getByTestId("upload-input")
    .setInputFiles([
      path.join(FIXTURES, "landscape.jpg"),
      path.join(VIDEOS, "clip-720p.mp4"),
      path.join(VIDEOS, "clip-hevc.mov"),
    ]);
  await page.getByRole("button", { name: "Hochladen starten" }).click();
  await expect(page.getByText("2 hochgeladen, 1 fehlgeschlagen")).toBeVisible();
  const rows = page.getByRole("dialog").getByRole("listitem");
  await expect(rows.filter({ hasText: "clip-hevc.mov" }).getByRole("alert")).toHaveText(
    "Der Rahmen kann dieses Video nicht abspielen",
  );
  await expect(page.getByRole("dialog").getByRole("alert")).toHaveCount(1);
  await page.getByRole("button", { name: "Fertig" }).click();

  // The photo and the playable clip are in the library, the HEVC clip is not.
  const list = await apiAsBrowser<PhotoList>(page, "/photos?noalbum=true");
  expect(list.items.map((item) => [item.path, item.mediaType]).sort()).toEqual([
    ["clip-720p.mp4", "video"],
    ["landscape.jpg", "photo"],
  ]);
  await expect(albumTiles(page, "")).toHaveCount(2);
  await expect(tileOf(page, "", "clip-720p.mp4")).toContainText("0:02");
});

test("Clip in the grid", async ({ page }) => {
  await sampleVideos();
  await pairInUi(page);
  await openAlbum(page, "videos");
  await expect(albumTiles(page, "videos")).toHaveCount(2);
  for (const name of ["clip-720p.mp4", "clip-rotated.mp4"]) {
    const tile = tileOf(page, "videos", `videos/${name}`);
    // The play symbol's text for screen readers, then the length.
    await expect(tile).toHaveAccessibleName(`videos/${name} Video 0:02`);
    await expect(tile.locator(".video")).toBeVisible();
    await expect(tile.locator(".video")).toContainText("0:02");
  }
});

test("Open a clip", async ({ page }) => {
  await sampleVideos();
  await pairInUi(page);
  await openAlbum(page, "videos");
  await tileOf(page, "videos", "videos/clip-720p.mp4").click();
  const detail = photoDetail(page);
  const video = detail.locator("video");
  await expect(video).toHaveAccessibleName("videos/clip-720p.mp4");
  await expect(detail.getByText("0:02", { exact: true })).toBeVisible();
  // Muted with the browser's controls, without the token: the address carries the item's image signature.
  expect(await video.evaluate((v: HTMLVideoElement) => ({ muted: v.muted, controls: v.controls }))).toEqual({
    muted: true,
    controls: true,
  });
  await expect(video).toHaveAttribute("src", /\/video\?.*\bt=/);
  // The browser loads the clip's metadata from the frame: HAVE_METADATA or more, with the clip's size and length.
  await expect
    .poll(() => video.evaluate((v: HTMLVideoElement) => (v.error ? `error ${v.error.code}` : v.readyState)))
    .toBeGreaterThanOrEqual(1);
  expect(
    await video.evaluate((v: HTMLVideoElement) => ({
      width: v.videoWidth,
      height: v.videoHeight,
      seconds: Math.round(v.duration),
    })),
  ).toEqual({ width: 1280, height: 720, seconds: 2 });
});

test("Switch on the sound", async ({ page }) => {
  await pairInUi(page);
  expect((await apiAsBrowser<{ videoSound: boolean }>(page, "/settings")).videoSound).toBe(false);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const sound = page.getByRole("checkbox", { name: "Ton von Videos" });
  await expect(sound).not.toBeChecked();
  await expect(sound).toHaveAccessibleDescription(/Medienlautstärke von Android/);
  await sound.check();
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("status")).toHaveText("Gespeichert");
  expect((await apiAsBrowser<{ videoSound: boolean }>(page, "/settings")).videoSound).toBe(true);
  await page.reload();
  await expect(page.getByRole("checkbox", { name: "Ton von Videos" })).toBeChecked();
});
