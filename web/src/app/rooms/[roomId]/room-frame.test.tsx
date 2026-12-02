// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));
vi.mock("../../../api/client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../../../api/client")>()),
  getStandings: vi.fn(),
}));

import { ApiError, getStandings } from "../../../api/client";
import { RoomFrame } from "./room-frame";

afterEach(cleanup);
beforeEach(() => vi.clearAllMocks());

function frame(loaded = true) {
  return render(
    <RoomFrame roomId="r1" hue={38} roomName="Friends" sub="x" loaded={loaded} commish={false} pre={false} active="room">
      <p>body</p>
    </RoomFrame>,
  );
}

describe("RoomFrame season nav", () => {
  it("shows Standings once any match is scored, with Matches always there", async () => {
    vi.mocked(getStandings).mockResolvedValue({ matchesScored: 1, rows: [] });
    frame();

    const standings = await screen.findByRole("link", { name: /Standings/ });
    expect(standings.getAttribute("href")).toBe("/rooms/r1/standings");
    expect(screen.getByRole("link", { name: /Matches/ }).getAttribute("href")).toBe("/rooms/r1/matches");
  });

  it("hides Standings with no scored match, but keeps Matches", async () => {
    vi.mocked(getStandings).mockResolvedValue({ matchesScored: 0, rows: [] });
    frame();

    await waitFor(() => expect(getStandings).toHaveBeenCalled());
    expect(screen.getByRole("link", { name: /Matches/ })).toBeTruthy();
    expect(screen.queryByRole("link", { name: /Standings/ })).toBeNull();
  });

  it("keeps Standings hidden when the read fails, and reads nothing before the room loads", async () => {
    vi.mocked(getStandings).mockRejectedValue(new ApiError(500, null));
    frame();
    await waitFor(() => expect(getStandings).toHaveBeenCalled());
    expect(screen.queryByRole("link", { name: /Standings/ })).toBeNull();

    cleanup();
    vi.mocked(getStandings).mockClear();
    frame(false);
    expect(getStandings).not.toHaveBeenCalled();
    expect(screen.queryByRole("link", { name: /Matches/ })).toBeNull();
  });
});
