import { expect, type Page, type Route } from "@playwright/test";
import fs from "node:fs/promises";
import path from "node:path";
import type { Client, Photo, PhotoPage } from "../src/lib/api/client";
import {
  albumSwitch,
  albumTiles,
  apiAsBrowser,
  FIXTURES,
  frameBrightness,
  inPhotoFolder,
  nextcloudShare,
  openAlbum,
  pairInUi,
  pairOtherDevice,
  photoDetail,
  reset,
  test,
  usb,
} from "./helpers";

// Spec web-admin: "Polling while visible", "Recovery after an outage", "Unreachable frame in the interface language",
// "Late answers", "Drafts until reload", "Discard a draft", "Accepted invitation", "Selection across filter and sort",
// "Limits shared with the frame", "Keyboard operation", "Choose a section", "Upload in the interface", "Edit
// settings", "Language".

test.beforeEach(async () => {
  await reset();
});

const UNREACHABLE = "Der Rahmen ist nicht erreichbar.";

const nav = (page: Page, name: "Fotos" | "Quellen" | "Einstellungen" | "Geräte") =>
  page.getByRole("link", { name }).click();

/** Lets every request to the API fail as if the frame were gone, until [restore] is called. */
async function frameGone(page: Page): Promise<() => Promise<void>> {
  const handler = (route: Route) => route.abort("connectionrefused");
  await page.route("**/api/v1/**", handler);
  return () => page.unroute("**/api/v1/**", handler);
}

/** Lets the polls of the page ask at once, as when the tab becomes visible again. */
const askNow = (page: Page) => page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));

/**
 * Holds the next GET of [pattern]: its answer is read from the frame at once, so it is the state before what the test
 * does next, and reaches the page only when the returned function is called.
 */
async function holdNextGet(
  page: Page,
  pattern: string,
): Promise<{ held: Promise<void>; release: () => void }> {
  let release!: () => void;
  let arrived!: () => void;
  const held = new Promise<void>((resolve) => (arrived = resolve));
  let taken = false;
  await page.route(pattern, async (route) => {
    if (taken || route.request().method() !== "GET") return route.fallback();
    taken = true;
    const response = await route.fetch();
    arrived();
    await new Promise<void>((resolve) => (release = resolve));
    await route.fulfill({ response });
  });
  return { held, release: () => release() };
}

test.describe("an unreachable frame", () => {
  test("Frame restarts while the settings are open: the form appears and no error stays", async ({
    page,
  }) => {
    await pairInUi(page);
    const restore = await frameGone(page);
    await nav(page, "Einstellungen");
    await expect(page.getByRole("alert")).toContainText(UNREACHABLE);
    await restore();
    await expect(page.getByLabel("Wechsel alle (Sekunden)")).toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole("alert")).toHaveCount(0);
  });

  test("Photo overview after a restart: albums, skipped files and trash load again", async ({ page }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await usb("broken.jpg", "kaputt.jpg");
    await pairInUi(page);
    await nav(page, "Einstellungen");
    await expect(page.getByLabel("Wechsel alle (Sekunden)")).toBeVisible();
    const restore = await frameGone(page);
    await nav(page, "Fotos");
    await expect(page.getByRole("alert")).toContainText(UNREACHABLE);
    await restore();
    await expect(page.getByRole("button", { name: /^urlaub/ })).toBeVisible({ timeout: 30_000 });
    await expect(page.getByText("1 Datei im Fotoordner")).toBeVisible();
    await expect(page.getByRole("alert")).toHaveCount(0);
  });

  test("Network gone: saving says so in German, without the browser's text", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    await page.getByLabel("Wechsel alle (Sekunden)").fill("45");
    await frameGone(page);
    await page.getByRole("button", { name: "Speichern" }).click();
    await expect(page.getByRole("alert")).toContainText(UNREACHABLE);
    await expect(page.getByText(/Failed to fetch|NetworkError|Load failed/)).toHaveCount(0);
  });

  test("Action error stays when the next load of the list succeeds", async ({ page, baseURL }) => {
    await pairOtherDevice(baseURL!, "Zweites Handy");
    await pairInUi(page);
    await nav(page, "Geräte");
    await page.route("**/api/v1/clients/*", (route) =>
      route.request().method() === "DELETE"
        ? route.fulfill({
            status: 500,
            contentType: "application/json",
            body: JSON.stringify({ error: { code: "internal", message: "boom" } }),
          })
        : route.fallback(),
    );
    const second = page.getByRole("listitem").filter({ hasText: "Zweites Handy" });
    await second.getByRole("button", { name: "Kopplung aufheben" }).click();
    await page.getByRole("dialog").getByRole("button", { name: "Kopplung aufheben" }).click();
    const alert = page.getByRole("alert");
    await expect(alert).toBeVisible();
    const text = await alert.innerText();
    // The device list polls every 5 s; two of its loads succeed meanwhile.
    const loaded = page.waitForResponse((r) => r.url().endsWith("/api/v1/clients") && r.ok());
    await loaded;
    await page.waitForResponse((r) => r.url().endsWith("/api/v1/clients") && r.ok());
    await expect(alert).toHaveText(text);
  });

  test("Hidden tab: the sources section sends no request while hidden, and one at once on return", async ({
    page,
  }) => {
    await pairInUi(page);
    await nav(page, "Quellen");
    await page.waitForResponse((r) => r.url().endsWith("/api/v1/sources"));
    let count = 0;
    page.on("request", (r) => {
      if (r.url().endsWith("/api/v1/sources")) count++;
    });
    const show = (state: "hidden" | "visible") =>
      page.evaluate((state) => {
        Object.defineProperty(document, "visibilityState", { value: state, configurable: true });
        document.dispatchEvent(new Event("visibilitychange"));
      }, state);
    await show("hidden");
    await page.waitForTimeout(8_000);
    expect(count).toBe(0);
    const asked = page.waitForRequest((r) => r.url().endsWith("/api/v1/sources"), { timeout: 1_000 });
    await show("visible");
    await asked;
  });

  test("Opening the overview loads album list, skipped files and trash once each", async ({ page }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await pairInUi(page);
    await nav(page, "Einstellungen");
    await expect(page.getByLabel("Wechsel alle (Sekunden)")).toBeVisible();
    const counts = { albums: 0, skipped: 0, trash: 0 };
    page.on("request", (r) => {
      const url = new URL(r.url());
      if (url.pathname === "/api/v1/albums") counts.albums++;
      if (url.pathname === "/api/v1/skipped-files") counts.skipped++;
      if (url.pathname === "/api/v1/trash") counts.trash++;
    });
    await nav(page, "Fotos");
    await expect(page.getByRole("button", { name: /^urlaub/ })).toBeVisible();
    await page.waitForTimeout(1_500);
    expect(counts).toEqual({ albums: 1, skipped: 1, trash: 1 });
  });
});

