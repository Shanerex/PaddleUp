import type { AuctionState } from "../api/client";

type Row = AuctionState["upcoming"][number];

export type UpcomingGroup = { title: string; note: "Rest of this set" | "Next set"; rows: Row[] };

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
 * The server's list laid out as the mock groups it: stretches of one set, in the order sent. The stretch in
 * the current lot's set is "Rest of this set", any other is "Next set". The server decides what is
 * in the list and in which order; this only draws it.
 */
export function upcomingGroups(state: AuctionState): UpcomingGroup[] {
  const groups: UpcomingGroup[] = [];
  for (const row of state.upcoming) {
    const last = groups[groups.length - 1];
    if (last && last.title === row.set) {
      last.rows.push(row);
    } else {
      groups.push({ title: row.set, note: !state.lot || state.lot.set === row.set ? "Rest of this set" : "Next set", rows: [row] });
    }
  }
  return groups;
}
