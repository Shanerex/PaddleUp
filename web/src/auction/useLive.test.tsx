// @vitest-environment jsdom
import { renderHook } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

const { getAuction } = vi.hoisted(() => ({ getAuction: vi.fn() }));
const snap = {};
let received: ((id: string) => unknown) | null = null;
vi.mock("../api/client", () => ({ getAuction, getTicket: vi.fn() }));
vi.mock("./live", async (importOriginal) => {
  const real = await importOriginal<typeof import("./live")>();
  return {
    ...real,
    stompConnect: vi.fn(),
    createLive: (deps: { getAuction: (id: string) => unknown }) => {
      received = deps.getAuction;
      return { start() {}, stop() {}, subscribe: () => () => {}, snapshot: () => snap };
    },
  };
});

import { useLive } from "./useLive";

describe("useLive", () => {
  it("reads the auction state in live mode, so a saved copy is never installed as live", () => {
    renderHook(() => useLive("r1"));
    received!("r1");
    expect(getAuction).toHaveBeenCalledWith("r1", "live");
  });
});
