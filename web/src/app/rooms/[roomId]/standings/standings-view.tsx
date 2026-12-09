"use client";

import Link from "next/link";
import { getStandings, type Standings } from "../../../../api/client";
import { formatPoints, movementText, signedPoints, standingsSub, trendBars } from "../../../../rooms/leaderboard";
import { useScoringRead } from "../../../../rooms/use-scoring-read";
import { Monogram } from "../../../../ui/kit";
import s from "../leaderboard.module.css";
import { SeasonFrame } from "../season-frame";

/**
 * Standings (docs/design Room `standings`): every franchise by season total with its last match,
 * the points of its last 6 scored matches and how far it moved at the latest one. A row leads to
 * the franchise's squad, where every player's points add up to the total. With no match scored
 * every franchise is on 0 at rank 1 and the trend and movement are empty.
 */
export function StandingsView({ roomId }: { roomId: string }) {
  const read = useScoringRead<Standings>(`${roomId}:standings`, () => getStandings(roomId));
  return (
    <SeasonFrame
      roomId={roomId}
      active="standings"
      read={read}
      what="the standings"
      saveable
      back={{ href: `/rooms/${roomId}`, label: "Back to the room" }}
      sub={(d) => (d ? `Standings · ${standingsSub(d.matchesScored)}` : undefined)}
    >
      {(ctx, standings) => (
        <>
          <div className={s.titleRow}>
            <h2 className={s.title}>Standings</h2>
          </div>
          <div className={s.card} data-testid="standings">
            <div className={s.head}>
              <span style={{ width: 22 }}>#</span>
              <span style={{ flex: 1 }}>FRANCHISE</span>
              <span className={`${s.wide} ${s.trendCell}`}>LAST 6</span>
              <span className={`${s.wide} ${s.headLast}`}>LAST</span>
              <span className={s.headTotal}>TOTAL</span>
            </div>
            {standings.rows.map((row) => {
              const move = movementText(row.movement);
              const who = ctx.who(row.franchiseId);
              const member = ctx.members.find((m) => m.franchise?.id === row.franchiseId);
              return (
                <Link
                  key={row.franchiseId}
                  href={`/rooms/${roomId}/squads?franchise=${encodeURIComponent(row.franchiseId)}`}
                  className={`${s.row} ${row.mine ? s.rowMine : ""}`}
                  data-testid="standing-row"
                  data-franchise={row.franchiseId}
                  data-rank={row.rank}
                >
                  <span className={`${s.rank} num`}>{row.rank}</span>
                  <Monogram text={member?.franchise?.monogram ?? row.shortName} colour={row.colour} size={36} />
                  <span className={s.who}>
                    <span className={s.whoName}>{row.name}</span>
                    <span className={s.whoSub}>
                      {who.mine ? "You" : (who.manager ?? "")}{" "}
                      <span className={`num ${s[move.tone]}`} data-testid="movement">
                        {move.text}
                      </span>
                    </span>
                  </span>
                  <span className={`${s.wide} ${s.trendCell}`} aria-hidden="true">
                    <span className={s.trend}>
                      {trendBars(row.trend).map((b, i) => (
                        <span key={i} className={s.bar} style={{ height: b.height, opacity: b.opacity }} />
                      ))}
                    </span>
                  </span>
                  <span className={`${s.wide} ${s.lastCell} num`} data-testid="last">
                    {signedPoints(row.last)}
                  </span>
                  <span className={`${s.totalCell} num`} data-testid="total">
                    {formatPoints(row.total)}
                  </span>
                </Link>
              );
            })}
          </div>
          <span className={s.note}>Tap a franchise to see its squad. Tap any number to see where the points came from.</span>
        </>
      )}
    </SeasonFrame>
  );
}
