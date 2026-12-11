import { describe, expect, it } from "vitest";
import type { AuctionState } from "../api/client";
import { upcomingGroups, upcomingInLastSet, upcomingShown, upcomingTitle } from "./upcoming";

type Row = AuctionState["upcoming"][number];
const row = (no: number, set: string, over: Partial<Row> = {}): Row => ({ no, role: "gk", name: `Fake ${no}`, tags: [], set, basePrice: 100, reopened: false, ...over });
const lot = (set: string, no = 1) => ({ no, playerId: "p", name: "P", country: "C", role: "gk", tags: [], set, position: 0, basePrice: 1 });
const state = (over: Partial<AuctionState> | { lot: null } = {}) => ({ phase: "live", round: "main", lot: lot("Set 3"), upcoming: [], upcomingLastSet: false, ...over }) as unknown as AuctionState;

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

  it("puts a re-opened lot first in a group of its own set, noted as re-opened, and never calls it the next set", () => {
    const s = state({ lot: lot("Set 4"), upcoming: [row(120, "Set 2", { name: "Back again", reopened: true }), row(44, "Set 4"), row(46, "Set 5")] });
    const groups = upcomingGroups(s);
    expect(groups.map((g) => [g.title, g.note, g.rows.map((r) => r.no)])).toEqual([
      ["Set 2", "Re-opened, back next", [120]],
      ["Set 4", "Rest of this set", [44]],
      ["Set 5", "Next set", [46]],
    ]);
    expect(groups[0].rows[0].name).toBe("Back again");
  });

  it("keeps a re-opened lot of the current set apart from the rest of that set", () => {
    const s = state({ upcoming: [row(120, "Set 3", { reopened: true }), row(44, "Set 3"), row(46, "Set 4")] });
    expect(upcomingGroups(s).map((g) => [g.title, g.note, g.rows.map((r) => r.no)])).toEqual([
      ["Set 3", "Re-opened, back next", [120]],
      ["Set 3", "Rest of this set", [44]],
      ["Set 4", "Next set", [46]],
    ]);
  });

  it("groups several re-opened lots by their sets, ahead of the list", () => {
    const s = state({ upcoming: [row(121, "Set 1", { reopened: true }), row(120, "Set 1", { reopened: true }), row(44, "Set 3")] });
    expect(upcomingGroups(s).map((g) => [g.title, g.note, g.rows.map((r) => r.no)])).toEqual([
      ["Set 1", "Re-opened, back next", [121, 120]],
      ["Set 3", "Rest of this set", [44]],
    ]);
  });

  it("with only a re-opened lot to show, labels nothing as the next set", () => {
    const s = state({ lot: lot("Set 9"), upcoming: [row(120, "Set 2", { reopened: true })], upcomingLastSet: true });
    expect(upcomingGroups(s).map((g) => [g.title, g.note])).toEqual([["Set 2", "Re-opened, back next"]]);
  });

  it("with a re-opened lot open, the current set is the first queued set, not the open lot's", () => {
    // Lot 7 re-opens set A; the run was in set B (4 left) with set C next.
    const s = state({ lot: lot("Set A", 7), upcoming: [row(4, "Set B"), row(5, "Set C"), row(6, "Set C")], upcomingLastSet: true });
    expect(upcomingGroups(s).map((g) => [g.title, g.note, g.rows.map((r) => r.no)])).toEqual([
      ["Set B", "Rest of this set", [4]],
      ["Set C", "Next set", [5, 6]],
    ]);
  });

  it("with a re-opened lot open and only the last set queued, that set is the rest of this set", () => {
    const s = state({ lot: lot("Set A", 7), upcoming: [row(5, "Set C"), row(6, "Set C")], upcomingLastSet: true });
    expect(upcomingGroups(s).map((g) => [g.title, g.note])).toEqual([["Set C", "Rest of this set"]]);
  });

  it("in the gap after a re-opened lot closes, and with more re-opens queued, groups the same way", () => {
    const s = state({ lot: lot("Set A", 7), upcoming: [row(8, "Set A", { reopened: true }), row(4, "Set B"), row(5, "Set C")], upcomingLastSet: true });
    expect(upcomingGroups(s).map((g) => [g.title, g.note, g.rows.map((r) => r.no)])).toEqual([
      ["Set A", "Re-opened, back next", [8]],
      ["Set B", "Rest of this set", [4]],
      ["Set C", "Next set", [5]],
    ]);
  });

  it("before lot 1 opens, the first listed set is the current one and the set after it is the next", () => {
    const s = state({ lot: undefined, upcoming: [row(1, "Set 1"), row(2, "Set 1"), row(3, "Set 2")] });
    expect(upcomingGroups(s).map((g) => [g.title, g.note])).toEqual([
      ["Set 1", "Rest of this set"],
      ["Set 2", "Next set"],
    ]);
  });

  it("is empty when the server sent nothing", () => {
    expect(upcomingGroups(state())).toEqual([]);
  });
});

describe("upcomingInLastSet", () => {
  it("is false mid-way through the second-to-last set, even when the server says nothing was cut off", () => {
    const s = state({ lot: lot("Set B", 4), upcoming: [row(5, "Set B"), row(6, "Set C")], upcomingLastSet: true });
    expect(upcomingInLastSet(s, upcomingGroups(s))).toBe(false);
  });
  it("is true in the last set and in the gap just before it", () => {
    const inLast = state({ lot: lot("Set C", 6), upcoming: [row(7, "Set C")], upcomingLastSet: true });
    expect(upcomingInLastSet(inLast, upcomingGroups(inLast))).toBe(true);
    const gap = state({ lot: lot("Set B", 5), upcoming: [row(6, "Set C")], upcomingLastSet: true });
    expect(upcomingInLastSet(gap, upcomingGroups(gap))).toBe(true);
  });
  it("is false when the server cut the list", () => {
    const s = state({ upcoming: [row(43, "Set 3")], upcomingLastSet: false });
    expect(upcomingInLastSet(s, upcomingGroups(s))).toBe(false);
  });
});
