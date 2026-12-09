// @vitest-environment jsdom
import { act, cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { noteRead, resetSaved, SAVED_HEADER } from "../../../pwa/saved";
import { OfflineBanner } from "./offline-banner";

afterEach(() => {
  cleanup();
  resetSaved();
});

describe("OfflineBanner", () => {
  it("draws nothing while the page is live", () => {
    render(<OfflineBanner what="standings" />);
    expect(screen.queryByTestId("offline-banner")).toBeNull();
  });

  it("says You're offline with what is shown and the local time it was saved, and stays while any read is still from the copy, however the reads land", () => {
    render(<OfflineBanner what="squads" />);
    const savedAt = new Date(2026, 11, 9, 9, 41).getTime();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: String(savedAt) }), "/a"));
    const banner = screen.getByTestId("offline-banner");
    expect(banner.textContent).toContain("You're offline.");
    expect(banner.textContent).toContain("Showing squads saved at");
    expect(banner.textContent).toContain("cloud_off");
    expect(screen.getByTestId("saved-at").textContent).toMatch(/9:41/);
    act(() => noteRead(new Headers(), "/b"));
    expect(screen.getByTestId("offline-banner")).toBeTruthy();
    act(() => noteRead(new Headers(), "/a")); // the saved read goes live: everything is live again
    expect(screen.queryByTestId("offline-banner")).toBeNull();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: String(savedAt) }), "/a"));
    act(() => resetSaved()); // the next load
    expect(screen.queryByTestId("offline-banner")).toBeNull();
  });
});
