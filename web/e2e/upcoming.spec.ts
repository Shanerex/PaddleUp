import { expect, test, type Browser, type Page } from "@playwright/test";
import { auctionState, seedRoom, skipLot, startIn } from "./support/seed.mjs";
import { contextFor, sleep, type Fixture } from "./support/helpers";
import { MOCKS, ensureDir, mockShot, pair } from "./support/mocks";

// 2026-12-10-upcoming-lots T-5 (AC-3, AC-4): the Up next chip and sheet against a real server. The sheet lists
// what the server's state says, follows a lot change with the sheet open, a new tab and a tab that was offline
// agree with it, a Commissioner observer sees it, and 390 and 1440 pictures sit beside Explorations 3aj
// (mid-set) and 3ak (last set). Pictures land in test-results/upcoming as <size>-<name>.png,
// mock-<size>-<name>.png and pair-<size>-<name>.png (ours left, mock right); the pairs need E2E_MOCKS.

const OUT = "test-results/upcoming";
const SIZES = [
  { name: "390", width: 390, height: 844 },
  { name: "1440", width: 1440, height: 900 },
];

const hideDevBadge = (page: Page) => page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });

async function until(what: string, ok: () => Promise<boolean>, ms = 20000) {
  for (let i = 0; i < ms / 100; i++) {
    if (await ok()) return;
    await sleep(100);
  }
  throw new Error(`timed out: ${what}`);
}

async function goLive(fx: Fixture) {
  await startIn(fx, 2);
  await until("lot 1 open", async () => {
    const s = await auctionState(fx);
    return s.phase === "live" && s.lotOpen && s.lot?.no === 1;
  });
}

/** The lot numbers the server's state lists as upcoming, as text. */
const serverList = async (fx: Fixture) => ((await auctionState(fx)).upcoming as { no: number }[]).map((l) => String(l.no));
const sheetList = (page: Page) => page.getByRole("dialog", { name: /^Up next/ }).getByTestId("upcoming-no").allTextContents();

async function sheetMatchesServer(page: Page, fx: Fixture) {
  await until("sheet equals the server's list", async () => JSON.stringify(await sheetList(page)) === JSON.stringify(await serverList(fx)));
}

/** The Commissioner skips the open lot and the next one opens. */
async function skipToNextLot(fx: Fixture) {
  const before = (await auctionState(fx)).lot.no;
  const res = await skipLot(fx);
  expect(res.body.outcome).toBe("accepted");
  await until("next lot open", async () => {
    const s = await auctionState(fx);
    return s.lotOpen && s.lot.no !== before;
  });
}

async function shoot(page: Page, browser: Browser, name: string, frame: string) {
  ensureDir(OUT);
  await hideDevBadge(page);
  for (const size of SIZES) {
    await page.setViewportSize({ width: size.width, height: size.height });
    await page.waitForTimeout(600);
    const ours = `${OUT}/${size.name}-${name}.png`;
    await page.screenshot({ path: ours });
    if (!MOCKS) continue;
    const mock = `${OUT}/mock-${size.name}-${name}.png`;
    if (await mockShot(browser, { page: "Auction Explorations", id: frame }, size.width, mock)) {
      await pair(browser, ours, mock, `${OUT}/pair-${size.name}-${name}.png`, size.width);
    }
  }
}

