import { describe, expect, it } from "vitest";
import { formatPoints, matchHeading, listChip, matchName, sourceText, whenText, dayText, movementText, ordinal, rankOf, signedPoints, sourceChip, standingsSub, trendBars } from "./leaderboard";

describe("points text", () => {
  it("keeps at most two decimals and drops trailing zeros", () => {
    expect(formatPoints(12)).toBe("12");
    expect(formatPoints(12.5)).toBe("12.5");
    expect(formatPoints(12.456)).toBe("12.46");
    expect(formatPoints(3712)).toBe("3,712");
  });

  it("signs a change", () => {
    expect(signedPoints(142)).toBe("+142");
    expect(signedPoints(-3.5)).toBe("−3.5");
    expect(signedPoints(0)).toBe("0");
  });
});

describe("movementText", () => {
  it("shows a climb, a fall and no change as the mock does", () => {
    expect(movementText(2)).toEqual({ text: "▲ 2", tone: "up" });
    expect(movementText(-1)).toEqual({ text: "▼ 1", tone: "down" });
    expect(movementText(0)).toEqual({ text: "–", tone: "flat" });
  });

  it("is a dash while fewer than two matches are scored", () => {
    expect(movementText(null)).toEqual({ text: "–", tone: "flat" });
    expect(movementText(undefined)).toEqual({ text: "–", tone: "flat" });
  });
});

describe("ranks", () => {
  it("writes ordinals including the teens", () => {
    expect([1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 101].map(ordinal)).toEqual(["1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd", "101st"]);
    expect(rankOf(2, 8)).toBe("2nd of 8");
  });
});

describe("trendBars", () => {
  it("scales to the best match and keeps the latest at full strength", () => {
    expect(trendBars([50, 100, 25])).toEqual([
      { height: "50%", opacity: 0.45 },
      { height: "100%", opacity: 0.45 },
      { height: "25%", opacity: 1 },
    ]);
  });

  it("never draws less than a sliver, and all zeros stay slivers", () => {
    expect(trendBars([0, 1000])[0].height).toBe("8%");
    expect(trendBars([0, 0]).map((b) => b.height)).toEqual(["8%", "8%"]);
    expect(trendBars([])).toEqual([]);
  });
});

describe("labels", () => {
  it("names every source chip and none for no source", () => {
    expect(sourceChip("PROVIDER")).toEqual({ label: "PROVIDER", tone: "info" });
    expect(sourceChip("MANUAL")).toEqual({ label: "MANUAL", tone: "warn" });
    expect(sourceChip("PROVIDER_MANUAL")?.label).toBe("PROVIDER + MANUAL");
    expect(sourceChip("NO_DATA")?.tone).toBe("bad");
    expect(sourceChip("UPCOMING")?.tone).toBe("quiet");
    expect(sourceChip(null)).toBeNull();
  });

  it("builds the match and standings lines", () => {
    expect(matchHeading({ n: 23, label: "Final" })).toBe("Match 23 · Final");
    expect(matchHeading({ n: 23, label: null })).toBe("Match 23");
    expect(standingsSub(1)).toBe("after 1 match");
    expect(standingsSub(23)).toBe("after 23 matches");
  });
});

describe("match text", () => {
  it("names a match by its label or its number", () => {
    expect(matchName({ n: 4, label: "Final" })).toBe("Final");
    expect(matchName({ n: 4, label: null })).toBe("Match 4");
  });

  it("writes the start in the viewer's time with the day and the hour", () => {
    expect(whenText("2027-04-16T14:30:00Z")).toMatch(/^\w{3}.*\d.*,\s.*\d/);
  });

  it("writes the day alone for list rows, with no hour (Room `matches`)", () => {
    expect(dayText("2027-04-16T14:30:00Z")).toMatch(/^\w{3}.*\d/);
    expect(dayText("2027-04-16T14:30:00Z")).not.toMatch(/:/);
  });
});

describe("matches list tags", () => {
  it("tags only matches that need a second look, and any manual entry reads MANUAL", () => {
    expect(listChip("PROVIDER")).toBeNull();
    expect(listChip("PROVIDER_MANUAL")).toEqual({ label: "MANUAL", tone: "warn" });
    expect(listChip("MANUAL")).toEqual({ label: "MANUAL", tone: "warn" });
    expect(listChip("NO_DATA")?.label).toBe("NO DATA");
  });

  it("says in a few words where a match's numbers came from", () => {
    expect(sourceText("PROVIDER")).toBe("from provider");
    expect(sourceText("PROVIDER_MANUAL")).toBe("provider + manual");
    expect(sourceText("MANUAL")).toBe("entered by hand");
  });
});
