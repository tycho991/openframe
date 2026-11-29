import { expect, test, type Page } from "@playwright/test";
import type { Client, PhotoPage } from "../src/lib/api/client";
import {
  albumTiles,
  apiAsBrowser,
  escapeRegExp,
  frameZoneLabel,
  openAlbum,
  pairInUi,
  photoDetail,
  reset,
  setFrameZone,
  usb,
  zoneLabel,
} from "./helpers";

// Spec web-admin: "Frame times in the interface". The frame runs in Asia/Tokyo, the browser in America/New_York
// (playwright.config.ts) unless a test says otherwise.

test.beforeEach(async () => {
  await reset();
});

/** Pairs, opens the album of `landscape.jpg` and its detail; returns the text after "Aufgenommen". */
async function captureTime(page: Page): Promise<string> {
  await openAlbum(page, "zone");
  await albumTiles(page, "zone").first().click();
  const taken = photoDetail(page)
    .locator("dt", { hasText: "Aufgenommen" })
    .locator("xpath=following-sibling::dd[1]");
  await expect(taken).toBeVisible();
  return (await taken.innerText()).trim();
}

async function pairWithPhoto(page: Page) {
  await usb("landscape.jpg", "zone/a.jpg");
  await pairInUi(page);
  // The test server reads the EXIF time without offset as UTC: 12:30 UTC is 21:30 in Tokyo.
  const photos = await apiAsBrowser<PhotoPage>(page, "/photos");
  expect(photos.items.map((p) => p.takenAt)).toEqual(["2024-07-14T12:30:00Z"]);
}

test("The capture time is shown in the frame's zone with its name", async ({ page }) => {
  await pairWithPhoto(page);
  const label = await frameZoneLabel(page);
  expect(await captureTime(page)).toMatch(new RegExp(`21:30 ${escapeRegExp(label)}$`));

  // The frame's zone changes: after a reload the web UI follows it.
  await setFrameZone("UTC");
  await page.reload();
  await expect(page.getByRole("navigation")).toBeVisible();
  expect(await captureTime(page)).toMatch(new RegExp(`12:30 ${escapeRegExp(await zoneLabel(page, "UTC"))}$`));
});

test.describe("with the browser in the frame's zone", () => {
  test.use({ timezoneId: "Asia/Tokyo" });

  test("The capture time is shown without a zone name", async ({ page }) => {
    await pairWithPhoto(page);
    expect(await captureTime(page)).toMatch(/21:30$/);
  });
});

test("The pairing time stays in the browser's zone, without the frame's zone name", async ({ page }) => {
  await pairInUi(page);
  const [own] = (await apiAsBrowser<{ clients: Client[] }>(page, "/clients")).clients.filter(
    (c) => c.current,
  );
  // As the device list formats it, in the browser's zone (America/New_York).
  const expected = await page.evaluate(
    (iso) => new Date(iso).toLocaleString("de", { dateStyle: "medium", timeStyle: "short" }),
    own.pairedAt,
  );
  await page.getByRole("link", { name: "Geräte" }).click();
  const item = page.getByRole("listitem").filter({ hasText: "Dieses Gerät" });
  await expect(item).toContainText(`Gekoppelt am ${expected}`);
  await expect(item).not.toContainText(await frameZoneLabel(page));
});
