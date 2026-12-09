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
vi.mock("../../../../api/client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../../../../api/client")>()),
  getMe: vi.fn().mockResolvedValue(null),
  getRoom: vi.fn(),
  getMembers: vi.fn(),
  getPool: vi.fn(),
  getStandings: vi.fn().mockResolvedValue({ matchesScored: 2, rows: [] }),
  getResults: vi.fn(),
}));

import { ApiError, getMembers, getPool, getResults, getRoom, type ScoredMatch } from "../../../../api/client";
import { act } from "@testing-library/react";
import { noteRead, resetSaved, SAVED_HEADER } from "../../../../pwa/saved";
import { commissionerRoom, members, pool, room } from "../season.test.fixtures";
import { MatchesView } from "./matches-view";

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

const match = (n: number, chip: string, over: Partial<ScoredMatch> = {}): ScoredMatch => ({
  match: { matchId: `m${n}`, n, label: n === 3 ? "Final" : null, startsAt: "2031-04-0" + n + "T14:00:00Z", chip },
  myPoints: 12.5,
  myRank: 2,
  ...over,
});

describe("MatchesView", () => {
  it("never shows the offline banner: only standings and squads are saved", async () => {
    vi.mocked(getResults).mockResolvedValue([match(1, "PROVIDER")]);
    render(<MatchesView roomId="room-1" />);
    await screen.findAllByTestId("match-row");
    act(() => noteRead(new Headers({ [SAVED_HEADER]: String(Date.now()) })));
    expect(screen.queryByTestId("offline-banner")).toBeNull();
  });

  it("lists the scored matches in the order given with number, label, points, rank and a link", async () => {
    vi.mocked(getResults).mockResolvedValue([match(3, "PROVIDER_MANUAL"), match(1, "PROVIDER", { myPoints: 0, myRank: 1 })]);
    render(<MatchesView roomId="room-1" />);

    const rows = await screen.findAllByTestId("match-row");
    expect(rows.map((r) => r.getAttribute("href"))).toEqual(["/rooms/room-1/matches/m3", "/rooms/room-1/matches/m1"]);
    expect(within(rows[0]).getByText("Final")).toBeTruthy();
    expect(within(rows[1]).getByText("Match 1")).toBeTruthy();
    expect(within(rows[0]).getByTestId("my-points").textContent).toBe("+12.5");
    expect(within(rows[0]).getByTestId("my-rank").textContent).toBe("2nd of 2");
    expect(within(rows[1]).getByTestId("my-points").textContent).toBe("0");
    expect(rows.map((r) => r.getAttribute("data-chip"))).toEqual(["PROVIDER_MANUAL", "PROVIDER"]);
    expect(within(rows[0]).getByText("MANUAL")).toBeTruthy();
    expect(within(rows[1]).queryByText("PROVIDER")).toBeNull();
  });

  it("shows the empty state when nothing is scored", async () => {
    vi.mocked(getResults).mockResolvedValue([]);
    render(<MatchesView roomId="room-1" />);

    expect(await screen.findByTestId("matches-empty")).toBeTruthy();
    expect(screen.getByText("No matches scored yet")).toBeTruthy();
    expect(screen.queryByTestId("match-row")).toBeNull();
  });

  it("shows a dash and no rank for a Commissioner without a franchise", async () => {
    vi.mocked(getRoom).mockResolvedValue(commissionerRoom);
    vi.mocked(getResults).mockResolvedValue([match(1, "MANUAL", { myPoints: null, myRank: null })]);
    render(<MatchesView roomId="room-1" />);

    const row = await screen.findByTestId("match-row");
    expect(within(row).getByTestId("my-points").textContent).toBe("—");
    expect(within(row).queryByTestId("my-rank")).toBeNull();
    expect(within(row).getByText("MANUAL")).toBeTruthy();
  });

  it("shows the error with a retry that recovers", async () => {
    vi.mocked(getResults).mockRejectedValueOnce(new ApiError(500, null)).mockResolvedValue([match(1, "PROVIDER")]);
    render(<MatchesView roomId="room-1" />);

    expect(await screen.findByText("Couldn't load the matches.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Try again" }));

    expect(await screen.findByTestId("match-row")).toBeTruthy();
  });
});
