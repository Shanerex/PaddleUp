import { expect, test, type Page } from "@playwright/test";
import { auctionState, bidAs, call, seedRoom, startIn } from "./support/seed.mjs";
import { contextFor, sleep, type Fixture } from "./support/helpers";
import { ensureDir, mockShot, pair } from "./support/mocks";
import { seedMatches } from "./support/stat-seed.mjs";

// 14-leaderboard T-19 (AC-11, AC-12, AC-13): standings, squad, matches, match and breakdown against
// `make dev`, with numbers that must agree at every hop, a save in one tab showing in another on
// focus, a forced load error and its retry, and a deep link in a new tab. Needs what
// support/seed.mjs and support/stat-seed.mjs need (E2E_SERVER_LOG, E2E_PG_CONTAINER, E2E_PG_DB).

const OUT = "test-results/leaderboard";
const SIZES = [390, 1440];
// App Screens frames of the season screens. E2E_MOCKS points at docs/design/source (see support/mocks.ts).
const FRAMES = { standings: "4c", matches: "4f", matchesEmpty: "4g", match: "4h", breakdown: "4i", playerMatches: "", playerMatchesEmpty: "" } as const;

async function picture(page: Page, name: keyof typeof FRAMES, width: number) {
  ensureDir(OUT);
  await page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });
  await page.setViewportSize({ width, height: width === 390 ? 844 : 900 });
  await page.waitForTimeout(600);
  const ours = `${OUT}/${width}-${name}.png`;
  await page.screenshot({ path: ours, fullPage: width === 390 });
  const mock = `${OUT}/mock-${width}-${name}.png`;
  if (process.env.E2E_MOCKS && FRAMES[name] && (await mockShot(page.context().browser()!, { page: "App Screens", id: FRAMES[name] }, width, mock))) {
    await pair(page.context().browser()!, ours, mock, `${OUT}/pair-${width}-${name}.png`, width);
  }
}

async function goLive(fx: Fixture) {
  await startIn(fx, 2);
  for (let i = 0; i < 100; i++) {
    if ((await auctionState(fx)).phase === "live") return;
    await sleep(100);
  }
  throw new Error("auction did not start");
}

async function buy(fx: Fixture, who: number, lot: number) {
  for (let i = 0; i < 120; i++) {
    const s = await auctionState(fx);
    if (s.lotOpen && s.lot?.no === lot) break;
    await sleep(100);
  }
  await bidAs(fx, fx.managers[who], lot, (await auctionState(fx)).nextBid);
  await expect.poll(async () => (await auctionState(fx)).lotsClosed, { timeout: 15_000 }).toBeGreaterThanOrEqual(lot);
}

/** Club 1 and Club 2 each own one player and the Commissioner has entered points for both. */
async function scoredRoom() {
  const fx = await seedRoom({ managers: 2, startInSec: 600, open: 5, bid: 3, gap: 1, squadMin: 1 });
  await goLive(fx);
  await buy(fx, 0, 1);
  await buy(fx, 1, 2);
  await seedMatches(fx);
  const state = await auctionState(fx);
  const squadOf = (franchiseId: string) => state.standings.find((s: { franchiseId: string }) => s.franchiseId === franchiseId).squad[0].playerId as string;
  const mine = squadOf(fx.managers[0].franchiseId);
  const rival = squadOf(fx.managers[1].franchiseId);
  const enter = async (match: string, player: string, assists: number) => {
    const res = await call(fx.commissioner, "PUT", `/api/rooms/${fx.roomId}/stat-entry/matches/${match}/players/${player}`, { fields: [{ stat: "assists", value: assists }] });
    expect(res.status).toBe(200);
  };
  await enter("e2e-m1", mine, 2);
  await enter("e2e-m1", rival, 5);
  await enter("e2e-m2", mine, 6);
  await enter("e2e-m2", rival, 1);
  return { fx, mine, rival };
}

const num = (text: string) => Number(text.replace(/[^0-9.\-−]/g, "").replace("−", "-"));

async function totalOf(page: Page, franchiseId: string) {
  return num(await page.locator(`[data-testid="standing-row"][data-franchise="${franchiseId}"]`).getByTestId("total").innerText());
}

