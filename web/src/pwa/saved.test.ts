// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { clearSavedData, currentLoad, noteRead, readStarted, resetSaved, savedTimeText, SAVED_HEADER, useSavedPage } from "./saved";

afterEach(() => {
  resetSaved();
  vi.unstubAllGlobals();
  Reflect.deleteProperty(navigator, "serviceWorker");
});

describe("saved-at tracking", () => {
  it("notices an answer from the saved copy and shows the oldest save on screen", async () => {
    const { renderHook, act } = await import("@testing-library/react");
    const { useSavedAt } = await import("./saved");
    const { result } = renderHook(() => useSavedAt());
    expect(result.current).toBeNull();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" }), "/a"));
    expect(result.current).toBe(2000);
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "1000" }), "/b"));
    expect(result.current).toBe(1000); // the oldest save on screen
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "3000" }), "/c"));
    expect(result.current).toBe(1000);
  });

  it("keeps the banner when a live read lands after reads that came from the saved copy, until they are live too", async () => {
    const { renderHook, act } = await import("@testing-library/react");
    const { useSavedAt } = await import("./saved");
    const seen = renderHook(() => useSavedAt());
    const page = renderHook(() => useSavedPage());
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" }), "/a"));
    act(() => noteRead(new Headers(), "/b")); // another read of the same load came from the network, last
    expect(seen.result.current).toBe(2000);
    act(() => noteRead(new Headers(), "/a")); // the read that was saved is live again: the state ends
    expect(seen.result.current).toBeNull();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" }), "/a"));
    page.unmount();
    expect(seen.result.current).toBeNull();
    renderHook(() => useSavedPage()); // the next load starts live
    act(() => noteRead(new Headers()));
    expect(seen.result.current).toBeNull();
  });

  it("ignores an answer that started before the one already recorded for the same read (answers arrive out of order)", async () => {
    const { renderHook, act } = await import("@testing-library/react");
    const { useSavedAt } = await import("./saved");
    const seen = renderHook(() => useSavedAt());
    renderHook(() => useSavedPage());
    const older = readStarted("/a");
    const newer = readStarted("/a");
    act(() => noteRead(new Headers(), "/a", currentLoad(), newer)); // the newer read came live first
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" }), "/a", currentLoad(), older)); // the older one, from the copy, lands late
    expect(seen.result.current).toBeNull();
    const later = readStarted("/a");
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" }), "/a", currentLoad(), later));
    expect(seen.result.current).toBe(2000);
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

  it("asks only for a client-side arrival: a page the browser loaded itself was seen by the worker", async () => {
    const { renderHook } = await import("@testing-library/react");
    const postMessage = vi.fn();
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: { controller: { postMessage } } });
    window.history.pushState({}, "", "/rooms/r1/standings");
    const entry = vi.spyOn(performance, "getEntriesByType");
    entry.mockReturnValue([{ name: window.location.href } as PerformanceEntry]);
    renderHook(() => useSavedPage());
    expect(postMessage).not.toHaveBeenCalled();

    entry.mockReturnValue([{ name: "http://localhost:3000/rooms/r1/standings" } as PerformanceEntry]);
    window.history.pushState({}, "", "/rooms/r1/squads");
    renderHook(() => useSavedPage());
    expect(postMessage).toHaveBeenCalledWith({ type: "pu-save-page", url: "/rooms/r1/squads" });
    entry.mockRestore();
  });

  it("asks the worker even for a page the browser loaded itself when no worker controls the tab", async () => {
    const { renderHook } = await import("@testing-library/react");
    const postMessage = vi.fn();
    const ready = Promise.resolve({ active: { postMessage } });
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: { controller: null, ready } });
    window.history.pushState({}, "", "/rooms/r1/standings");
    const entry = vi.spyOn(performance, "getEntriesByType");
    entry.mockReturnValue([{ name: window.location.href } as PerformanceEntry]);
    renderHook(() => useSavedPage());
    await ready;
    await Promise.resolve();
    expect(postMessage).toHaveBeenCalledWith({ type: "pu-save-page", url: "/rooms/r1/standings" });
    entry.mockRestore();
  });

  it("ignores a late answer to a read the previous page started", async () => {
    const { renderHook, act } = await import("@testing-library/react");
    const { useSavedAt } = await import("./saved");
    const seen = renderHook(() => useSavedAt());
    const first = renderHook(() => useSavedPage());
    const startedByFirst = currentLoad();
    first.unmount();
    renderHook(() => useSavedPage()); // the next page
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "2000" }), "/late", startedByFirst));
    expect(seen.result.current).toBeNull();
    act(() => noteRead(new Headers({ [SAVED_HEADER]: "3000" }), "/now", currentLoad()));
    expect(seen.result.current).toBe(3000);
  });

  it("re-runs the page's reads once the worker takes control, so the worker stores them (first visit, Shift+Reload)", async () => {
    const { renderHook } = await import("@testing-library/react");
    const bus = new EventTarget();
    const sw = Object.assign(bus, { controller: null as unknown, ready: new Promise(() => {}) });
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: sw });
    const fetchMock = vi.fn().mockResolvedValue(new Response("{}"));
    vi.stubGlobal("fetch", fetchMock);
    renderHook(() => useSavedPage());
    readStarted("/api/rooms/r1/members");
    readStarted("/api/rooms/r1/scoring/standings");
    expect(fetchMock).not.toHaveBeenCalled(); // nothing worker-side yet: they went to the network unseen
    sw.controller = {};
    bus.dispatchEvent(new Event("controllerchange"));
    expect(fetchMock.mock.calls.map((c) => c[0]).sort()).toEqual(["/api/rooms/r1/members", "/api/rooms/r1/scoring/standings"]);
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ credentials: "same-origin" });
  });

  it("does not re-run the reads for a page the worker already controlled, after the page went, or for a page it may not keep", async () => {
    const { renderHook } = await import("@testing-library/react");
    const fetchMock = vi.fn().mockResolvedValue(new Response("{}"));
    vi.stubGlobal("fetch", fetchMock);
    const controlled = Object.assign(new EventTarget(), { controller: { postMessage: vi.fn() } });
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: controlled });
    renderHook(() => useSavedPage());
    readStarted("/api/rooms/r1/members");
    controlled.dispatchEvent(new Event("controllerchange"));

    const bare = Object.assign(new EventTarget(), { controller: null as unknown, ready: new Promise(() => {}) });
    Object.defineProperty(navigator, "serviceWorker", { configurable: true, value: bare });
    const gone = renderHook(() => useSavedPage());
    readStarted("/api/rooms/r1/members");
    gone.unmount();
    bare.dispatchEvent(new Event("controllerchange"));
    renderHook(() => useSavedPage(false));
    bare.dispatchEvent(new Event("controllerchange"));
    expect(fetchMock).not.toHaveBeenCalled();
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
