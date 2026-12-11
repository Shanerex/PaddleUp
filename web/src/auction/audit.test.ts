import { describe, expect, it } from "vitest";
import type { AuditEntry } from "../api/client";
import { AUDIT_FILTERS, auditText, inFilter } from "./audit";

const names = {
  name: (id: string | undefined) => (id === "fa" ? "Red FC" : "Someone"),
  money: (n: number) => `€${n}`,
  local: (iso: string) => iso,
};
const entry = (over: Partial<AuditEntry>): AuditEntry => ({ seq: 1, at: "2030-03-01T10:00:00Z", category: "bids", kind: "bid_accepted", detail: {}, ...over });

describe("audit text", () => {
  it("words each kind from its own fields", () => {
    expect(auditText(entry({ franchiseId: "fa", lot: 42, detail: { amount: 800 } }), names)).toBe("Red FC bid €800 · Lot 42");
    expect(auditText(entry({ kind: "lot_sold", franchiseId: "fa", lot: 42, player: "Jaden Okoro", detail: { amount: 900 } }), names)).toBe("Red FC won Lot 42 · Jaden Okoro for €900");
    expect(auditText(entry({ kind: "lot_reopened", category: "admin", lot: 39, player: "Pat", detail: { reason: "timer bug" } }), names)).toBe('Commissioner re-opened Lot 39 · Pat · "timer bug"');
    expect(auditText(entry({ kind: "paused", category: "admin", lot: 40, detail: { heldMs: 9000 } }), names)).toBe("Commissioner paused the auction · Lot 40 at 0:09");
    // CR3-3: a pause in a gap froze no lot clock, so it names no lot and no lot time.
    expect(auditText(entry({ kind: "paused", category: "admin", detail: { heldMs: 3000, gap: true } }), names)).toBe("Commissioner paused the auction between lots");
    expect(auditText(entry({ kind: "lot_skipped", category: "admin", lot: 24, player: "Ann" }), names)).toBe("Commissioner skipped Lot 24 · Ann · no bids");
    // 19-auction-summary: the Commissioner's two fixes after the auction ended.
    expect(auditText(entry({ kind: "flag_assigned", category: "admin", franchiseId: "fa", lot: 7, player: "Ishan Bhatt", detail: { amount: 30 } }), names)).toBe("Commissioner assigned Lot 7 · Ishan Bhatt to Red FC at base €30");
    expect(auditText(entry({ kind: "flag_waived", category: "admin", franchiseId: "fa", detail: { reason: "No keeper left" } }), names)).toBe('Commissioner waived the minimums for Red FC · "No keeper left"');
  });

  it("words a lot timer change with both values, and without them when the log lacks them (bid-timer AC-8)", () => {
    expect(auditText(entry({ kind: "lot_timer_changed", category: "admin", detail: { from: 10, to: 20 } }), names)).toBe("Lot timer 10s to 20s");
    expect(auditText(entry({ kind: "lot_timer_changed", category: "admin", detail: {} }), names)).toBe("Commissioner changed the lot timer");
    expect(inFilter(entry({ kind: "lot_timer_changed", category: "admin" }), "admin")).toBe(true);
    expect(inFilter(entry({ kind: "lot_timer_changed", category: "admin" }), "bids")).toBe(false);
  });

  it("says a franchise sent picks, never which lots or how many", () => {
    const sent = entry({ kind: "picks_submitted", category: "admin", franchiseId: "fa" });
    expect(auditText(sent, names)).toBe("Red FC sent picks for the accelerated round");
    expect(auditText({ ...sent, detail: { lots: [4, 7] } }, names)).toBe("Red FC sent picks for the accelerated round");
  });

  it("says only a lifeline's type and lot, never who used it", () => {
    const text = auditText(entry({ kind: "lifeline_spent", category: "lifelines", lot: 42, detail: { type: "fit" } }), names);
    expect(text).toBe("A lifeline was used (fit) · Lot 42");
  });

  it("filters by category, lists everything under All and nothing under Scoring", () => {
    const bid = entry({});
    const admin = entry({ category: "admin", kind: "paused" });
    expect(AUDIT_FILTERS.map((f) => f.label)).toEqual(["All", "Bids", "Passes", "Lifelines", "RTM", "Admin", "Scoring"]);
    expect(inFilter(bid, "all") && inFilter(admin, "all")).toBe(true);
    expect(inFilter(bid, "bids")).toBe(true);
    expect(inFilter(admin, "bids")).toBe(false);
    expect(inFilter(admin, "scoring")).toBe(false);
  });
});

