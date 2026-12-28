import { expect, test } from "@playwright/test";
import { apiAsBrowser, brightnessPermission, frameBrightness, lightSensor, pairInUi, reset } from "./helpers";

// Spec `web-admin`: Brightness in the settings, Display schedule in the interface (dim time), Display state and manual
// switch (brightness now).

interface Brightness {
  mode: string;
  level: number;
}

test.beforeEach(async () => {
  await reset();
});

test("Fixed level", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const mode = page.getByRole("combobox", { name: "Helligkeit" });
  const level = page.getByLabel("Stufe (%)");
  await expect(level).toBeDisabled();
  await mode.selectOption("manual");
  await level.fill("40");
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("status")).toHaveText("Gespeichert");
  const settings = await apiAsBrowser<{ brightness: Brightness }>(page, "/settings");
  expect(settings.brightness).toEqual({ mode: "manual", level: 40 });
  expect(await frameBrightness()).toBe("40 manual");
});

test("Invalid level at the field", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  await page.getByRole("combobox", { name: "Helligkeit" }).selectOption("manual");
  const level = page.getByLabel("Stufe (%)");
  await level.fill("0");
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("alert")).toHaveText("Erlaubt: 1 bis 100");
  await expect(level).toHaveAttribute("aria-invalid", "true");
});

test("No permission", async ({ page }) => {
  await brightnessPermission(false);
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const mode = page.getByRole("combobox", { name: "Helligkeit" });
  await expect(mode.getByRole("option", { name: "Feste Helligkeit" })).toBeDisabled();
  await expect(mode.getByRole("option", { name: "Automatisch (Lichtsensor)" })).toBeDisabled();
  await expect(mode.getByRole("option", { name: "Einstellung von Android" })).toBeEnabled();
  await expect(
    page.getByText("Der Rahmen darf seine Helligkeit noch nicht ändern.", { exact: false }).first(),
  ).toBeVisible();
  await expect(
    page.getByText("„Helligkeitssteuerung: nicht erlaubt“", { exact: false }).first(),
  ).toBeVisible();
  await expect(page.getByRole("slider", { name: "Helligkeit jetzt" })).toBeDisabled();
});

test("No light sensor", async ({ page }) => {
  await lightSensor(false);
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const mode = page.getByRole("combobox", { name: "Helligkeit" });
  await expect(mode.getByRole("option", { name: "Feste Helligkeit" })).toBeEnabled();
  await expect(mode.getByRole("option", { name: "Automatisch (Lichtsensor)" })).toHaveCount(0);
});

test("Dim in the evening", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  await page.getByRole("button", { name: "Mittwoch, 07:00 bis 22:00" }).click();
  const dim = page.getByLabel("Mittwoch: dimmen ab");
  // After the end of Wednesday's block, 22:00: marked at Wednesday, and saving is blocked.
  await dim.fill("23:00");
  await expect(page.getByRole("alert")).toHaveText(
    "Mittwoch: Die Dimmzeit muss in einem der Blöcke des Tages liegen.",
  );
  await expect(page.getByRole("button", { name: "Speichern" })).toBeDisabled();
  await dim.fill("20:30");
  await expect(page.getByTitle("Dimmen ab 20:30")).toHaveCount(1);
  await page.getByLabel("Gedimmte Helligkeit (%)").fill("25");
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("status")).toHaveText("Gespeichert");
  type Week = Record<string, { dim: string | null }>;
  const settings = await apiAsBrowser<{ displaySchedule: { week: Week; dimLevel: number } }>(
    page,
    "/settings",
  );
  expect(settings.displaySchedule.week.wednesday!.dim).toBe("20:30");
  expect(settings.displaySchedule.week.thursday!.dim).toBeNull();
  expect(settings.displaySchedule.dimLevel).toBe(25);
  // Emptied, the field removes the dim time.
  await page.getByRole("button", { name: "Mittwoch, 07:00 bis 22:00" }).click();
  await dim.fill("");
  await page.getByRole("button", { name: "Speichern" }).click();
  await expect(page.getByRole("status")).toHaveText("Gespeichert");
  const after = await apiAsBrowser<{ displaySchedule: { week: Week } }>(page, "/settings");
  expect(after.displaySchedule.week.wednesday!.dim).toBeNull();
});

