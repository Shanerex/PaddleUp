import { expect, test, type Page } from "@playwright/test";
import { auctionState, bidAs, call, seedRoom } from "./support/seed.mjs";
import { auctionUrl, contextFor, sleep, type Fixture } from "./support/helpers";
import { MOCKS, ensureDir, mockShot, pair, type Frame } from "./support/mocks";

// 19-auction-summary T-6 (AC-2 to AC-5): the Auction tab after the hammer, against a real server: the
// summary for the Commissioner and for a manager, Resolve with an assign and with a waiver, a stale
// sheet and a new tab, the audit log, and 390 and 1440 pictures beside the design source. Pictures
// land in test-results/summary as <size>-<name>.png, mock-<size>-<name>.png and pair-<size>-<name>.png
// (ours left, mock right). E2E_MOCKS is where docs/design/source is served (see support/mocks.ts).

const OUT = "test-results/summary";
const SIZES = [
  { name: "390", width: 390, height: 844 },
  { name: "1440", width: 1440, height: 900 },
];
const FRAME: Record<string, Frame> = {
  "summary-commish": { page: "App Screens", id: "9k" },
  "summary-resolve": { page: "App Screens", id: "9l" },
  "summary-manager": { page: "App Screens", id: "9m" },
  "summary-clear": { page: "App Screens", id: "9n" },
};

const control = (fx: Fixture, action: string) => call(fx.commissioner, "POST", `/api/rooms/${fx.roomId}/auction/controls`, { intentId: crypto.randomUUID(), action });

async function waitPhase(fx: Fixture, phase: string, ms = 8000) {
  for (let i = 0; i < ms / 100; i++) {
    if ((await auctionState(fx)).phase === phase) return;
    await sleep(100);
  }
  throw new Error(`auction did not reach ${phase}`);
}

/** Lot 1 sold to the first manager, every other lot skipped as it opens, then the Commissioner ends the auction. */
async function toEnded(fx: Fixture) {
  await control(fx, "start_now");
  await waitPhase(fx, "live");
  let bid = false;
  for (let i = 0; i < 600; i++) {
    const s = await auctionState(fx);
    if (s.phase === "main_done") break;
    if (s.phase === "live" && s.lotOpen) {
      if (s.lot.no === 1) {
        if (!bid) {
          await bidAs(fx, fx.managers[0], 1, s.nextBid);
          bid = true;
        }
      } else if (s.currentBid === 0) {
        await control(fx, "skip");
      }
    }
    await sleep(100);
  }
  expect((await control(fx, "end_auction")).body).toMatchObject({ outcome: "accepted" });
  await waitPhase(fx, "ended");
}

const seed = (managers: number) => seedRoom({ managers, startInSec: 3600, open: 60, bid: 3, gap: 0, squadMin: 1, squadMax: 20, roleMinimums: { gk: 1 } });

async function shoot(page: Page, name: string) {
  ensureDir(OUT);
  for (const size of SIZES) {
    await page.setViewportSize({ width: size.width, height: size.height });
    await page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });
    await page.waitForTimeout(500);
    const ours = `${OUT}/${size.name}-${name}.png`;
    await page.screenshot({ path: ours });
    const frame = FRAME[name];
    if (MOCKS && frame) {
      const mock = `${OUT}/mock-${size.name}-${name}.png`;
      if (await mockShot(page.context().browser()!, frame, size.width, mock)) await pair(page.context().browser()!, ours, mock, `${OUT}/pair-${size.name}-${name}.png`, size.width);
    }
  }
  await page.setViewportSize({ width: 390, height: 844 });
}

const summaryOf = async (fx: Fixture) => (await call(fx.commissioner, "GET", `/api/rooms/${fx.roomId}/auction/summary`)).body;