test.describe("late answers", () => {
  test("Display switched during a poll stays off", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    const off = page.getByRole("button", { name: "Display ausschalten" });
    await expect(off).toBeEnabled();
    const poll = await holdNextGet(page, "**/api/v1/display");
    await askNow(page);
    await poll.held;
    await off.click();
    await expect(page.getByRole("button", { name: "Display einschalten" })).toBeVisible();
    poll.release();
    await page.waitForTimeout(500);
    await expect(page.getByRole("button", { name: "Display einschalten" })).toBeVisible();
  });

  test("Device renamed during a poll keeps the new name", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Geräte");
    const own = page.getByRole("listitem").filter({ hasText: "Dieses Gerät" });
    await expect(own).toContainText("Playwright");
    const poll = await holdNextGet(page, "**/api/v1/clients");
    await askNow(page);
    await poll.held;
    await own.getByRole("button", { name: "Umbenennen" }).click();
    await page.getByLabel("Neuer Name").fill("Annas Handy");
    await page.getByRole("button", { name: "Speichern" }).click();
    await expect(own).toContainText("Annas Handy");
    poll.release();
    await page.waitForTimeout(500);
    await expect(own).toContainText("Annas Handy");
  });

  test("Album switched during a load keeps the switch", async ({ page }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await pairInUi(page);
    const toggle = albumSwitch(page, "urlaub");
    await expect(toggle).toBeChecked();
    const load = await holdNextGet(page, "**/api/v1/albums");
    // A new photo changes the library version: the overview loads the album list again.
    await usb("landscape.jpg", "urlaub/b.jpg");
    await load.held;
    await toggle.click();
    await expect(toggle).not.toBeChecked();
    load.release();
    await page.waitForTimeout(500);
    await expect(toggle).not.toBeChecked();
  });

  test("Another photo opened during a save stays open, and the grid shows the first as hidden", async ({
    page,
  }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await usb("gps-siena.jpg", "urlaub/b.jpg");
    await pairInUi(page);
    await openAlbum(page, "urlaub");
    const tiles = albumTiles(page, "urlaub");
    await expect(tiles).toHaveCount(2);
    const first = (await tiles.nth(0).locator("img").getAttribute("alt"))!;
    const second = (await tiles.nth(1).locator("img").getAttribute("alt"))!;
    await tiles.nth(0).click();
    let release!: () => void;
    await page.route("**/api/v1/photos/*", async (route) => {
      if (route.request().method() !== "PATCH") return route.fallback();
      await new Promise<void>((resolve) => (release = resolve));
      await route.continue();
    });
    const answered = page.waitForResponse((r) => r.request().method() === "PATCH");
    await photoDetail(page).getByRole("button", { name: "Ausblenden" }).click();
    await page.keyboard.press("Escape");
    await tiles.nth(1).click();
    await expect(photoDetail(page)).toContainText(second.split("/").pop()!);
    release();
    await answered;
    await page.waitForTimeout(300);
    await expect(photoDetail(page)).toContainText(second.split("/").pop()!);
    const photos = await apiAsBrowser<PhotoPage>(page, "/photos");
    expect(photos.items.find((p) => p.path === first)?.visible).toBe(false);
  });

  // Spec web-admin: "Comment error stays with its photo".
  test("A comment save that fails after another photo was opened shows no error there", async ({ page }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await usb("gps-siena.jpg", "urlaub/b.jpg");
    await pairInUi(page);
    await openAlbum(page, "urlaub");
    const tiles = albumTiles(page, "urlaub");
    await expect(tiles).toHaveCount(2);
    await tiles.nth(0).click();
    let release!: () => void;
    await page.route("**/api/v1/photos/*", async (route) => {
      if (route.request().method() !== "PATCH") return route.fallback();
      await new Promise<void>((resolve) => (release = resolve));
      await route.fulfill({
        status: 503,
        contentType: "application/json",
        body: JSON.stringify({ error: { code: "busy", message: "Busy" } }),
      });
    });
    const answered = page.waitForResponse((r) => r.request().method() === "PATCH");
    await page.getByLabel("Kommentar").fill("Am Strand");
    await page.getByRole("button", { name: "Kommentar speichern" }).click();
    await page.keyboard.press("Escape");
    await tiles.nth(1).click();
    await expect(page.getByLabel("Kommentar")).toHaveValue("");
    release();
    await answered;
    await page.waitForTimeout(300);
    await expect(photoDetail(page).getByRole("alert")).toHaveCount(0);
    // The first photo keeps what was typed.
    await page.keyboard.press("Escape");
    await tiles.nth(0).click();
    await expect(page.getByLabel("Kommentar")).toHaveValue("Am Strand");
  });

  // Spec web-admin: "Comment error stays with its photo".
  test("Detail closed during a save that fails: it stays closed without an error in the page", async ({
    page,
  }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await pairInUi(page);
    await openAlbum(page, "urlaub");
    await albumTiles(page, "urlaub").first().click();
    let release!: () => void;
    await page.route("**/api/v1/photos/*", async (route) => {
      if (route.request().method() !== "PATCH") return route.fallback();
      await new Promise<void>((resolve) => (release = resolve));
      await route.fulfill({
        status: 503,
        contentType: "application/json",
        body: JSON.stringify({ error: { code: "busy", message: "Busy" } }),
      });
    });
    const answered = page.waitForResponse((r) => r.request().method() === "PATCH");
    await page.getByLabel("Kommentar").fill("Strand");
    await page.getByRole("button", { name: "Kommentar speichern" }).click();
    await photoDetail(page).getByRole("button", { name: "Schließen" }).click();
    await expect(photoDetail(page)).toHaveCount(0);
    release();
    await answered;
    await page.waitForTimeout(300);
    await expect(photoDetail(page)).toHaveCount(0);
  });

  // Spec web-admin: "Input during a save" › Settings typed during a slow save.
  test("Input typed while the settings are saved stays as a draft", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    let release!: () => void;
    const held = new Promise<void>((resolve) => (release = resolve));
    await page.route("**/api/v1/settings", async (route) => {
      if (route.request().method() === "PATCH") await held;
      await route.fallback();
    });
    const interval = page.locator("#s-interval");
    const name = page.locator("#s-name");
    await interval.fill("45");
    const save = page.getByRole("button", { name: "Speichern" });
    const answered = page.waitForResponse((r) => r.request().method() === "PATCH");
    await save.click();
    await name.fill("Flur");
    release();
    await answered;
    await expect(save).toBeEnabled();
    await expect(name).toHaveValue("Flur");
    await expect(interval).toHaveValue("45");
    await save.click();
    await expect(save).toBeDisabled();
    const stored = await apiAsBrowser<{ name: string; intervalSeconds: number }>(page, "/settings");
    expect(stored).toMatchObject({ name: "Flur", intervalSeconds: 45 });
  });

  // Spec web-admin: "New share stays visible".
  test("A share added during a poll stays listed", async ({ page }) => {
    await nextcloudShare("Familie2");
    await pairInUi(page);
    await nav(page, "Quellen");
    await expect(page.getByText("Noch keine Quelle.")).toBeVisible();
    const poll = await holdNextGet(page, "**/api/v1/sources");
    await askNow(page);
    await poll.held;
    await page.getByLabel("Link der Freigabe").fill("https://cloud.example.org/s/Familie2");
    await page.getByLabel("Name in der Liste (optional)").fill("Familie");
    await page.getByRole("button", { name: "Hinzufügen" }).click();
    const card = page.getByRole("region", { name: "Familie" });
    await expect(card).toBeVisible();
    poll.release();
    await page.waitForTimeout(500);
    // Read once: the next poll, 3 s later, would show the source again and hide a list replaced meanwhile.
    expect(await card.isVisible()).toBe(true);
  });

  // Spec web-admin: "Focus on the display controls".
  test("The display switch keeps the focus during its request", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    const off = page.getByRole("button", { name: "Display ausschalten" });
    await expect(off).toBeEnabled();
    let puts = 0;
    let release!: () => void;
    await page.route("**/api/v1/display", async (route) => {
      if (route.request().method() !== "PUT") return route.fallback();
      puts++;
      await new Promise<void>((resolve) => (release = resolve));
      await route.continue();
    });
    await off.focus();
    await page.keyboard.press("Enter");
    await expect.poll(() => puts).toBe(1);
    await expect(off).toHaveAttribute("aria-disabled", "true");
    await expect(off).toBeFocused();
    // Busy: a second press sends nothing.
    await page.keyboard.press("Enter");
    release();
    const on = page.getByRole("button", { name: "Display einschalten" });
    await expect(on).toBeVisible();
    await expect(on).toBeFocused();
    await expect(on).not.toHaveAttribute("aria-disabled", "true");
    expect(puts).toBe(1);
  });

  // Spec web-admin: "Focus on the display controls".
  test("The brightness slider keeps the focus and sends the latest level after the running request", async ({
    page,
  }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    const slider = page.getByRole("slider", { name: "Helligkeit jetzt" });
    await expect(slider).toHaveValue("50");
    const sent: number[] = [];
    let release!: () => void;
    await page.route("**/api/v1/display", async (route) => {
      if (route.request().method() !== "PUT") return route.fallback();
      sent.push((JSON.parse(route.request().postData()!) as { brightness: number }).brightness);
      if (sent.length === 1) await new Promise<void>((resolve) => (release = resolve));
      await route.continue();
    });
    await slider.focus();
    await page.keyboard.press("ArrowRight");
    await expect.poll(() => sent).toEqual([51]);
    await expect(slider).toHaveAttribute("aria-disabled", "true");
    await expect(slider).toBeFocused();
    await page.keyboard.press("ArrowRight");
    await page.keyboard.press("ArrowRight");
    await expect(slider).toHaveValue("53");
    release();
    await expect.poll(() => sent).toEqual([51, 53]);
    await expect.poll(frameBrightness).toBe("53 manual");
    await expect(slider).toBeFocused();
  });

  test("Detail closed during a save stays closed", async ({ page }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await pairInUi(page);
    await openAlbum(page, "urlaub");
    await albumTiles(page, "urlaub").first().click();
    let release!: () => void;
    await page.route("**/api/v1/photos/*", async (route) => {
      if (route.request().method() !== "PATCH") return route.fallback();
      await new Promise<void>((resolve) => (release = resolve));
      await route.continue();
    });
    const answered = page.waitForResponse((r) => r.request().method() === "PATCH");
    await page.getByLabel("Kommentar").fill("Strand");
    await page.getByRole("button", { name: "Kommentar speichern" }).click();
    await photoDetail(page).getByRole("button", { name: "Schließen" }).click();
    await expect(photoDetail(page)).toHaveCount(0);
    release();
    await answered;
    await page.waitForTimeout(300);
    await expect(photoDetail(page)).toHaveCount(0);
  });
});

