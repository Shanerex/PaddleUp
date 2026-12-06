import { expect as baseExpect, test, type Page } from "@playwright/test";
import { auctionState, bidAs, call, retentionOf, rtmAs, seedRetentionRoom, setPrevious, startIn } from "./support/seed.mjs";
import { contextFor, fieldsIn, sleep, type Fixture } from "./support/helpers";
import { MOCKS, ensureDir, mockShot, pair, type Frame } from "./support/mocks";

// 17-retention-rtm T-33 (AC-17): the schedule sheet, previous squads, the retention window and the
// right to match on a real server, at 390 and 1440, each beside its mock when E2E_MOCKS serves
// docs/design/source, plus a new tab and a stale tab. The server needs the stub pack (see
// support/seed.mjs). Pictures land in test-results/retention as <size>-<name>.png (ours),
// mock-<size>-<name>.png and pair-<size>-<name>.png (ours left, mock right).

// A first visit compiles the page on the dev server, which can take a few seconds.
const expect = baseExpect.configure({ timeout: 20_000 });

const OUT = "test-results/retention";
const SIZES = [
  { name: "390", width: 390, height: 844 },
  { name: "1440", width: 1440, height: 900 },
];
const FRAME: Record<string, Frame> = {
  "prev-squads": { page: "App Screens", id: "10a" },
  "prev-squads-custom": { page: "App Screens", id: "10b" },
  "sheet-continue": { page: "App Screens", id: "10c" },
  "sheet-noprev": { page: "App Screens", id: "10d" },
  "sheet-late": { page: "App Screens", id: "10e" },
  "retention-editing": { page: "App Screens", id: "10f" },
  "retention-editing-picked": { page: "App Screens", id: "10f" },
  "retention-over-limit": { page: "App Screens", id: "10g" },
  "retention-saved": { page: "App Screens", id: "10h" },
  "retention-closed": { page: "App Screens", id: "10i" },
  "retention-new": { page: "App Screens", id: "10j" },
  "retention-commissioner": { page: "App Screens", id: "10k" },
  "squad-rtm-chip": { page: "App Screens", id: "10m" },
  "rtm-offer": { page: "Auction Explorations", id: "3af" },
  "rtm-match": { page: "Auction Explorations", id: "3ag" },
  // AuctionRtm isWaiting (after the winner's raise, 3c) and isDone (after a match, 3ag) have no frame
  // of their own: the mock is driven to them.
  "rtm-waiting": { page: "Auction Explorations", id: "3c", click: /^Raise to/ },
  "rtm-done": { page: "Auction Explorations", id: "3ag", click: /^Match/ },
};

async function shoot(page: Page, name: string) {
  ensureDir(OUT);
  await page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });
  for (const size of SIZES) {
    await page.setViewportSize({ width: size.width, height: size.height });
    await page.waitForTimeout(500);
    const ours = `${OUT}/${size.name}-${name}.png`;
    await page.screenshot({ path: ours });
    const frame = FRAME[name];
    if (MOCKS && frame) {
      const mock = `${OUT}/mock-${size.name}-${name}.png`;
      if (await mockShot(page.context().browser()!, frame, size.width, mock)) await pair(page.context().browser()!, ours, mock, `${OUT}/pair-${size.name}-${name}.png`, size.width);
    }
  }
  await page.setViewportSize({ width: SIZES[0].width, height: SIZES[0].height });
}

async function until(what: string, ok: () => Promise<boolean>, ms = 20000) {
  for (let i = 0; i < ms / 200; i++) {
    try {
      if (await ok()) return;
    } catch {
      // not there yet: the state read is a 404 until the first schedule
    }
    await sleep(200);
  }
  throw new Error(`timed out: ${what}`);
}

const ago = (minutes: number) => new Date(Date.now() + minutes * 60_000);

async function pageAs(browser: Parameters<typeof contextFor>[0], cookie: string, path: string, opts: Parameters<typeof contextFor>[2] = {}) {
  const context = await contextFor(browser, cookie, { timezoneId: "UTC", ...opts });
  const page = await context.newPage();
  await page.goto(path);
  return page;
}