test("Brightness now", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const slider = page.getByRole("slider", { name: "Helligkeit jetzt" });
  await expect(slider).toHaveValue("50");
  await slider.fill("60");
  await expect(page.getByText("60 %", { exact: true })).toBeVisible();
  await expect.poll(frameBrightness).toBe("60 manual");
  // Outside a dim period the level becomes the fixed brightness, and the settings follow.
  await expect(page.getByRole("combobox", { name: "Helligkeit" })).toHaveValue("manual");
  await expect(page.getByLabel("Stufe (%)")).toHaveValue("60");
});

test("One request per drag", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const slider = page.getByRole("slider", { name: "Helligkeit jetzt" });
  await expect(slider).toHaveValue("50");
  const requests: string[] = [];
  page.on("request", (r) => {
    if (r.method() === "PUT" && r.url().endsWith("/api/v1/display")) requests.push(r.postData() ?? "");
  });
  await slider.scrollIntoViewIfNeeded();
  const box = (await slider.boundingBox())!;
  const y = box.y + box.height / 2;
  await page.mouse.move(box.x + box.width / 2, y);
  await page.mouse.down();
  for (let i = 1; i <= 10; i++) await page.mouse.move(box.x + box.width * (0.5 + i * 0.03), y);
  await page.mouse.up();
  await expect.poll(() => requests.length).toBe(1);
  const sent = (JSON.parse(requests[0]!) as { brightness: number }).brightness;
  expect(sent).toBeGreaterThan(70);
  await expect.poll(frameBrightness).toBe(`${sent} manual`);
});

// Spec web-admin: "Slider drag during a request".
test("A drag that began before the answer keeps its value", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const slider = page.getByRole("slider", { name: "Helligkeit jetzt" });
  await expect(slider).toHaveValue("50");
  let release!: () => void;
  const released = new Promise<void>((resolve) => (release = resolve));
  await page.route("**/api/v1/display", async (route) => {
    if (route.request().method() === "PUT") await released;
    await route.continue();
  });
  await slider.fill("60");
  await expect(slider).toHaveAttribute("aria-disabled", "true");
  await slider.scrollIntoViewIfNeeded();
  const box = (await slider.boundingBox())!;
  const y = box.y + box.height / 2;
  await page.mouse.move(box.x + box.width * 0.6, y);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width * 0.85, y, { steps: 5 });
  const shown = await slider.inputValue();
  expect(Number(shown)).toBeGreaterThan(75);
  release();
  await expect(slider).toHaveAttribute("aria-disabled", "false");
  await expect(slider).toHaveValue(shown);
  await expect(page.getByText(`${shown} %`, { exact: true })).toBeVisible();
  await page.mouse.up();
  await expect.poll(frameBrightness).toBe(`${shown} manual`);
});

// Spec web-admin: "Slider dragged back".
test("A drag that ends where it began follows the frame again", async ({ page }) => {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const slider = page.getByRole("slider", { name: "Helligkeit jetzt" });
  await expect(slider).toHaveValue("50");
  await slider.scrollIntoViewIfNeeded();
  const box = (await slider.boundingBox())!;
  const y = box.y + box.height / 2;
  const middle = box.x + box.width / 2;
  await page.mouse.move(middle, y);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width * 0.8, y, { steps: 5 });
  expect(Number(await slider.inputValue())).toBeGreaterThan(70);
  // The thumb follows the pointer from where it was pressed, so the way back to 50 can end a few pixels off the middle.
  for (let dx = 8; dx >= -8 && (await slider.inputValue()) !== "50"; dx--)
    await page.mouse.move(middle + dx, y);
  await expect(slider).toHaveValue("50");
  await page.mouse.up();
  await apiAsBrowser(page, "/display", { method: "PUT", body: { brightness: 70 } });
  await page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));
  await expect(slider).toHaveValue("70");
  await expect(page.getByText("70 %", { exact: true })).toBeVisible();
});

// Spec web-admin: "Errors of the week fields for screen readers".
test("The dim field names its error and the missing permission", async ({ page }) => {
  await brightnessPermission(false);
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
  await page.getByRole("button", { name: "Mittwoch, 07:00 bis 22:00" }).click();
  const dim = page.getByLabel("Mittwoch: dimmen ab");
  await expect(dim).toHaveAttribute("aria-invalid", "false");
  await expect(dim).toHaveAccessibleDescription(/Der Rahmen darf seine Helligkeit noch nicht ändern/);
  await dim.fill("23:00");
  await expect(dim).toHaveAttribute("aria-invalid", "true");
  await expect(dim).toHaveAccessibleDescription(/^Mittwoch: Die Dimmzeit muss in einem der Blöcke/);
  await expect(page.getByLabel("An um")).toHaveAttribute("aria-invalid", "false");
});