test.describe("drafts", () => {
  test("Back to the settings: the changed interval is still there and Save is offered", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    await page.getByLabel("Wechsel alle (Sekunden)").fill("77");
    await nav(page, "Fotos");
    await nav(page, "Einstellungen");
    await expect(page.getByLabel("Wechsel alle (Sekunden)")).toHaveValue("77");
    await expect(page.getByRole("button", { name: "Speichern" })).toBeEnabled();
  });

  test("Discard the settings draft: the frame's interval again, neither Save nor Discard offered", async ({
    page,
  }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    const interval = page.getByLabel("Wechsel alle (Sekunden)");
    const before = await interval.inputValue();
    await interval.fill("77");
    await page.getByRole("button", { name: "Änderungen verwerfen" }).click();
    await expect(interval).toHaveValue(before);
    await expect(page.getByRole("button", { name: "Speichern" })).toBeDisabled();
    await expect(page.getByRole("button", { name: "Änderungen verwerfen" })).toHaveCount(0);
  });

  test("Settings change elsewhere while typing: the typed interval stays", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    const interval = page.getByLabel("Wechsel alle (Sekunden)");
    await interval.fill("77");
    const reloaded = page.waitForResponse(
      (r) => r.url().endsWith("/api/v1/settings") && r.request().method() === "GET",
      { timeout: 30_000 },
    );
    await apiAsBrowser(page, "/settings", { method: "PATCH", body: { language: "en" } });
    await reloaded;
    await expect(interval).toHaveValue("77");
  });

  test("Other field changed on the frame: saving the draft keeps it", async ({ page }) => {
    await pairInUi(page);
    await nav(page, "Einstellungen");
    await page.getByLabel("Wechsel alle (Sekunden)").fill("77");
    await apiAsBrowser(page, "/settings", { method: "PATCH", body: { language: "en" } });
    await page.waitForResponse((r) => r.url().endsWith("/api/v1/state"), { timeout: 30_000 });
    await page.getByRole("button", { name: "Speichern" }).click();
    await expect(page.getByRole("status").filter({ hasText: "Gespeichert" })).toBeVisible();
    const settings = await apiAsBrowser<{ intervalSeconds: number; language: string }>(page, "/settings");
    expect(settings).toMatchObject({ intervalSeconds: 77, language: "en" });
  });

  test("Comment of another photo: the typed text of the first comes back", async ({ page }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await usb("gps-siena.jpg", "urlaub/b.jpg");
    await pairInUi(page);
    await openAlbum(page, "urlaub");
    const tiles = albumTiles(page, "urlaub");
    await tiles.nth(0).click();
    await page.getByLabel("Kommentar").fill("Am Strand");
    await page.keyboard.press("Escape");
    await tiles.nth(1).click();
    await expect(page.getByLabel("Kommentar")).toHaveValue("");
    await page.keyboard.press("Escape");
    await tiles.nth(0).click();
    await expect(page.getByLabel("Kommentar")).toHaveValue("Am Strand");
    await page.getByRole("button", { name: "Änderungen verwerfen" }).click();
    await expect(page.getByLabel("Kommentar")).toHaveValue("");
  });

  test("A source's changed interval survives the photos and back", async ({ page }) => {
    await nextcloudShare("Entwurf1");
    await pairInUi(page);
    await nav(page, "Quellen");
    await page.getByRole("tab", { name: "Freigabe-Link" }).click();
    await page.getByLabel("Link der Freigabe").fill("https://cloud.example.org/s/Entwurf1");
    await page.getByLabel("Name in der Liste (optional)").fill("Entwurf");
    await page.getByRole("button", { name: "Hinzufügen" }).click();
    const card = page.getByRole("region", { name: "Entwurf" });
    await expect(card).toBeVisible();
    await card.getByText("Einstellungen").click();
    await card.getByLabel("Abgleich alle (Minuten)").fill("33");
    await nav(page, "Fotos");
    await nav(page, "Quellen");
    await expect(card.getByLabel("Abgleich alle (Minuten)")).toHaveValue("33");
    await expect(card.getByRole("button", { name: "Speichern" })).toBeEnabled();
    await card.getByRole("button", { name: "Änderungen verwerfen" }).click();
    await expect(card.getByLabel("Abgleich alle (Minuten)")).not.toHaveValue("33");
  });
});

