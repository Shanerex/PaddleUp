import { expect, test, type BrowserContext, type Page } from "@playwright/test";
import { auctionState, seedRoom, startIn } from "./support/seed.mjs";
import { auctionUrl, contextFor, sleep, type Fixture } from "./support/helpers";
import { MOCKS, ensureDir, mockShot, pair, type Frame } from "./support/mocks";

// 15-pwa-offline T-5 (AC-1 to AC-5): the service worker serves the standings and squads a member
// opened online when the network is gone, shows the Room `offline` banner with the saved-at time,
// falls back to a plain offline page for anything else, leaves the auction to its own reconnecting
// state, and forgets everything on sign-out. Pictures land in test-results/pwa-offline as
// <size>-<name>.png, mock-<size>-<name>.png and pair-<size>-<name>.png (ours left, mock right).
// Run it against a production build (`npm run build && npm start`, E2E_WEB if not on :3000): the
// Next dev client cannot start a page from the worker's cache with the network gone (it never
// hydrates), which is a dev-server limit, not the worker's.

const OUT = "test-results/pwa-offline";
const SIZES = [390, 1440];
const FRAME: Record<string, Frame> = {
  "standings-offline": { page: "App Screens", id: "4d" },
  "squads-offline": { page: "App Screens", id: "4b" },
};

const standingsUrl = (fx: Fixture) => `/rooms/${fx.roomId}/standings`;
const squadsUrl = (fx: Fixture) => `/rooms/${fx.roomId}/squads`;

/** Waits until the service worker controls the page, so the next load goes through it. */
async function controlled(page: Page) {
  await page.waitForFunction(() => !!navigator.serviceWorker?.controller, undefined, { timeout: 15_000 });
}

/** Opens a page online until it has drawn, with the service worker in charge, so it is saved. */
async function visit(page: Page, url: string, ready: string) {
  await page.goto(url);
  await controlled(page);
  await page.reload();
  await expect(page.getByTestId(ready).first()).toBeVisible({ timeout: 15_000 });
  await sleep(500); // let the worker finish storing the answers
}

async function savedUrls(page: Page): Promise<string[]> {
  return page.evaluate(async () => {
    const out: string[] = [];
    for (const name of await caches.keys()) {
      if (!name.startsWith("pu-data-")) continue;
      for (const req of await (await caches.open(name)).keys()) out.push(new URL(req.url).pathname + new URL(req.url).search);
    }
    return out;
  });
}

async function shoot(page: Page, name: string) {
  ensureDir(OUT);
  await page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });
  for (const width of SIZES) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 900 });
    await page.waitForTimeout(500);
    const ours = `${OUT}/${width}-${name}.png`;
    await page.screenshot({ path: ours });
    const frame = FRAME[name];
    if (MOCKS && frame) {
      const mock = `${OUT}/mock-${width}-${name}.png`;
      if (await mockShot(page.context().browser()!, frame, width, mock)) await pair(page.context().browser()!, ours, mock, `${OUT}/pair-${width}-${name}.png`, width);
    }
  }
}

async function offline(context: BrowserContext) {
  await context.setOffline(true);
}

