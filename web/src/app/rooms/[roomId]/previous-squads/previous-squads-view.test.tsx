// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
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
  getPreviousSquads: vi.fn(),
  savePreviousSquad: vi.fn(),
  saveConfig: vi.fn(),
  getStandings: vi.fn().mockRejectedValue(new Error("none")),
}));

import { getMembers, getPool, getPreviousSquads, getRoom, saveConfig, savePreviousSquad, type Member, type Pool, type PreviousSquads, type Room } from "../../../../api/client";
import { PreviousSquadsView } from "./previous-squads-view";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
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
  retention: { maxRetentions: 2, rtmCards: 1, tagLimits: { local: 1 }, slabs: [{ tag: "local", prices: [300, 200] }] },
  scoringRules: { rules: [] },
  ai: { enabled: true, lifelines: {}, reportCardVisibility: "room" },
};
const room = { id: "room-1", state: "setup", myRole: "commissioner", commissioner: { id: "u", displayName: "Ann" }, configVersion: 4, franchiseCount: 2, myFranchiseId: null, advanceTo: ["auction_scheduled"], createdAt: "x", packLabels: labels, config } as unknown as Room;
const members = [
  { userId: "u1", displayName: "Ann", role: "commissioner", franchise: null },
  { userId: "u2", displayName: "Ben", role: "manager", franchise: { id: "fa", name: "Red FC", monogram: "RF", colour: "crimson" } },
  { userId: "u3", displayName: "Cy", role: "manager", franchise: { id: "fb", name: "Blue FC", monogram: "BF", colour: "sky" } },
] as unknown as Member[];
const pool = {
  hasPool: true,
  players: [
    { id: "p1", name: "Fake One", country: "Spain", role: "def", tags: ["local"], basePrice: 100 },
    { id: "p2", name: "Fake Two", country: "Spain", role: "def", tags: ["foreign"], basePrice: 100 },
    { id: "p3", name: "Fake Three", country: "Spain", role: "def", tags: [], basePrice: 100 },
  ],
} as unknown as Pool;
const player = (id: string, name: string, cost: number | null = null) => ({ playerId: id, name, country: "Spain", role: "def", tags: ["local"], basePrice: 100, customCost: cost ?? undefined });
const squads = (over: Partial<PreviousSquads> = {}): PreviousSquads =>
  ({ costMode: "slab", editable: true, franchises: [{ franchiseId: "fa", players: [player("p1", "Fake One")] }, { franchiseId: "fb", players: [] }], ...over }) as PreviousSquads;

beforeEach(() => {
  vi.mocked(getRoom).mockResolvedValue(room);
  vi.mocked(getMembers).mockResolvedValue(members);
  vi.mocked(getPool).mockResolvedValue(pool);
  vi.mocked(getPreviousSquads).mockResolvedValue(squads());
  vi.mocked(savePreviousSquad).mockResolvedValue(squads());
});

