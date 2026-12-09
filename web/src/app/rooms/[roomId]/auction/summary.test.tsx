// @vitest-environment jsdom
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));
vi.mock("../../../../api/client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../../../../api/client")>()),
  getSummary: vi.fn(),
  assignFlag: vi.fn(),
  waiveFlag: vi.fn(),
  getStandings: vi.fn(),
}));

import { ApiError, assignFlag, getStandings, getSummary, waiveFlag, type AuctionSummary, type Member, type Room, type SummaryFranchise } from "../../../../api/client";
import { EndedSummary } from "./summary";

afterEach(cleanup);
beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(getStandings).mockResolvedValue({ matchesScored: 0, rows: [] });
});

const labels = {
  packId: "stub-football",
  packName: "Stub",
  roles: [{ id: "gk", label: "Goalkeeper", short: "GK" }],
  tags: [{ id: "foreign", label: "Foreign" }],
  stats: [],
  terminology: {},
  restrictedCategories: [{ id: "foreign-cap", label: "Foreign cap", tag: "foreign", max: 4 }],
};
const config = {
  name: "Friends",
  purse: 100_000_000,
  currencyCode: "EUR",
  displayUnit: { label: "M", divisor: 1_000_000 },
  incrementLadder: [{ from: 0, step: 100_000 }],
  squadMin: 3,
  squadMax: 18,
  roleMinimums: { gk: 1 },
};
const franchise = (id: string, name: string, colour: string) => ({ id, ownerUserId: `u-${id}`, name, colour, monogram: name.slice(0, 2).toUpperCase() });
const members = [
  { userId: "u-a", displayName: "Ann", avatar: "p", role: "manager", franchise: franchise("fa", "Ace FC", "crimson") },
  { userId: "u-b", displayName: "Ben", avatar: "p", role: "manager", franchise: franchise("fb", "Blue FC", "sky") },
  { userId: "u-c", displayName: "Cy", avatar: "p", role: "commissioner" },
] as unknown as Member[];
const room = (over: Record<string, unknown> = {}) =>
  ({ id: "r1", state: "auction_live", myRole: "manager", myFranchiseId: "fa", commissioner: { id: "u-c", displayName: "Cy" }, config, packLabels: labels, ...over }) as unknown as Room;
const commish = () => room({ myRole: "commissioner", myFranchiseId: null });

const player = (no: number, name: string, over: Record<string, unknown> = {}) => ({ no, playerId: `p${no}`, name, country: "Spain", role: "gk", tags: [], set: "S", position: 0, basePrice: 300_000, ...over });
const row = (over: Partial<SummaryFranchise>): SummaryFranchise => ({ franchiseId: "fa", squad: 3, spent: 900_000, purse: 99_100_000, flag: "none", squadShort: 0, roleNeeds: [], fixes: [], ...over });
const flagged = row({
  franchiseId: "fb",
  squad: 2,
  purse: 100_000_000,
  spent: 0,
  flag: "open",
  squadShort: 1,
  roleNeeds: [{ role: "gk", have: 0, min: 1 }],
  fixes: [
    { player: player(4, "Fake 5") },
    { player: player(8, "Fake 9", { basePrice: 150_000_000, tags: ["foreign"] }), blocked: "purse" },
  ],
});
const summary = (rows: SummaryFranchise[], over: Partial<AuctionSummary> = {}): AuctionSummary => ({
  closedAt: "2030-03-01T09:58:00Z",
  lots: 20,
  sold: 5,
  unsold: 15,
  openFlags: rows.filter((r) => r.flag === "open").length,
  fixable: true,
  franchises: rows,
  ...over,
});

function mount(r: Room = room(), lastSeq = 40) {
  return render(<EndedSummary roomId="r1" room={r} members={members} lastSeq={lastSeq} />);
}

