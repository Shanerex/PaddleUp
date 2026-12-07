// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: React.ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));
vi.mock("../api/client", async (importOriginal) => ({ ...(await importOriginal<typeof import("../api/client")>()), scheduleAuction: vi.fn() }));

import { ApiError, scheduleAuction, type AuctionState } from "../api/client";
import { ScheduleSheet } from "./schedule-sheet";

afterEach(cleanup);
beforeEach(() => {
  vi.mocked(scheduleAuction).mockReset();
});

const NOW = new Date(2031, 0, 2, 12, 0).getTime();

function open(over: Partial<Parameters<typeof ScheduleSheet>[0]> = {}) {
  const onDone = vi.fn();
  render(
    <ScheduleSheet
      roomId="r1"
      mode="new"
      serverNow={() => NOW}
      poolHref="/rooms/r1/pool"
      previousHref="/rooms/r1/previous-squads"
      onClose={() => {}}
      onDone={onDone}
      continueNote="2 of 3 franchises have a previous squad."
      {...over}
    />,
  );
  fireEvent.change(screen.getByLabelText("Date"), { target: { value: "2031-02-03" } });
  fireEvent.change(screen.getByLabelText("Start time"), { target: { value: "20:15" } });
  return { onDone };
}

describe("ScheduleSheet: Fresh or Continue (Room `sheetScheduleContinue`)", () => {
  it("starts on Fresh with no retention close, and sends mode fresh", async () => {
    vi.mocked(scheduleAuction).mockResolvedValue({ phase: "scheduled" } as AuctionState);
    const { onDone } = open();

    expect(screen.getByRole("radio", { name: /Fresh auction/ }).getAttribute("aria-checked")).toBe("true");
    expect(screen.queryByLabelText("Retention close date")).toBeNull();
    await userEvent.setup().click(screen.getByRole("button", { name: "Schedule auction" }));

    expect(scheduleAuction).toHaveBeenCalledWith("r1", new Date(2031, 1, 3, 20, 15).toISOString(), { mode: "fresh" });
    await vi.waitFor(() => expect(onDone).toHaveBeenCalled());
  });

  it("is preselected Continue by the pack and sends the UTC close with the start", async () => {
    vi.mocked(scheduleAuction).mockResolvedValue({ phase: "scheduled" } as AuctionState);
    const { onDone } = open({ defaultMode: "continue" });

    expect(screen.getByRole("radio", { name: /Continue with previous squads/ }).getAttribute("aria-checked")).toBe("true");
    expect(screen.getByText("2 of 3 franchises have a previous squad.")).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Retention close date"), { target: { value: "2031-02-02" } });
    fireEvent.change(screen.getByLabelText("Retention close time"), { target: { value: "20:00" } });
    await userEvent.setup().click(screen.getByRole("button", { name: "Schedule and open retention" }));

    expect(scheduleAuction).toHaveBeenCalledWith("r1", new Date(2031, 1, 3, 20, 15).toISOString(), {
      mode: "continue",
      retentionCloseAt: new Date(2031, 1, 2, 20, 0).toISOString(),
    });
    await vi.waitFor(() => expect(onDone).toHaveBeenCalled());
  });

  it("shows the server's close error on the close field and keeps the sheet open", async () => {
    vi.mocked(scheduleAuction).mockRejectedValue(new ApiError(400, { error: "invalid_request", field: "retentionCloseAt", message: "x" }));
    const { onDone } = open({ defaultMode: "continue" });

    await userEvent.setup().click(screen.getByRole("button", { name: "Schedule and open retention" }));

    expect((await screen.findByTestId("schedule-late")).textContent).toBe("Retention has to close before bidding opens. Pick an earlier close or a later start.");
    expect(onDone).not.toHaveBeenCalled();
  });

  it("defaults the close to a day before the start, or halfway from now when the start is under a day away", () => {
    open({ defaultMode: "continue" });
    expect((screen.getByLabelText("Retention close date") as HTMLInputElement).value).toBe("2031-02-02");
    expect((screen.getByLabelText("Retention close time") as HTMLInputElement).value).toBe("20:15");

    // Now is 12:00 on the 2nd; a start at 08:00 on the 3rd leaves 20 h, so the close is 10 h on.
    fireEvent.change(screen.getByLabelText("Date"), { target: { value: "2031-01-03" } });
    fireEvent.change(screen.getByLabelText("Start time"), { target: { value: "08:00" } });
    expect((screen.getByLabelText("Retention close date") as HTMLInputElement).value).toBe("2031-01-02");
    expect((screen.getByLabelText("Retention close time") as HTMLInputElement).value).toBe("22:00");
  });

  it("recomputes the default close once the page clock is ready, so it is never in the past", () => {
    let clock: number | null = null;
    const sheet = () => (
      <ScheduleSheet
        roomId="r1"
        mode="new"
        serverNow={() => clock}
        poolHref="/rooms/r1/pool"
        previousHref="/rooms/r1/previous-squads"
        onClose={() => {}}
        onDone={() => {}}
        defaultMode="continue"
      />
    );
    const { rerender } = render(sheet());
    // Start 08:00 on the 3rd; with no clock yet the close is a day before it: 08:00 on the 2nd.
    fireEvent.change(screen.getByLabelText("Date"), { target: { value: "2031-01-03" } });
    fireEvent.change(screen.getByLabelText("Start time"), { target: { value: "08:00" } });
    expect((screen.getByLabelText("Retention close date") as HTMLInputElement).value).toBe("2031-01-02");
    expect((screen.getByLabelText("Retention close time") as HTMLInputElement).value).toBe("08:00");

    // The clock arrives at 12:00 on the 2nd: that default is behind it, so it moves halfway on.
    clock = NOW;
    rerender(sheet());
    expect((screen.getByLabelText("Retention close date") as HTMLInputElement).value).toBe("2031-01-02");
    expect((screen.getByLabelText("Retention close time") as HTMLInputElement).value).toBe("22:00");
  });

  it("tells a close in the past apart from a close that is not before the start, without sending", async () => {
    const { onDone } = open({ defaultMode: "continue" });
    const user = userEvent.setup();

    fireEvent.change(screen.getByLabelText("Retention close date"), { target: { value: "2031-01-01" } });
    await user.click(screen.getByRole("button", { name: "Schedule and open retention" }));
    expect((await screen.findByTestId("schedule-late")).textContent).toBe("That retention close has already gone. Pick a later one.");

    fireEvent.change(screen.getByLabelText("Retention close date"), { target: { value: "2031-02-03" } });
    fireEvent.change(screen.getByLabelText("Retention close time"), { target: { value: "20:15" } });
    await user.click(screen.getByRole("button", { name: "Schedule and open retention" }));
    expect((await screen.findByTestId("schedule-late")).textContent).toBe("Retention has to close before bidding opens. Pick an earlier close or a later start.");

    expect(scheduleAuction).not.toHaveBeenCalled();
    expect(onDone).not.toHaveBeenCalled();
  });

  it("explains a Continue with no previous squads and links to assigning them", async () => {
    vi.mocked(scheduleAuction).mockRejectedValue(new ApiError(409, { error: "no_previous_squad", message: "no" }));
    const { onDone } = open({ defaultMode: "continue" });

    await userEvent.setup().click(screen.getByRole("button", { name: "Schedule and open retention" }));

    const refused = await screen.findByTestId("schedule-refused");
    expect(refused.textContent).toContain("No previous squads yet");
    expect(refused.textContent).toContain("Nothing was saved.");
    expect(screen.getByRole("link", { name: "Assign previous squads" }).getAttribute("href")).toBe("/rooms/r1/previous-squads");
    expect(onDone).not.toHaveBeenCalled();
    // Switching to Fresh clears the problem.
    await userEvent.setup().click(screen.getByRole("radio", { name: /Fresh auction/ }));
    expect(screen.queryByTestId("schedule-refused")).toBeNull();
  });

  it("tells a start before the retention close apart from a start in the past (server 400 on startsAt)", async () => {
    const user = userEvent.setup();
    vi.mocked(scheduleAuction).mockRejectedValue(new ApiError(400, { error: "invalid_request", field: "startsAt", message: "The start must be after the retention close" }));
    open({ mode: "move", startsAt: "2031-02-03T20:15:00Z" });

    // The picked start is ahead of the server clock, so the refusal is about the close.
    await user.click(screen.getByRole("button", { name: "Change start time" }));
    const early = await screen.findByTestId("schedule-early");
    expect(early.textContent).toBe("Bidding has to open after the retention closes. Pick a later start.");
    expect(screen.queryByTestId("schedule-past")).toBeNull();
    cleanup();

    // A picked start behind the server clock is still "already gone".
    vi.mocked(scheduleAuction).mockRejectedValue(new ApiError(400, { error: "invalid_request", field: "startsAt", message: "The start must be in the future" }));
    open({ mode: "move", startsAt: "2031-02-03T20:15:00Z", serverNow: () => new Date(2031, 2, 1, 12, 0).getTime() });
    await user.click(screen.getByRole("button", { name: "Change start time" }));
    expect((await screen.findByTestId("schedule-past")).textContent).toBe("That time has already gone. Pick a later one.");
    expect(screen.queryByTestId("schedule-early")).toBeNull();
  });

  it("offers no mode choice when moving the start from the lobby", () => {
    open({ mode: "move", startsAt: "2031-02-03T20:15:00Z" });
    expect(screen.queryByRole("radiogroup")).toBeNull();
  });
});
