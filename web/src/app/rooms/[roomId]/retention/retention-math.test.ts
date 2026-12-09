import { describe, expect, it } from "vitest";
import type { RetentionPlayer } from "../../../../api/client";
import { priceAt, summarize, violation, type Rules } from "./retention-math";

const p = (id: string, tags: string[], cost: number | null = null) => ({ playerId: id, franchiseId: "fa", name: id, country: "X", role: "r", tags, cost }) as unknown as RetentionPlayer;
const rules = (over: Partial<Rules> = {}): Rules => ({
  players: [p("a", ["cap"]), p("b", ["cap"]), p("c", ["unc"]), p("d", [])],
  slabs: [
    { tag: "cap", prices: [50, 40] },
    { tag: "unc", prices: [10] },
  ],
  custom: false,
  max: 3,
  limits: [
    { tag: "cap", limit: 2 },
    { tag: "unc", limit: 1 },
  ],
  purse: 100,
  ...over,
});

describe("retention arithmetic for unsaved picks", () => {
  it("prices a slab pick by its order within its tag", () => {
    expect(priceAt(rules(), ["a", "c", "b"], 0)).toBe(50);
    expect(priceAt(rules(), ["a", "c", "b"], 1)).toBe(10);
    expect(priceAt(rules(), ["a", "c", "b"], 2)).toBe(40);
    expect(priceAt(rules(), ["b", "a"], 0)).toBe(50);
  });

  it("uses the custom cost when costs are set by hand, and has none for a player with no slab", () => {
    expect(priceAt(rules({ custom: true, players: [p("a", ["cap"], 77)] }), ["a"], 0)).toBe(77);
    expect(priceAt(rules(), ["d"], 0)).toBeNull();
  });

  it("sums cost, purse after, cards and per-tag use", () => {
    expect(summarize(rules(), ["a", "c"])).toEqual({
      used: 2,
      cost: 60,
      purseAfter: 40,
      cards: 1,
      tags: [
        { tag: "cap", limit: 2, used: 1 },
        { tag: "unc", limit: 1, used: 1 },
      ],
    });
  });

  it("names the first rule the picks break", () => {
    expect(violation(rules(), ["a", "b"])).toBeNull();
    expect(violation(rules({ max: 1 }), ["a", "b"])).toBe("retention_limit");
    expect(violation(rules({ players: [p("a", ["cap"]), p("b", ["cap"]), p("e", ["cap"])], slabs: [{ tag: "cap", prices: [1, 1, 1] }], max: 3 }), ["a", "b", "e"])).toBe("tag_limit");
    expect(violation(rules(), ["d"])).toBe("no_cost");
    expect(violation(rules({ purse: 80 }), ["a", "b"])).toBe("purse");
  });
});