describe("PreviousSquadsView (Room `prevSquads`, `prevSquadsCustomCost`)", () => {
  it("shows a chip per franchise with its player count or NEW, and the selected squad", async () => {
    render(<PreviousSquadsView roomId="room-1" />);

    expect(await screen.findByText("Fake One")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Red FC, 1 player" }).getAttribute("aria-pressed")).toBe("true");
    expect(screen.getByText("NEW")).toBeTruthy();
    expect(screen.getByText("1 player from last season")).toBeTruthy();
    // Slab mode: costs come from the pack, in the display unit with no currency symbol.
    expect(screen.getByText("Slab costs")).toBeTruthy();
    expect(screen.getByText(/3 · 2 M/)).toBeTruthy();
    expect(screen.queryByLabelText(/Retention cost for/)).toBeNull();
    // The new franchise says it has no retention and no cards.
    fireEvent.click(screen.getByRole("button", { name: "Blue FC, new this season" }));
    expect(screen.getByText("New this season: no retention, no RTM cards")).toBeTruthy();
  });

  it("saves the whole squad when a player is added from the pool, leaving out those already held", async () => {
    render(<PreviousSquadsView roomId="room-1" />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: "Add a player from the pool" }));
    const sheet = within(screen.getByRole("dialog"));
    expect(sheet.queryByText("Fake One")).toBeNull();
    await user.click(sheet.getByRole("button", { name: /Fake Two/ }));

    await waitFor(() => expect(savePreviousSquad).toHaveBeenCalledWith("room-1", "fa", [{ playerId: "p1", customCost: null }, { playerId: "p2", customCost: null }]));
  });

  it("removes a player by saving the squad without it", async () => {
    render(<PreviousSquadsView roomId="room-1" />);

    fireEvent.click(await screen.findByRole("button", { name: "Remove Fake One" }));

    await waitFor(() => expect(savePreviousSquad).toHaveBeenCalledWith("room-1", "fa", []));
  });

  it("takes a cost per player in custom mode, sent in the smallest unit, with a missing one marked", async () => {
    const custom = squads({ costMode: "custom", franchises: [{ franchiseId: "fa", players: [player("p1", "Fake One"), player("p2", "Fake Two", 1500)] }, { franchiseId: "fb", players: [] }] });
    vi.mocked(getPreviousSquads).mockResolvedValue(custom);
    vi.mocked(savePreviousSquad).mockResolvedValue(custom);
    render(<PreviousSquadsView roomId="room-1" />);

    const missing = await screen.findByLabelText("Retention cost for Fake One");
    expect((screen.getByLabelText("Retention cost for Fake Two") as HTMLInputElement).value).toBe("15");
    fireEvent.change(missing, { target: { value: "4.5" } });
    fireEvent.blur(missing);

    await waitFor(() => expect(savePreviousSquad).toHaveBeenCalledWith("room-1", "fa", [{ playerId: "p1", customCost: 450 }, { playerId: "p2", customCost: 1500 }]));
    expect(screen.queryByText("Slab costs")).toBeNull();
  });

  it("writes the cost mode and the retentions per franchise through the room config", async () => {
    vi.mocked(saveConfig).mockResolvedValue(room);
    render(<PreviousSquadsView roomId="room-1" />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("radio", { name: "Custom" }));
    await waitFor(() => expect(saveConfig).toHaveBeenCalledWith("room-1", 4, expect.objectContaining({ retention: expect.objectContaining({ costMode: "custom", maxRetentions: 2 }) })));
    await user.click(screen.getByRole("button", { name: "More" }));
    await waitFor(() => expect(saveConfig).toHaveBeenLastCalledWith("room-1", 4, expect.objectContaining({ retention: expect.objectContaining({ maxRetentions: 3 }) })));
  });

  it("locks every control and says why once the auction is scheduled", async () => {
    vi.mocked(getPreviousSquads).mockResolvedValue(squads({ editable: false }));
    render(<PreviousSquadsView roomId="room-1" />);

    expect(await screen.findByText(/previous squads and retention costs can no longer change/)).toBeTruthy();
    expect((screen.getByRole("button", { name: "Add a player from the pool" }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole("button", { name: "Remove Fake One" }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole("radio", { name: "Custom" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("shows the server's reason when a save is refused and reloads the truth", async () => {
    const { ApiError } = await import("../../../../api/client");
    vi.mocked(savePreviousSquad).mockRejectedValue(new ApiError(409, { error: "duplicate", message: "A player is already in another franchise's previous squad" }));
    render(<PreviousSquadsView roomId="room-1" />);

    fireEvent.click(await screen.findByRole("button", { name: "Remove Fake One" }));

    expect((await screen.findByRole("alert")).textContent).toContain("Not saved.");
    await waitFor(() => expect(getPreviousSquads).toHaveBeenCalledTimes(2));
  });

  it("says only the Commissioner sets previous squads to a manager and reads nothing", async () => {
    vi.mocked(getRoom).mockResolvedValue({ ...room, myRole: "manager", myFranchiseId: "fa" } as Room);
    render(<PreviousSquadsView roomId="room-1" />);

    expect(await screen.findByText(/Only the Commissioner sets previous squads/)).toBeTruthy();
    expect(getPreviousSquads).not.toHaveBeenCalled();
  });
});
