import { expect, test, type Page } from "@playwright/test";
import { apiAsBrowser, escapeRegExp, frameZoneLabel, pairInUi, reset } from "./helpers";

// Spec `web-admin`: Display schedule in the interface › Dim by the sun, Place search in the interface, Attribution of
// the place data › Frame's place.

interface Schedule {
  dimMode: string;
  place: { name: string; latitude: number; longitude: number } | null;
}

test.beforeEach(async () => {
  await reset();
});

async function openSettings(page: Page) {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
}

const place = (page: Page) => page.getByRole("combobox", { name: "Ort des Rahmens" });

test("Dim by the sun", async ({ page }) => {
  await openSettings(page);
  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  // The grid hides the dim times: the selected day offers no dim field.
  await page.getByRole("button", { name: "Montag, 07:00 bis 22:00" }).click();
  await expect(page.getByLabel("Aus um")).toBeVisible();
  await expect(page.getByLabel("Montag: dimmen ab")).toBeHidden();
  await place(page).fill("kass");
  const kassel = page.getByRole("option", { name: /^Kassel, / }).first();
  await kassel.click();
  await expect(place(page)).toHaveValue(/^Kassel, /);
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("status")).toHaveText("Gespeichert");
  const settings = await apiAsBrowser<{ displaySchedule: Schedule }>(page, "/settings");
  expect(settings.displaySchedule.dimMode).toBe("sun");
  expect(settings.displaySchedule.place?.name).toBe("Kassel");
  expect(settings.displaySchedule.place?.latitude).toBeCloseTo(51.3, 0);

  await page.reload();
  await expect(place(page)).toHaveValue(/^Kassel, /);
  await page.getByRole("button", { name: "Montag, 07:00 bis 22:00" }).click();
  await expect(page.getByLabel("Montag: dimmen ab")).toBeHidden();
  // Today's sun times in the frame's zone, which differs from the browser's.
  const label = escapeRegExp(await frameZoneLabel(page));
  await expect(page.getByText(/^Heute: Sonnenaufgang/)).toHaveText(
    new RegExp(`Sonnenaufgang \\d\\d:\\d\\d ${label}, Sonnenuntergang \\d\\d:\\d\\d ${label}$`),
  );
});

test("Equal names show their region and country", async ({ page }) => {
  await openSettings(page);
  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  await place(page).fill("neustadt");
  const options = page.getByRole("option", { name: /^Neustadt/ });
  await expect(options.first()).toBeVisible();
  const texts = await options.allTextContents();
  expect(texts.length).toBeGreaterThan(1);
  expect(texts.length).toBeLessThanOrEqual(10);
  for (const text of texts) expect(text.split(", ").length, text).toBeGreaterThan(1);
  expect(new Set(texts.map((t) => t.trim())).size).toBe(texts.length);
  // The keyboard picks too.
  await place(page).press("ArrowDown");
  await place(page).press("Enter");
  await expect(place(page)).toHaveValue(texts[0]!.trim());
});

test("Nothing found", async ({ page }) => {
  await openSettings(page);
  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  await place(page).fill("xqzzy");
  await expect(page.getByText("Kein Ort gefunden.")).toBeVisible();
  await expect(page.locator("#s-place-list").getByRole("option")).toHaveCount(0);
  const settings = await apiAsBrowser<{ displaySchedule: Schedule }>(page, "/settings");
  expect(settings.displaySchedule.place).toBeNull();
});

test("Mode sun without a place", async ({ page }) => {
  await openSettings(page);
  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  await expect(page.getByRole("button", { name: "Speichern" })).toBeDisabled();
  await expect(page.getByRole("alert")).toHaveText("Für das Dimmen nach der Sonne einen Ort wählen.");
  await expect(place(page)).toHaveAttribute("aria-invalid", "true");
});

test("The attribution is next to the frame's place", async ({ page }) => {
  await openSettings(page);
  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  const attribution = page.locator("#s-place-attribution");
  await expect(attribution).toContainText("Ortsnamen: GeoNames");
  await expect(attribution.getByRole("link", { name: "CC BY 4.0" })).toHaveAttribute(
    "href",
    "https://creativecommons.org/licenses/by/4.0/",
  );
  await expect(place(page)).toHaveAttribute("aria-describedby", /s-place-attribution/);
});

// Spec web-admin: "Place field without a choice".
test("A typed text without a choice gives way to the place", async ({ page }) => {
  await openSettings(page);
  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  await place(page).fill("Berl");
  await place(page).press("Tab");
  await expect(place(page)).toHaveValue("");
  await place(page).fill("kass");
  await page
    .getByRole("option", { name: /^Kassel, / })
    .first()
    .click();
  await place(page).fill("Berl");
  await place(page).press("Tab");
  await expect(place(page)).toHaveValue(/^Kassel, /);
  // The search for the text does not open its list any more.
  await page.waitForTimeout(700);
  await expect(page.locator("#s-place-list")).toBeHidden();
});

// Spec web-admin: "Hidden dim times".
test("A hidden dim time outside the blocks does not block saving", async ({ page }) => {
  await openSettings(page);
  await page.getByRole("button", { name: "Montag, 07:00 bis 22:00" }).click();
  await page.getByLabel("Montag: dimmen ab").fill("21:00");
  await page.getByRole("button", { name: "Dienstag, 07:00 bis 22:00" }).click();
  await page.getByLabel("Dienstag: dimmen ab").fill("21:00");
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("status")).toHaveText("Gespeichert");

  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  await place(page).fill("kass");
  await page
    .getByRole("option", { name: /^Kassel, / })
    .first()
    .click();
  await page.getByRole("button", { name: "Montag, 07:00 bis 22:00" }).click();
  await page.getByLabel("Aus um").fill("20:00");
  await expect(page.getByRole("alert")).toHaveCount(0);
  const save = page.getByRole("button", { name: "Speichern" });
  await expect(save).toBeEnabled();
  // Back to a fixed time: the dim time is still there, with its message.
  await page.getByRole("radio", { name: "Zu einer festen Uhrzeit" }).check();
  await expect(page.getByRole("alert")).toHaveText(/^Montag: Die Dimmzeit/);
  await expect(page.getByLabel("Montag: dimmen ab")).toHaveValue("21:00");
  await expect(save).toBeDisabled();
  await page.getByRole("radio", { name: "Nach der Sonne" }).check();
  await save.click();
  await expect(save).toBeDisabled();
  type Days = Record<string, { windows: string[]; dim: string | null }>;
  const week = async () =>
    (await apiAsBrowser<{ displaySchedule: { week: Days } }>(page, "/settings")).displaySchedule.week;
  await expect.poll(async () => (await week()).monday).toEqual({ windows: ["07:00-20:00"], dim: null });
  expect((await week()).tuesday).toEqual({ windows: ["07:00-22:00"], dim: "21:00" });
  await expect(page.getByRole("button", { name: "Änderungen verwerfen" })).toHaveCount(0);
});
