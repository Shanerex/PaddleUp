// @vitest-environment jsdom
import { cleanup, render, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const replace = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace }) }));

vi.mock("../../../pwa/saved", () => ({ clearSavedData: vi.fn(async () => {}) }));

import { NEXT_KEY, rememberNext } from "../../../auth/redirect";
import { clearSavedData } from "../../../pwa/saved";
import { ContinueRedirect } from "./continue-redirect";

beforeEach(() => localStorage.clear());
afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("ContinueRedirect", () => {
  it("forgets what an earlier session saved on this device before it leaves", () => {
    render(<ContinueRedirect />);

    expect(clearSavedData).toHaveBeenCalledTimes(1);
  });

  it("leaves only after the clearing is done", async () => {
    let done!: () => void;
    vi.mocked(clearSavedData).mockImplementationOnce(() => new Promise<void>((r) => (done = r)));

    render(<ContinueRedirect />);
    await new Promise((r) => setTimeout(r, 10));
    expect(replace).not.toHaveBeenCalled();

    done();
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  });

  it("sends the visitor to the page they were heading for, once", async () => {
    rememberNext("/join/ABCDEFGHJKMN");

    render(<ContinueRedirect />);

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/join/ABCDEFGHJKMN"));
    expect(localStorage.getItem(NEXT_KEY)).toBeNull();
  });

  it("goes home when there is nothing to return to", async () => {
    render(<ContinueRedirect />);

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  });

  it("ignores an unsafe address that was planted in storage", async () => {
    localStorage.setItem(NEXT_KEY, JSON.stringify({ next: "https://evil.test/x", at: Date.now() }));

    render(<ContinueRedirect />);

    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  });
});
