import type { MatchRef } from "../api/client";
import type { ChipTone } from "./stat-sheet";

/** Points as the season screens show them: at most two decimals, no trailing zeros. */
export function formatPoints(n: number): string {
  return (Math.round(n * 100) / 100).toLocaleString("en-US", { maximumFractionDigits: 2 });
}

/** A points change with its sign: "+142", "−3", "0". */
export function signedPoints(n: number): string {
  if (Math.round(n * 100) === 0) return "0";
  return n > 0 ? `+${formatPoints(n)}` : `−${formatPoints(Math.abs(n))}`;
}

export type MovementTone = "up" | "down" | "flat";

/**
 * Rank movement as Room `standings` draws it: "▲ 2" for a climb, "▼ 1" for a fall, "–" for no
 * change or while fewer than two matches are scored (`movement` null).
 */
export function movementText(movement: number | null | undefined): { text: string; tone: MovementTone } {
  if (movement === null || movement === undefined || movement === 0) return { text: "–", tone: "flat" };
  return movement > 0 ? { text: `▲ ${movement}`, tone: "up" } : { text: `▼ ${-movement}`, tone: "down" };
}

/** "1st", "2nd", "3rd", "4th", "11th": a rank the way the matches list says it. */
export function ordinal(n: number): string {
  const rest = n % 100;
  if (rest >= 11 && rest <= 13) return `${n}th`;
  switch (n % 10) {
    case 1:
      return `${n}st`;
    case 2:
      return `${n}nd`;
    case 3:
      return `${n}rd`;
    default:
      return `${n}th`;
  }
}

/** "2nd of 8" for the caller's rank among the room's franchises. */
export function rankOf(rank: number, franchises: number): string {
  return `${ordinal(rank)} of ${franchises}`;
}

/** The smallest bar the trend draws, so a zero still shows. */
const MIN_BAR = 8;

/**
 * Bars for the last scored matches, oldest first. Heights scale to the best of them; the latest
 * bar is full strength and the earlier ones are dimmed, as in Room `standings`.
 */
export function trendBars(values: number[]): { height: string; opacity: number }[] {
  const best = Math.max(0, ...values);
  return values.map((v, i) => ({
    height: `${best > 0 ? Math.max(MIN_BAR, Math.round((Math.max(0, v) / best) * 100)) : MIN_BAR}%`,
    opacity: i === values.length - 1 ? 1 : 0.45,
  }));
}

/** What a source chip says and the tone it takes: the match chip as in stat entry, or a player's. */
export function sourceChip(chip: string | null | undefined): { label: string; tone: ChipTone } | null {
  switch (chip) {
    case "UPCOMING":
      return { label: "UPCOMING", tone: "quiet" };
    case "NO_DATA":
      return { label: "NO DATA", tone: "bad" };
    case "MANUAL":
      return { label: "MANUAL", tone: "warn" };
    case "PROVIDER_MANUAL":
      return { label: "PROVIDER + MANUAL", tone: "warn" };
    case "PROVIDER":
      return { label: "PROVIDER", tone: "info" };
    default:
      return null;
  }
}

/** "Match 23 · Final", or "Match 23" when the match has no label. */
export function matchHeading(m: Pick<MatchRef, "n" | "label">): string {
  return m.label ? `Match ${m.n} · ${m.label}` : `Match ${m.n}`;
}

/** "Standings · after 23 matches". */
export function standingsSub(matchesScored: number): string {
  return `after ${matchesScored} ${matchesScored === 1 ? "match" : "matches"}`;
}

/** "Tue 16 Apr, 7:30 PM" in the viewer's own time. */
export function whenText(iso: string): string {
  const d = new Date(iso);
  return `${d.toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short" })}, ${d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" })}`;
}

/** The date alone, for list rows ("Thu, Apr 18"); the match view adds the time with `whenText`. */
export function dayText(iso: string): string {
  return new Date(iso).toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short" });
}

/** The match title: its label, or "Match 23" when it has none. */
export function matchName(m: Pick<MatchRef, "n" | "label">): string {
  return m.label ? m.label : `Match ${m.n}`;
}

/** Where a match's numbers came from, in words for the line under its title. */
export function sourceText(chip: string | null | undefined): string {
  switch (chip) {
    case "MANUAL":
      return "entered by hand";
    case "PROVIDER_MANUAL":
      return "provider + manual";
    case "PROVIDER":
      return "from provider";
    case "UPCOMING":
      return "not started";
    default:
      return "no data";
  }
}

/**
 * The tag on a row of the matches list (Room `matches`): only a match that needs a second look
 * carries one, so a plain provider match has none and any manual entry reads MANUAL.
 */
export function listChip(chip: string | null | undefined): { label: string; tone: ChipTone } | null {
  if (chip === "PROVIDER") return null;
  if (chip === "PROVIDER_MANUAL") return { label: "MANUAL", tone: "warn" };
  return sourceChip(chip);
}

/** A route param as the server knows it: Next passes it still %-escaped; a malformed escape stays raw. */
export function routeParam(raw: string): string {
  try {
    return decodeURIComponent(raw);
  } catch {
    return raw;
  }
}
