import { afterEach, describe, expect, it, vi } from "vitest";

const order: string[] = [];
vi.mock("../pwa/saved", () => ({
  SAVED_HEADER: "x-pu-saved-at",
  currentLoad: () => 0,
  readStarted: vi.fn(() => 7),
  noteRead: vi.fn(() => order.push("noteRead")),
  clearSavedData: vi.fn(async () => void order.push("clear")),
}));

import { clearSavedData, noteRead, readStarted } from "../pwa/saved";
import { getAuction, getMe, getRoom, signOut, updateProfile, verifyCode, verifyLink } from "./client";

afterEach(() => {
  vi.unstubAllGlobals();
  vi.clearAllMocks();
  order.length = 0;
});

const ok = (headers: Record<string, string> = {}) =>
  vi.fn().mockImplementation(async (path: string) => {
    order.push(`fetch ${path}`);
    return new Response("{}", { status: 200, headers });
  });

describe("saved copies in the api client", () => {
  it("hands the headers of a GET answer to the saved-at tracker", async () => {
    vi.stubGlobal("fetch", ok({ "x-pu-saved-at": "5000" }));
    await getRoom("r1");
    expect(noteRead).toHaveBeenCalledTimes(1);
    expect(vi.mocked(noteRead).mock.calls[0][0]?.get("x-pu-saved-at")).toBe("5000");
    expect(vi.mocked(noteRead).mock.calls[0][1]).toBe("/api/rooms/r1");
  });

  it("orders a read's answer by when the read started, so a late older answer can be ignored", async () => {
    vi.stubGlobal("fetch", ok());
    await getRoom("r1");
    expect(readStarted).toHaveBeenCalledWith("/api/rooms/r1");
    expect(vi.mocked(noteRead).mock.calls[0][3]).toBe(7);
  });

  it("hands a poll's headers to its caller instead of the tracker (the caller notes it only if it shows it)", async () => {
    vi.stubGlobal("fetch", ok({ "x-pu-saved-at": "5000" }));
    const seen = vi.fn();
    await getAuction("r1", "poll", seen);
    expect(noteRead).not.toHaveBeenCalled();
    expect(seen).toHaveBeenCalledTimes(1);
    expect(seen.mock.calls[0][0].get("x-pu-saved-at")).toBe("5000");
  });

  it("does not let a write's answer end the offline state", async () => {
    vi.stubGlobal("fetch", ok());
    await updateProfile({ displayName: "A" } as never);
    expect(noteRead).not.toHaveBeenCalled();
  });

  it("clears what this device saved before it signs out", async () => {
    vi.stubGlobal("fetch", ok());
    await signOut();
    expect(order.indexOf("clear")).toBeLessThan(order.findIndex((o) => o.startsWith("fetch /api/auth/sign-out")));
  });

  it("clears again once the sign-out answers: a read that landed during the request is not kept", async () => {
    vi.stubGlobal("fetch", ok());
    await signOut();
    expect(clearSavedData).toHaveBeenCalledTimes(2);
    expect(order).toEqual(["clear", "fetch /api/auth/sign-out", "clear"]);
  });

  it("clears again even when the sign-out request fails", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("{}", { status: 500 })));
    await expect(signOut()).rejects.toMatchObject({ status: 500 });
    expect(clearSavedData).toHaveBeenCalledTimes(2);
  });

  it("clears what an earlier session saved once a sign-in code or link is accepted", async () => {
    vi.stubGlobal("fetch", ok());
    await verifyCode("a@b.c", "123456");
    expect(clearSavedData).toHaveBeenCalledTimes(1);
    await verifyLink("tok");
    expect(clearSavedData).toHaveBeenCalledTimes(2);
  });

  it("does not clear anything when the sign-in is refused", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("{}", { status: 401 })));
    await expect(verifyCode("a@b.c", "000000")).rejects.toMatchObject({ status: 401 });
    expect(clearSavedData).not.toHaveBeenCalled();
  });

  it("clears what was saved when the session is found to be over (the profile read answers 401)", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("{}", { status: 401 })));
    expect(await getMe()).toBeNull();
    expect(clearSavedData).toHaveBeenCalledTimes(1);
  });

  it("keeps what was saved when the profile read works or the network is down", async () => {
    vi.stubGlobal("fetch", ok());
    await getMe();
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("Failed to fetch")));
    await expect(getMe()).rejects.toThrow();
    expect(clearSavedData).not.toHaveBeenCalled();
  });
});
