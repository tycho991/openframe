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

// Spec web-admin: "Dim time of a day without blocks" › Day switched off.
test("Deleting the only block of a day takes its dim time with it", async ({ page }) => {
  await openSettings(page);
  await block(page, "Sonntag, 08:00 bis 23:00").click();
  await page.getByLabel("Sonntag: dimmen ab").fill("21:00");
  expect((await savedWeek(page)).sunday).toEqual({ windows: ["08:00-23:00"], dim: "21:00" });
  await block(page, "Sonntag, 08:00 bis 23:00").click();
  await page.getByRole("button", { name: "Block löschen" }).click();
  await expect(page.getByRole("alert")).toHaveCount(0);
  await expect(page.getByRole("status")).toHaveCount(0);
  expect((await savedWeek(page)).sunday).toEqual({ windows: [], dim: null });
});

// Spec web-admin: "Pressing and dragging a block" › Press with a slight movement.
test("A press with a slight movement selects the block and keeps its times", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Montag, 07:00 bis 22:00", "06:40", "22:00");
  await block(page, "Dienstag, 07:00 bis 22:00").click();
  const monday = block(page, "Montag, 06:40 bis 22:00");
  await monday.scrollIntoViewIfNeeded();
  const box = (await monday.boundingBox())!;
  const [x, y] = [box.x + box.width / 2, box.y + box.height / 2];
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + 1, y);
  await page.mouse.up();
  await expect(monday).toHaveAttribute("aria-pressed", "true");
  // A drag back to where it began gives the times from before, too.
  await page.mouse.down();
  await page.mouse.move(x + 60, y, { steps: 5 });
  await expect(monday).toHaveCount(0);
  await page.mouse.move(x + 1, y, { steps: 5 });
  await page.mouse.up();
  await expect(monday).toBeVisible();
});

// Spec web-admin: "Scrolling over the week grid" › Swipe over the blocks on a phone.
test("A swipe over a block scrolls the page", async ({ browser, browserName }) => {
  test.skip(browserName !== "chromium", "only Chromium synthesizes touch gestures");
  const context = await browser.newContext({ viewport: { width: 360, height: 640 }, hasTouch: true });
  const page = await context.newPage();
  await openSettings(page);
  const wednesday = block(page, "Mittwoch, 07:00 bis 22:00");
  await wednesday.scrollIntoViewIfNeeded();
  const box = (await wednesday.boundingBox())!;
  const before = await page.evaluate(() => window.scrollY);
  const cdp = await context.newCDPSession(page);
  const point = (dx: number, dy: number) => ({
    touchPoints: [{ x: box.x + box.width / 2 + dx, y: box.y + box.height / 2 + dy }],
  });
  await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", ...point(0, 0) });
  // Up, with the drift to the side a thumb has.
  for (let i = 1; i <= 12; i++)
    await cdp.send("Input.dispatchTouchEvent", { type: "touchMove", ...point(i, -15 * i) });
  await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(before + 50);
  await expect(wednesday).toBeVisible();
  await context.close();
});

// Spec web-admin: "Typed times that give no block" › Start typed first, Left invalid.
test("A typed time that gives no block stays with a message and blocks saving", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Montag, 07:00 bis 22:00", "08:00", "09:00");
  const [start, end] = [page.getByLabel("An um"), page.getByLabel("Aus um")];
  await start.fill("16:00");
  await expect(page.getByRole("alert")).toHaveText("Die Zeit „Aus um“ muss nach „An um“ liegen.");
  await expect(start).toHaveValue("16:00");
  await expect(save(page)).toBeDisabled();
  await end.fill("22:30");
  await expect(page.getByRole("alert")).toHaveCount(0);
  await expect(block(page, "Montag, 16:00 bis 22:30")).toBeVisible();
  expect((await savedWeek(page)).monday!.windows).toEqual(["16:00-22:30"]);

  await start.fill("23:00");
  await expect(save(page)).toBeDisabled();
  await page.getByRole("button", { name: "Änderungen verwerfen" }).click();
  await expect(page.getByRole("alert")).toHaveCount(0);
  await expect(start).toHaveValue("16:00");
  await expect(end).toHaveValue("22:30");
});

/** The middle of [target] and the width of its day's row, once it is in view. */
async function place(target: ReturnType<typeof block>) {
  await target.scrollIntoViewIfNeeded();
  const box = (await target.boundingBox())!;
  const row = (await target.locator("..").boundingBox())!;
  return { box, x: box.x + box.width / 2, y: box.y + box.height / 2, hour: row.width / 24 };
}

