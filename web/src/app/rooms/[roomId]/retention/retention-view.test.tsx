// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from "@testing-library/react";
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
  getMe: vi.fn().mockResolvedValue(null),
  getRoom: vi.fn(),
  getMembers: vi.fn(),
  getStandings: vi.fn().mockRejectedValue(new Error("none")),
  sendRetention: vi.fn(),
  sendControl: vi.fn(),
}));
const resync = vi.fn();
let snapshot: { state: unknown; missing: boolean };
vi.mock("../../../../auction/useLive", () => ({
  useLive: () => ({ live: { resync }, clock: { ready: true, now: () => Date.parse("2031-01-02T12:00:00Z") }, snapshot }),
  useTicker: () => 0,
}));

import { getMembers, getRoom, sendControl, sendRetention, type AuctionState, type Member, type Room } from "../../../../api/client";
import { closesIn, RetentionView } from "./retention-view";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});
beforeEach(() => {
  vi.mocked(sendRetention).mockResolvedValue({ outcome: "accepted", seq: 1, serverNow: "x" } as never);
});

const labels = {
  packId: "stub",
  packVersion: "1",
  roles: [{ id: "def", label: "Defender", short: "DEF" }],
  tags: [
    { id: "local", label: "Local" },
    { id: "foreign", label: "Foreign" },
  ],
  restrictedCategories: [],
  stats: [],
  terminology: {},
};
const config = {
  name: "Friends",
  minManagers: 2,
  maxManagers: 10,
  purse: 10000,
  currencyCode: "EUR",
  displayUnit: { label: "Million", short: "M", divisor: 100 },
  incrementLadder: [{ from: 0, step: 5 }],
  squadMin: 1,
  squadMax: 5,
  roleMinimums: {},
  categoryQuotas: {},
  retention: { maxRetentions: 2, rtmCards: 1, tagLimits: { local: 1, foreign: 1 }, slabs: [{ tag: "local", prices: [300, 200] }, { tag: "foreign", prices: [200] }] },
  scoringRules: { rules: [] },
  ai: { enabled: true, lifelines: {}, reportCardVisibility: "room" },
};
const room = (role: "manager" | "commissioner", franchise: string | null): Room =>
  ({ id: "room-1", state: "auction_scheduled", myRole: role, commissioner: { id: "u", displayName: "Ann" }, configVersion: 1, franchiseCount: 3, myFranchiseId: franchise, advanceTo: [], createdAt: "x", packLabels: labels, config }) as unknown as Room;
const members = [
  { userId: "u1", displayName: "Ann", role: "commissioner", franchise: null },
  { userId: "u2", displayName: "Ben", role: "manager", franchise: { id: "fa", name: "Red FC", monogram: "RF", colour: "crimson" } },
  { userId: "u3", displayName: "Cy", role: "manager", franchise: { id: "fb", name: "Blue FC", monogram: "BF", colour: "sky" } },
  { userId: "u4", displayName: "Di", role: "manager", franchise: { id: "fc", name: "New FC", monogram: "NF", colour: "amber" } },
] as unknown as Member[];

const summary = (over: Record<string, unknown> = {}) => ({
  franchiseId: "fa",
  hasPrevious: true,
  maxRetentions: 2,
  used: 1,
  tags: [
    { tag: "local", used: 1, limit: 1 },
    { tag: "foreign", used: 0, limit: 1 },
  ],
  cost: 300,
  purseAfter: 9700,
  cards: 1,
  picks: ["p1"],
  ...over,
});
const players = [
  { playerId: "p1", franchiseId: "fa", name: "Fake One", country: "Spain", role: "def", tags: ["local"], cost: 300 },
  { playerId: "p2", franchiseId: "fa", name: "Fake Two", country: "Spain", role: "def", tags: ["foreign"], cost: 200 },
  { playerId: "p3", franchiseId: "fa", name: "Fake Three", country: "Spain", role: "def", tags: ["local"], cost: null },
];
const retention = (over: Record<string, unknown> = {}) => ({ mode: "continue", status: "open", closeAt: "2031-01-03T16:12:00Z", costMode: "slab", players, mine: summary(), ...over });
function showState(r: Record<string, unknown>) {
  snapshot = { missing: false, state: { phase: "scheduled", startsAt: "2031-01-04T20:00:00Z", retentionMode: "continue", retention: r } as unknown as AuctionState };
}

