// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { AuctionState } from "../../../../api/client";
import { RtmDone, RtmPanel, stepOnLadder } from "./rtm-panel";

afterEach(cleanup);

const ladder = [
  { from: 0, step: 5 },
  { from: 100, step: 10 },
];
const who = (id: string | null | undefined) =>
  id === "prev" ? { name: "Red FC", monogram: "RF", colour: "crimson" } : id === "win" ? { name: "Blue FC", monogram: "BF", colour: "sky" } : null;
const money = (n: number) => `${n / 100} Cr`;

function state(step: "offer" | "raise" | "match", over: { standing?: number; offered?: number } = {}): AuctionState {
  return {
    phase: "live",
    lot: { no: 4, name: "Fake 4", basePrice: 2000 },
    config: { ladder },
    cards: [{ franchiseId: "prev", cards: 2 }],
    rtm: { step, rtmFranchiseId: "prev", winnerFranchiseId: "win", offered: over.offered ?? 1800, standing: over.standing ?? 1800, nextRaise: (over.standing ?? 1800) + 100, stepSeconds: 30 },
  } as unknown as AuctionState;
}

function show(s: AuctionState, me: string | null, extra: Partial<Parameters<typeof RtmPanel>[0]> = {}) {
  const onAct = vi.fn();
  const onRaise = vi.fn();
  render(<RtmPanel state={s} me={me} money={money} timeLeftMs={22_000} who={who} raise={s.rtm!.nextRaise} onRaise={onRaise} busy={false} onAct={onAct} {...extra} />);
  return { onAct, onRaise };
}

describe("stepOnLadder", () => {
  it("steps by the increment at that price and never below the floor", () => {
    expect(stepOnLadder(ladder, 90, 1, 0)).toBe(95);
    expect(stepOnLadder(ladder, 100, 1, 0)).toBe(110);
    expect(stepOnLadder(ladder, 110, -1, 0)).toBe(100);
    expect(stepOnLadder(ladder, 100, -1, 0)).toBe(95);
    expect(stepOnLadder(ladder, 50, -1, 50)).toBe(50);
  });
});

describe("RtmPanel", () => {
  it("offers the previous franchise the card or a pass with its cards and the step's clock", async () => {
    const { onAct } = show(state("offer"), "prev");
    const user = userEvent.setup();

    expect(screen.getByTestId("rtm-time").textContent).toBe("0:22");
    expect(screen.getByText("RTM cards").nextElementSibling?.textContent).toBe("2");
    expect(screen.getByText(/Play an RTM card to take the player back at/).textContent).toContain("18 Cr");
    await user.click(screen.getByRole("button", { name: "Play RTM card" }));
    await user.click(screen.getByRole("button", { name: "Pass" }));
    expect(onAct.mock.calls).toEqual([["invoke"], ["pass"]]);
  });

  it("lets the winner raise from the next increment or hold, once", async () => {
    const { onAct, onRaise } = show(state("raise"), "win");
    const user = userEvent.setup();

    expect(screen.getByTestId("rtm-raise").textContent).toBe("19 Cr");
    await user.click(screen.getByRole("button", { name: "Raise more" }));
    expect(onRaise).toHaveBeenCalledWith(1910);
    expect((screen.getByRole("button", { name: "Lower the raise" }) as HTMLButtonElement).disabled).toBe(true);
    await user.click(screen.getByRole("button", { name: "Raise to 19 Cr" }));
    await user.click(screen.getByRole("button", { name: "Hold at 18 Cr" }));
    expect(onAct.mock.calls).toEqual([["raise", 1900], ["hold"]]);
  });

  it("asks the previous franchise to match the standing amount, naming the raise, or decline", async () => {
    const { onAct } = show(state("match", { standing: 2000, offered: 1800 }), "prev");
    const user = userEvent.setup();

    expect(screen.getByText(/Their final raise took it from/).textContent).toContain("18 Cr");
    expect(screen.getByText(/Their final raise took it from/).textContent).toContain("20 Cr");
    expect(screen.getByText("RTM cards after a match").nextElementSibling?.textContent).toBe("1");
    await user.click(screen.getByRole("button", { name: "Match 20 Cr" }));
    await user.click(screen.getByRole("button", { name: "Decline" }));
    expect(onAct.mock.calls).toEqual([["match"], ["decline"]]);
  });

  it("says a hold when nobody raised", () => {
    show(state("match"), "prev");
    expect(screen.getByText(/They held at/)).toBeTruthy();
  });

  it("shows everyone else a waiting line for the step in play, with no buttons", () => {
    for (const [step, words] of [
      ["offer", "Red FC is deciding whether to play their RTM card…"],
      ["raise", "Blue FC is making their one final raise…"],
      ["match", "Red FC is deciding whether to match 18 Cr…"],
    ] as const) {
      cleanup();
      show(state(step), "other");
      expect(within(screen.getByTestId("rtm-waiting")).getByText(words)).toBeTruthy();
      expect(screen.queryAllByRole("button")).toHaveLength(0);
    }
  });

  it("waits too for the winner during the raise step and for the previous franchise during the offer", () => {
    show(state("offer"), "win");
    expect(screen.getByTestId("rtm-waiting")).toBeTruthy();
    cleanup();
    show(state("raise"), "prev");
    expect(screen.getByTestId("rtm-waiting")).toBeTruthy();
  });

  it("renders nothing without an offer and shows the settled line", () => {
    const none = { ...state("offer"), rtm: undefined } as AuctionState;
    const { container } = render(<RtmPanel state={none} me="prev" money={money} timeLeftMs={null} who={who} raise={0} onRaise={() => {}} busy={false} onAct={() => {}} />);
    expect(container.textContent).toBe("");
    render(<RtmDone text="You matched 18 Cr. The player stays with you." />);
    expect(screen.getByTestId("rtm-done").textContent).toContain("matched");
  });
});
