import { expect, test, type Page } from "@playwright/test";
import { auctionState, call, seedRoom } from "./support/seed.mjs";
import { auctionUrl, contextFor, sleep, type Fixture } from "./support/helpers";
import { MOCKS, ensureDir, mockShot, pair, type Frame } from "./support/mocks";

// T-27/AC-17 (bid-timer): the lot timer in a real browser: the Room settings Squad rules row, the
// Controls row and Lot timer sheet, the manager notice, a new tab and a stale tab. Pictures land in
// test-results/lot-timer at 390 and 1440, named <size>-<screen>.png, and with E2E_MOCKS set each gets
// a pair-<size>-<screen>.png beside its design source frame (App Screens 8r, Explorations 3ah, 3ai).

const OUT = "test-results/lot-timer";
const SIZES = [
  { name: "390", width: 390, height: 844 },
  { name: "1440", width: 1440, height: 900 },
];

const FRAME: Record<string, Frame> = {
  "settings-squad": { page: "App Screens", id: "8r" },
  "timer-sheet": { page: "Auction Explorations", id: "3ah" },
  "timer-notice": { page: "Auction Explorations", id: "3ai" },
};

async function shoot(page: Page, size: string, name: string) {
  ensureDir(OUT);
  await page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });
  await page.waitForTimeout(500);
  const ours = `${OUT}/${size}-${name}.png`;
  await page.screenshot({ path: ours });
  const frame = FRAME[name];
  if (MOCKS && frame) {
    const mock = `${OUT}/mock-${size}-${name}.png`;
    if (await mockShot(page.context().browser()!, frame, Number(size), mock)) await pair(page.context().browser()!, ours, mock, `${OUT}/pair-${size}-${name}.png`, Number(size));
  }
}

const control = (fx: Fixture, action: string, extra: Record<string, unknown> = {}) =>
  call(fx.commissioner, "POST", `/api/rooms/${fx.roomId}/auction/controls`, { intentId: crypto.randomUUID(), action, ...extra });

async function waitLive(fx: Fixture) {
  for (let i = 0; i < 80; i++) {
    const s = await auctionState(fx);
    if (s.phase === "live" && s.lotOpen) return;
    await sleep(100);
  }
  throw new Error("auction did not go live");
}

const setupUrl = (fx: Fixture) => `/rooms/${fx.roomId}/setup?section=squad`;
const readConfig = async (fx: Fixture) => (await call(fx.commissioner, "GET", `/api/rooms/${fx.roomId}`)).body;