/** The Save button's words, without its icon's ligature name. */
const saveLabel = (el: HTMLElement = screen.getByTestId("retention-save")) => (el.textContent ?? "").replace(/^(check|bookmark|progress_activity)/, "");

describe("closesIn", () => {
  it("counts days, then hours and minutes, and seconds under a day", () => {
    expect(closesIn(((1 * 24 + 4) * 60 + 12) * 60_000)).toBe("1d 04:12");
    expect(closesIn((3 * 3600 + 5 * 60 + 9) * 1000)).toBe("03:05:09");
    expect(closesIn(-5)).toBe("00:00:00");
  });
});

describe("RetentionView as a manager", () => {
  beforeEach(() => {
    vi.mocked(getRoom).mockResolvedValue(room("manager", "fa"));
    vi.mocked(getMembers).mockResolvedValue(members);
  });

  it("shows the server's purse, cards and per-tag use with the pack's words and no currency symbol", async () => {
    showState(retention());
    render(<RetentionView roomId="room-1" />);

    expect((await screen.findByTestId("retention-purse")).textContent).toBe("97 M");
    expect(screen.getByTestId("retention-cards").textContent).toBe("1");
    expect(screen.getByText("LOCAL").nextElementSibling?.textContent).toBe("1/1");
    expect(screen.getByRole("button", { name: /Fake One/ }).getAttribute("aria-pressed")).toBe("true");
    expect(screen.getByRole("button", { name: /Fake One/ }).textContent).toContain("3 M");
    expect(saveLabel()).toBe("Saved");
    expect((screen.getByTestId("retention-save") as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText("Slab costs")).toBeTruthy();
  });

  it("changes the picks and the tiles on a tap without sending, and Save sends the whole set and then reads Saved", async () => {
    showState(retention());
    const { rerender } = render(<RetentionView roomId="room-1" />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: /Fake Two/ }));

    expect(sendRetention).not.toHaveBeenCalled();
    expect(screen.getByRole("button", { name: /Fake Two/ }).getAttribute("aria-pressed")).toBe("true");
    expect(screen.getByTestId("retention-purse").textContent).toBe("95 M");
    expect(screen.getByTestId("retention-cards").textContent).toBe("0");
    expect(screen.getByText("FOREIGN").nextElementSibling?.textContent).toBe("1/1");
    expect(saveLabel()).toBe("Save 2 picks");
    expect(screen.queryByText("Picks saved")).toBeNull();

    await user.click(screen.getByTestId("retention-save"));

    await waitFor(() => expect(sendRetention).toHaveBeenCalledWith("room-1", ["p1", "p2"], expect.any(String)));
    expect(await screen.findByText("Picks saved")).toBeTruthy();
    expect(saveLabel()).toBe("Saved");
    expect(resync).toHaveBeenCalled();

    // The server now holds both picks. Changing them again brings the button back; picks stay editable.
    showState(
      retention({
        mine: summary({ used: 2, tags: [{ tag: "local", used: 1, limit: 1 }, { tag: "foreign", used: 1, limit: 1 }], cost: 500, purseAfter: 9500, cards: 0, picks: ["p1", "p2"] }),
      }),
    );
    rerender(<RetentionView roomId="room-1" />);
    expect(saveLabel()).toBe("Saved");
    await user.click(screen.getByRole("button", { name: /Fake Two/ }));
    expect(saveLabel()).toBe("Save 1 pick");
    expect(screen.queryByText("Picks saved")).toBeNull();
    expect(sendRetention).toHaveBeenCalledTimes(1);
  });

  it("never reads Saved with no picks: a manager who has saved nothing sees Save 0 picks", async () => {
    showState(retention({ mine: summary({ used: 0, tags: [{ tag: "local", used: 0, limit: 1 }, { tag: "foreign", used: 0, limit: 1 }], cost: 0, purseAfter: 10000, cards: 2, picks: [] }) }));
    render(<RetentionView roomId="room-1" />);

    expect(saveLabel(await screen.findByTestId("retention-save"))).toBe("Save 0 picks");
    expect(saveLabel()).not.toContain("Saved");
    expect(screen.getByTestId("retention-cards").textContent).toBe("2");
  });

  it("refuses a pick past a tag limit on the page, naming the full tag, and sends nothing", async () => {
    showState(retention());
    render(<RetentionView roomId="room-1" />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: /Fake Three/ }));

    expect(await screen.findByText("Local is full: 1 of 1")).toBeTruthy();
    expect(screen.getByText(/Fake Three wasn't added/)).toBeTruthy();
    expect(screen.getByRole("button", { name: /Fake Three/ }).getAttribute("aria-pressed")).toBe("false");
    expect(saveLabel()).toBe("Saved");
    expect(sendRetention).not.toHaveBeenCalled();
  });

  it("shows the server's refusal of a save and keeps the picks for fixing", async () => {
    vi.mocked(sendRetention).mockResolvedValue({ outcome: "rejected", reason: "tag_limit", serverNow: "x" } as never);
    showState(retention());
    render(<RetentionView roomId="room-1" />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: /Fake Two/ }));
    await user.click(screen.getByTestId("retention-save"));

    expect(await screen.findByText("Local is full: 1 of 1")).toBeTruthy();
    expect(screen.getByRole("button", { name: /Fake Two/ }).getAttribute("aria-pressed")).toBe("true");
    expect(saveLabel()).toBe("Save 2 picks");
  });

  it("locks the list once the window closed and says what was kept", async () => {
    showState(retention({ status: "closed", mine: summary({ cost: 300 }) }));
    render(<RetentionView roomId="room-1" />);

    expect(await screen.findByText(/You kept 1 player for 3 M/)).toBeTruthy();
    expect((screen.getByRole("button", { name: /Fake One/ }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText("PURSE FOR THE AUCTION")).toBeTruthy();
    expect(screen.queryByTestId("retention-save")).toBeNull();
  });

  it("tells a franchise with no previous squad it is new this season", async () => {
    vi.mocked(getRoom).mockResolvedValue(room("manager", "fc"));
    showState(retention({ mine: summary({ franchiseId: "fc", hasPrevious: false, used: 0, tags: [], cards: 0, picks: [], cost: 0, purseAfter: 10000 }), players: [] }));
    render(<RetentionView roomId="room-1" />);

    expect(await screen.findByText("New this season")).toBeTruthy();
    expect(screen.getByTestId("retention-cards").textContent).toBe("0");
    expect(screen.queryByTestId("retention-save")).toBeNull();
  });

  it("says there is no window for a Fresh auction", async () => {
    snapshot = { missing: false, state: { phase: "scheduled", startsAt: "x", retentionMode: "fresh" } as unknown as AuctionState };
    render(<RetentionView roomId="room-1" />);
    expect(await screen.findByText("No retention window")).toBeTruthy();
  });
});