test("the summary, Resolve both ways, a stale sheet, a new tab and the audit log", async ({ browser }) => {
  test.setTimeout(300_000);
  const fx = await seed(3);
  await toEnded(fx);

  // The server says who is flagged: two franchises have no player, so no keeper.
  const before = await summaryOf(fx);
  expect(before).toMatchObject({ lots: 40, sold: 1, unsold: 39, openFlags: 2 });

  const boss = await (await contextFor(browser, fx.commissioner)).newPage();
  const flagged = await (await contextFor(browser, fx.managers[1].cookie)).newPage();
  const legal = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
  for (const p of [boss, flagged, legal]) await p.goto(auctionUrl(fx));

  // 9k for the Commissioner, 9m for a manager (no Resolve), and a franchise's row opens its squad.
  await expect(boss.getByTestId("summary")).toBeVisible({ timeout: 20_000 });
  await expect(boss.getByText("Hammer's down")).toBeVisible();
  await expect(boss.getByTestId("summary-banner")).toContainText("2 squads below minimum");
  await expect(boss.getByTestId("resolve-open")).toBeVisible();
  await expect(boss.getByText(/Report Card/)).toHaveCount(0);
  await expect(flagged.getByTestId("summary-banner")).toContainText("2 squads below minimum");
  await expect(flagged.getByTestId("resolve-open")).toHaveCount(0);
  await expect(legal.getByTestId(`summary-row-${fx.managers[0].franchiseId}`)).toContainText("All minimums met");
  await expect(legal.getByTestId("closed-card")).toHaveCount(0);
  await shoot(boss, "summary-commish");
  await shoot(flagged, "summary-manager");
  await legal.getByTestId(`summary-row-${fx.managers[1].franchiseId}`).click();
  await expect(legal).toHaveURL(new RegExp(`/squads\\?franchise=${fx.managers[1].franchiseId}`));

  // 9l: the sheet lists unsold keepers (the gap is a role); the first is ticked.
  await boss.getByTestId("resolve-open").click();
  const sheet = boss.getByTestId("resolve-sheet");
  await expect(sheet).toBeVisible();
  await expect(sheet).toContainText("Fix ");
  const firstOption = sheet.locator('[data-testid^="fix-option-"]').first();
  await expect(firstOption).toHaveAttribute("aria-checked", "true");
  await shoot(boss, "summary-resolve");

  // Assign at base: the sheet closes, the toast confirms, and one flag is left.
  const assignedName = await firstOption.getByTestId("fix-name").innerText();
  await boss.getByTestId("resolve-confirm").click();
  await expect(boss.getByText(`${assignedName} assigned`)).toBeVisible();
  await expect(boss.getByTestId("summary-banner")).toContainText("1 squad below minimum");
  await expect(flagged.getByTestId("summary-banner")).toContainText("1 squad below minimum");
  const afterAssign = await summaryOf(fx);
  expect(afterAssign).toMatchObject({ sold: 2, unsold: 38, openFlags: 1 });

  // A stale sheet: a second Commissioner tab opens the remaining flag, the first waives it, and the
  // second sheet learns it is resolved instead of sending anything.
  const second = await (await contextFor(browser, fx.commissioner)).newPage();
  await second.goto(auctionUrl(fx));
  await second.getByTestId("resolve-open").click();
  await expect(second.getByTestId("resolve-sheet")).toBeVisible();
  await boss.getByTestId("resolve-open").click();
  await boss.getByTestId("waive-option").click();
  await expect(boss.getByTestId("resolve-confirm")).toBeDisabled();
  await boss.getByTestId("waive-reason").fill("No keeper left in the pool");
  await boss.getByTestId("resolve-confirm").click();
  await expect(boss.getByText("Minimum waived", { exact: true })).toBeVisible();
  await expect(boss.getByTestId("summary-banner")).toContainText("No open flags");
  await expect(second.getByTestId("resolve-stale")).toBeVisible({ timeout: 8000 });
  await expect(second.getByTestId("resolve-confirm")).toBeDisabled();
  expect(await summaryOf(fx)).toMatchObject({ openFlags: 0 });

  // A repeated request is refused with nothing written; a manager cannot send one at all.
  const flaggedId = fx.managers.find((m: { franchiseId: string }, i: number) => i > 0 && afterAssign.franchises.find((f: { franchiseId: string; flag: string }) => f.franchiseId === m.franchiseId)?.flag === "open")!.franchiseId;
  const repeat = await call(fx.commissioner, "POST", `/api/rooms/${fx.roomId}/auction/summary/waivers`, { intentId: crypto.randomUUID(), franchiseId: flaggedId, reason: "again" });
  expect(repeat.body).toMatchObject({ outcome: "rejected", reason: "not_flagged" });
  const denied = await call(fx.managers[1].cookie, "POST", `/api/rooms/${fx.roomId}/auction/summary/waivers`, { intentId: crypto.randomUUID(), franchiseId: flaggedId, reason: "mine" });
  expect(denied.status).toBe(403);

  // A new tab shows the settled summary at once, with the waiver on the franchise's row.
  const fresh = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
  await fresh.goto(auctionUrl(fx));
  await expect(fresh.getByTestId(`summary-row-${flaggedId}`)).toHaveAttribute("data-flag", "waived");
  await expect(fresh.getByTestId(`summary-row-${flaggedId}`)).toContainText("Waived: No keeper left in the pool");

  // Both fixes are in the audit log for every member.
  await fresh.goto(`/rooms/${fx.roomId}/audit`);
  await expect(fresh.getByTestId("audit")).toContainText("Commissioner assigned", { timeout: 15_000 });
  await expect(fresh.getByTestId("audit")).toContainText("waived the squad minimum");
  await expect(fresh.getByTestId("audit")).toContainText("No keeper left in the pool");
});

test("every squad legal (9n): assigning the only flag clears the banner for everyone", async ({ browser }) => {
  test.setTimeout(240_000);
  const fx = await seed(2);
  await toEnded(fx);
  const boss = await (await contextFor(browser, fx.commissioner)).newPage();
  const mgr = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
  await boss.goto(auctionUrl(fx));
  await mgr.goto(auctionUrl(fx));
  await expect(boss.getByTestId("summary-banner")).toContainText("1 squad below minimum", { timeout: 20_000 });

  await boss.getByTestId("resolve-open").click();
  await boss.getByTestId("resolve-confirm").click();
  await expect(boss.getByTestId("summary-banner")).toContainText("Every squad is legal");
  await expect(mgr.getByTestId("summary-banner")).toContainText("Every squad is legal", { timeout: 8000 });
  await expect(boss.getByTestId("resolve-open")).toHaveCount(0);
  await shoot(boss, "summary-clear");

  // The Commissioner without Resolve left to do: a later request is stale and nothing changes.
  const state = await summaryOf(fx);
  expect(state.openFlags).toBe(0);
});