test.describe("Up next", () => {
  test.setTimeout(300_000);

  test("the sheet shows the server's list, follows a lot change while open, and a new tab, an offline tab and the Commissioner agree", async ({ browser }) => {
    const fx = await seedRoom({ managers: 2, startInSec: 600, open: 60, bid: 30, gap: 2, squadMin: 3 });
    const me = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
    await me.goto(`/rooms/${fx.roomId}/auction`);
    await goLive(fx);

    // The chip sits between Bids and Squad; the sheet is titled with the server's count and lists its rows.
    await expect(me.getByTestId("upcoming-chip")).toBeVisible({ timeout: 10000 });
    const first = await serverList(fx);
    expect(first.length).toBeGreaterThan(0);
    await me.getByTestId("upcoming-chip").click();
    const sheet = me.getByRole("dialog", { name: `Up next · ${first.length} ${first.length === 1 ? "lot" : "lots"}` });
    await expect(sheet).toBeVisible();
    expect(await sheetList(me)).toEqual(first);
    await expect(sheet.getByTestId("upcoming-group").first()).toContainText("Rest of this set");
    await expect(sheet).toContainText("Play order as it stands.");
    await expect(sheet.getByTestId("upcoming-base").first()).not.toBeEmpty();
    // Read-only: Close is the only button.
    await expect(sheet.getByRole("button")).toHaveCount(1);
    await shoot(me, browser, "mid-set", "3aj");

    // A second tab, opened before the change, goes offline with the sheet open.
    const staleContext = await contextFor(browser, fx.managers[1].cookie);
    const stale = await staleContext.newPage();
    await stale.goto(`/rooms/${fx.roomId}/auction`);
    await stale.getByTestId("upcoming-chip").click();
    await expect(stale.getByRole("dialog", { name: /^Up next/ })).toBeVisible({ timeout: 10000 });
    expect(await sheetList(stale)).toEqual(first);
    await staleContext.setOffline(true);

    // The lot changes with the sheet open: the open sheet follows the server with no reload.
    await skipToNextLot(fx);
    const second = await serverList(fx);
    expect(second).not.toEqual(first);
    await sheetMatchesServer(me, fx);
    expect(await sheetList(me)).toEqual(second);
    await expect(me.getByRole("dialog", { name: /^Up next/ })).toContainText(`Up next · ${second.length}`);

    // The offline tab keeps what it had, then catches up.
    await sleep(1500);
    expect(await sheetList(stale)).toEqual(first);
    await staleContext.setOffline(false);
    await sheetMatchesServer(stale, fx);

    // A new tab shows the same list as the open tab.
    const fresh = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
    await fresh.goto(`/rooms/${fx.roomId}/auction`);
    await fresh.getByTestId("upcoming-chip").click();
    await expect(fresh.getByRole("dialog", { name: /^Up next/ })).toBeVisible({ timeout: 10000 });
    expect(await sheetList(fresh)).toEqual(await sheetList(me));

    // The Commissioner, who has no franchise and only watches, sees the same chip and list.
    const boss = await (await contextFor(browser, fx.commissioner)).newPage();
    await boss.goto(`/rooms/${fx.roomId}/auction`);
    await expect(boss.getByTestId("controls-chip")).toBeVisible({ timeout: 10000 });
    await boss.getByTestId("upcoming-chip").click();
    await expect(boss.getByRole("dialog", { name: /^Up next/ })).toBeVisible();
    expect(await sheetList(boss)).toEqual(second);

    // The pack's own words only.
    const text = (await me.locator("body").innerText()).toLowerCase();
    for (const word of ["cricket", "wicket", "batter", "bowler", "rupee", "₹"]) expect(text).not.toContain(word);

    // The last set: the Commissioner skips on until the server says no set follows.
    let s = await auctionState(fx);
    // (in the last set itself, not in the gap before it: no listed lot is from another set)
    for (let i = 0; i < 60 && !(s.upcomingLastSet && s.lot && s.upcoming.every((r: { set: string }) => r.set === s.lot?.set)); i++) {
      await skipToNextLot(fx);
      s = await auctionState(fx);
    }
    expect(s.upcomingLastSet).toBe(true);
    await me.reload();
    await me.getByTestId("upcoming-chip").click();
    const last = me.getByRole("dialog", { name: /^Up next/ });
    await expect(last.getByTestId("upcoming-last-note")).toContainText("This is the last set of the main round.");
    expect(await sheetList(me)).toEqual(await serverList(fx));
    await shoot(me, browser, "last-set", "3ak");
  });
});