describe("RetentionView as the Commissioner", () => {
  beforeEach(() => {
    vi.mocked(getRoom).mockResolvedValue(room("commissioner", null));
    vi.mocked(getMembers).mockResolvedValue(members);
  });

  it("lists every franchise with its status and closes the window on request", async () => {
    vi.mocked(sendControl).mockResolvedValue({ outcome: "accepted", serverNow: "x" } as never);
    showState(retention({ mine: undefined, franchises: [summary(), summary({ franchiseId: "fb", used: 0, picks: [], cost: 0, purseAfter: 10000, cards: 2 })] }));
    render(<RetentionView roomId="room-1" />);
    const user = userEvent.setup();

    expect(await screen.findByText("Retention window")).toBeTruthy();
    expect(screen.getByTestId("closes-in").textContent).toBe("1d 04:12");
    expect(screen.getByText("SAVED")).toBeTruthy();
    expect(screen.getByText("NO PICKS YET")).toBeTruthy();
    expect(screen.getByText("NEW")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Close now" }));

    await waitFor(() => expect(sendControl).toHaveBeenCalledWith("room-1", "close_retention", {}, expect.any(String)));
  });

  it("warns that the pool is short after the close, with the server's reason and a link to the pool", async () => {
    showState(retention({ status: "closed", mine: undefined, franchises: [summary()], poolShort: "The pool has 2 players but 3 are needed to fill every squad; add players first" }));
    render(<RetentionView roomId="room-1" />);

    const warning = await screen.findByTestId("pool-short");
    expect(warning.textContent).toContain("The pool is short for this auction");
    expect(warning.textContent).toContain("The pool has 2 players but 3 are needed");
    expect(screen.getByRole("link", { name: "Open player pool" }).getAttribute("href")).toBe("/rooms/room-1/pool");
    expect(screen.getAllByText("KEPT").length).toBeGreaterThan(0);
    expect(screen.queryByRole("button", { name: "Close now" })).toBeNull();
  });
});