test.describe.configure({ mode: "serial" });


test("a Continue auction: previous squads, the sheet, the window, then a right to match settled", async ({ browser }) => {
  test.setTimeout(300_000);
  const fx: Fixture = await seedRetentionRoom();
  const [c1, c2, c3] = fx.managers;
  const id = fx.roomId;

  // ---- the schedule sheet refuses Continue until a franchise holds a previous squad (10d) ----
  const room = await pageAs(browser, fx.commissioner, `/rooms/${id}`);
  await expect(room.getByRole("link", { name: "Previous squads" }).first()).toBeVisible();
  await expect(room.getByRole("button", { name: "Open retention" })).toHaveCount(0);
  await room.getByRole("button", { name: "Schedule auction" }).click();
  const sheet = room.getByRole("dialog", { name: "Schedule the auction" });
  await expect(sheet.getByRole("radio", { name: /Continue with previous squads/ })).toHaveAttribute("aria-checked", "true");
  const start = fieldsIn("UTC", ago(4));
  const close = fieldsIn("UTC", ago(2));
  await sheet.getByLabel("Date", { exact: true }).fill(start.date);
  await sheet.getByLabel("Start time").fill(start.time);
  await sheet.getByLabel("Retention close date").fill(close.date);
  await sheet.getByLabel("Retention close time").fill(close.time);
  await sheet.getByRole("button", { name: "Schedule and open retention" }).click();
  await expect(room.getByTestId("schedule-refused")).toContainText("No previous squads yet");
  await shoot(room, "sheet-noprev");
  // nothing was scheduled by the refused submit
  await expect(auctionState(fx)).rejects.toThrow(/404/);
  await room.keyboard.press("Escape");

  // ---- previous squads (10a, 10b): add through the page, switch the cost mode and back ----
  const f1 = c1.franchiseId as string;
  const f2 = c2.franchiseId as string;
  expect((await setPrevious(fx, f1, ["Fake 1", "Fake 2"])).status).toBe(200);
  expect((await setPrevious(fx, f2, ["Fake 4"])).status).toBe(200);
  await room.goto(`/rooms/${id}/previous-squads`);
  await expect(room.getByRole("button", { name: "Club 1, 2 players" })).toBeVisible();
  await expect(room.getByRole("button", { name: "Club 3, new this season" })).toBeVisible();
  await room.getByRole("button", { name: "Add a player from the pool" }).click();
  await room.getByRole("dialog").getByRole("button", { name: /\bFake 3\b/ }).click();
  await expect(room.getByText("3 players from last season")).toBeVisible();
  await shoot(room, "prev-squads");
  await room.getByRole("radio", { name: "Custom" }).click();
  await expect(room.getByLabel("Retention cost for Fake 1")).toBeVisible();
  await shoot(room, "prev-squads-custom");
  await room.getByRole("radio", { name: "Slab" }).click();
  await expect(room.getByText("Slab costs")).toBeVisible();

  // ---- schedule Continue: a close after the start is the server's 400, then a valid one (10e, 10c) ----
  await room.goto(`/rooms/${id}`);
  await room.getByRole("button", { name: "Schedule auction" }).click();
  const sheet2 = room.getByRole("dialog", { name: "Schedule the auction" });
  await sheet2.getByLabel("Date", { exact: true }).fill(start.date);
  await sheet2.getByLabel("Start time").fill(start.time);
  await sheet2.getByLabel("Retention close date").fill(start.date);
  await sheet2.getByLabel("Retention close time").fill(fieldsIn("UTC", ago(6)).time);
  await sheet2.getByRole("button", { name: "Schedule and open retention" }).click();
  await expect(room.getByTestId("schedule-late")).toBeVisible();
  await shoot(room, "sheet-late");
  await sheet2.getByLabel("Retention close date").fill(close.date);
  await sheet2.getByLabel("Retention close time").fill(close.time);
  await shoot(room, "sheet-continue");
  await sheet2.getByRole("button", { name: "Schedule and open retention" }).click();
  await until("window open", async () => (await retentionOf(fx)).retention?.status === "open");

  // ---- the window: a manager keeps one, a second of the same tag is refused (10f to 10h) ----
  const m1 = await pageAs(browser, c1.cookie, `/rooms/${id}/retention`);
  await expect(m1.getByRole("heading", { name: "Keep your core" })).toBeVisible();
  await shoot(m1, "retention-editing");
  await m1.getByRole("button", { name: /Fake 1/ }).click();
  // a tap changes the picks on the page only: the button offers to save them (10f)
  await expect(m1.getByTestId("retention-save")).toContainText("Save 1 pick");
  expect((await retentionOf(fx, c1.cookie)).retention.mine.picks).toEqual([]);
  await m1.getByRole("button", { name: /Fake 3/ }).click();
  await expect(m1.getByText("Local is full: 1 of 1")).toBeVisible();
  await shoot(m1, "retention-over-limit");
  await expect(m1.getByRole("button", { name: /Fake 3/ })).toHaveAttribute("aria-pressed", "false");
  await expect(m1.getByTestId("retention-cards")).toHaveText("1");
  await m1.getByRole("button", { name: /Fake 2/ }).click();
  await expect(m1.getByTestId("retention-save")).toContainText("Save 2 picks");
  await m1.getByRole("button", { name: /Fake 2/ }).click();
  await expect(m1.getByTestId("retention-save")).toContainText("Save 1 pick");
  await shoot(m1, "retention-editing-picked");
  await m1.getByTestId("retention-save").click();
  await expect(m1.getByText("Picks saved")).toBeVisible();
  await expect(m1.getByTestId("retention-save")).toContainText("Saved");
  await expect(m1.getByTestId("retention-save")).toBeDisabled();
  await until("saved on the server", async () => (await retentionOf(fx, c1.cookie)).retention.mine.picks.length === 1);
  await shoot(m1, "retention-saved");
  // picks stay editable after a save: a change brings Save back
  await m1.getByRole("button", { name: /Fake 1/ }).click();
  await expect(m1.getByTestId("retention-save")).toContainText("Save 0 picks");
  await m1.getByRole("button", { name: /Fake 1/ }).click();
  await expect(m1.getByTestId("retention-save")).toContainText("Saved");

  // a new tab sees the server's picks; the new franchise has nothing to keep (10j)
  const tab = await pageAs(browser, c1.cookie, `/rooms/${id}/retention`);
  await expect(tab.getByTestId("retention-save")).toContainText("Saved");
  await expect(tab.getByRole("button", { name: /Fake 1/ })).toHaveAttribute("aria-pressed", "true");
  const m3 = await pageAs(browser, c3.cookie, `/rooms/${id}/retention`);
  await expect(m3.getByText("New this season")).toBeVisible();
  await shoot(m3, "retention-new");

  // a tab that was open when the Commissioner closes the window follows the server (stale state)
  const m2 = await pageAs(browser, c2.cookie, `/rooms/${id}/retention`);
  await expect(m2.getByRole("button", { name: /Fake 4/ })).toBeVisible();
  const boss = await pageAs(browser, fx.commissioner, `/rooms/${id}/retention`);
  await expect(boss.getByText("Retention window")).toBeVisible();
  await expect(boss.getByTestId("closes-in")).toBeVisible();
  await shoot(boss, "retention-commissioner");
  await boss.getByRole("button", { name: "Close now" }).click();
  await until("window closed", async () => (await retentionOf(fx)).retention?.status === "closed");
  await expect(boss.getByRole("heading", { name: "Retention closed" })).toBeVisible();
  // the open tab follows the server with no reload; a late tap would be refused there (retention_closed)
  await expect(m2.getByRole("button", { name: /Fake 4/ })).toBeDisabled();
  await expect(m2.getByText(/Window closed/)).toBeVisible();
  expect((await call(c2.cookie, "PUT", `/api/rooms/${id}/auction/retention`, { intentId: crypto.randomUUID(), players: [] })).body.reason).toBe("retention_closed");
  await m1.reload();
  await expect(m1.getByText(/You kept 1 player/)).toBeVisible();
  await shoot(m1, "retention-closed");

  // ---- go live: Club 2 wins Club 1's old player and Club 1 is offered the match ----
  // Both managers are on the auction page before the start: a first visit compiles it on the dev
  // server, which would otherwise outlast the first lot's open timer.
  const a1 = await pageAs(browser, c1.cookie, `/rooms/${id}/auction`);
  const a2 = await pageAs(browser, c2.cookie, `/rooms/${id}/auction`);
  await startIn(fx, 3);
  await until("live", async () => (await auctionState(fx)).phase === "live", 30000);
  const live = await auctionState(fx);
  expect(live.lot.name).toBe("Fake 2");
  expect(live.standings.find((s: { franchiseId: string }) => s.franchiseId === f1).squad[0].retained).toBe(true);
  await expect(a1.getByTestId("lot-card")).toBeVisible();
  expect((await bidAs(fx, c2, 1, live.lot.basePrice)).status).toBe(200);
  await until("offer", async () => (await retentionOf(fx)).rtm?.step === "offer", 30000);
  await expect(a1.getByTestId("rtm-panel")).toHaveAttribute("data-step", "offer");
  await expect(a1.getByRole("button", { name: "Play RTM card" })).toBeVisible();
  await expect(a1.getByTestId("rtm-panel")).not.toContainText("€");
  await shoot(a1, "rtm-offer");
  await expect(a2.getByTestId("rtm-waiting")).toContainText("Club 1 is deciding whether to play their RTM card");

  // Club 1 plays the card; Club 2 gets one final raise; Club 1 matches it
  await a1.getByRole("button", { name: "Play RTM card" }).click();
  await expect(a2.getByRole("button", { name: /^Raise to/ })).toBeVisible();
  await shoot(a2, "rtm-raise");
  await a2.getByRole("button", { name: "Raise more" }).click();
  await a2.getByRole("button", { name: /^Raise to/ }).click();
  // the winner waits while the previous franchise decides (AuctionRtm isWaiting)
  await expect(a2.getByTestId("rtm-waiting")).toContainText("Club 1 is deciding whether to match");
  await shoot(a2, "rtm-waiting");
  await expect(a1.getByTestId("rtm-panel")).toHaveAttribute("data-step", "match");
  await expect(a1.getByText(/Their final raise took it from/)).toBeVisible();
  await shoot(a1, "rtm-match");
  // a repeat is refused by the server, not trusted from the screen
  expect((await rtmAs(fx, c2, 1, "hold")).body.outcome).toBe("rejected");
  await a1.getByRole("button", { name: /^Match/ }).click();
  await expect(a1.getByTestId("rtm-done")).toContainText("matched");
  await expect(a2.getByTestId("rtm-done")).toContainText("matched");
  await shoot(a1, "rtm-done");
  const after = await auctionState(fx);
  const club1 = after.standings.find((s: { franchiseId: string }) => s.franchiseId === f1);
  expect(club1.squad.map((e: { retained?: boolean }) => !!e.retained)).toEqual([true, false]);
  expect(after.cards.find((c: { franchiseId: string }) => c.franchiseId === f1).cards).toBe(0);
  expect(after.standings.find((s: { franchiseId: string }) => s.franchiseId === f2).squad).toHaveLength(0);

  // ---- the squads page shows the RTM cards chip of a franchise that still holds some (10m) ----
  const squads = await pageAs(browser, c2.cookie, `/rooms/${id}/squads`);
  await expect(squads.getByTestId("squad-rtm")).toContainText("2");
  await shoot(squads, "squad-rtm-chip");

  // the audit RTM filter lists exactly the RTM steps
  const audit = await call(c2.cookie, "GET", `/api/rooms/${id}/auction/audit?kind=rtm`);
  expect(audit.body.entries.map((e: { kind: string }) => e.kind)).toEqual(["rtm_offered", "rtm_invoked", "rtm_raised", "rtm_matched"]);
});
