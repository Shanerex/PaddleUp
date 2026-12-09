import { mkdirSync, readFileSync } from "node:fs";
import { expect, test, type Browser, type Page } from "@playwright/test";
import { auctionState, seedStatsRoom, skipLot, startIn } from "./support/seed.mjs";
import { auctionUrl, contextFor, sleep } from "./support/helpers";

// Lot card career stats (spec 2026-11-24-lot-stats, AC-3 and AC-4): the stats panel replaces the
// photo. Each state is checked on the real auction screen at 390 and 1440 and put beside its mock
// (Auction Explorations 3ab-3ae, served with `python3 -m http.server 8099` in docs/design/source;
// E2E_MOCKS). Pictures land in test-results/shots: stats-<size>-<state>.png (ours),
// stats-mock-<size>-<state>.png and stats-pair-<size>-<state>.png (ours left, mock right).
// The server needs the cricket pack beside the stub pack and PADDLEUP_ADMIN_EMAILS (see seed.mjs).

const MOCKS = process.env.E2E_MOCKS ?? "http://localhost:8099";
const OUT = "test-results/shots";

const STATES: { name: string; mock: string; title: string | null; groups: string[]; values: string[] }[] = [
  { name: "both", mock: "3ab", title: "IPL career · 41 matches", groups: ["batting", "bowling"], values: ["86", "21*", "4/19"] },
  { name: "oneGroup", mock: "3ac", title: "IPL career · 58 matches", groups: ["batting"], values: ["1,412", "92"] },
  { name: "fallback", mock: "3ad", title: "T20I career · 37 matches", groups: ["batting", "bowling"], values: ["804", "77*", "3/22"] },
  { name: "none", mock: "3ae", title: null, groups: [], values: [] },
];

async function mockShot(browser: Browser, id: string, w: number, file: string) {
  const page = await (await browser.newContext({ viewport: { width: 1700, height: 1200 } })).newPage();
  await page.goto(`${MOCKS}/${encodeURIComponent("Auction Explorations.dc.html")}`);
  await page.waitForTimeout(6000);
  const el = page.locator(`[id="${id}"] .sc-host[style*="width: ${w}px"]`).first();
  await el.scrollIntoViewIfNeeded();
  await page.waitForTimeout(400);
  await el.screenshot({ path: file });
  await page.close();
}

async function pair(browser: Browser, ours: string, mock: string, out: string, width: number) {
  const img = (f: string) => `data:image/png;base64,${readFileSync(f).toString("base64")}`;
  const page = await browser.newPage({ viewport: { width: width === 390 ? 840 : 1500, height: width === 390 ? 900 : 480 } });
  const zoom = width === 390 ? 1 : 0.5;
  await page.setContent(
    `<body style="margin:0;display:flex;gap:16px;background:#999;font:12px sans-serif"><div><div>ours</div><img style="zoom:${zoom}" src="${img(ours)}"></div><div><div>mock</div><img style="zoom:${zoom}" src="${img(mock)}"></div></body>`,
  );
  await page.screenshot({ path: out, fullPage: true });
  await page.close();
}

async function expectState(page: Page, state: (typeof STATES)[number]) {
  const panel = page.getByTestId("lot-stats");
  await expect(panel).toBeVisible();
  if (state.title) {
    await expect(page.getByTestId("stats-title")).toHaveText(new RegExp(`^${state.title}$`, "i"));
    await expect(page.getByTestId("stats-empty")).toHaveCount(0);
  } else {
    await expect(page.getByTestId("stats-empty")).toContainText("No stats available for player");
    await expect(page.getByTestId("stats-title")).toHaveCount(0);
  }
  for (const g of ["batting", "bowling"]) {
    await expect(page.getByTestId(`stat-group-${g}`)).toHaveCount(state.groups.includes(g) ? 1 : 0);
  }
  for (const v of state.values) await expect(panel.getByText(v, { exact: true })).toBeVisible();
  await expect(panel.getByText(/LOT \d/)).toBeVisible();
  // The photo slot is gone: nothing on the card is an image.
  await expect(page.getByTestId("lot-card").locator('[role="img"], img')).toHaveCount(0);
}

for (const vp of [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]) {
  test(`lot card career stats at ${vp.width}`, async ({ browser }) => {
    test.setTimeout(240_000);
    mkdirSync(OUT, { recursive: true });
    const fx = await seedStatsRoom({ startInSec: 600 });
    const page = await (await contextFor(browser, fx.managers[0].cookie, vp)).newPage();
    await page.goto(auctionUrl(fx));
    await startIn(fx, 2);
    for (let i = 0; i < 100 && (await auctionState(fx)).phase !== "live"; i++) await sleep(100);

    for (const [i, state] of STATES.entries()) {
      await expect(page.getByTestId("lot-name")).toHaveText(["Jaden Okoro", "Ravi Teja Nair", "Mitchell Harrow", "Arnav Kulkarni"][i], { timeout: 10_000 });
      await expectState(page, state);
      // The server chose the format: the lot the REST snapshot returns carries the same stats.
      const lot = (await auctionState(fx)).lot;
      expect(Boolean(lot.stats)).toBe(state.title !== null);
      await page.waitForTimeout(450);
      const ours = `${OUT}/stats-${vp.width}-${state.name}.png`;
      await page.screenshot({ path: ours });
      // Fits the viewport width: the four-cell rows never push the page sideways.
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
      const mock = `${OUT}/stats-mock-${vp.width}-${state.name}.png`;
      await mockShot(browser, state.mock, vp.width, mock).catch(() => undefined);
      await pair(browser, ours, mock, `${OUT}/stats-pair-${vp.width}-${state.name}.png`, vp.width).catch(() => undefined);
      if (i < STATES.length - 1) {
        const skipped = await skipLot(fx);
        expect(skipped.status, JSON.stringify(skipped.body)).toBeLessThan(300);
      }
    }
  });
}

test("a new tab and a reload show the same stats the server chose", async ({ browser }) => {
  test.setTimeout(120_000);
  const fx = await seedStatsRoom({ startInSec: 600 });
  const first = await (await contextFor(browser, fx.managers[0].cookie, { width: 390, height: 844 })).newPage();
  await first.goto(auctionUrl(fx));
  await startIn(fx, 2);
  await expect(first.getByTestId("stats-title")).toBeVisible({ timeout: 15_000 });
  const title = (await first.getByTestId("stats-title").textContent()) ?? "";
  const second = await (await contextFor(browser, fx.commissioner, { width: 1440, height: 900 })).newPage();
  await second.goto(auctionUrl(fx));
  await expect(second.getByTestId("stats-title")).toHaveText(title);
  await first.reload();
  await expect(first.getByTestId("stats-title")).toHaveText(title);
});
