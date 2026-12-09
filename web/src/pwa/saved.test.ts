// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { clearSavedData, noteRead, resetSaved, savedTimeText, SAVED_HEADER, useSavedPage } from "./saved";

afterEach(() => {
  resetSaved();
  vi.unstubAllGlobals();
  Reflect.deleteProperty(navigator, "serviceWorker");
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

describe("a page that keeps its own saved copy", () => {
  it("starts from nothing saved, and hands nothing on when it goes (a client-side navigation)", async () => {
    const { renderHook, act } = await import("@testing-library/react");
    const { useSavedAt } = await import("./saved");
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" }))); // left by the page before
    const seen = renderHook(() => useSavedAt());
    const page = renderHook(() => useSavedPage());
    expect(seen.result.current).toBeNull();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "3000" })));
    expect(seen.result.current).toBe(3000);
    page.unmount();
    expect(seen.result.current).toBeNull();
  });

  it("asks the worker to save its own address, through the controller", async () => {
    const { renderHook } = await import("@testing-library/react");
    const postMessage = vi.fn();
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: { controller: { postMessage } } });
    window.history.pushState({}, "", "/rooms/r1/squads?franchise=f1");
    renderHook(() => useSavedPage());
    expect(postMessage).toHaveBeenCalledWith({ type: "pu-save-page", url: "/rooms/r1/squads?franchise=f1" });
  });

  it("does nothing when told it is not a page to save", async () => {
    const { renderHook } = await import("@testing-library/react");
    const postMessage = vi.fn();
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: { controller: { postMessage } } });
    renderHook(() => useSavedPage(false));
    expect(postMessage).not.toHaveBeenCalled();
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

  it("reaches the active worker through ready when the page is not controlled yet", async () => {
    vi.stubGlobal("caches", { keys: async () => [], delete: async () => true });
    const postMessage = vi.fn();
    Object.defineProperty(navigator, "serviceWorker", {
      configurable: true,
      value: { controller: null, ready: Promise.resolve({ active: { postMessage } }) },
    });
    await clearSavedData();
    await Promise.resolve();
    expect(postMessage).toHaveBeenCalledWith({ type: "pu-clear" });
  });

  it("does not throw without a service worker or a cache", async () => {
    vi.stubGlobal("caches", { keys: async () => Promise.reject(new Error("blocked")) });
    await expect(clearSavedData()).resolves.toBeUndefined();
  });
});