test.describe("keyboard and focus", () => {
  async function dropOnList(page: Page) {
    const data = (await fs.readFile(path.join(FIXTURES, "landscape.jpg"))).toString("base64");
    await page.locator(".photos").evaluate((target, data) => {
      const transfer = new DataTransfer();
      const bytes = Uint8Array.from(atob(data), (c) => c.charCodeAt(0));
      transfer.items.add(new File([bytes], "a.jpg", { type: "image/jpeg" }));
      for (const type of ["dragenter", "dragover", "drop"])
        target.dispatchEvent(
          new DragEvent(type, { bubbles: true, cancelable: true, dataTransfer: transfer }),
        );
    }, data);
  }

  test("Close the upload dialog: the focus is on Upload, after a drop and after the button", async ({
    page,
  }) => {
    await pairInUi(page);
    const upload = page.getByRole("button", { name: "Hochladen", exact: true });
    await dropOnList(page);
    await expect(page.getByRole("dialog")).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expect(upload).toBeFocused();
    await upload.click();
    await page.getByRole("dialog").getByRole("button", { name: "Abbrechen" }).click();
    await expect(upload).toBeFocused();
  });

  test("Close the section editor: the focus is on Choose section, after Save and after Cancel", async ({
    page,
  }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await pairInUi(page);
    await openAlbum(page, "urlaub");
    await albumTiles(page, "urlaub").first().click();
    const choose = page.getByRole("button", { name: "Ausschnitt wählen" });
    await choose.click();
    await page
      .getByRole("dialog", { name: "Ausschnitt wählen" })
      .getByRole("button", { name: "Speichern" })
      .click();
    await expect(choose).toBeFocused();
    await choose.click();
    await page
      .getByRole("dialog", { name: "Ausschnitt wählen" })
      .getByRole("button", { name: "Abbrechen" })
      .click();
    await expect(choose).toBeFocused();
  });

  test("Move with the keyboard: Tab to the viewport, arrows move, + zooms like the button, Save stores it", async ({
    page,
  }) => {
    await usb("landscape.jpg", "urlaub/a.jpg");
    await pairInUi(page);
    await openAlbum(page, "urlaub");
    await albumTiles(page, "urlaub").first().click();
    const choose = page.getByRole("button", { name: "Ausschnitt wählen" });
    const editor = page.getByRole("dialog", { name: "Ausschnitt wählen" });
    const viewport = editor.getByRole("application");

    // The zoom of one press of the button, for comparison.
    await choose.click();
    await editor.getByRole("button", { name: "Vergrößern" }).click();
    const buttonZoom = await viewport.getAttribute("data-zoom");
    await editor.getByRole("button", { name: "Abbrechen" }).click();

    await choose.click();
    for (let i = 0; i < 10 && !(await viewport.evaluate((el) => el === document.activeElement)); i++)
      await page.keyboard.press("Tab");
    await expect(viewport).toBeFocused();
    await page.keyboard.press("+");
    await expect(viewport).toHaveAttribute("data-zoom", buttonZoom!);
    const y = Number(await viewport.getAttribute("data-y"));
    for (let i = 0; i < 3; i++) await page.keyboard.press("ArrowUp");
    await expect.poll(async () => Number(await viewport.getAttribute("data-y"))).not.toBe(y);
    const shown = Number(await viewport.getAttribute("data-y"));
    const height = Number(await viewport.getAttribute("data-height"));
    await editor.getByRole("button", { name: "Speichern" }).click();
    await expect(editor).toHaveCount(0);
    const [photo] = (await apiAsBrowser<PhotoPage>(page, "/photos")).items as Photo[];
    expect(photo!.crop!.y).toBeCloseTo(shown + height / 2, 3);
  });
});

