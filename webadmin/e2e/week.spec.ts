import { expect, test, type Page } from "@playwright/test";
import { apiAsBrowser, escapeRegExp, frameZoneLabel, pairInUi, reset } from "./helpers";

// Spec `web-admin`: Week grid of the schedule, Editing blocks, Copying a day, Checking the week while editing, Today
// and the current time in the week grid.

type Week = Record<string, { windows: string[]; dim: string | null }>;

test.beforeEach(async () => {
  await reset();
});

async function openSettings(page: Page) {
  await pairInUi(page);
  await page.getByRole("link", { name: "Einstellungen" }).click();
}

const block = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const save = (page: Page) => page.getByRole("button", { name: "Speichern" });

async function savedWeek(page: Page): Promise<Week> {
  await save(page).click();
  await expect(page.getByRole("status")).toHaveText("Gespeichert");
  return (await apiAsBrowser<{ displaySchedule: { week: Week } }>(page, "/settings")).displaySchedule.week;
}

/** Selects [name] and sets its start and end in the time fields. */
async function setTimes(page: Page, name: string, start: string, end: string) {
  await block(page, name).click();
  await page.getByLabel("An um").fill(start);
  await page.getByLabel("Aus um").fill(end);
}

test("Two windows on a day", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Dienstag, 07:00 bis 22:00", "06:30", "07:15");
  await page.getByRole("button", { name: "Block am Dienstag hinzufügen" }).click();
  // The new hour (08:00 to 09:00) is selected; its fields set it, the end first so that it never ends before it starts.
  await page.getByLabel("Aus um").fill("22:30");
  await page.getByLabel("An um").fill("16:00");
  await expect(block(page, "Dienstag, 06:30 bis 07:15")).toBeVisible();
  await expect(block(page, "Dienstag, 16:00 bis 22:30")).toBeVisible();
  const week = await savedWeek(page);
  expect([...week.tuesday!.windows].sort()).toEqual(["06:30-07:15", "16:00-22:30"]);
  expect(week.monday!.windows).toEqual(["07:00-22:00"]);
  await page.reload();
  await expect(block(page, "Dienstag, 06:30 bis 07:15")).toBeVisible();
  await expect(block(page, "Dienstag, 16:00 bis 22:30")).toBeVisible();
});

test("Drag and keys snap to 15 minutes", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Montag, 07:00 bis 22:00", "06:00", "08:00");
  const monday = block(page, "Montag, 06:00 bis 08:00");
  // The mouse works in the viewport's coordinates.
  await monday.scrollIntoViewIfNeeded();
  const box = (await monday.boundingBox())!;
  const track = (await monday.locator("..").boundingBox())!;
  // 37 minutes to the right, grabbed in the middle: the start snaps to 06:30.
  const x = box.x + box.width / 2;
  const y = box.y + box.height / 2;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + (37 / 1440) * track.width, y, { steps: 5 });
  await page.mouse.up();
  const moved = block(page, "Montag, 06:30 bis 08:30");
  await expect(moved).toBeVisible();
  await expect(moved).toHaveAttribute("aria-pressed", "true");
  // The keys: 15 minutes per press, with Shift the end.
  await moved.focus();
  await page.keyboard.press("ArrowRight");
  await expect(block(page, "Montag, 06:45 bis 08:45")).toBeFocused();
  await page.keyboard.press("Shift+ArrowLeft");
  await expect(block(page, "Montag, 06:45 bis 08:30")).toBeFocused();
  expect((await savedWeek(page)).monday!.windows).toEqual(["06:45-08:30"]);
});

test("Copy Monday to the workdays", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Montag, 07:00 bis 22:00", "06:30", "07:15");
  await page.getByRole("button", { name: "Block am Montag hinzufügen" }).click();
  await page.getByLabel("Aus um").fill("22:30");
  await page.getByLabel("An um").fill("16:00");
  await page.getByLabel("Montag: dimmen ab").fill("21:30");
  const copy = page.getByRole("group", { name: "Montag kopieren nach" });
  for (const day of [/^Di/, /^Mi/, /^Do/, /^Fr/]) await copy.getByRole("checkbox", { name: day }).check();
  await copy.getByRole("button", { name: "Kopieren" }).click();
  await expect(block(page, "Freitag, 16:00 bis 22:30")).toBeVisible();
  const week = await savedWeek(page);
  for (const day of ["tuesday", "wednesday", "thursday", "friday"]) {
    expect(week[day]).toEqual(week.monday);
  }
  expect(week.monday).toEqual({ windows: ["06:30-07:15", "16:00-22:30"], dim: "21:30" });
  expect(week.saturday).toEqual({ windows: ["08:00-23:00"], dim: null });
});

