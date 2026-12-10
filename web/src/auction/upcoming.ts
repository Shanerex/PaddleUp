import type { AuctionState } from "../api/client";

type Row = AuctionState["upcoming"][number];

export type UpcomingGroup = { title: string; note: "Re-opened, back next" | "Rest of this set" | "Next set"; rows: Row[] };

const REOPENED = "Re-opened, back next";
const HELD = new Set(["live", "paused", "adjourned", "resume_lobby"]);

/** The Up next chip shows in a live main round (held or not); never in the accelerated round (upcoming-lots AC-3). */
export function upcomingShown(state: AuctionState): boolean {
  return state.round === "main" && HELD.has(state.phase);
}

/** The sheet title (Auction A Spotlight sheetTitle): the count is the list the server sent. */
export function upcomingTitle(count: number): string {
  return `Up next · ${count} ${count === 1 ? "lot" : "lots"}`;
}

/**
 * The server's list laid out as the mock groups it: re-opened lots first, each stretch of one set in a
 * group of its own set noted "Re-opened, back next", then the stretches of the rest. The stretch in the
 * current set (the open lot's, or the first non-re-opened row's before lot 1 opens and while a re-opened lot is open) is "Rest of this
 * set", any other is "Next set". The server decides what is in the list and in which order; this only
 * draws it.
 */
export function upcomingGroups(state: AuctionState): UpcomingGroup[] {
  const first = state.upcoming.find((r) => !r.reopened);
  // A re-opened lot is numbered above everything still queued (as the server decides it), so when the open
  // or just-closed lot is one, the current set is the first queued one, as before lot 1 opens.
  const current = state.lot && !(first && state.lot.no > first.no) ? state.lot.set : first?.set;
  const groups: UpcomingGroup[] = [];
  for (const row of state.upcoming) {
    const last = groups[groups.length - 1];
    if (last && last.title === row.set && (last.note === REOPENED) === row.reopened) {
      last.rows.push(row);
    } else {
      const note = row.reopened ? REOPENED : row.set === current ? "Rest of this set" : "Next set";
      groups.push({ title: row.set, note, rows: [row] });
    }
  }
  return groups;
}

/**
 * The last-set note shows only when the set the sheet is about is the last one. The server's
 * upcomingLastSet means nothing was cut off, which is also true mid-way through the second-to-last
 * set (rest of this set plus the final set as "Next set"); there the current set is not the last.
 */
export function upcomingInLastSet(state: AuctionState, groups: UpcomingGroup[]): boolean {
  if (!state.upcomingLastSet) return false;
  const rest = groups.some((g) => g.note === "Rest of this set");
  const next = groups.some((g) => g.note === "Next set");
  return !(rest && next);
}