// Spec web-admin: "Resizing short blocks" › One hour with the mouse.
test("A block of one hour is resized at its ends with the mouse", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Montag, 07:00 bis 22:00", "08:00", "09:00");
  const { box, x, y, hour } = await place(block(page, "Montag, 08:00 bis 09:00"));
  expect(box.width).toBeLessThan(30);
  const right = box.x + box.width - 3;
  await page.mouse.move(right, y);
  await page.mouse.down();
  await page.mouse.move(right + hour, y, { steps: 5 });
  await page.mouse.up();
  await expect(block(page, "Montag, 08:00 bis 10:00")).toBeVisible();
  await page.mouse.move(box.x + 3, y);
  await page.mouse.down();
  await page.mouse.move(box.x + 3 - hour, y, { steps: 5 });
  await page.mouse.up();
  await expect(block(page, "Montag, 07:00 bis 10:00")).toBeVisible();
  // Its middle still moves it.
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + hour, y, { steps: 5 });
  await page.mouse.up();
  await expect(block(page, "Montag, 08:00 bis 11:00")).toBeVisible();
  // The grip at the selected block's end sticks out of it and belongs to that end.
  const grown = (await block(page, "Montag, 08:00 bis 11:00").boundingBox())!;
  await page.mouse.move(grown.x + grown.width + 2, y);
  await page.mouse.down();
  await page.mouse.move(grown.x + grown.width + 2 + hour, y, { steps: 5 });
  await page.mouse.up();
  await expect(block(page, "Montag, 08:00 bis 12:00")).toBeVisible();
});

// Spec web-admin: "Touching short blocks" › Finger beside a block of 15 minutes; "Resizing short blocks" › One hour
// with a finger.
test("A finger hits a short block beside it and drags its end", async ({ browser, browserName }) => {
  const context = await browser.newContext({ viewport: { width: 360, height: 800 }, hasTouch: true });
  const page = await context.newPage();
  await openSettings(page);
  await setTimes(page, "Mittwoch, 07:00 bis 22:00", "12:00", "12:15");
  const short = block(page, "Mittwoch, 12:00 bis 12:15");
  for (const dx of [-15, 15]) {
    await block(page, "Dienstag, 07:00 bis 22:00").tap();
    await expect(short).toHaveAttribute("aria-pressed", "false");
    const { x, y } = await place(short);
    await page.touchscreen.tap(x + dx, y);
    await expect(short).toHaveAttribute("aria-pressed", "true");
  }
  // A tap changes nothing.
  await expect(short).toBeVisible();

  if (browserName === "chromium") {
    // Only Chromium synthesizes touch gestures.
    await setTimes(page, "Mittwoch, 12:00 bis 12:15", "08:00", "09:00");
    const { x, y, hour } = await place(block(page, "Mittwoch, 08:00 bis 09:00"));
    const cdp = await context.newCDPSession(page);
    const at = (dx: number) => ({ touchPoints: [{ x: x + 14 + dx, y }] });
    await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", ...at(0) });
    for (let i = 1; i <= 6; i++)
      await cdp.send("Input.dispatchTouchEvent", { type: "touchMove", ...at((i / 6) * 3 * hour) });
    await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
    await expect(block(page, "Mittwoch, 08:00 bis 12:00")).toBeVisible();
  }
  await context.close();
});

// Spec web-admin: "One block per Delete" › Delete held down.
test("Delete held down removes one block and leaves the focus at the day", async ({ page }) => {
  await openSettings(page);
  await setTimes(page, "Montag, 07:00 bis 22:00", "06:00", "07:00");
  const add = page.getByRole("button", { name: "Block am Montag hinzufügen" });
  await add.click();
  await add.click();
  const monday = page.getByRole("button", { name: /^Montag, / });
  await expect(monday).toHaveCount(3);
  await block(page, "Montag, 06:00 bis 07:00").focus();
  // The repeated `down` of a held key.
  for (let i = 0; i < 4; i++) await page.keyboard.down("Delete");
  await page.keyboard.up("Delete");
  await expect(add).toBeFocused();
  await expect(monday).toHaveCount(2);
  // Pressed again without a block in focus: nothing.
  await page.keyboard.press("Delete");
  await expect(monday).toHaveCount(2);
  // The button of the panel leaves the focus there, too.
  await block(page, "Montag, 08:00 bis 09:00").click();
  await page.getByRole("button", { name: "Block löschen" }).click();
  await expect(monday).toHaveCount(1);
  await expect(add).toBeFocused();
});

// Spec web-admin: "Browser shortcuts in the week grid". Ctrl instead of Alt, which would leave the page.
test("A shortcut of the browser does not move the block", async ({ page }) => {
  await openSettings(page);
  const monday = block(page, "Montag, 07:00 bis 22:00");
  await monday.focus();
  await page.keyboard.press("Control+ArrowRight");
  await page.keyboard.press("Control+Delete");
  await expect(monday).toBeFocused();
  await page.keyboard.press("ArrowRight");
  await expect(block(page, "Montag, 07:15 bis 22:15")).toBeFocused();
});

// Spec web-admin: "Errors of the week fields for screen readers".
test("The time fields of overlapping blocks are marked as invalid with the day's message", async ({
  page,
}) => {
  await openSettings(page);
  await block(page, "Montag, 07:00 bis 22:00").click();
  const [start, end] = [page.getByLabel("An um"), page.getByLabel("Aus um")];
  await expect(start).toHaveAttribute("aria-invalid", "false");
  await page.getByRole("button", { name: "Block am Montag hinzufügen" }).click();
  await start.fill("21:00");
  await end.fill("23:00");
  for (const field of [start, end]) {
    await expect(field).toHaveAttribute("aria-invalid", "true");
    await expect(field).toHaveAccessibleDescription("Montag: Blöcke dürfen sich nicht überschneiden.");
  }
});
