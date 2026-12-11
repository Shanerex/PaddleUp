import { rtmRefusal } from "./copy";
import { describe, expect, it } from "vitest";
import { adjournedLine, controlRefusal, rejectedNotice, reopenedNotice, timerChangedNotice } from "./copy";

describe("rejectedNotice", () => {
  it("has its own words for every phase code a bid can still get", () => {
    for (const code of ["not_live", "no_open_lot", "ended", "paused", "adjourned", "resume_lobby", "main_done", "nominating"]) {
      const n = rejectedNotice(code);
      expect(n.body, code).not.toContain(`(${code})`);
      expect(n.body, code).toContain("Nothing changed");
    }
    expect(rejectedNotice("paused").title).toBe("Auction paused");
    expect(rejectedNotice("adjourned").title).toBe("Adjourned");
    expect(rejectedNotice("resume_lobby").title).toBe("Resuming soon");
  });
});

describe("adjournedLine", () => {
  it("states a count of lots, never a lot number (CR3-5)", () => {
    expect(adjournedLine(9)).toBe("Adjourned after 9 lots.");
    expect(adjournedLine(1)).toBe("Adjourned after 1 lot.");
    expect(adjournedLine(0)).toBe("Adjourned before the first lot closed.");
  });
});

describe("reopenedNotice", () => {
  it("names the lot number given", () => {
    expect(reopenedNotice(12, "timer bug", null).title).toBe("Lot 12 is back");
  });
});

describe("timerChangedNotice", () => {
  it("names the new value, the old one and the lot it starts with", () => {
    const n = timerChangedNotice(15, 20, 43);
    expect(n.title).toBe("Lot timer is now 20s");
    expect(n.body).toBe("The Commissioner changed it from 15s, starting with Lot 43. Every lot opens with 20s and each bid resets the clock to 20s.");
  });

  it("says the next lot when none is queued", () => {
    expect(timerChangedNotice(10, 5, null).body).toContain("starting with the next lot.");
  });
});

describe("controlRefusal for the lot timer", () => {
  it("says the value is already in force, and that nothing changed", () => {
    expect(controlRefusal("lot_timer", "unchanged", null, null)).toEqual({
      title: "Couldn't change the lot timer",
      body: "The lot timer is already that value. Nothing changed.",
    });
  });
});

describe("rtmRefusal", () => {
  it("says what the server refused, and always that nothing changed", () => {
    expect(rtmRefusal("wrong_step").body).toBe("That step is already decided. Nothing changed.");
    expect(rtmRefusal("raise_too_low").body).toContain("next increment");
    expect(rtmRefusal("not_your_turn").body).toContain("isn't yours");
    expect(rtmRefusal("mystery").body).toBe("The server turned that down (mystery). Nothing changed.");
    expect(rtmRefusal(undefined).title).toBe("Couldn't do that");
  });
});
