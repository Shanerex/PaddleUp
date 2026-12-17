import { expect, test, type Page } from "@playwright/test";
import { auctionState, bidAs, seedRoom, startIn } from "./support/seed.mjs";
import { auctionUrl, contextFor, sleep, type Fixture } from "./support/helpers";
import { MOCKS, ensureDir, pair } from "./support/mocks";

// T-18 (AC-7 to AC-12) and T-16 (AC-5): bidding against a real server.

async function goLive(fx: Fixture) {
  await startIn(fx, 2);
  for (let i = 0; i < 100; i++) {
    if ((await auctionState(fx)).phase === "live") return;
    await sleep(100);
  }
  throw new Error("auction did not start");
}

const sizes = [
  { name: "390x844", width: 390, height: 844 },
  { name: "1440x900", width: 1440, height: 900 },
];

test.describe("bidding", () => {
  test("a double tap sends one request, and the lot shows the pack's words and money only", async ({ browser }) => {
    const fx = await seedRoom({ managers: 2, startInSec: 600 });
    const page = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
    const bids: string[] = [];
    page.on("request", (r) => r.method() === "POST" && r.url().endsWith("/auction/bids") && bids.push(r.postData() ?? ""));
    await page.goto(auctionUrl(fx));
    await goLive(fx);
    await expect(page.getByTestId("bid-button")).toHaveAttribute("data-state", "ready");

    const text = (await page.locator("body").innerText()).toLowerCase();
    for (const word of ["cricket", "wicket", "batter", "bowler", "overseas", "rupee", "₹"]) expect(text).not.toContain(word);
    await expect(page.getByTestId("lot-card")).toContainText(/Goalkeeper|Defender|Midfielder|Forward/);

    await page.getByTestId("bid-button").dblclick();
    await expect(page.getByTestId("leader")).toContainText("You", { timeout: 2000 });
    await sleep(600);
    expect(bids).toHaveLength(1);
    expect(JSON.parse(bids[0]).amount).toBe((await auctionState(fx)).currentBid);
  });

  test("once the next bid passes the purse the dock locks with the reason, and nothing changes", async ({ browser }) => {
    // Squad minimum 1, so only the purse limits this manager.
    const fx = await seedRoom({ managers: 2, startInSec: 600, purse: 350_000, squadMin: 1 });
    const page = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
    await page.goto(auctionUrl(fx));
    await goLive(fx);
    await expect(page.getByTestId("bid-button")).toHaveAttribute("data-state", "ready");
    const first = await bidAs(fx, fx.managers[1], 1, 300_000);
    expect(first.body.outcome).toBe("accepted");
    await expect(page.getByTestId("leader")).toContainText("Club 2");
    const before = { bid: await page.getByTestId("current-bid").innerText(), purse: await page.getByTestId("purse").innerText() };

    const button = page.getByTestId("bid-button");
    await expect(button).toHaveAttribute("data-state", "bid_locked");
    await expect(button).toBeDisabled();
    await expect(button).toContainText("Can't bid €0.4 M");
    await expect(button).toContainText("more than your purse has left");
    expect(await page.getByTestId("current-bid").innerText()).toBe(before.bid);
    expect(await page.getByTestId("purse").innerText()).toBe(before.purse);
    await expect(page.getByTestId("leader")).toContainText("Club 2");
  });

  test("another franchise's bid shows outbid within 500 ms and the new next amount", async ({ browser }) => {
    const fx = await seedRoom({ managers: 2, startInSec: 600 });
    const page = await (await contextFor(browser, fx.managers[0].cookie)).newPage();
    await page.goto(auctionUrl(fx));
    await goLive(fx);
    await expect(page.getByTestId("bid-button")).toHaveAttribute("data-state", "ready");
    await page.getByTestId("bid-button").click();
    await expect(page.getByTestId("bid-button")).toHaveAttribute("data-state", "leading");
    const mine = (await auctionState(fx)).nextBid;

    const answered = await bidAs(fx, fx.managers[1], 1, mine);
    expect(answered.body.outcome).toBe("accepted");

    await expect(page.getByTestId("notice-outbid")).toBeVisible({ timeout: 500 });
    await expect(page.getByTestId("notice-outbid")).toContainText("Club 2");
    await expect(page.getByTestId("bid-button")).toContainText("€0.5 M");
    await expect(page.getByTestId("bid-button")).toHaveAttribute("data-state", "ready");
  });

  for (const size of sizes) {
    test(`boxes stay put over 20 bid broadcasts, and the dock sits in the thumb zone at ${size.name}`, async ({ browser }) => {
      const fx = await seedRoom({ managers: 3, startInSec: 600, lot: 30 });
      const page = await (await contextFor(browser, fx.managers[0].cookie, size)).newPage();
      await page.goto(auctionUrl(fx));
      await goLive(fx);
      const button = page.getByTestId("bid-button");
      await expect(button).toHaveAttribute("data-state", "ready");

      const ids = ["bid-button", "current-bid", "timer", "purse"];
      const boxes = async (p: Page) => Object.fromEntries(await Promise.all(ids.map(async (id) => [id, await p.getByTestId(id).boundingBox()])));
      const before = await boxes(page);
      // AC-12: the current bid and the purse are in view without scrolling.
      for (const id of ["current-bid", "purse"]) {
        const box = before[id]!;
        expect(box.y + box.height).toBeLessThanOrEqual(size.height);
      }
      // AC-11: 72 px or more, in the bottom third on a phone, and the lifeline slot is its own box.
      const b = before["bid-button"]!;
      expect(b.height).toBeGreaterThanOrEqual(72);
      const slot = (await page.getByTestId("lifeline-slot").boundingBox())!;
      expect(slot.x + slot.width).toBeLessThanOrEqual(b.x);
      if (size.width === 390) expect(b.y).toBeGreaterThanOrEqual((size.height * 2) / 3);

      let next = (await auctionState(fx)).nextBid;
      for (let i = 0; i < 20; i++) {
        const who = fx.managers[1 + (i % 2)];
        const res = await bidAs(fx, who, 1, next);
        expect(res.body.outcome).toBe("accepted");
        next = (await auctionState(fx)).nextBid;
        await expect(page.getByTestId("bid-button")).toContainText(String(next / 1_000_000).replace(/0+$/, ""), { timeout: 1000 });
        expect(await boxes(page)).toEqual(before);
      }
    });
  }

  // AC-2, AC-3, AC-5 (auction-fast-path): my own accepted answer is applied as an early copy of my
  // broadcast. The room's STOMP MESSAGE frames are held, so the screen has only the bid's answer.
  for (const size of sizes) {
    test(`my own bid shows "You're on top" from the answer alone, then the broadcast lists it once, at ${size.name}`, async ({ browser }) => {
      const fx = await seedRoom({ managers: 2, startInSec: 600, lot: 30 });
      const page = await (await contextFor(browser, fx.managers[0].cookie, size)).newPage();

      // Hold every server-to-page MESSAGE frame while `held` is set, and let the rest through.
      let held = false;
      const queue: (string | Buffer)[] = [];
      let release = () => {};
      await page.routeWebSocket(/\/api\/ws/, (ws) => {
        const server = ws.connectToServer();
        ws.onMessage((m) => server.send(m));
        server.onMessage((m) => {
          if (held && typeof m === "string" && m.startsWith("MESSAGE")) queue.push(m);
          else ws.send(m);
        });
        release = () => {
          held = false;
          while (queue.length) ws.send(queue.shift()!);
        };
      });
      // The bid answer is held too, to take the "sending" picture; no other request is touched.
      let answer: (() => void) | null = null;
      let holdAnswer = false;
      await page.route("**/auction/bids", async (route) => {
        if (route.request().method() !== "POST" || !holdAnswer) return route.continue();
        const res = await route.fetch();
        await new Promise<void>((resolve) => (answer = resolve));
        await route.fulfill({ response: res });
      });

      await page.goto(auctionUrl(fx));
      await goLive(fx);
      const button = page.getByTestId("bid-button");
      await expect(button).toHaveAttribute("data-state", "ready");
      await page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });
      // Every dock state the screen shows from now on, once a frame.
      await page.evaluate(() => {
        const seen: string[] = [];
        (window as unknown as { __dock: string[] }).__dock = seen;
        const look = () => {
          const state = document.querySelector('[data-testid="bid-button"]')?.getAttribute("data-state");
          if (state && seen[seen.length - 1] !== state) seen.push(state);
          requestAnimationFrame(look);
        };
        look();
      });
      ensureDir("test-results/fast-path");
      const shoot = async (name: string) => {
        const ours = `test-results/fast-path/${size.width}-${name}.png`;
        await button.screenshot({ path: ours });
        if (MOCKS) {
          const mockPage = await (await browser.newContext({ viewport: { width: 1700, height: 1200 } })).newPage();
          await mockPage.goto(`${MOCKS}/${encodeURIComponent("Design System.dc.html")}`);
          await mockPage.waitForTimeout(4000);
          const title = name === "sending" ? "Raising paddle…" : "You're on top";
          const mock = `test-results/fast-path/mock-${size.width}-${name}.png`;
          await mockPage.locator(`xpath=//span[starts-with(normalize-space(.), "${title}")]/ancestor::div[1]`).first().screenshot({ path: mock });
          await pair(browser, ours, mock, `test-results/fast-path/pair-${size.width}-${name}.png`, size.width);
          await mockPage.context().close();
        }
      };

      const next = (await auctionState(fx)).nextBid;
      held = true;
      holdAnswer = true;
      await button.click();
      await expect(button).toHaveAttribute("data-state", "sending");
      await shoot("sending");
      holdAnswer = false;
      (answer as (() => void) | null)?.();

      // The broadcast is still held: the dock, the bid and the leader come from the answer alone.
      await expect(button).toHaveAttribute("data-state", "leading", { timeout: 3000 });
      await expect(page.getByTestId("leader")).toContainText("You");
      expect(queue.some((m) => typeof m === "string" && m.includes("bid_accepted"))).toBe(true);
      await expect(page.getByTestId("current-bid")).toContainText(String(next / 1_000_000).replace(/0+$/, ""));
      await shoot("leading");
      // The Bids feed lists the bid once, from the early copy (a phone opens it as a sheet).
      const feedRows = async () => {
        if (size.width === 390) await page.getByTestId("feed-chip").click();
        const rows = size.width === 390 ? page.getByRole("dialog").getByTestId("feed-row") : page.getByTestId("feed-card").getByTestId("feed-row");
        const count = await rows.count();
        if (size.width === 390) await page.keyboard.press("Escape");
        return count;
      };
      expect(await feedRows()).toBe(1);

      release();
      await sleep(800);
      await expect(button).toHaveAttribute("data-state", "leading");
      expect(await feedRows()).toBe(1);
      // Never the just-bid amount as tappable between the tap and the lead.
      const seen = await page.evaluate(() => (window as unknown as { __dock: string[] }).__dock);
      expect(seen.slice(seen.indexOf("sending"))).not.toContain("ready");
      expect((await auctionState(fx)).currentBid).toBe(next);
    });
  }
});