test.describe("uploads", () => {
  test("New album without a name: Start stays disabled and the field says why", async ({ page }) => {
    await pairInUi(page);
    await page.getByRole("button", { name: "Hochladen", exact: true }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByTestId("upload-input").setInputFiles(path.join(FIXTURES, "landscape.jpg"));
    await dialog.getByLabel("Album").selectOption({ label: "Neues Album …" });
    await expect(dialog.getByRole("button", { name: "Hochladen starten" })).toBeDisabled();
    await expect(dialog.getByLabel("Name des neuen Albums")).toHaveAccessibleDescription(
      "Gib einen Namen für das neue Album ein.",
    );
    await dialog.getByLabel("Name des neuen Albums").fill("Strand");
    await expect(dialog.getByRole("button", { name: "Hochladen starten" })).toBeEnabled();
  });

  // Spec web-admin: "Upload dialog and the browser's close" › Escape several times. The browser may close the dialog
  // against `preventDefault()`; `close()` stands for that in the browsers that do not.
  for (const how of ["Escape", "close"] as const)
    test(`The upload dialog stays open while a file is sent, and Upload works afterwards (${how})`, async ({
      page,
    }) => {
      // Fully sent, as far as the page knows, while the route holds the request: Cancel then waits for the answer.
      await page.addInitScript(() => {
        const send = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.send = function (body) {
          send.call(this, body);
          this.upload.dispatchEvent(new ProgressEvent("load"));
        };
      });
      await pairInUi(page);
      let release!: () => void;
      const released = new Promise<void>((resolve) => (release = resolve));
      await page.route("**/api/v1/photos*", async (route) => {
        if (route.request().method() === "POST") await released;
        await route.continue();
      });
      const upload = page.getByRole("button", { name: "Hochladen", exact: true });
      const dialog = page.getByRole("dialog");
      const close = () =>
        how === "Escape"
          ? page.keyboard.press("Escape")
          : dialog.evaluate((el) => (el as HTMLDialogElement).close());
      await upload.click();
      await dialog.getByTestId("upload-input").setInputFiles(path.join(FIXTURES, "landscape.jpg"));
      await dialog.getByRole("button", { name: "Hochladen starten" }).click();
      await expect(dialog.locator(".files li")).toHaveClass(/\bsent\b/);
      for (let i = 0; i < 3; i++) {
        await close();
        await expect(dialog).toBeVisible();
      }
      release();
      await expect(dialog.getByRole("status")).toBeVisible();
      await close();
      await expect(dialog).toHaveCount(0);
      await upload.click();
      await expect(dialog).toBeVisible();
    });

  test("Cancel during an upload: uploaded files stay, the rest offer to try again and upload once", async ({
    page,
    browserName,
  }) => {
    test.skip(
      browserName !== "chromium",
      "Throttles the upload through the Chrome DevTools Protocol; a request held by page.route has its body sent already",
    );
    const original = await fs.readFile(path.join(FIXTURES, "landscape.jpg"));
    // About 600 KB each: still a valid JPEG, with padding after its end.
    const files = Array.from({ length: 10 }, (_, i) => ({
      name: `gross-${i}.jpg`,
      mimeType: "image/jpeg",
      buffer: Buffer.concat([original, Buffer.alloc(600_000, i + 1)]),
    }));
    await pairInUi(page);
    const cdp = await page.context().newCDPSession(page);
    await cdp.send("Network.enable");
    await cdp.send("Network.emulateNetworkConditions", {
      offline: false,
      latency: 0,
      downloadThroughput: -1,
      uploadThroughput: 400_000,
    });
    await page.getByRole("button", { name: "Hochladen", exact: true }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByTestId("upload-input").setInputFiles(files);
    await dialog.getByRole("button", { name: "Hochladen starten" }).click();
    const items = dialog.locator(".files li");
    await expect(items.nth(2)).toHaveClass(/uploading/, { timeout: 30_000 });
    await dialog.getByRole("button", { name: "Abbrechen" }).click();
    await expect(dialog.getByRole("status")).toContainText("2 hochgeladen", { timeout: 30_000 });
    const retry = dialog.getByRole("button", { name: "Erneut versuchen" });
    await expect(retry).toHaveCount(8);
    await cdp.send("Network.emulateNetworkConditions", {
      offline: false,
      latency: 0,
      downloadThroughput: -1,
      uploadThroughput: -1,
    });
    while ((await retry.count()) > 0) await retry.first().click();
    await dialog.getByRole("button", { name: "Hochladen starten" }).click();
    await expect(dialog.getByRole("status")).toContainText("10 hochgeladen", { timeout: 60_000 });
    const all = await apiAsBrowser<PhotoPage>(page, "/photos?limit=100");
    expect(all.total).toBe(10);
    for (let i = 0; i < 10; i++) expect(await inPhotoFolder(`gross-${i}.jpg`)).toBe(true);
    expect(await inPhotoFolder("gross-0 (1).jpg")).toBe(false);
  });
});

test.describe("invitation", () => {
  test("Invite before the list has loaded: Invite device is not offered", async ({ page }) => {
    await pairInUi(page);
    let release!: () => void;
    let taken = false;
    await page.route("**/api/v1/clients", async (route) => {
      if (taken) return route.fallback();
      taken = true;
      await new Promise<void>((resolve) => (release = resolve));
      await route.continue();
    });
    await nav(page, "Geräte");
    await page.waitForTimeout(500);
    await expect(page.getByRole("button", { name: "Gerät einladen" })).toHaveCount(0);
    release();
    await expect(page.getByRole("button", { name: "Gerät einladen" })).toBeVisible({ timeout: 10_000 });
  });

  test("Another device pairs by code meanwhile: the invitation keeps its QR code", async ({
    page,
    baseURL,
  }) => {
    await pairInUi(page);
    await nav(page, "Geräte");
    await page.getByRole("button", { name: "Gerät einladen" }).click();
    await expect(page.getByLabel("Link")).toBeVisible();
    await pairOtherDevice(baseURL!, "Per Code");
    await expect(page.getByRole("listitem").filter({ hasText: "Per Code" })).toBeVisible({ timeout: 15_000 });
    await expect(page.getByLabel("Link")).toBeVisible();
    await expect(page.getByText("ist jetzt gekoppelt")).toHaveCount(0);
  });

  test("Invitation redeemed: shown as accepted under the device's name within 30 s", async ({
    page,
    browser,
  }) => {
    await pairInUi(page);
    await nav(page, "Geräte");
    await page.getByRole("button", { name: "Gerät einladen" }).click();
    const link = await page.getByLabel("Link").inputValue();
    const other = await browser.newContext({ locale: "de-DE" });
    const second = await other.newPage();
    await second.goto(link);
    await expect(second.getByRole("navigation")).toBeVisible();
    const clients = await apiAsBrowser<{ clients: Client[] }>(page, "/clients");
    const invited = clients.clients.find((c) => c.pairedVia === "invite")!;
    await expect(page.getByText(`„${invited.name}“ ist jetzt gekoppelt.`)).toBeVisible({ timeout: 30_000 });
    await other.close();
  });
});

test("Filter changed with a selection: three stay selected and Hide applies to all", async ({ page }) => {
  for (const name of ["a", "b", "c"]) await usb("landscape.jpg", `urlaub/${name}.jpg`);
  await pairInUi(page);
  const { items } = await apiAsBrowser<PhotoPage>(page, "/photos");
  await apiAsBrowser(page, `/photos/${items[2]!.id}`, { method: "PATCH", body: { hidden: true } });
  await openAlbum(page, "urlaub");
  const tiles = albumTiles(page, "urlaub");
  await expect(tiles).toHaveCount(3);
  await page.getByRole("button", { name: "Auswählen" }).click();
  for (let i = 0; i < 3; i++) await tiles.nth(i).click();
  const bar = page.getByRole("toolbar");
  await expect(bar).toContainText("3 ausgewählt");
  await page.getByLabel("Sichtbarkeit").selectOption("visible");
  await expect(tiles).toHaveCount(2);
  await expect(bar).toContainText("3 ausgewählt");
  await bar.getByRole("button", { name: "Ausblenden" }).click();
  await expect.poll(async () => (await apiAsBrowser<PhotoPage>(page, "/photos?visible=false")).total).toBe(3);
});

// Spec web-admin: "Selection during a batch action".
test("Photo selected while others are hidden: it stays selected", async ({ page }) => {
  for (const name of ["a", "b", "c"]) await usb("landscape.jpg", `urlaub/${name}.jpg`);
  await pairInUi(page);
  await openAlbum(page, "urlaub");
  const tiles = albumTiles(page, "urlaub");
  await page.getByRole("button", { name: "Auswählen" }).click();
  await tiles.nth(0).click();
  await tiles.nth(1).click();
  let release!: () => void;
  const released = new Promise<void>((resolve) => (release = resolve));
  await page.route("**/api/v1/photos:batch", async (route) => {
    await released;
    await route.continue();
  });
  const bar = page.getByRole("toolbar");
  await bar.getByRole("button", { name: "Ausblenden" }).click();
  await tiles.nth(2).click();
  await expect(bar).toContainText("3 ausgewählt");
  release();
  await expect(bar).toContainText("1 ausgewählt");
  expect((await apiAsBrowser<PhotoPage>(page, "/photos?visible=false")).total).toBe(2);
  // Without another photo the mode ends.
  await bar.getByRole("button", { name: "Ausblenden" }).click();
  await expect(bar).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Auswählen" })).toBeVisible();
});

test("Rename the frame: the header shows the new name without reloading, also one saved elsewhere", async ({
  page,
}) => {
  await pairInUi(page);
  await nav(page, "Einstellungen");
  await page.getByLabel("Name des Rahmens").fill("Urlaubsrahmen");
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.locator(".top-bar .name")).toHaveText("Urlaubsrahmen");
  await apiAsBrowser(page, "/settings", { method: "PATCH", body: { name: "Küchenrahmen" } });
  await expect(page.locator(".top-bar .name")).toHaveText("Küchenrahmen", { timeout: 30_000 });
});

test("Long frame name: the field holds 64 characters and the frame accepts them", async ({ page }) => {
  await pairInUi(page);
  await nav(page, "Einstellungen");
  const name = page.getByLabel("Name des Rahmens");
  await name.fill("");
  await name.pressSequentially("x".repeat(70));
  await expect(name).toHaveValue("x".repeat(64));
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("status").filter({ hasText: "Gespeichert" })).toBeVisible();
});

test("German numbers: the size of a photo is written with a comma", async ({ page }) => {
  const original = await fs.readFile(path.join(FIXTURES, "landscape.jpg"));
  const size = Math.round(3.4 * 1024 * 1024);
  await pairInUi(page);
  await page.getByRole("button", { name: "Hochladen", exact: true }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByTestId("upload-input").setInputFiles({
    name: "gross.jpg",
    mimeType: "image/jpeg",
    buffer: Buffer.concat([original, Buffer.alloc(size - original.length, 1)]),
  });
  await dialog.getByRole("button", { name: "Hochladen starten" }).click();
  await dialog.getByRole("button", { name: "Fertig" }).click();
  await page.locator(".tile").first().click();
  await expect(photoDetail(page)).toContainText("3,4 MB");
});