for (const size of SIZES) {
  const vp = { width: size.width, height: size.height };

  test(`Room settings Squad rules: the Lot timer row saves, a new tab and a stale tab at ${size.name}`, async ({ browser }) => {
    test.setTimeout(240_000);
    const fx = await seedRoom({ managers: 2, schedule: false, lot: 10 });
    const boss = await (await contextFor(browser, fx.commissioner, vp)).newPage();
    await boss.goto(setupUrl(fx));
    const row = boss.getByTestId("lot-timer-row");
    await expect(row).toBeVisible();
    await expect(row).toContainText("Lot timer");
    await expect(row).toContainText("10s");
    await shoot(boss, size.name, "settings-squad");

    // A stale tab opened before the save.
    const stale = await (await contextFor(browser, fx.commissioner, vp)).newPage();
    await stale.goto(setupUrl(fx));
    await expect(stale.getByTestId("lot-timer-row")).toContainText("10s");

    // Bounds: the stepper stops at 5 and 30.
    const dec = row.getByRole("button", { name: /Decrease Lot timer|Decrease/ });
    const inc = row.getByRole("button", { name: /Increase Lot timer|Increase/ });
    for (let i = 0; i < 8; i++) if (await dec.isEnabled()) await dec.click();
    await expect(row).toContainText("5s");
    await expect(dec).toBeDisabled();
    for (let i = 0; i < 30; i++) if (await inc.isEnabled()) await inc.click();
    await expect(row).toContainText("30s");
    await expect(inc).toBeDisabled();
    for (let i = 0; i < 15; i++) await dec.click();
    await expect(row).toContainText("15s");

    await boss.getByRole("button", { name: "Next", exact: true }).click();
    await expect.poll(async () => (await readConfig(fx)).config.lotSeconds).toBe(15);

    // A new tab reads the saved value; the stale tab saves over a newer version and keeps the server's.
    const fresh = await (await contextFor(browser, fx.commissioner, vp)).newPage();
    await fresh.goto(setupUrl(fx));
    await expect(fresh.getByTestId("lot-timer-row")).toContainText("15s");
    await stale.getByTestId("lot-timer-row").getByRole("button", { name: /Increase/ }).click();
    await stale.getByRole("button", { name: "Next", exact: true }).click();
    await expect(stale.getByText("Someone saved changes while you were editing.")).toBeVisible();
    await expect(stale.getByTestId("lot-timer-row")).toContainText("15s");
    expect((await readConfig(fx)).config.lotSeconds).toBe(15);
  });

  test(`Controls Lot timer sheet, the manager notice, a new tab and a stale tab at ${size.name}`, async ({ browser }) => {
    test.setTimeout(240_000);
    const fx = await seedRoom({ managers: 2, startInSec: 3600, lot: 30, gap: 2 });
    await control(fx, "start_now");
    await waitLive(fx);
    const boss = await (await contextFor(browser, fx.commissioner, vp)).newPage();
    const manager = await (await contextFor(browser, fx.managers[0].cookie, vp)).newPage();
    const staleBoss = await (await contextFor(browser, fx.commissioner, vp)).newPage();
    for (const p of [boss, manager, staleBoss]) await p.goto(auctionUrl(fx));
    await expect(manager.getByTestId("lot-card")).toBeVisible();
    await expect(manager.getByTestId("controls-chip")).toHaveCount(0);

    // Controls row, then the sheet.
    await boss.getByTestId("controls-chip").click();
    await expect(boss.getByTestId("control-timer")).toBeVisible();
    await expect(boss.getByTestId("control-timer")).toContainText("30s now");
    await shoot(boss, size.name, "controls-list");
    await boss.getByTestId("control-timer").click();
    const sheet = boss.getByTestId("timer-sheet");
    await expect(sheet).toBeVisible();
    await expect(boss.getByTestId("timer-picked")).toHaveText("30s");
    await expect(boss.getByRole("button", { name: "Set to 30s" })).toBeDisabled();
    await expect(boss.getByTestId("timer-keeps")).toContainText("30s");
    for (let i = 0; i < 20; i++) await boss.getByRole("button", { name: "Decrease Lot timer" }).click();
    await expect(boss.getByTestId("timer-picked")).toHaveText("10s");
    await shoot(boss, size.name, "timer-sheet");

    // The stale tab opens its sheet at the old value before the change.
    await staleBoss.getByTestId("controls-chip").click();
    await staleBoss.getByTestId("control-timer").click();
    await expect(staleBoss.getByTestId("timer-sheet")).toBeVisible();

    // Set: the lot on the block keeps its 30s clock, the manager sees the notice, the state holds 10.
    await boss.getByRole("button", { name: "Set to 10s" }).click();
    await expect(boss.getByTestId("timer-sheet")).toHaveCount(0);
    await expect.poll(async () => (await auctionState(fx)).config.lotSeconds).toBe(10);
    expect((await auctionState(fx)).config.openLotSeconds).toBe(30);
    const notice = manager.getByTestId("notice-admin");
    await expect(notice).toBeVisible();
    await expect(notice).toContainText("10");
    await shoot(manager, size.name, "timer-notice");

    // A new tab and a reload show the new value and no notice (the notice is for the live change only).
    const fresh = await (await contextFor(browser, fx.managers[1].cookie, vp)).newPage();
    await fresh.goto(auctionUrl(fx));
    await expect(fresh.getByTestId("lot-card")).toBeVisible();
    await expect(fresh.getByTestId("notice-admin")).toHaveCount(0);
    await manager.reload();
    await expect(manager.getByTestId("lot-card")).toBeVisible();
    await expect(manager.getByTestId("notice-admin")).toHaveCount(0);

    // The stale sheet follows the server: the value in force is now 10, so 10 is no change.
    await expect(staleBoss.getByTestId("timer-sheet")).toContainText("Now 10s");
    await expect(staleBoss.getByRole("button", { name: "Set to 30s" })).toBeEnabled();
    for (let i = 0; i < 20; i++) await staleBoss.getByRole("button", { name: "Decrease Lot timer" }).click();
    await expect(staleBoss.getByRole("button", { name: "Set to 10s" })).toBeDisabled();
    // The same value again is refused unchanged and nothing is written.
    const before = (await call(fx.commissioner, "GET", `/api/rooms/${fx.roomId}/auction/events?after=0`)).body.events.length;
    expect((await control(fx, "lot_timer", { seconds: 10 })).body).toMatchObject({ outcome: "rejected", reason: "unchanged" });
    expect((await call(fx.commissioner, "GET", `/api/rooms/${fx.roomId}/auction/events?after=0`)).body.events.length).toBe(before);
    // Out of range and a manager are refused.
    expect((await control(fx, "lot_timer", { seconds: 31 })).status).toBe(400);
    expect((await call(fx.managers[0].cookie, "POST", `/api/rooms/${fx.roomId}/auction/controls`, { intentId: crypto.randomUUID(), action: "lot_timer", seconds: 12 })).status).toBe(403);
  });
}
