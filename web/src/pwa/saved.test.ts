// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { clearSavedData, noteRead, resetSaved, savedTimeText, SAVED_HEADER } from "./saved";

afterEach(() => {
  resetSaved();
  vi.unstubAllGlobals();
});

describe("saved-at tracking", () => {
  it("notices an answer from the saved copy and ends when one comes from the network", async () => {
    const { renderHook, act } = await import("@testing-library/react");
    const { useSavedAt } = await import("./saved");
    const { result } = renderHook(() => useSavedAt());
    expect(result.current).toBeNull();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" })));
    expect(result.current).toBe(2000);
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "1000" })));
    expect(result.current).toBe(1000); // the oldest save on screen
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "3000" })));
    expect(result.current).toBe(1000);
    act(() => noteRead(new Headers()));
    expect(result.current).toBeNull();
  });

  it("ignores a header that is not a time", () => {
    noteRead(new Headers({ [SAVED_HEADER]: "soon" }));
    noteRead(undefined);
  });
});

describe("savedTimeText", () => {
  it("shows the time of day when saved today and the weekday with it otherwise", () => {
    const now = new Date(2026, 11, 9, 15, 0).getTime();
    expect(savedTimeText(new Date(2026, 11, 9, 9, 41).getTime(), now)).toMatch(/9:41/);
    expect(savedTimeText(new Date(2026, 11, 9, 9, 41).getTime(), now)).not.toMatch(/Wed|Tue/);
    expect(savedTimeText(new Date(2026, 11, 7, 9, 41).getTime(), now)).toMatch(/Mon/);
  });
});

describe("clearSavedData", () => {
  it("deletes this app's data caches only and tells the worker", async () => {
    const deleted: string[] = [];
    vi.stubGlobal("caches", { keys: async () => ["pu-data-v1", "pu-static-v1", "other"], delete: async (k: string) => deleted.push(k) });
    const postMessage = vi.fn();
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: { controller: { postMessage } } });
    await clearSavedData();
    expect(deleted).toEqual(["pu-data-v1"]);
    expect(postMessage).toHaveBeenCalledWith({ type: "pu-clear" });
  });

  it("does not throw without a service worker or a cache", async () => {
    vi.stubGlobal("caches", { keys: async () => Promise.reject(new Error("blocked")) });
    await expect(clearSavedData()).resolves.toBeUndefined();
  });
});
