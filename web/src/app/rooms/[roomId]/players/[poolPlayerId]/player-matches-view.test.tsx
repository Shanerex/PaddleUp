// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));
vi.mock("../../../../../api/client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../../../../../api/client")>()),
  getMe: vi.fn().mockResolvedValue(null),
  getRoom: vi.fn(),
  getMembers: vi.fn(),
  getPool: vi.fn(),
  getStandings: vi.fn().mockResolvedValue({ matchesScored: 2, rows: [] }),
  getAuction: vi.fn(),
  getPlayerMatches: vi.fn(),
}));

import { ApiError, getAuction, getMembers, getPlayerMatches, getPool, getRoom, type AuctionState, type PlayerMatches } from "../../../../../api/client";
import { members, pool, room } from "../../season.test.fixtures";
import { PlayerMatchesView } from "./player-matches-view";

afterEach(cleanup);
beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(getRoom).mockResolvedValue(room);
  vi.mocked(getMembers).mockResolvedValue(members);
  vi.mocked(getPool).mockResolvedValue(pool);
  vi.mocked(getAuction).mockResolvedValue({ standings: [{ franchiseId: "fa", purse: 1, squad: [{ lot: 1, playerId: "p2", price: 20_000_000 }] }] } as unknown as AuctionState);
});

const mref = (n: number, chip = "PROVIDER") => ({ matchId: `m${n}`, n, label: n === 3 ? "Final" : null, startsAt: `2031-04-0${n}T14:00:00Z`, chip });
const view = (over: Partial<PlayerMatches> = {}): PlayerMatches => ({
  player: { poolPlayerId: "p2", name: "Fake 2", role: "def" },
  owner: { id: "fa", name: "Ann United", shortName: "AU", colour: "crimson" },
  seasonTotal: 31.5,
  rows: [
    { match: mref(3), points: 20, chip: "MANUAL" },
    { match: mref(2), points: 0, chip: "PROVIDER" },
    { match: mref(1), points: 11.5, chip: "PROVIDER_MANUAL" },
  ],
  ...over,
});

describe("PlayerMatchesView", () => {
  it("shows the player, owner and price, the two tiles, and the rows newest first with the total they add up to", async () => {
    vi.mocked(getPlayerMatches).mockResolvedValue(view());
    render(<PlayerMatchesView roomId="room-1" poolPlayerId="p2" />);

    const rows = await screen.findAllByTestId("player-match-row");
    expect(rows.map((r) => r.getAttribute("data-match"))).toEqual(["m3", "m2", "m1"]);
    expect(rows.map((r) => within(r).getByTestId("row-points").textContent)).toEqual(["+20", "0", "+11.5"]);
    expect(rows[0].getAttribute("href")).toBe("/rooms/room-1/matches/m3/players/p2");
    expect(within(rows[0]).getByText("Final")).toBeTruthy();
    expect(within(rows[1]).getByText("Match 2")).toBeTruthy();
    expect(screen.getByTestId("season-total").textContent).toBe("31.5");
    expect(screen.getByTestId("matches-scored").textContent).toBe("3");
    expect(screen.getByTestId("rows-total").textContent).toBe("31.5 pts");
    expect(await screen.findByText(/bought for €20 M/)).toBeTruthy();
    expect(screen.getByText("DEF")).toBeTruthy();
    expect(screen.getByText("Fake 2 · season")).toBeTruthy();
  });

  it("tags MANUAL only where a value was entered by hand", async () => {
    vi.mocked(getPlayerMatches).mockResolvedValue(view());
    render(<PlayerMatchesView roomId="room-1" poolPlayerId="p2" />);

    const rows = await screen.findAllByTestId("player-match-row");
    expect(within(rows[0]).queryByText("MANUAL")).not.toBeNull();
    expect(within(rows[1]).queryByText("MANUAL")).toBeNull();
    expect(within(rows[2]).queryByText("MANUAL")).not.toBeNull();
  });

  it("leads back to the owner's squad", async () => {
    vi.mocked(getPlayerMatches).mockResolvedValue(view());
    render(<PlayerMatchesView roomId="room-1" poolPlayerId="p2" />);

    const back = await screen.findByRole("link", { name: /Ann United/ });
    expect(back.getAttribute("href")).toBe("/rooms/room-1/squads?franchise=fa");
  });

  it("shows the empty state under the tiles when nothing is scored, and no owner for an unowned player", async () => {
    vi.mocked(getPlayerMatches).mockResolvedValue(view({ rows: [], seasonTotal: 0, owner: null as never }));
    render(<PlayerMatchesView roomId="room-1" poolPlayerId="p2" />);

    expect(await screen.findByTestId("player-matches-empty")).toBeTruthy();
    expect(screen.getByText("No points recorded yet")).toBeTruthy();
    expect(screen.getByTestId("season-total").textContent).toBe("0");
    expect(screen.getByTestId("matches-scored").textContent).toBe("0");
    expect(screen.getByTestId("owner-line").textContent).toBe("Not in any squad");
  });

  it("shows the error with a retry, and not found on a 404", async () => {
    vi.mocked(getPlayerMatches).mockRejectedValueOnce(new ApiError(500, null)).mockResolvedValue(view());
    const { unmount } = render(<PlayerMatchesView roomId="room-1" poolPlayerId="p2" />);
    expect(await screen.findByText("Couldn't load that player.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect((await screen.findAllByTestId("player-match-row")).length).toBe(3);
    unmount();

    vi.mocked(getPlayerMatches).mockRejectedValue(new ApiError(404, { error: "unknown_player" }));
    render(<PlayerMatchesView roomId="room-1" poolPlayerId="zz" />);
    expect(await screen.findByText("Can't find that player.")).toBeTruthy();
  });

  it("shows the loading screen first", () => {
    vi.mocked(getPlayerMatches).mockReturnValue(new Promise(() => {}));
    render(<PlayerMatchesView roomId="room-1" poolPlayerId="p2" />);

    expect(screen.getByTestId("season-loading").getAttribute("aria-busy")).toBe("true");
  });
});
