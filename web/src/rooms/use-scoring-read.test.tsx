// @vitest-environment jsdom
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "../api/client";
import { useScoringRead } from "./use-scoring-read";

afterEach(cleanup);

function visibility(state: "visible" | "hidden") {
  Object.defineProperty(document, "visibilityState", { value: state, configurable: true });
  document.dispatchEvent(new Event("visibilitychange"));
}

describe("useScoringRead", () => {
  it("is loading until the first answer lands", async () => {
    const read = vi.fn().mockResolvedValue({ n: 1 });
    const { result } = renderHook(() => useScoringRead("a", read));
    expect(result.current.loading).toBe(true);
    expect(result.current.data).toBeNull();

    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.data).toEqual({ n: 1 });
    expect(result.current.error).toBeNull();
  });

  it("refetches when the window gains focus or the tab turns visible, and shows the new answer", async () => {
    const read = vi.fn().mockResolvedValueOnce({ n: 1 }).mockResolvedValue({ n: 2 });
    const { result } = renderHook(() => useScoringRead("a", read));
    await waitFor(() => expect(result.current.data).toEqual({ n: 1 }));

    act(() => {
      window.dispatchEvent(new Event("focus"));
    });
    await waitFor(() => expect(result.current.data).toEqual({ n: 2 }));
    expect(read).toHaveBeenCalledTimes(2);

    act(() => visibility("visible"));
    await waitFor(() => expect(read).toHaveBeenCalledTimes(3));
  });

  it("refetches when the connection comes back, so a page drawn from the saved copy goes live", async () => {
    const read = vi.fn().mockResolvedValueOnce({ n: 1 }).mockResolvedValue({ n: 2 });
    const { result } = renderHook(() => useScoringRead("a", read));
    await waitFor(() => expect(result.current.data).toEqual({ n: 1 }));
    act(() => {
      window.dispatchEvent(new Event("online"));
    });
    await waitFor(() => expect(result.current.data).toEqual({ n: 2 }));
  });

  it("does not refetch when the tab is hidden", async () => {
    const read = vi.fn().mockResolvedValue({ n: 1 });
    const { result } = renderHook(() => useScoringRead("a", read));
    await waitFor(() => expect(result.current.loading).toBe(false));

    act(() => visibility("hidden"));
    expect(read).toHaveBeenCalledTimes(1);
    act(() => visibility("visible"));
  });

  it("shows the error, keeps the last answer on a later failure, and retry recovers", async () => {
    const read = vi.fn().mockRejectedValueOnce(new ApiError(500, null)).mockResolvedValue({ n: 3 });
    const { result } = renderHook(() => useScoringRead("a", read));
    await waitFor(() => expect(result.current.error).not.toBeNull());
    expect(result.current.data).toBeNull();
    expect(result.current.loading).toBe(false);

    act(() => result.current.retry());
    expect(result.current.error).toBeNull();
    await waitFor(() => expect(result.current.data).toEqual({ n: 3 }));

    read.mockRejectedValueOnce(new ApiError(500, null));
    act(() => {
      window.dispatchEvent(new Event("focus"));
    });
    await waitFor(() => expect(result.current.error).not.toBeNull());
    expect(result.current.data).toEqual({ n: 3 });
  });

  it("reports a 404 as missing, not as an error", async () => {
    const read = vi.fn().mockRejectedValue(new ApiError(404, { error: "unknown_match" }));
    const { result } = renderHook(() => useScoringRead("a", read));
    await waitFor(() => expect(result.current.missing).toBe(true));
    expect(result.current.error).toBeNull();
  });

  it("starts from nothing when the key changes, and the newest request wins", async () => {
    let release: (v: unknown) => void = () => {};
    const slow = new Promise((r) => (release = r));
    const read = vi.fn((k: string) => (k === "a" ? slow : Promise.resolve({ k })));
    const { result, rerender } = renderHook(({ k }) => useScoringRead(k, () => read(k) as Promise<unknown>), { initialProps: { k: "a" } });
    rerender({ k: "b" });
    await waitFor(() => expect(result.current.data).toEqual({ k: "b" }));

    await act(async () => release({ k: "a" }));
    expect(result.current.data).toEqual({ k: "b" });
  });
});
