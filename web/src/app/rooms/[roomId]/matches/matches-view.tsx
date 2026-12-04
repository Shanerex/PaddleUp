"use client";

import Link from "next/link";
import { getResults, type ScoredMatch } from "../../../../api/client";
import { listChip, matchName, rankOf, signedPoints, dayText } from "../../../../rooms/leaderboard";
import { useScoringRead } from "../../../../rooms/use-scoring-read";
import { Icon } from "../../../../ui/Icon";
import s from "../leaderboard.module.css";
import { SeasonFrame } from "../season-frame";

const CHIP_CLASS = { info: "", warn: s.chipWarn, bad: s.chipBad, quiet: "", empty: "" } as const;

/**
 * Matches (docs/design Room `matches`, `matchesEmpty`): the scored matches newest first, each with
 * its number, label, start, source chip, and the caller's franchise points and rank in it. A plain
 * provider chip is left out and any manual entry reads MANUAL, as in the mock; a Commissioner without a franchise sees no points.
 */
export function MatchesView({ roomId }: { roomId: string }) {
  const read = useScoringRead<ScoredMatch[]>(`${roomId}:matches`, () => getResults(roomId));
  return (
    <SeasonFrame
      roomId={roomId}
      active="matches"
      read={read}
      what="the matches"
      back={{ href: `/rooms/${roomId}`, label: "Back to the room" }}
      sub={() => "Matches"}
    >
      {(ctx, matches) => (
        <>
          <div className={s.titleRow}>
            <h2 className={s.title}>Matches</h2>
          </div>
          {matches.length === 0 ? (
            <div className={s.empty} data-testid="matches-empty">
              <span className={s.emptyTile}>
                <Icon name="scoreboard" size={28} />
              </span>
              <span className={s.emptyTitle}>No matches scored yet</span>
              <span className={s.emptyBody}>Points land here as each match is scored.</span>
            </div>
          ) : (
            <div className={s.list} data-testid="matches">
              {matches.map((m) => {
                const chip = listChip(m.match.chip);
                return (
                  <Link
                    key={m.match.matchId}
                    href={`/rooms/${roomId}/matches/${encodeURIComponent(m.match.matchId)}`}
                    className={s.matchRow}
                    data-testid="match-row"
                    data-match={m.match.matchId}
                    data-chip={m.match.chip}
                  >
                    <span className={s.matchN}>
                      <span className={s.matchNLabel}>MATCH</span>
                      <span className={`${s.matchNValue} num`}>{m.match.n}</span>
                    </span>
                    <span className={s.matchText}>
                      <span className={s.matchTitle}>{matchName(m.match)}</span>
                      <span className={s.sub}>{dayText(m.match.startsAt)}</span>
                    </span>
                    {chip && <span className={`${s.chip} ${CHIP_CLASS[chip.tone]}`}>{chip.label}</span>}
                    <span className={s.matchPts}>
                      <span className={`${s.matchPtsValue} num`} data-testid="my-points">
                        {m.myPoints === null || m.myPoints === undefined ? "—" : signedPoints(m.myPoints)}
                      </span>
                      {m.myRank !== null && m.myRank !== undefined && (
                        <span className={s.matchPtsRank} data-testid="my-rank">
                          {rankOf(m.myRank, ctx.room.franchiseCount)}
                        </span>
                      )}
                    </span>
                  </Link>
                );
              })}
            </div>
          )}
        </>
      )}
    </SeasonFrame>
  );
}
