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
  getMe: vi.fn().mockResolvedValue(null),
  getRoom: vi.fn(),
  getMembers: vi.fn(),
  getPool: vi.fn(),
  getStandings: vi.fn(),
}));

import { ApiError, getMembers, getPool, getRoom, getStandings, type Standings } from "../../../../api/client";
import { act } from "@testing-library/react";
import { noteRead, resetSaved, SAVED_HEADER } from "../../../../pwa/saved";
import { commissionerRoom, members, pool, room } from "../season.test.fixtures";
import { StandingsView } from "./standings-view";

afterEach(() => {
  cleanup();
  resetSaved();
});
beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(getRoom).mockResolvedValue(room);
  vi.mocked(getMembers).mockResolvedValue(members);
  vi.mocked(getPool).mockResolvedValue(pool);
});

const standings = (over: Partial<Standings> = {}): Standings => ({
  matchesScored: 3,
  rows: [
    { franchiseId: "fb", name: "Bea Rovers", shortName: "BR", colour: "sky", rank: 1, total: 1234.5, last: 40, trend: [10, 50, 0, 40], movement: 1, mine: false },
    { franchiseId: "fa", name: "Ann United", shortName: "AU", colour: "crimson", rank: 2, total: 900, last: 0, trend: [10, 50, 0, 0], movement: -1, mine: true },
  ],
  ...over,
});

describe("StandingsView", () => {
  it("shows the offline banner with the saved time when the reads came from the saved copy, over the same rows", async () => {
    vi.mocked(getStandings).mockResolvedValue(standings());
    render(<StandingsView roomId="room-1" />);
    await screen.findAllByTestId("standing-row");
    expect(screen.queryByTestId("offline-banner")).toBeNull();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: String(new Date(2026, 0, 1, 9, 41).getTime()) })));
    expect(screen.getByTestId("offline-banner").textContent).toContain("Showing standings saved at");
    expect(screen.getAllByTestId("standing-row")).toHaveLength(2);
  });

  it("lists every franchise by rank with total, last, movement and a link to its squad", async () => {
    vi.mocked(getStandings).mockResolvedValue(standings());
    render(<StandingsView roomId="room-1" />);

    const rows = await screen.findAllByTestId("standing-row");
    expect(rows.map((r) => r.getAttribute("data-franchise"))).toEqual(["fb", "fa"]);
    expect(rows.map((r) => r.getAttribute("href"))).toEqual(["/rooms/room-1/squads?franchise=fb", "/rooms/room-1/squads?franchise=fa"]);
    expect(within(rows[0]).getByTestId("total").textContent).toBe("1,234.5");
    expect(within(rows[0]).getByTestId("last").textContent).toBe("+40");
    expect(within(rows[0]).getByTestId("movement").textContent).toBe("▲ 1");
    expect(within(rows[1]).getByTestId("movement").textContent).toBe("▼ 1");
    expect(within(rows[1]).getByText("You")).toBeTruthy();
    expect(within(rows[0]).getByText("Bea")).toBeTruthy();
  });

  it("shows a dash for movement and the matches-scored line in the header", async () => {
    vi.mocked(getStandings).mockResolvedValue(
      standings({ matchesScored: 1, rows: standings().rows.map((r) => ({ ...r, movement: null })) }),
    );
    render(<StandingsView roomId="room-1" />);

    const rows = await screen.findAllByTestId("standing-row");
    expect(within(rows[0]).getByTestId("movement").textContent).toBe("–");
    expect(screen.getByText(/Standings · after 1 match$/)).toBeTruthy();
  });

  it("draws every franchise at rank 1 on 0 when nothing is scored, and a Commissioner without a franchise sees it too", async () => {
    vi.mocked(getRoom).mockResolvedValue(commissionerRoom);
    vi.mocked(getStandings).mockResolvedValue({
      matchesScored: 0,
      rows: standings().rows.map((r) => ({ ...r, rank: 1, total: 0, last: 0, trend: [], movement: null, mine: false })),
    });
    render(<StandingsView roomId="room-1" />);

    const rows = await screen.findAllByTestId("standing-row");
    expect(rows.map((r) => r.getAttribute("data-rank"))).toEqual(["1", "1"]);
    expect(within(rows[0]).getByTestId("total").textContent).toBe("0");
  });

  it("shows the loading screen first, and the load error with a retry that recovers", async () => {
    vi.mocked(getStandings).mockRejectedValueOnce(new ApiError(500, null)).mockResolvedValue(standings());
    render(<StandingsView roomId="room-1" />);

    expect(screen.getByTestId("season-loading").getAttribute("aria-busy")).toBe("true");
    expect(await screen.findByText("Couldn't load the standings.")).toBeTruthy();

    await userEvent.click(screen.getByRole("button", { name: "Try again" }));

    expect((await screen.findAllByTestId("standing-row")).length).toBe(2);
    await waitFor(() => expect(screen.queryByText("Couldn't load the standings.")).toBeNull());
  });
});