describe("EndedSummary", () => {
  it("shows every franchise's squad, spend and purse with the flag banner and no Resolve for a manager (9m)", async () => {
    vi.mocked(getSummary).mockResolvedValue(summary([row({}), flagged]));
    mount();

    expect(await screen.findByText("Hammer's down")).toBeTruthy();
    expect(screen.getByTestId("summary-line").textContent).toContain("20 lots · 5 sold");
    const banner = screen.getByTestId("summary-banner");
    expect(banner.getAttribute("data-kind")).toBe("open");
    expect(banner.textContent).toContain("1 squad below minimum");
    expect(banner.textContent).toContain("Blue FC need 1 GK.");
    expect(banner.textContent).toContain("The Commissioner sorts these out before the first match.");
    expect(screen.queryByTestId("resolve-open")).toBeNull();
    // The Report Card link stays hidden until that spec ships.
    expect(screen.queryByText(/Report Card/)).toBeNull();

    const mine = screen.getByTestId("summary-row-fa");
    expect(mine.textContent).toContain("All minimums met");
    expect(mine.textContent).toContain("€0.9 M");
    expect(mine.textContent).toContain("€99.1 M");
    const other = screen.getByTestId("summary-row-fb");
    expect(other.getAttribute("data-flag")).toBe("open");
    expect(other.textContent).toContain("Needs 1 GK");
    expect(other.getAttribute("href")).toBe("/rooms/r1/squads?franchise=fb");
  });

  it("says every squad is legal when nothing is flagged (9n)", async () => {
    vi.mocked(getSummary).mockResolvedValue(summary([row({}), row({ franchiseId: "fb" })]));
    mount(commish());

    const banner = await screen.findByTestId("summary-banner");
    expect(banner.getAttribute("data-kind")).toBe("clear");
    expect(banner.textContent).toContain("Every squad is legal");
    expect(screen.queryByTestId("resolve-open")).toBeNull();
  });

  it("shows a waived flag as waived and no longer open", async () => {
    vi.mocked(getSummary).mockResolvedValue(summary([row({ franchiseId: "fb", flag: "waived", squadShort: 1, waivedReason: "No keeper left" })]));
    mount(commish());

    const waived = await screen.findByTestId("summary-row-fb");
    expect(waived.getAttribute("data-flag")).toBe("waived");
    expect(waived.textContent).toContain("Waived: No keeper left");
    expect(screen.getByTestId("summary-banner").textContent).toContain("No open flags");
  });

  it("offers no Resolve and drops the before-the-first-match line once the season has started", async () => {
    vi.mocked(getSummary).mockResolvedValue(summary([flagged], { fixable: false }));
    mount(commish());

    const banner = await screen.findByTestId("summary-banner");
    expect(banner.getAttribute("data-kind")).toBe("open");
    expect(banner.textContent).toContain("1 squad below minimum");
    expect(banner.textContent).not.toContain("before the first match");
    expect(screen.queryByTestId("resolve-open")).toBeNull();
  });

  it("reads the summary again when the auction's last seq moves", async () => {
    vi.mocked(getSummary).mockResolvedValue(summary([flagged]));
    const view = mount(commish(), 40);
    await screen.findByTestId("summary-row-fb");
    expect(getSummary).toHaveBeenCalledTimes(1);

    vi.mocked(getSummary).mockResolvedValue(summary([row({ franchiseId: "fb" })]));
    view.rerender(<EndedSummary roomId="r1" room={commish()} members={members} lastSeq={41} />);
    await waitFor(() => expect(screen.getByTestId("summary-row-fb").getAttribute("data-flag")).toBe("none"));
  });

  it("says so, with a way to retry, when the summary cannot be read", async () => {
    vi.mocked(getSummary).mockRejectedValueOnce(new ApiError(500, null));
    mount();

    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toContain("Couldn't load the summary");
    vi.mocked(getSummary).mockResolvedValue(summary([row({})]));
    await userEvent.click(within(alert).getByRole("button", { name: "Try again" }));
    expect(await screen.findByTestId("summary-row-fa")).toBeTruthy();
  });
});

