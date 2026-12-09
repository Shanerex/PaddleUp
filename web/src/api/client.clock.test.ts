import { afterEach, describe, expect, it, vi } from "vitest";
import { pageClock } from "../auction/clock";
import { getAuction } from "./client";

afterEach(() => vi.unstubAllGlobals());

// A copy the service worker saved keeps the Date header of the day it was fetched and a round trip
// of nothing, so it would pull the page clock days off for the next 30 seconds.
describe("the page clock and saved copies", () => {
  it("does not learn the time from an answer the service worker served from what it saved", async () => {
    const old = Date.parse("2001-01-02T10:00:00Z");
    const headers = { "Content-Type": "application/json", Date: new Date(old).toUTCString(), "x-pu-saved-at": "1000" };
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("{}", { status: 200, headers })));

    await getAuction("r1");

    expect(pageClock.ready).toBe(false);
  });

  it("still learns it from a live answer", async () => {
    const now = Date.parse("2031-01-02T10:00:00Z");
    const headers = { "Content-Type": "application/json", Date: new Date(now).toUTCString() };
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("{}", { status: 200, headers })));

    await getAuction("r1");

    expect(pageClock.ready).toBe(true);
  });
});