test.describe("offline standings and squads", () => {
  test("a member who opened them online reopens them offline, by reload and in a new tab, with the offline banner", async ({ browser }) => {
    test.setTimeout(180_000);
    const fx = await seedRoom({ managers: 2, startInSec: 600 });
    const context = await contextFor(browser, fx.managers[0].cookie);
    const page = await context.newPage();
    await visit(page, standingsUrl(fx), "standings");
    const live = await page.getByTestId("standing-row").allInnerTexts();
    await expect(page.getByTestId("offline-banner")).toHaveCount(0);
    await page.goto(squadsUrl(fx));
    await expect(page.getByTestId("squad-panel")).toBeVisible({ timeout: 15_000 });
    const purse = await page.getByTestId("squad-purse").innerText();
    await sleep(800);

    // AC-2: only the allow-list is saved.
    const saved = await savedUrls(page);
    expect(saved.some((u) => u.includes("/scoring/standings"))).toBe(true);
    expect(saved.some((u) => u.endsWith(`/api/rooms/${fx.roomId}/auction`))).toBe(true);
    for (const u of saved) expect(u).not.toMatch(/\/api\/me|\/api\/auth|\/api\/login|\/api\/oauth2|\/api\/ws|\/auction\/|\/audit|\/events|\/ticket/);

    await offline(context);
    // AC-1: reload.
    await page.goto(standingsUrl(fx));
    await expect(page.getByTestId("standing-row")).toHaveCount(live.length, { timeout: 15_000 });
    const banner = page.getByTestId("offline-banner");
    await expect(banner).toBeVisible();
    await expect(banner).toContainText("You're offline.");
    await expect(banner).toContainText("Showing standings saved at");
    expect(await page.getByTestId("standing-row").allInnerTexts()).toEqual(live);
    expect(await page.getByTestId("saved-at").innerText()).toMatch(/\d{1,2}:\d{2}/);
    await shoot(page, "standings-offline");

    // AC-1: a new tab.
    const tab = await context.newPage();
    await tab.goto(squadsUrl(fx));
    await expect(tab.getByTestId("squad-panel")).toBeVisible({ timeout: 15_000 });
    await expect(tab.getByTestId("squad-purse")).toHaveText(purse);
    await expect(tab.getByTestId("offline-banner")).toContainText("Showing squads saved at");
    await shoot(tab, "squads-offline");

    // Back online the banner goes and the page is live again.
    await context.setOffline(false);
    await tab.evaluate(() => window.dispatchEvent(new Event("online")));
    await expect(tab.getByTestId("offline-banner")).toHaveCount(0, { timeout: 15_000 });
    await context.close();
  });

  test("a first visit (no worker yet) is saved too, with its reads and app files: offline right after, with no reload under the worker in between", async ({ browser }) => {
    test.setTimeout(180_000);
    const fx = await seedRoom({ managers: 2, startInSec: 600 });
    const context = await contextFor(browser, fx.managers[0].cookie);
    const page = await context.newPage();
    await page.goto(standingsUrl(fx)); // the worker is not installed yet: nothing of this load is seen by it
    await expect(page.getByTestId("standings").first()).toBeVisible({ timeout: 15_000 });
    const live = await page.getByTestId("standing-row").allInnerTexts();
    expect(live.length).toBeGreaterThan(0);
    await page.evaluate(() => navigator.serviceWorker.ready);
    await controlled(page); // taking control makes the page ask for its reads again, through the worker
    await sleep(2500); // let the worker store the page, its files and those reads
    const saved = await savedUrls(page);
    expect(saved).toContain(standingsUrl(fx));
    expect(saved.some((u) => u.includes("/scoring/standings"))).toBe(true);

    await offline(context);
    await page.reload();
    await expect(page.getByTestId("standing-row")).toHaveCount(live.length, { timeout: 15_000 });
    await expect(page.getByTestId("offline-banner")).toContainText("Showing standings saved at");
    expect(await page.getByTestId("standing-row").allInnerTexts()).toEqual(live);
    await context.close();
  });

  test("a page never opened, and any other room page, show the plain offline fallback; the auction keeps its reconnecting state", async ({ browser }) => {
    test.setTimeout(180_000);
    const fx = await seedRoom({ managers: 2, startInSec: 600, open: 30, bid: 20 });
    const context = await contextFor(browser, fx.managers[0].cookie);
    const page = await context.newPage();
    await visit(page, standingsUrl(fx), "standings");
    await startIn(fx, 2);
    for (let i = 0; i < 100 && (await auctionState(fx)).phase !== "live"; i++) await sleep(100);
    await page.goto(auctionUrl(fx));
    await expect(page.getByTestId("bid-button")).toHaveAttribute("data-state", "ready", { timeout: 15_000 });

    // AC-3: the open auction screen drops to its own state, with nothing saved served to it.
    await offline(context);
    await expect(page.getByTestId("notice-reconnecting")).toBeVisible({ timeout: 5000 });
    await expect(page.getByTestId("bid-button")).toBeDisabled();

    // AC-3: a page never opened, the room page, and the auction page cold.
    for (const url of [`/rooms/${fx.roomId}/matches`, `/rooms/${fx.roomId}`, auctionUrl(fx)]) {
      const tab = await context.newPage();
      await tab.goto(url);
      await expect(tab.getByRole("heading", { name: /You.re offline/ })).toBeVisible();
      await tab.close();
    }
    await context.close();
  });

  test("a page reached by the room's own link (never loaded as a document) is saved too, and its reads are kept for it only", async ({ browser }) => {
    test.setTimeout(180_000);
    const fx = await seedRoom({ managers: 2, startInSec: 600 });
    const context = await contextFor(browser, fx.managers[0].cookie, { width: 1440, height: 900 });
    const page = await context.newPage();
    await page.goto(`/rooms/${fx.roomId}`);
    await controlled(page);
    await page.reload();
    await expect(page.locator('a[href$="/squads"]').first()).toBeVisible({ timeout: 15_000 });
    await page.locator('a[href$="/squads"]').first().click(); // a client-side navigation: no document request
    await page.waitForURL(/\/squads/);
    await expect(page.getByTestId("squad-panel")).toBeVisible({ timeout: 15_000 });
    const purse = await page.getByTestId("squad-purse").innerText();
    await sleep(1500);
    const saved = await savedUrls(page);
    expect(saved).toContain(squadsUrl(fx));
    expect(saved.some((u) => u.endsWith(`/api/rooms/${fx.roomId}/auction`))).toBe(true);
    // The room page's own reads are not kept for it: only standings and squads pages hold reads.
    await page.locator('a[href$="/pool"]').first().click();
    await page.waitForURL(/\/pool/);
    await sleep(1000);
    await page.evaluate(async () => {
      for (const name of await caches.keys()) if (name.startsWith("pu-data-")) await caches.delete(name);
    });
    await page.locator('a[href$="/squads"]').first().click();
    await page.waitForURL(/\/squads/);
    await expect(page.getByTestId("squad-panel")).toBeVisible();
    await sleep(1500);
    expect(await savedUrls(page)).toContain(squadsUrl(fx));

    await offline(context);
    await page.reload();
    await expect(page.getByTestId("squad-panel")).toBeVisible({ timeout: 15_000 });
    await expect(page.getByTestId("squad-purse")).toHaveText(purse);
    await expect(page.getByTestId("offline-banner")).toContainText("Showing squads saved at");
    await context.close();
  });

  test("squads then the auction by the nav link, then offline: the auction shows its reconnecting state, not the saved lot", async ({ browser }) => {
    test.setTimeout(180_000);
    const fx = await seedRoom({ managers: 2, startInSec: 600, open: 30, bid: 20 });
    const context = await contextFor(browser, fx.managers[0].cookie, { width: 1440, height: 900 });
    const page = await context.newPage();
    await visit(page, squadsUrl(fx), "squad-panel");
    await startIn(fx, 2);
    for (let i = 0; i < 100 && (await auctionState(fx)).phase !== "live"; i++) await sleep(100);
    await page.reload();
    await expect(page.getByTestId("squad-panel")).toBeVisible({ timeout: 15_000 });
    await sleep(1000);
    expect((await savedUrls(page)).some((u) => u.endsWith(`/api/rooms/${fx.roomId}/auction`))).toBe(true);
    await expect(page.locator('a[href$="/auction"]').first()).toBeVisible({ timeout: 15_000 });
    await page.locator('a[href$="/auction"]').first().click();
    await page.waitForURL(/\/auction/);
    await expect(page.getByTestId("bid-button")).toHaveAttribute("data-state", "ready", { timeout: 15_000 });

    await offline(context);
    await expect(page.getByTestId("notice-reconnecting")).toBeVisible({ timeout: 8000 });
    await expect(page.getByTestId("bid-button")).toBeDisabled();
    await expect(page.getByTestId("offline-banner")).toHaveCount(0);
    await context.close();
  });

  test("signing out clears what was saved, so the next person on the device sees none of it", async ({ browser }) => {
    test.setTimeout(180_000);
    const fx = await seedRoom({ managers: 2, startInSec: 600 });
    const context = await contextFor(browser, fx.managers[0].cookie);
    const page = await context.newPage();
    await visit(page, standingsUrl(fx), "standings");
    expect((await savedUrls(page)).filter((u) => u.startsWith("/api/") || u.startsWith("/rooms/")).length).toBeGreaterThan(0);

    await page.goto("/profile");
    await page.getByRole("button", { name: "Sign out" }).click();
    await page.waitForURL(/sign-in/);
    // Only the app's own files may be saved again by the sign-in page: nothing of the user's.
    expect((await savedUrls(page)).filter((u) => u.startsWith("/api/") || u.startsWith("/rooms/"))).toEqual([]);

    await offline(context);
    await page.goto(standingsUrl(fx));
    await expect(page.getByRole("heading", { name: /You.re offline/ })).toBeVisible();
    await expect(page.getByTestId("standing-row")).toHaveCount(0);
    await context.close();
  });

  test("installability is intact: the manifest still names the app and the worker is active", async ({ browser }) => {
    const context = await browser.newContext();
    const page = await context.newPage();
    await page.goto("/sign-in");
    await controlled(page);
    const manifest = await (await page.request.get("/manifest.webmanifest")).json();
    expect(manifest.display).toBe("standalone");
    expect(manifest.icons.length).toBeGreaterThanOrEqual(3);
    const caches = await page.evaluate(async () => (await window.caches.keys()).sort());
    expect(caches).toContain("pu-static-v1");
    await context.close();
  });
});