describe("audit text for retention and right to match", () => {
  const rtm = (over: Partial<AuditEntry>) => entry({ category: "rtm", franchiseId: "fa", lot: 3, player: "Fake 3", ...over });

  it("words every right-to-match step, saying when the clock decided", () => {
    expect(auditText(rtm({ kind: "rtm_offered", detail: { amount: 800, winner: "fb" } }), names)).toBe("Red FC may match Lot 3 · Fake 3 at €800");
    expect(auditText(rtm({ kind: "rtm_invoked" }), names)).toBe("Red FC played an RTM card · Lot 3");
    expect(auditText(rtm({ kind: "rtm_passed", detail: {} }), names)).toBe("Red FC passed on the right to match · Lot 3");
    expect(auditText(rtm({ kind: "rtm_passed", detail: { timeout: true } }), names)).toBe("Red FC timed out and passed on the right to match · Lot 3");
    expect(auditText(rtm({ kind: "rtm_raised", detail: { amount: 900 } }), names)).toBe("Red FC raised to €900 · Lot 3");
    expect(auditText(rtm({ kind: "rtm_held", detail: { amount: 800, timeout: true } }), names)).toBe("Red FC timed out and held at €800 · Lot 3");
    expect(auditText(rtm({ kind: "rtm_matched", detail: { amount: 900 } }), names)).toBe("Red FC matched €900 Lot 3 · Fake 3");
    expect(auditText(rtm({ kind: "rtm_declined", detail: { amount: 900 } }), names)).toBe("Red FC declined to match · Lot 3");
    expect(auditText(rtm({ kind: "rtm_reversed", detail: { amount: 900 } }), names)).toBe("The RTM card went back to Red FC Lot 3 · Fake 3");
  });

  it("files the right-to-match kinds under the RTM filter", () => {
    expect(inFilter(rtm({ kind: "rtm_offered" }), "rtm")).toBe(true);
    expect(inFilter(rtm({ kind: "rtm_offered" }), "bids")).toBe(false);
  });

  it("words the retention window and the schedule mode", () => {
    const admin = (over: Partial<AuditEntry>) => entry({ category: "admin", ...over });
    expect(auditText(admin({ kind: "scheduled", detail: { startsAt: "S", mode: "continue", closeAt: "C" } }), names)).toBe(
      "Commissioner scheduled the auction for S, continuing with previous squads · retention closes C",
    );
    expect(auditText(admin({ kind: "scheduled", detail: { startsAt: "S", mode: "fresh" } }), names)).toBe("Commissioner scheduled the auction for S");
    expect(auditText(admin({ kind: "retention_closed", detail: { early: true } }), names)).toBe("Commissioner closed retention early");
    expect(auditText(admin({ kind: "retention_closed", detail: { early: false } }), names)).toBe("Retention closed");
    expect(auditText(admin({ kind: "pool_short", detail: { reason: "add players" } }), names)).toBe("The pool is short for this auction: add players");
    expect(auditText(admin({ kind: "retention_squad_saved", franchiseId: "fa", detail: { count: 4 } }), names)).toBe("Commissioner set Red FC's previous squad · 4 players");
    expect(auditText(admin({ kind: "retention_squad_saved", detail: {} }), names)).toBe("Commissioner saved a previous squad");
  });

  it("does not name a franchise on retention picks it was not told about", () => {
    const saved = (over: Partial<AuditEntry>) => entry({ category: "admin", kind: "retention_saved", ...over });
    expect(auditText(saved({ franchiseId: "fa" }), names)).toBe("Red FC saved retention picks");
    expect(auditText(saved({}), names)).toBe("A franchise saved retention picks");
  });
});
