import { describe, expect, it } from "vitest";
import type { FixOption, Room, SummaryFranchise } from "../api/client";
import { bannerView, fixBlockedText, fixSub, flagText, refusalText, resolveLead, summaryLine } from "./summary";

const labels = {
  roles: [
    { id: "wk", label: "Wicket-keeper", short: "WK" },
    { id: "bat", label: "Batter", short: "BAT" },
  ],
  tags: [
    { id: "overseas", label: "Overseas" },
    { id: "uncapped", label: "Uncapped" },
  ],
  restrictedCategories: [{ id: "overseas-cap", label: "Overseas cap", tag: "overseas", max: 4 }],
} as unknown as Room["packLabels"];

function row(over: Partial<SummaryFranchise>): SummaryFranchise {
  return { franchiseId: "f1", squad: 18, spent: 100, purse: 900, flag: "none", squadShort: 0, roleNeeds: [], fixes: [], ...over };
}

const money = (n: number) => `$${n}`;

describe("flagText", () => {
  it("says all minimums met, what an open flag lacks, and the waiver", () => {
    expect(flagText(row({}), labels)).toBe("All minimums met");
    expect(flagText(row({ flag: "open", squadShort: 1 }), labels)).toBe("Needs 1 more player");
    expect(flagText(row({ flag: "open", squadShort: 3 }), labels)).toBe("Needs 3 more players");
    expect(flagText(row({ flag: "open", squadShort: 1, roleNeeds: [{ role: "wk", have: 0, min: 1 }] }), labels)).toBe("Needs 1 WK");
    expect(flagText(row({ flag: "open", squadShort: 3, roleNeeds: [{ role: "wk", have: 0, min: 1 }] }), labels)).toBe("Needs 1 WK and 2 more players");
    expect(flagText(row({ flag: "waived", squadShort: 1, waivedReason: "No keeper left" }), labels)).toBe("Waived: No keeper left");
  });

  it("falls back to the role id when the pack has no label for it", () => {
    expect(flagText(row({ flag: "open", roleNeeds: [{ role: "zz", have: 0, min: 2 }] }), labels)).toBe("Needs 2 zz");
  });
});

describe("bannerView", () => {
  const names = (id: string) => (id === "f1" ? "Ghat Gliders" : "Hilltop Howlers");

  it("counts open flags and names who needs what", () => {
    const rows = [
      row({ franchiseId: "f1", flag: "open", roleNeeds: [{ role: "wk", have: 1, min: 2 }], squadShort: 1 }),
      row({ franchiseId: "f2", flag: "open", squadShort: 1 }),
      row({ franchiseId: "f3" }),
    ];
    const b = bannerView(rows, names, labels);
    expect(b.kind).toBe("open");
    expect(b.title).toBe("2 squads below minimum");
    expect(b.body).toBe("Ghat Gliders need 1 WK. Hilltop Howlers need 1 more player.");
  });

  it("is singular for one flag, and clear when every squad is legal", () => {
    expect(bannerView([row({ flag: "open", squadShort: 1 })], names, labels).title).toBe("1 squad below minimum");
    const clear = bannerView([row({}), row({ franchiseId: "f2" })], names, labels);
    expect(clear).toEqual({ kind: "clear", title: "Every squad is legal", body: "All 2 franchises meet the squad and role minimums. Nothing for the Commissioner to fix." });
  });

  it("says the flags are settled when the Commissioner waived every one", () => {
    const b = bannerView([row({ flag: "waived", squadShort: 1, waivedReason: "x" }), row({ franchiseId: "f2" })], names, labels);
    expect(b.kind).toBe("clear");
    expect(b.title).toBe("No open flags");
    expect(b.body).toBe("1 minimum waived by the Commissioner. The audit log has the reason.");
  });
});

describe("resolve sheet words", () => {
  it("leads with what the franchise holds against what the room needs", () => {
    const f = row({ squad: 17, flag: "open", squadShort: 1, roleNeeds: [{ role: "wk", have: 1, min: 2 }] });
    expect(resolveLead(f, labels)).toBe("They have 1 WK and the room needs 2. They have 17 players and the room needs 18.");
    expect(resolveLead(row({ squad: 17, flag: "open", squadShort: 1 }), labels)).toBe("They have 17 players and the room needs 18.");
  });

  const player = (tags: string[]): FixOption["player"] => ({ no: 4, playerId: "p", name: "Ishan Bhatt", country: "India", role: "wk", tags, set: "S", position: 0, basePrice: 30 });

  it("names the role and tags of a candidate, and why one cannot be picked", () => {
    expect(fixSub({ player: player(["uncapped"]) }, labels, money, 900)).toBe("WK · Uncapped");
    expect(fixSub({ player: player(["overseas"]), blocked: "purse" }, labels, money, 95)).toBe("WK · Overseas · more than their purse ($95 left)");
    expect(fixSub({ player: player([]), blocked: "squad_full" }, labels, money, 0)).toBe("WK · their squad is full");
    expect(fixSub({ player: player(["overseas"]), blocked: "quota" }, labels, money, 0)).toBe("WK · Overseas · past the Overseas cap");
    expect(fixBlockedText("quota", player([]), labels, money, 0)).toBe("past a category cap");
  });

  it("turns each refusal code into words", () => {
    expect(refusalText("not_flagged")).toMatch(/already/);
    expect(refusalText("not_unsold")).toMatch(/no longer unsold/);
    expect(refusalText("season_started")).toMatch(/season has started/);
    expect(refusalText("purse")).toMatch(/purse/);
    expect(refusalText("reason_required")).toMatch(/reason/);
    expect(refusalText("surprise")).toMatch(/Nothing changed/);
    expect(refusalText(undefined)).toMatch(/Nothing changed/);
  });
});

describe("summaryLine", () => {
  it("is the close time, lots and sold in the viewer's own time", () => {
    const line = summaryLine({ closedAt: "2030-03-01T18:18:00Z", lots: 142, sold: 131, unsold: 11, openFlags: 0, fixable: true, franchises: [] }, "en-US", "UTC");
    expect(line.startsWith("Auction closed Fri")).toBe(true);
    expect(line).toContain("6:18 PM · 142 lots · 131 sold");
  });
});
