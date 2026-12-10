import { describe, expect, it } from "vitest";
import type { AuctionState } from "../api/client";
import { upcomingGroups, upcomingShown, upcomingTitle } from "./upcoming";

type Row = AuctionState["upcoming"][number];
const row = (no: number, set: string, over: Partial<Row> = {}): Row => ({ no, role: "gk", name: `Fake ${no}`, tags: [], set, basePrice: 100, ...over });
const lot = (set: string) => ({ no: 1, playerId: "p", name: "P", country: "C", role: "gk", tags: [], set, position: 0, basePrice: 1 });
const state = (over: Partial<AuctionState> = {}) => ({ phase: "live", round: "main", lot: lot("Set 3"), upcoming: [], upcomingLastSet: false, ...over }) as unknown as AuctionState;

describe("upcomingShown", () => {
  it("is true in a live main round, held or not", () => {
    for (const phase of ["live", "paused", "adjourned", "resume_lobby"]) expect(upcomingShown(state({ phase }))).toBe(true);
  });
  it("is false in the accelerated round and outside a live main round", () => {
    expect(upcomingShown(state({ round: "accelerated" }))).toBe(false);
    for (const phase of ["none", "scheduled", "main_done", "nominating", "ended"]) expect(upcomingShown(state({ phase }))).toBe(false);
  });
});

describe("upcomingTitle", () => {
  it("counts the lots the server sent", () => {
    expect(upcomingTitle(7)).toBe("Up next · 7 lots");
    expect(upcomingTitle(1)).toBe("Up next · 1 lot");
    expect(upcomingTitle(0)).toBe("Up next · 0 lots");
  });
});

describe("upcomingGroups", () => {
  it("splits the server's list into the rest of the current set and the next set, keeping its order", () => {
    const s = state({ upcoming: [row(43, "Set 3"), row(44, "Set 3"), row(46, "Set 4"), row(47, "Set 4")] });
    expect(upcomingGroups(s).map((g) => [g.title, g.note, g.rows.map((r) => r.no)])).toEqual([
      ["Set 3", "Rest of this set", [43, 44]],
      ["Set 4", "Next set", [46, 47]],
    ]);
  });

  it("has no first group at a set boundary, where only the next set is left to show", () => {
    const s = state({ upcoming: [row(46, "Set 4"), row(47, "Set 4")] });
    expect(upcomingGroups(s).map((g) => [g.title, g.note])).toEqual([["Set 4", "Next set"]]);
  });

  it("has only the rest of the set in the last set", () => {
    const s = state({ lot: lot("Set 9"), upcoming: [row(118, "Set 9"), row(119, "Set 9")], upcomingLastSet: true });
    expect(upcomingGroups(s).map((g) => [g.title, g.note, g.rows.length])).toEqual([["Set 9", "Rest of this set", 2]]);
  });

  it("puts a re-opened lot first, as the server ordered it, in the group of its own set", () => {
    const s = state({ upcoming: [row(120, "Set 3", { name: "Back again" }), row(44, "Set 3"), row(46, "Set 4")] });
    const groups = upcomingGroups(s);
    expect(groups[0].rows.map((r) => r.no)).toEqual([120, 44]);
    expect(groups[0].rows[0].name).toBe("Back again");
  });

  it("is empty when the server sent nothing", () => {
    expect(upcomingGroups(state())).toEqual([]);
  });
});
