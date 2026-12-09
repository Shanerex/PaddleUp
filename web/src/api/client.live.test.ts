// @vitest-environment jsdom
import { renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { pageClock } from "../auction/clock";
import { resetSaved, useSavedAt } from "../pwa/saved";
import { getAuction } from "./client";

afterEach(() => {
  resetSaved();
  vi.unstubAllGlobals();
});

describe("the live feed's auction read", () => {
  it("refuses a copy the service worker saved: it feeds no clock and lights no banner", async () => {
    const seen = renderHook(() => useSavedAt());
    const server = Date.parse("2031-01-02T10:00:00Z");
    const saved = () =>
      new Response("{}", { status: 200, headers: { "Content-Type": "application/json", "x-pu-saved-at": "2000", Date: new Date(server).toUTCString() } });
    vi.stubGlobal("fetch", vi.fn().mockImplementation(async () => saved()));
    const before = pageClock.ready;

    await expect(getAuction("r1", "live")).rejects.toMatchObject({ status: 503 });
    expect(seen.result.current).toBeNull();
    expect(pageClock.ready).toBe(before);
    // The same answer is fine for a page that may show a saved copy.
    await expect(getAuction("r1")).resolves.toEqual({});
  });

  it("takes a live answer as usual", async () => {
    vi.stubGlobal("fetch", vi.fn().mockImplementation(async () => new Response('{"phase":"live"}', { status: 200, headers: { "Content-Type": "application/json" } })));
    await expect(getAuction("r1", "live")).resolves.toEqual({ phase: "live" });
  });
});