describe("Resolve sheet (9l)", () => {
  async function open() {
    vi.mocked(getSummary).mockResolvedValue(summary([row({}), flagged]));
    mount(commish());
    await userEvent.click(await screen.findByTestId("resolve-open"));
    return screen.findByTestId("resolve-sheet");
  }

  it("lists the unsold players who fill the gap, the pickable one ticked and the one over the purse shown but not pickable", async () => {
    const sheet = await open();

    expect(sheet.textContent).toContain("Fix Blue FC's squad");
    expect(sheet.textContent).toContain("They have 0 GK and the room needs 1.");
    const ok = screen.getByTestId("fix-option-4");
    expect(ok.getAttribute("aria-checked")).toBe("true");
    expect((ok as HTMLButtonElement).disabled).toBe(false);
    const blocked = screen.getByTestId("fix-option-8") as HTMLButtonElement;
    expect(blocked.disabled).toBe(true);
    expect(blocked.textContent).toContain("Foreign · more than their purse (€100 M left)");
    expect(screen.getByTestId("purse-after").textContent).toBe("€99.7 M");
    expect(screen.getByTestId("resolve-confirm").textContent).toBe("Assign Fake 5");
  });

  it("assigns at base, closes, reads the summary again and confirms", async () => {
    vi.mocked(assignFlag).mockResolvedValue({ outcome: "accepted", lot: 4, seq: 41, serverNow: "x" });
    await open();
    vi.mocked(getSummary).mockResolvedValue(summary([row({}), row({ franchiseId: "fb", squad: 3, flag: "none" })]));

    await userEvent.click(screen.getByTestId("resolve-confirm"));

    expect(assignFlag).toHaveBeenCalledWith("r1", "fb", 4, expect.any(String));
    await waitFor(() => expect(screen.queryByTestId("resolve-sheet")).toBeNull());
    expect(await screen.findByText("Fake 5 assigned")).toBeTruthy();
    await waitFor(() => expect(screen.getByTestId("summary-row-fb").getAttribute("data-flag")).toBe("none"));
  });

  it("waives only with a reason, and sends it", async () => {
    vi.mocked(waiveFlag).mockResolvedValue({ outcome: "accepted", lot: 0, seq: 41, serverNow: "x" });
    await open();

    await userEvent.click(screen.getByTestId("waive-option"));
    const confirm = screen.getByTestId("resolve-confirm") as HTMLButtonElement;
    expect(confirm.textContent).toBe("Waive minimum");
    expect(confirm.disabled).toBe(true);
    await userEvent.type(screen.getByTestId("waive-reason"), "No keeper left ");
    expect(confirm.disabled).toBe(false);
    await userEvent.click(confirm);

    expect(waiveFlag).toHaveBeenCalledWith("r1", "fb", "No keeper left", expect.any(String));
    await waitFor(() => expect(screen.queryByTestId("resolve-sheet")).toBeNull());
    expect(await screen.findByText("Minimum waived")).toBeTruthy();
  });

  it("keeps the sheet and says why when the server refuses, then reads the summary again", async () => {
    vi.mocked(assignFlag).mockResolvedValue({ outcome: "rejected", reason: "not_unsold", lot: 4, serverNow: "x" });
    await open();
    const reads = vi.mocked(getSummary).mock.calls.length;

    await userEvent.click(screen.getByTestId("resolve-confirm"));

    expect((await screen.findByTestId("resolve-error")).textContent).toContain("no longer unsold");
    expect(screen.getByTestId("resolve-sheet")).toBeTruthy();
    await waitFor(() => expect(vi.mocked(getSummary).mock.calls.length).toBeGreaterThan(reads));
  });

  it("is a stale sheet once another tab resolved the flag: nothing can be sent", async () => {
    await open();
    vi.mocked(getSummary).mockResolvedValue(summary([row({}), row({ franchiseId: "fb", flag: "waived", squadShort: 1, waivedReason: "Done elsewhere" })]));
    // Another tab's event moves the seq; the sheet's franchise is no longer open.
    vi.mocked(assignFlag).mockResolvedValue({ outcome: "rejected", reason: "not_flagged", lot: 4, serverNow: "x" });
    await userEvent.click(screen.getByTestId("resolve-confirm"));

    expect((await screen.findByTestId("resolve-stale")).textContent).toContain("already been resolved");
    expect((screen.getByTestId("resolve-confirm") as HTMLButtonElement).disabled).toBe(true);
  });

  it("offers only the waiver when no unsold player fills the gap", async () => {
    vi.mocked(getSummary).mockResolvedValue(summary([{ ...flagged, fixes: [] }]));
    mount(commish());
    await userEvent.click(await screen.findByTestId("resolve-open"));

    expect(screen.getByText("No unsold player fills this gap.")).toBeTruthy();
    expect(screen.getByTestId("waive-option").getAttribute("aria-checked")).toBe("true");
  });
});