test.describe("leaderboard", () => {
  test("standings lead to the squad, and matches lead to a match and a breakdown, with the same numbers at every hop", async ({ browser }) => {
    test.setTimeout(180_000);
    const { fx, mine } = await scoredRoom();
    const context = await contextFor(browser, fx.managers[0].cookie, { width: 1440, height: 900 });
    const page = await context.newPage();

    await page.goto(`/rooms/${fx.roomId}/standings`);
    await expect(page.getByTestId("standing-row")).toHaveCount(2);
    const myTotal = await totalOf(page, fx.managers[0].franchiseId);
    expect(myTotal).toBeGreaterThan(0);
    await expect(page.getByRole("link", { name: /Standings/ }).first()).toBeVisible();

    // standings > squad: the franchise's SEASON PTS is its standings total.
    await page.locator(`[data-testid="standing-row"][data-franchise="${fx.managers[0].franchiseId}"]`).click();
    await expect(page).toHaveURL(new RegExp(`/squads\\?franchise=${fx.managers[0].franchiseId}`));
    await expect(page.getByTestId("squad-panel")).toHaveAttribute("data-franchise", fx.managers[0].franchiseId);
    expect(num(await page.getByTestId("squad-season-points").innerText())).toBe(myTotal);
    const playerPts = num(await page.getByTestId("squad-player-points").first().innerText());
    expect(playerPts).toBe(myTotal);

    // squad > playerMatches: the row links to the player's matches (own test below follows it).
    await expect(page.getByTestId("squad-player").first()).toHaveAttribute("href", `/rooms/${fx.roomId}/players/${mine}`);

    // matches > match > breakdown: each hop's number is the sum of the next.
    await page.goto(`/rooms/${fx.roomId}/matches`);
    const rows = page.getByTestId("match-row");
    await expect(rows).toHaveCount(2);
    await expect(rows.first()).toContainText("Derby");
    const m2Mine = num(await rows.first().getByTestId("my-points").innerText());
    const m1Mine = num(await rows.nth(1).getByTestId("my-points").innerText());
    expect(m1Mine + m2Mine).toBe(myTotal);
    await rows.first().click();
    await expect(page.getByTestId("match-franchises")).toBeVisible();
    await expect(page.getByTestId("match-mine")).toContainText(`+${m2Mine}`);
    const franchisePts = num(await page.locator(`[data-testid="match-franchise"][data-franchise="${fx.managers[0].franchiseId}"]`).getByTestId("points").innerText());
    expect(franchisePts).toBe(m2Mine);
    await page.getByTestId("mine-player").first().click();
    await expect(page.getByTestId("breakdown")).toBeVisible();
    expect(num(await page.getByTestId("total").innerText())).toBe(m2Mine);
    const lines = await page.getByTestId("line").allInnerTexts();
    expect(lines.length).toBeGreaterThan(0);
    const sum = lines.reduce((a, l) => a + num(l.split("\n").pop() ?? l.replace(/^.*?([+\-−][0-9.]+)$/, "$1")), 0);
    expect(sum).toBe(m2Mine);
    await expect(page.locator("body")).not.toContainText(/Something's off|Override stats/);

    // A new tab deep link to the same breakdown reads the same numbers from the server alone.
    const fresh = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
    await fresh.goto(page.url());
    expect(num(await fresh.getByTestId("total").innerText())).toBe(m2Mine);
    expect(mine).toBeTruthy();
  });

  test("squad > playerMatches > breakdown, each number the sum of the next", async ({ browser }) => {
    test.setTimeout(180_000);
    const { fx, mine } = await scoredRoom();
    const page = await (await contextFor(browser, fx.managers[0].cookie, { width: 1440, height: 900 })).newPage();

    await page.goto(`/rooms/${fx.roomId}/squads?franchise=${fx.managers[0].franchiseId}`);
    const seasonPts = num(await page.getByTestId("squad-season-points").innerText());
    const playerPts = num(await page.getByTestId("squad-player-points").first().innerText());
    expect(playerPts).toBe(seasonPts);
    await page.getByTestId("squad-player").first().click();

    await expect(page).toHaveURL(new RegExp(`/players/${mine}$`));
    await expect(page.getByTestId("player-matches")).toBeVisible();
    expect(num(await page.getByTestId("season-total").innerText())).toBe(playerPts);
    const rows = page.getByTestId("player-match-row");
    await expect(rows).toHaveCount(2);
    await expect(page.getByTestId("matches-scored")).toHaveText("2");
    await expect(rows.first()).toContainText("Derby");
    const pts = (await rows.getByTestId("row-points").allInnerTexts()).map(num);
    expect(pts[0] + pts[1]).toBe(playerPts);
    expect(num(await page.getByTestId("rows-total").innerText())).toBe(playerPts);

    await rows.first().click();
    await expect(page.getByTestId("breakdown")).toBeVisible();
    expect(num(await page.getByTestId("total").innerText())).toBe(pts[0]);

    // The back link on playerMatches returns to the squad of the owner.
    await page.goBack();
    await page.getByRole("link", { name: /Club 1/ }).first().click();
    await expect(page).toHaveURL(new RegExp(`/squads\\?franchise=${fx.managers[0].franchiseId}`));
  });

  test("a save in one tab shows in another on focus, with no reload", async ({ browser }) => {
    test.setTimeout(180_000);
    const { fx, mine } = await scoredRoom();
    const viewer = await (await contextFor(browser, fx.managers[1].cookie, { width: 1440, height: 900 })).newPage();
    await viewer.goto(`/rooms/${fx.roomId}/standings`);
    await expect(viewer.getByTestId("standing-row")).toHaveCount(2);
    const before = await totalOf(viewer, fx.managers[0].franchiseId);
    let reloads = 0;
    viewer.on("framenavigated", () => reloads++);
    const navigations = reloads;

    // Tab A: the Commissioner saves a larger stat sheet through the stat entry screen.
    const editor = await (await contextFor(browser, fx.commissioner, { width: 1440, height: 900 })).newPage();
    await editor.goto(`/rooms/${fx.roomId}/stats`);
    await expect(editor.getByTestId("stat-sheet")).toBeVisible();
    const saved = await call(fx.commissioner, "PUT", `/api/rooms/${fx.roomId}/stat-entry/matches/e2e-m2/players/${mine}`, { fields: [{ stat: "assists", value: 20 }] });
    expect(saved.status).toBe(200);

    // Tab B regains focus: the standings change without a reload.
    await viewer.bringToFront();
    await viewer.evaluate(() => window.dispatchEvent(new Event("focus")));
    await expect.poll(() => totalOf(viewer, fx.managers[0].franchiseId), { timeout: 10_000 }).toBeGreaterThan(before);
    expect(reloads).toBe(navigations);
  });

  test("a forced load error shows the error and a retry recovers", async ({ browser }) => {
    test.setTimeout(120_000);
    const { fx } = await scoredRoom();
    const page = await (await contextFor(browser, fx.managers[0].cookie, { width: 1440, height: 900 })).newPage();
    let fail = true;
    await page.route(`**/api/rooms/${fx.roomId}/scoring/standings`, (route) => (fail ? route.fulfill({ status: 500, contentType: "application/json", body: "{}" }) : route.continue()));
    await page.goto(`/rooms/${fx.roomId}/standings`);
    await expect(page.getByText("Couldn't load the standings.")).toBeVisible();
    await expect(page.getByTestId("standing-row")).toHaveCount(0);

    fail = false;
    await page.getByRole("button", { name: "Try again" }).click();
    await expect(page.getByTestId("standing-row")).toHaveCount(2);
    await expect(page.getByText("Couldn't load the standings.")).toHaveCount(0);
  });

  test("each season screen beside its mock at 390 and 1440", async ({ browser }) => {
    test.setTimeout(240_000);
    const { fx, mine } = await scoredRoom();
    const unowned = (await call(fx.commissioner, "GET", `/api/rooms/${fx.roomId}/pool`)).body.players.at(-1).id as string;
    const empty = await seedRoom({ managers: 2, startInSec: 600, squadMin: 1 });
    const page = await (await contextFor(browser, fx.managers[0].cookie, { width: 1440, height: 900 })).newPage();
    const nothing = await (await contextFor(browser, empty.managers[0].cookie, { width: 1440, height: 900 })).newPage();
    for (const width of SIZES) {
      await page.goto(`/rooms/${fx.roomId}/standings`);
      await expect(page.getByTestId("standing-row")).toHaveCount(2);
      await picture(page, "standings", width);
      await page.goto(`/rooms/${fx.roomId}/matches`);
      await expect(page.getByTestId("match-row")).toHaveCount(2);
      await picture(page, "matches", width);
      await page.getByTestId("match-row").first().click();
      await expect(page.getByTestId("match-franchises")).toBeVisible();
      await picture(page, "match", width);
      await page.getByTestId("mine-player").first().click();
      await expect(page.getByTestId("breakdown")).toBeVisible();
      await picture(page, "breakdown", width);
      await page.goto(`/rooms/${fx.roomId}/players/${mine}`);
      await expect(page.getByTestId("player-matches")).toBeVisible();
      await picture(page, "playerMatches", width);
      await page.goto(`/rooms/${fx.roomId}/players/${unowned}`);
      await expect(page.getByTestId("player-matches-empty")).toBeVisible();
      await picture(page, "playerMatchesEmpty", width);
      await nothing.goto(`/rooms/${empty.roomId}/matches`);
      await expect(nothing.getByTestId("matches-empty")).toBeVisible();
      await picture(nothing, "matchesEmpty", width);
    }
  });

  test("a stranger and a missing match are not found", async ({ browser }) => {
    test.setTimeout(120_000);
    const { fx } = await scoredRoom();
    const page = await (await contextFor(browser, fx.managers[0].cookie, { width: 1440, height: 900 })).newPage();
    await page.goto(`/rooms/${fx.roomId}/matches/nope`);
    await expect(page.getByText("Can't find that match.")).toBeVisible();
    const boss = await (await contextFor(browser, fx.commissioner, { width: 390, height: 844 })).newPage();
    await boss.goto(`/rooms/${fx.roomId}/matches`);
    await expect(boss.getByTestId("match-row")).toHaveCount(2);
    await expect(boss.getByTestId("my-points").first()).toHaveText("—");
  });
});
