import { afterEach, describe, expect, it, vi } from "vitest";

const order: string[] = [];
vi.mock("../pwa/saved", () => ({
  noteRead: vi.fn(() => order.push("noteRead")),
  clearSavedData: vi.fn(async () => void order.push("clear")),
}));

import { clearSavedData, noteRead } from "../pwa/saved";
import { getRoom, signOut, updateProfile } from "./client";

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
  });

  it("does not let a write's answer end the offline state", async () => {
    vi.stubGlobal("fetch", ok());
    await updateProfile({ displayName: "A" } as never);
    expect(noteRead).not.toHaveBeenCalled();
  });

  it("clears what this device saved before it signs out", async () => {
    vi.stubGlobal("fetch", ok());
    await signOut();
    expect(clearSavedData).toHaveBeenCalledTimes(1);
    expect(order.indexOf("clear")).toBeLessThan(order.findIndex((o) => o.startsWith("fetch /api/auth/sign-out")));
  });
});