test("Overlapping blocks block saving", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Montag, 07:00 bis 22:00", "07:00", "09:00");
  await page.getByRole("button", { name: "Block am Montag hinzufügen" }).click();
  await page.getByLabel("An um").fill("06:00");
  await page.getByLabel("Aus um").fill("08:00");
  await expect(page.getByRole("alert")).toHaveText("Montag: Blöcke dürfen sich nicht überschneiden.");
  await expect(save(page)).toBeDisabled();
  await page.getByRole("button", { name: "Block löschen" }).click();
  await expect(page.getByRole("alert")).toHaveCount(0);
  await expect(save(page)).toBeEnabled();
});

test("Empty week blocks saving", async ({ page }) => {
  await openSettings(page);
  for (const name of [
    "Montag, 07:00 bis 22:00",
    "Dienstag, 07:00 bis 22:00",
    "Mittwoch, 07:00 bis 22:00",
    "Donnerstag, 07:00 bis 22:00",
    "Freitag, 07:00 bis 22:00",
    "Samstag, 08:00 bis 23:00",
    "Sonntag, 08:00 bis 23:00",
  ]) {
    await block(page, name).focus();
    await page.keyboard.press("Delete");
  }
  await expect(page.getByRole("alert")).toHaveText("Die Woche braucht mindestens einen Block.");
  await expect(save(page)).toBeDisabled();
});

test("A rejection by the frame shows at its day", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Donnerstag, 07:00 bis 22:00", "08:00", "21:00");
  // The interface lets only a valid week through; the frame's own check is met with a window it refuses.
  await page.route("**/api/v1/settings", (route) =>
    route.request().method() === "PATCH"
      ? route.continue({
          postData: JSON.stringify({ displaySchedule: { week: { thursday: { windows: ["10:00-09:00"] } } } }),
        })
      : route.fallback(),
  );
  await save(page).click();
  await expect(page.getByRole("alert")).toHaveText(/^Donnerstag: .+/);
});

test("Today and the time in the frame's zone", async ({ page }) => {
  await pairInUi(page);
  // Tuesday 01:00 in Tokyo, the frame's zone, still Monday in the browser's New York.
  await page.clock.install({ time: new Date("2026-12-28T16:00:00Z") });
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const today = page.locator('[aria-current="date"] abbr');
  await expect(today).toHaveAttribute("title", "Dienstag");
  const label = escapeRegExp(await frameZoneLabel(page));
  await expect(page.getByText(new RegExp(`^Jetzt auf dem Rahmen: 01:00 ${label}$`))).toBeVisible();
});

test("Midnight moves today on", async ({ page }) => {
  await pairInUi(page);
  // Sunday 23:59 in Tokyo.
  await page.clock.install({ time: new Date("2026-12-27T14:59:00Z") });
  await page.getByRole("link", { name: "Einstellungen" }).click();
  const today = page.locator('[aria-current="date"] abbr');
  await expect(today).toHaveAttribute("title", "Sonntag");
  await block(page, "Sonntag, 08:00 bis 23:00").click();
  await page.clock.runFor(61_000);
  await expect(today).toHaveAttribute("title", "Montag");
  // The minute did not end the selection.
  await expect(block(page, "Sonntag, 08:00 bis 23:00")).toHaveAttribute("aria-pressed", "true");
});

test("The grid at 360 pixels", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 800 });
  await openSettings(page);
  await expect(block(page, "Sonntag, 08:00 bis 23:00")).toBeVisible();
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(overflow).toBeLessThanOrEqual(0);
  // A short block can still be selected.
  await setTimes(page, "Sonntag, 08:00 bis 23:00", "08:00", "08:15");
  await block(page, "Sonntag, 08:00 bis 08:15").click();
  await expect(block(page, "Sonntag, 08:00 bis 08:15")).toHaveAttribute("aria-pressed", "true");
});
