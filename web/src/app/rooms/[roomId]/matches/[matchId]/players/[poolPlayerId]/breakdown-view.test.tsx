// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));
vi.mock("../../../../../../../api/client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../../../../../../../api/client")>()),
  getMe: vi.fn().mockResolvedValue(null),
  getRoom: vi.fn(),
  getMembers: vi.fn(),
  getPool: vi.fn(),
  getStandings: vi.fn().mockResolvedValue({ matchesScored: 2, rows: [] }),
  getAuction: vi.fn(),
  getBreakdown: vi.fn(),
}));

import { ApiError, getAuction, getBreakdown, getMembers, getPool, getRoom, type AuctionState, type Breakdown } from "../../../../../../../api/client";
import { members, pool, room } from "../../../../season.test.fixtures";
import { BreakdownView } from "./breakdown-view";

afterEach(cleanup);
beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(getRoom).mockResolvedValue(room);
  vi.mocked(getMembers).mockResolvedValue(members);
  vi.mocked(getPool).mockResolvedValue(pool);
  vi.mocked(getAuction).mockResolvedValue({ standings: [{ franchiseId: "fa", purse: 1, squad: [{ lot: 1, playerId: "p2", price: 20_000_000 }] }] } as unknown as AuctionState);
});

const base = (over: Partial<Breakdown> = {}): Breakdown => ({
  match: { matchId: "m2", n: 2, label: null, startsAt: "2031-04-02T14:00:00Z", chip: "PROVIDER" },
  player: { poolPlayerId: "p2", name: "Fake 2", role: "def" },
  owner: { id: "fa", name: "Ann United", shortName: "AU", colour: "crimson" },
  total: 31.5,
  lines: [
    { ruleId: "a", label: "Appearance", points: 4 },
    { ruleId: "b", label: "Clean sheet", points: 30 },
    { ruleId: "c", label: "Yellow card", points: -2.5 },
  ],
  chip: "PROVIDER_MANUAL",
  ...over,
});

describe("BreakdownView", () => {
  it("lists each rule line, the total they add up to, the chip and the price in the room's money", async () => {
    vi.mocked(getBreakdown).mockResolvedValue(base());
    render(<BreakdownView roomId="room-1" matchId="m2" poolPlayerId="p2" />);

    const lines = await screen.findAllByTestId("line");
    expect(lines.map((l) => l.textContent)).toEqual(["Appearance+4", "Clean sheet+30", "Yellow card−2.5"]);
    expect(screen.getByTestId("total").textContent).toBe("31.5 pts");
    expect(screen.getByTestId("source-chip").textContent).toBe("PROVIDER + MANUAL");
    expect(await screen.findByText(/bought for €20 M/)).toBeTruthy();
    expect(screen.getByTestId("owner-line").textContent).toContain("Ann United");
    expect(screen.getByText("DEF")).toBeTruthy();
  });

  it("reads No points recorded for a player with no stored row, with no total and no chip", async () => {
    vi.mocked(getBreakdown).mockResolvedValue(base({ total: null, lines: [], chip: null }));
    render(<BreakdownView roomId="room-1" matchId="m2" poolPlayerId="p2" />);

    expect(await screen.findByTestId("no-points")).toBeTruthy();
    expect(screen.queryByTestId("total")).toBeNull();
    expect(screen.queryByTestId("source-chip")).toBeNull();
  });

  it("still shows the player when the auction cannot say what was paid, and an unowned player has no owner", async () => {
    vi.mocked(getAuction).mockRejectedValue(new ApiError(404, { error: "no_auction" }));
    vi.mocked(getBreakdown).mockResolvedValue(base({ owner: null as never }));
    render(<BreakdownView roomId="room-1" matchId="m2" poolPlayerId="p2" />);

    const line = await screen.findByTestId("owner-line");
    expect(line.textContent).toBe("Not in any squad");
  });

  it("offers no Something's off or Override stats action", async () => {
    vi.mocked(getBreakdown).mockResolvedValue(base());
    render(<BreakdownView roomId="room-1" matchId="m2" poolPlayerId="p2" />);

    await screen.findByTestId("breakdown");
    expect(screen.queryByText(/Something's off/)).toBeNull();
    expect(screen.queryByText(/Override stats/)).toBeNull();
    expect(within(document.body).queryByRole("button", { name: /override/i })).toBeNull();
  });

  it("says the player is not there on a 404", async () => {
    vi.mocked(getBreakdown).mockRejectedValue(new ApiError(404, { error: "unknown_player" }));
    render(<BreakdownView roomId="room-1" matchId="m2" poolPlayerId="zz" />);

    expect(await screen.findByText("Can't find that player.")).toBeTruthy();
  });
});
