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
vi.mock("../../../../../api/client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../../../../../api/client")>()),
  getMe: vi.fn().mockResolvedValue(null),
  getRoom: vi.fn(),
  getMembers: vi.fn(),
  getPool: vi.fn(),
  getStandings: vi.fn().mockResolvedValue({ matchesScored: 2, rows: [] }),
  getResult: vi.fn(),
}));

import { ApiError, getMembers, getPool, getResult, getRoom, type MatchView as Match } from "../../../../../api/client";
import { commissionerRoom, members, pool, room } from "../../season.test.fixtures";
import { MatchView } from "./match-view";

afterEach(cleanup);
beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(getRoom).mockResolvedValue(room);
  vi.mocked(getMembers).mockResolvedValue(members);
  vi.mocked(getPool).mockResolvedValue(pool);
});

const view = (over: Partial<Match> = {}): Match => ({
  match: { matchId: "m2", n: 2, label: "Final", startsAt: "2031-04-02T14:00:00Z", chip: "PROVIDER_MANUAL" },
  franchises: [
    { franchiseId: "fb", name: "Bea Rovers", shortName: "BR", colour: "sky", rank: 1, points: 80, scorers: 3, mine: false },
    { franchiseId: "fa", name: "Ann United", shortName: "AU", colour: "crimson", rank: 2, points: 42.5, scorers: 2, mine: true },
  ],
  mine: [
    { poolPlayerId: "p2", name: "Fake 2", role: "def", points: 30 },
    { poolPlayerId: "p1", name: "Fake 1", role: "gk", points: 12.5 },
  ],
  ...over,
});

describe("MatchView", () => {
  it("lists franchises best first with how many scored, in the pack's words", async () => {
    vi.mocked(getResult).mockResolvedValue(view());
    render(<MatchView roomId="room-1" matchId="m2" />);

    const rows = await screen.findAllByTestId("match-franchise");
    expect(rows.map((r) => r.getAttribute("data-franchise"))).toEqual(["fb", "fa"]);
    expect(within(rows[0]).getByTestId("scorers").textContent).toBe("3 scored");
    expect(within(rows[0]).getByTestId("points").textContent).toBe("80");
    expect(within(rows[1]).getByTestId("points").textContent).toBe("42.5");
    expect(screen.getByRole("heading", { name: "Final" })).toBeTruthy();
    expect(screen.getByText(/Match 2 · .* · provider \+ manual/)).toBeTruthy();
  });

  it("shows my players with points, their total, a role chip and a link to each breakdown", async () => {
    vi.mocked(getResult).mockResolvedValue(view());
    render(<MatchView roomId="room-1" matchId="m2" />);

    const card = await screen.findByTestId("match-mine");
    expect(card.textContent).toContain("YOUR PLAYERS · +42.5");
    const rows = within(card).getAllByTestId("mine-player");
    expect(rows.map((r) => r.getAttribute("href"))).toEqual(["/rooms/room-1/matches/m2/players/p2", "/rooms/room-1/matches/m2/players/p1"]);
    expect(rows[0].textContent).toContain("DEF");
    expect(rows[0].textContent).toContain("Fake 2");
    expect(rows[0].textContent).toContain("+30");
  });

  it("hides the your-players card for a Commissioner without a franchise", async () => {
    vi.mocked(getRoom).mockResolvedValue(commissionerRoom);
    vi.mocked(getResult).mockResolvedValue(view({ mine: [] }));
    render(<MatchView roomId="room-1" matchId="m2" />);

    await screen.findAllByTestId("match-franchise");
    expect(screen.queryByTestId("match-mine")).toBeNull();
  });

  it("says so when the match has no stored points", async () => {
    vi.mocked(getResult).mockResolvedValue(view({ franchises: [], mine: [] }));
    render(<MatchView roomId="room-1" matchId="m2" />);

    expect(await screen.findByTestId("match-none")).toBeTruthy();
    expect(screen.queryByTestId("match-mine")).toBeNull();
  });

  it("says the match is not there on a 404", async () => {
    vi.mocked(getResult).mockRejectedValue(new ApiError(404, { error: "unknown_match" }));
    render(<MatchView roomId="room-1" matchId="zz" />);

    expect(await screen.findByText("Can't find that match.")).toBeTruthy();
  });
});
